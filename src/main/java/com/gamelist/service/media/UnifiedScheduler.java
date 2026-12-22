package com.gamelist.service.media;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gamelist.mapper.MediaJobItemMapper;
import com.gamelist.mapper.MediaJobMapper;
import com.gamelist.model.MediaJob;
import com.gamelist.model.MediaJobItem;
import com.gamelist.model.MediaJobParams;
import com.gamelist.service.NotificationService;

/**
 * 统一媒体任务调度器（设计文档 §5.1/§5.2，刮削重写 P2）。
 *
 * <ul>
 *   <li>全局同时只允许 1 个 RUNNING 任务（单 RUNNING 三区模型）；其余按 sort_order 排队 PENDING；</li>
 *   <li>并发上限由当前 job 的数据源 {@link MediaSourceProvider#declareConcurrency()} 声明：
 *       并发 <= 0 拒绝启动（PENDING → STOPPED + errorMessage）；</li>
 *   <li>job 内按 item（游戏）并发（固定大小线程池），item 内媒体项串行（B1）；</li>
 *   <li>停止（B3）：等当前文件完成，worker 在 item/媒体边界检查标志退出；</li>
 *   <li>强制停止：限额码/404 过多 → aborted，任务记 STOPPED + errorMessage + 通知；</li>
 *   <li>拖拽降级：requestStopWithPostState(..., PENDING, sortOrder) 让当前任务收尾后回到待下载区顶部；</li>
 *   <li>删除：abortAndWait 中止 worker（shutdownNow 中断）并等 runner 线程退出，不写任务状态。</li>
 * </ul>
 */
@Component
public class UnifiedScheduler {

    private static final Logger logger = LoggerFactory.getLogger(UnifiedScheduler.class);

    /** 404 节流：10 秒窗口内 100 次 404 → 强制停止任务 */
    private static final long NOT_FOUND_WINDOW_MS = 10_000L;
    private static final int NOT_FOUND_THRESHOLD = 100;

    private final Object lock = new Object();
    private final MediaJobMapper jobMapper;
    private final MediaJobItemMapper itemMapper;
    private final MediaSourceProviderRegistry registry;
    private final NotificationService notificationService;
    private final MediaJobExecutor executor;
    private final ObjectMapper objectMapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    /** 当前运行中的任务（全局唯一） */
    private volatile JobRunner currentRunner;

    public UnifiedScheduler(MediaJobMapper jobMapper,
                            MediaJobItemMapper itemMapper,
                            MediaSourceProviderRegistry registry,
                            NotificationService notificationService,
                            MediaJobExecutor executor) {
        this.jobMapper = jobMapper;
        this.itemMapper = itemMapper;
        this.registry = registry;
        this.notificationService = notificationService;
        this.executor = executor;
    }

    // ==================== 调度入口 ====================

    /**
     * 尝试启动 PENDING 队首任务（无当前 RUNNING 时）。
     * 幂等：任何时候可调用（提交/恢复/拖拽/任务收尾后）。
     */
    public void tryStartNext() {
        synchronized (lock) {
            while (true) {
                if (currentRunner != null) {
                    return;
                }
                MediaJob next = jobMapper.selectFirstByStatus(MediaJob.STATUS_PENDING);
                if (next == null) {
                    return;
                }

                // 参数快照解析
                MediaJobParams params;
                try {
                    params = objectMapper.readValue(next.getParamsJson(), MediaJobParams.class);
                } catch (Exception e) {
                    logger.error("媒体任务参数解析失败: jobId={}, err={}", next.getId(), e.getMessage());
                    jobMapper.updateStatusFrom(next.getId(), MediaJob.STATUS_PENDING, MediaJob.STATUS_FAILED,
                            truncate("参数解析失败: " + e.getMessage(), 500));
                    continue;
                }

                // 数据源校验
                MediaSourceProvider provider = registry.get(next.getSource());
                if (provider == null) {
                    jobMapper.updateStatusFrom(next.getId(), MediaJob.STATUS_PENDING, MediaJob.STATUS_FAILED,
                            "未知数据源: " + next.getSource());
                    continue;
                }
                if (!provider.isAvailable()) {
                    jobMapper.updateStatusFrom(next.getId(), MediaJob.STATUS_PENDING, MediaJob.STATUS_STOPPED,
                            "数据源当前不可用: " + next.getSource());
                    continue;
                }

                // 并发声明（R8：每次启动/恢复时重新询问数据源）
                int concurrency;
                try {
                    concurrency = provider.declareConcurrency();
                } catch (Exception e) {
                    logger.warn("获取数据源并发失败: jobId={}, err={}", next.getId(), e.getMessage());
                    concurrency = 0;
                }
                if (concurrency <= 0) {
                    String msg = "数据源并发为 0（maxthreads=0），无法启动任务";
                    logger.warn("媒体任务无法启动: jobId={}, source={}, reason={}", next.getId(), next.getSource(), msg);
                    jobMapper.updateStatusFrom(next.getId(), MediaJob.STATUS_PENDING, MediaJob.STATUS_STOPPED, msg);
                    notificationService.send("媒体刮削任务无法启动",
                            "任务 #" + next.getId() + " " + msg, "warning", "media-job");
                    continue;
                }

                // CAS 抢占：PENDING → RUNNING
                int updated = jobMapper.updateStatusFrom(next.getId(), MediaJob.STATUS_PENDING, MediaJob.STATUS_RUNNING, null);
                if (updated == 0) {
                    // 被并发操作改状态（停止/删除/拖拽），重新取队首
                    continue;
                }
                jobMapper.markStarted(next.getId());
                next.setStatus(MediaJob.STATUS_RUNNING);

                JobRunner runner = new JobRunner(next, params, provider, concurrency);
                currentRunner = runner;
                Thread t = new Thread(() -> runJob(runner), "media-job-" + next.getId());
                t.setDaemon(true);
                runner.thread = t;
                t.start();
                logger.info("媒体任务启动: jobId={}, source={}, concurrency={}, totalGames={}",
                        next.getId(), next.getSource(), concurrency, next.getTotalGames());
                return;
            }
        }
    }

    // ==================== 任务执行（runner 线程） ====================

    private void runJob(JobRunner runner) {
        ExecutorService pool = null;
        try {
            if (runner.aborted || runner.stopRequested) {
                return;
            }
            int poolSize = Math.max(1, runner.concurrency);
            pool = Executors.newFixedThreadPool(poolSize, r -> {
                Thread th = new Thread(r, "media-job-" + runner.job.getId() + "-worker");
                th.setDaemon(true);
                return th;
            });
            runner.pool = pool;
            if (runner.aborted) {
                return;
            }
            int total = runner.job.getTotalGames() != null ? runner.job.getTotalGames() : 0;
            int workers = Math.min(poolSize, Math.max(1, total));
            CountDownLatch latch = new CountDownLatch(workers);
            for (int i = 0; i < workers; i++) {
                pool.submit(() -> {
                    try {
                        workerLoop(runner);
                    } catch (Throwable t) {
                        logger.error("媒体任务工作线程异常: jobId={}, err={}", runner.job.getId(), t.getMessage(), t);
                    } finally {
                        latch.countDown();
                    }
                });
            }
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            runner.requestForcedStop("任务线程被中断", null);
        } catch (Throwable t) {
            logger.error("媒体任务运行异常: jobId={}, err={}", runner.job.getId(), t.getMessage(), t);
            runner.requestForcedStop("任务执行异常: " + t.getMessage(), null);
        } finally {
            if (pool != null) {
                pool.shutdownNow();
            }
            try {
                finalizeJob(runner);
            } catch (Throwable t) {
                logger.error("媒体任务收尾异常(未捕获): jobId={}, err={}", runner.job.getId(), t.getMessage(), t);
            }
        }
    }

    private void workerLoop(JobRunner runner) {
        Long jobId = runner.job.getId();
        while (true) {
            if (runner.aborted || runner.stopRequested) {
                return;
            }
            MediaJobItem item = itemMapper.selectNextPendingItem(jobId);
            if (item == null) {
                return;
            }
            if (itemMapper.claimItem(item.getId()) == 0) {
                // 乐观锁：已被其它 worker 认领
                continue;
            }
            item.setStatus(MediaJobItem.STATUS_RUNNING);
            try {
                executor.executeItem(runner, item);
            } catch (Throwable t) {
                logger.error("处理媒体任务项异常: jobId={}, itemId={}, gameId={}, err={}",
                        jobId, item.getId(), item.getGameId(), t.getMessage(), t);
                try {
                    itemMapper.finishItem(item.getId(), MediaJobItem.STATUS_FAILED, null,
                            truncate("执行异常: " + t.getMessage(), 500));
                    jobMapper.incrementFailed(jobId);
                } catch (Exception ignore) {
                    // 收尾 refreshProgressFromItems 会校正计数
                }
            }
        }
    }

    private void finalizeJob(JobRunner runner) {
        Long jobId = runner.job.getId();
        try {
            jobMapper.refreshProgressFromItems(jobId);
            MediaJob fresh = jobMapper.selectJobById(jobId);
            if (fresh == null || runner.deleted) {
                logger.info("媒体任务已删除，跳过收尾: jobId={}", jobId);
            } else if (runner.aborted) {
                String reason = runner.stopReason != null ? runner.stopReason : "任务已被强制停止";
                jobMapper.updateStatusFrom(jobId, MediaJob.STATUS_RUNNING, MediaJob.STATUS_STOPPED, truncate(reason, 500));
                notificationService.send("媒体刮削任务已停止", "任务 #" + jobId + "：" + reason, "error", "media-job");
                logger.warn("媒体任务强制停止: jobId={}, reason={}, statusCode={}", jobId, reason, runner.stopStatusCode);
            } else if (runner.stopRequested) {
                if (MediaJob.STATUS_PENDING.equals(runner.postStatus)) {
                    // 拖拽降级：收尾后回待下载区（用户拖动位置或顶部）
                    int sort = runner.postSortOrder != null ? runner.postSortOrder : nextTopSort();
                    itemMapper.resetItemsForResume(jobId);
                    jobMapper.refreshProgressFromItems(jobId);
                    jobMapper.updateStatusAndSortOrder(jobId, MediaJob.STATUS_PENDING, sort);
                    logger.info("媒体任务降回待下载区: jobId={}, sortOrder={}", jobId, sort);
                } else {
                    if (runner.postSortOrder != null) {
                        jobMapper.updateStatusAndSortOrder(jobId, MediaJob.STATUS_STOPPED, runner.postSortOrder);
                    } else {
                        jobMapper.updateStatusFrom(jobId, MediaJob.STATUS_RUNNING, MediaJob.STATUS_STOPPED, null);
                    }
                    logger.info("媒体任务已停止: jobId={}, done={}, failed={}", jobId,
                            fresh.getDoneGames(), fresh.getFailedGames());
                }
            } else {
                int done = fresh.getDoneGames() != null ? fresh.getDoneGames() : 0;
                int failed = fresh.getFailedGames() != null ? fresh.getFailedGames() : 0;
                if (failed > 0 && done == 0) {
                    jobMapper.markFinished(jobId, MediaJob.STATUS_FAILED, "全部游戏处理失败");
                    notificationService.send("媒体刮削任务完成",
                            "任务 #" + jobId + " 全部游戏处理失败（" + failed + " 个失败）", "warning", "media-job");
                } else {
                    jobMapper.markFinished(jobId, MediaJob.STATUS_COMPLETED, null);
                    notificationService.send("媒体刮削任务完成",
                            "任务 #" + jobId + " 已完成：成功 " + done + "，失败 " + failed,
                            failed > 0 ? "warning" : "success", "media-job");
                }
                logger.info("媒体任务完成: jobId={}, done={}, failed={}", jobId, done, failed);
            }
        } catch (Exception e) {
            logger.error("媒体任务收尾异常: jobId={}, err={}", jobId, e.getMessage(), e);
            try {
                jobMapper.updateStatusFrom(jobId, MediaJob.STATUS_RUNNING, MediaJob.STATUS_STOPPED,
                        truncate("收尾异常: " + e.getMessage(), 500));
            } catch (Exception ignore) {
                // 数据库不可用时放弃
            }
        } finally {
            synchronized (lock) {
                if (currentRunner == runner) {
                    currentRunner = null;
                }
            }
            tryStartNext();
        }
    }

    // ==================== 控制 API（供 MediaJobService 调用） ====================

    /** 停止当前 RUNNING 任务：等当前文件完成 → STOPPED */
    public boolean requestStop(Long jobId) {
        synchronized (lock) {
            JobRunner r = currentRunner;
            if (r == null || !r.job.getId().equals(jobId)) {
                return false;
            }
            if (!r.aborted) {
                r.stopRequested = true;
                r.postStatus = MediaJob.STATUS_STOPPED;
                r.postSortOrder = null;
            }
            return true;
        }
    }

    /**
     * 拖拽让位：停止当前 RUNNING 任务并在收尾后置为指定状态/排序。
     * postStatus=PENDING → 降级回待下载区（resetItemsForResume）；STOPPED → 停止区。
     */
    public boolean requestStopWithPostState(Long jobId, String postStatus, Integer sortOrder, String reason) {
        synchronized (lock) {
            JobRunner r = currentRunner;
            if (r == null || !r.job.getId().equals(jobId)) {
                return false;
            }
            if (!r.aborted) {
                r.stopRequested = true;
                r.postStatus = MediaJob.STATUS_PENDING.equals(postStatus) ? MediaJob.STATUS_PENDING : MediaJob.STATUS_STOPPED;
                r.postSortOrder = sortOrder;
                if (reason != null && !reason.isBlank()) {
                    r.stopReason = reason;
                }
            }
            return true;
        }
    }

    /**
     * 删除任务：立即中止（中断下载中的文件）并等待 runner 线程退出。
     * 不更新任务状态（deleted 标记让 finalizeJob 跳过 DB 写入与通知）。
     *
     * @return true=该任务正在运行并已中止；false=当前无此 RUNNING 任务
     */
    public boolean abortAndWait(Long jobId, long timeoutMs) {
        JobRunner runner;
        synchronized (lock) {
            runner = currentRunner;
            if (runner == null || !runner.job.getId().equals(jobId)) {
                return false;
            }
            runner.deleted = true;
            if (!runner.aborted) {
                runner.stopReason = "任务已删除";
            }
            runner.aborted = true;
            runner.stopRequested = true;
            ExecutorService p = runner.pool;
            if (p != null) {
                p.shutdownNow();
            }
        }
        Thread t = runner.thread;
        if (t != null && t != Thread.currentThread()) {
            try {
                t.join(timeoutMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (t.isAlive()) {
                logger.warn("删除任务时等待线程退出超时: jobId={}, timeoutMs={}", jobId, timeoutMs);
            }
        }
        return true;
    }

    public boolean isRunning(Long jobId) {
        JobRunner r = currentRunner;
        return r != null && r.job.getId().equals(jobId);
    }

    /** 当前 RUNNING 任务 ID；无则 null */
    public Long currentJobId() {
        JobRunner r = currentRunner;
        return r != null ? r.job.getId() : null;
    }

    /** 待下载区顶部排序值（min - 1；空区为 0） */
    public int nextTopSort() {
        Integer min = jobMapper.selectMinSortOrder(MediaJob.STATUS_PENDING);
        return min != null ? min - 1 : 0;
    }

    private static String truncate(String s, int maxLen) {
        if (s == null) {
            return null;
        }
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }

    // ==================== JobRunner ====================

    /** 单个运行中任务的上下文（同时作为 Executor 的 JobControl） */
    private final class JobRunner implements JobControl {

        private final MediaJob job;
        private final MediaJobParams params;
        private final MediaSourceProvider provider;
        private final int concurrency;

        private volatile Thread thread;
        private volatile ExecutorService pool;
        private volatile boolean stopRequested;
        private volatile boolean aborted;
        private volatile String stopReason;
        private volatile Integer stopStatusCode;
        /** 停止收尾后落位：STOPPED（默认）或 PENDING（拖拽降级） */
        private volatile String postStatus = MediaJob.STATUS_STOPPED;
        private volatile Integer postSortOrder;
        private volatile boolean deleted;

        /** 404 节流窗口 */
        private final Deque<Long> notFoundTimestamps = new ArrayDeque<>();

        private JobRunner(MediaJob job, MediaJobParams params, MediaSourceProvider provider, int concurrency) {
            this.job = job;
            this.params = params;
            this.provider = provider;
            this.concurrency = concurrency;
        }

        @Override
        public boolean isStopRequested() {
            return stopRequested;
        }

        @Override
        public boolean isAborted() {
            return aborted;
        }

        @Override
        public MediaJobParams getParams() {
            return params;
        }

        @Override
        public void requestForcedStop(String reason, Integer statusCode) {
            if (!aborted) {
                stopReason = reason;
                stopStatusCode = statusCode;
            }
            aborted = true;
            stopRequested = true;
        }

        @Override
        public synchronized boolean noteNotFoundAndShouldStop() {
            long now = System.currentTimeMillis();
            long cutoff = now - NOT_FOUND_WINDOW_MS;
            while (!notFoundTimestamps.isEmpty() && notFoundTimestamps.peekFirst() < cutoff) {
                notFoundTimestamps.pollFirst();
            }
            notFoundTimestamps.addLast(now);
            if (notFoundTimestamps.size() >= NOT_FOUND_THRESHOLD) {
                requestForcedStop("10秒内出现100次404错误，已停止任务", 404);
                return true;
            }
            return false;
        }
    }
}

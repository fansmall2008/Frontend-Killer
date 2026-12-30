package com.gamelist.service.media;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gamelist.mapper.MediaJobItemMapper;
import com.gamelist.mapper.MediaJobMapper;
import com.gamelist.model.Game;
import com.gamelist.model.GameIdentity;
import com.gamelist.model.IdentitySourceId;
import com.gamelist.model.MediaJob;
import com.gamelist.model.MediaJobItem;
import com.gamelist.model.MediaJobItemStatusCount;
import com.gamelist.model.MediaJobParams;
import com.gamelist.model.MediaSourceAccount;
import com.gamelist.model.MediaType;
import com.gamelist.model.Platform;
import com.gamelist.model.ScraperRequest;
import com.gamelist.service.GameIdentityService;
import com.gamelist.service.GameService;
import com.gamelist.service.MediaSourceAccountService;
import com.gamelist.service.PlatformService;
import com.gamelist.util.PathResolver;

/**
 * 统一媒体任务服务（/api/media-jobs 的业务层，刮削重写 P2）。
 *
 * <p>三区状态机（RUNNING / PENDING / STOPPED，终态 COMPLETED / FAILED）：
 * <ul>
 *   <li>{@link #submit}：校验 → 解析目标游戏 → 去重（A3）→ 建 job + items → 调度；</li>
 *   <li>{@link #listZones}：三区列表 + 各任务 item 状态计数 + 按账号配额面板（QuotaSnapshot）；</li>
 *   <li>{@link #stop}/{@link #resume}/{@link #delete}/{@link #reorder}/{@link #pauseAll}/{@link #resumeAll}：任务级操作；</li>
 *   <li>删除：不等当前文件，直接中止；deleteDownloaded=true 时清理该 job 范围内已落盘媒体并清空 game 字段。</li>
 * </ul>
 */
@Service
public class MediaJobService {

    private static final Logger logger = LoggerFactory.getLogger(MediaJobService.class);

    private static final int BATCH_SIZE = 500;

    private final MediaJobMapper jobMapper;
    private final MediaJobItemMapper itemMapper;
    private final UnifiedScheduler scheduler;
    private final MediaSourceProviderRegistry registry;
    private final GameService gameService;
    private final PlatformService platformService;
    private final GameMediaLinker gameMediaLinker;
    private final MediaSourceAccountService accountService;
    private final GameIdentityService gameIdentityService;
    private final ObjectMapper objectMapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public MediaJobService(MediaJobMapper jobMapper,
                           MediaJobItemMapper itemMapper,
                           UnifiedScheduler scheduler,
                           MediaSourceProviderRegistry registry,
                           GameService gameService,
                           PlatformService platformService,
                           GameMediaLinker gameMediaLinker,
                           MediaSourceAccountService accountService,
                           GameIdentityService gameIdentityService) {
        this.jobMapper = jobMapper;
        this.itemMapper = itemMapper;
        this.scheduler = scheduler;
        this.registry = registry;
        this.gameService = gameService;
        this.platformService = platformService;
        this.gameMediaLinker = gameMediaLinker;
        this.accountService = accountService;
        this.gameIdentityService = gameIdentityService;
    }

    // ==================== 提交 ====================

    /**
     * 提交刮削任务。校验失败抛 {@link IllegalArgumentException}（Controller 转 400）。
     *
     * @return {success, jobId, totalGames, skipped, skippedGameIds?}
     */
    public Map<String, Object> submit(MediaJobParams params) {
        if (params == null) {
            throw new IllegalArgumentException("请求参数为空");
        }
        if (isBlank(params.getSource())) {
            throw new IllegalArgumentException("缺少数据源 source");
        }
        MediaSourceProvider provider = registry.get(params.getSource());
        if (provider == null) {
            throw new IllegalArgumentException("未知数据源: " + params.getSource());
        }
        // 数据源账号解析（显式 accountId 优先；否则取该源默认启用账号）
        MediaSourceAccount accountRow = resolveAccount(params, provider.sourceId());
        if (params.getAccountId() == null) {
            params.setAccountId(accountRow.getId());
        }
        SourceAccount account = SourceAccount.from(accountRow, accountService.getCredentials(accountRow.getId()));
        if (!provider.isAvailable(account)) {
            throw new IllegalArgumentException("数据源当前不可用: " + params.getSource()
                    + "（账号: " + accountRow.getLabel() + "）");
        }

        // 媒体或文字至少一项（兼容 options 与旧顶层字段）
        boolean hasMedia = Boolean.TRUE.equals(params.getScrapeAllMedia())
                || (params.getMediaTypes() != null && !params.getMediaTypes().isEmpty())
                || optionsHasMedia(params.getOptions());
        boolean scrapeInfo = params.getScrapeInfo() == null || Boolean.TRUE.equals(params.getScrapeInfo());
        if (!hasMedia && !scrapeInfo) {
            throw new IllegalArgumentException("未选择任何媒体类型或文字字段");
        }

        // 并发为 0 拒绝启动（maxthreads=0）
        int concurrency;
        try {
            concurrency = provider.declareConcurrency(account);
        } catch (Exception e) {
            concurrency = 0;
        }
        if (concurrency <= 0) {
            throw new IllegalArgumentException("数据源并发为 0（maxthreads=0），无法启动任务");
        }

        // type 缺省推导
        if (isBlank(params.getType())) {
            if (params.getGameIds() != null && !params.getGameIds().isEmpty()) {
                params.setType(params.getGameIds().size() == 1 ? "single" : "batch");
            } else {
                params.setType("platform");
            }
        }

        // 目标游戏
        List<Game> targetGames = resolveTargetGames(params);
        if (targetGames.isEmpty()) {
            throw new IllegalArgumentException("未找到符合条件的游戏");
        }

        // 游戏 ID 去重（保持顺序）+ 去重 A3（跳过已有 PENDING/RUNNING 项的游戏）
        List<Long> allIds = new ArrayList<>();
        for (Game g : targetGames) {
            if (g != null && g.getId() != null) {
                allIds.add(g.getId());
            }
        }
        Set<Long> active = new HashSet<>();
        for (int i = 0; i < allIds.size(); i += BATCH_SIZE) {
            List<Long> chunk = allIds.subList(i, Math.min(i + BATCH_SIZE, allIds.size()));
            List<Long> activeIds = itemMapper.selectActiveGameIds(chunk);
            if (activeIds != null) {
                active.addAll(activeIds);
            }
        }
        Set<Long> seen = new LinkedHashSet<>();
        List<Game> remaining = new ArrayList<>();
        List<Long> skippedIds = new ArrayList<>();
        for (Game g : targetGames) {
            if (g == null || g.getId() == null || !seen.add(g.getId())) {
                continue;
            }
            if (active.contains(g.getId())) {
                skippedIds.add(g.getId());
            } else {
                remaining.add(g);
            }
        }
        if (remaining.isEmpty()) {
            throw new IllegalArgumentException("所有游戏均已有待处理/进行中的刮削任务，已跳过 " + skippedIds.size() + " 个");
        }

        // 建 job
        MediaJob job = new MediaJob();
        job.setSource(params.getSource());
        try {
            job.setParamsJson(objectMapper.writeValueAsString(params));
        } catch (Exception e) {
            throw new IllegalStateException("序列化任务参数失败: " + e.getMessage(), e);
        }
        job.setStatus(MediaJob.STATUS_PENDING);
        Integer maxSort = jobMapper.selectMaxSortOrder(MediaJob.STATUS_PENDING);
        job.setSortOrder(maxSort != null ? maxSort + 1 : 0);
        job.setTotalGames(remaining.size());
        job.setDoneGames(0);
        job.setFailedGames(0);
        jobMapper.insertJob(job);

        // 批量建 items
        List<MediaJobItem> items = new ArrayList<>(remaining.size());
        for (int i = 0; i < remaining.size(); i++) {
            Game g = remaining.get(i);
            MediaJobItem it = new MediaJobItem();
            it.setJobId(job.getId());
            it.setGameId(g.getId());
            it.setPlatformId(g.getPlatformId());
            it.setStatus(MediaJobItem.STATUS_PENDING);
            it.setOrderIndex(i);
            items.add(it);
        }
        for (int i = 0; i < items.size(); i += BATCH_SIZE) {
            itemMapper.insertItemsBatch(items.subList(i, Math.min(i + BATCH_SIZE, items.size())));
        }

        scheduler.tryStartNext();

        logger.info("提交媒体任务: jobId={}, source={}, accountId={}, type={}, totalGames={}, skipped={}",
                job.getId(), params.getSource(), params.getAccountId(), params.getType(),
                remaining.size(), skippedIds.size());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("jobId", job.getId());
        result.put("totalGames", remaining.size());
        result.put("skipped", skippedIds.size());
        if (!skippedIds.isEmpty()) {
            result.put("skippedGameIds", skippedIds);
        }
        return result;
    }

    /** 解析并校验任务绑定的数据源账号（显式 accountId 优先校验来源匹配；否则取该源默认启用账号） */
    private MediaSourceAccount resolveAccount(MediaJobParams params, String source) {
        if (params.getAccountId() != null) {
            MediaSourceAccount row = accountService.getById(params.getAccountId());
            if (row == null) {
                throw new IllegalArgumentException("账号不存在: id=" + params.getAccountId());
            }
            if (!source.equals(row.getSource())) {
                throw new IllegalArgumentException("账号与数据源不匹配: " + row.getLabel());
            }
            if (!Boolean.TRUE.equals(row.getEnabled())) {
                throw new IllegalArgumentException("数据源账号已禁用: " + row.getLabel());
            }
            return row;
        }
        MediaSourceAccount row = accountService.getDefaultAccount(source);
        if (row == null) {
            throw new IllegalArgumentException("数据源未配置可用账号: " + source);
        }
        return row;
    }

    /** 目标游戏解析（复刻旧 ScraperServiceImpl.getTargetGames 语义） */
    private List<Game> resolveTargetGames(MediaJobParams p) {
        String type = p.getType();
        if ("single".equals(type)) {
            if (p.getGameIds() == null || p.getGameIds().isEmpty()) {
                throw new IllegalArgumentException("缺少 gameIds");
            }
            Game g = gameService.getGameById(p.getGameIds().get(0));
            return g != null ? List.of(g) : new ArrayList<>();
        }
        if ("batch".equals(type)) {
            if (p.getGameIds() != null && !p.getGameIds().isEmpty()) {
                List<Game> out = new ArrayList<>();
                for (Long gid : p.getGameIds()) {
                    Game g = gameService.getGameById(gid);
                    if (g != null) {
                        out.add(g);
                    }
                }
                return out;
            }
            ScraperRequest req = toScraperRequest(p);
            req.flattenFilters();
            if (req.hasFilters()) {
                return gameService.getGamesByPlatformId(
                        p.getPlatformId(),
                        req.getSearch(),
                        null, null,
                        req.getDevelopers(),
                        req.getGenres(),
                        req.getPlayers(),
                        req.getScrapeStatuses(),
                        req.getFileStatuses(),
                        req.getFolderPath(),
                        req.getPublishers(),
                        req.getMatchedStatuses());
            }
            if (p.getPlatformId() != null) {
                return gameService.getGamesByPlatformId(p.getPlatformId());
            }
            throw new IllegalArgumentException("缺少 platformId 或 gameIds");
        }
        // platform（默认）
        if (p.getPlatformId() == null) {
            throw new IllegalArgumentException("缺少 platformId");
        }
        return gameService.getGamesByPlatformId(p.getPlatformId());
    }

    private ScraperRequest toScraperRequest(MediaJobParams p) {
        ScraperRequest req = new ScraperRequest();
        req.setType(p.getType());
        req.setPlatformId(p.getPlatformId());
        req.setGameIds(p.getGameIds());
        req.setFilters(p.getFilters());
        return req;
    }

    // ==================== 查询 ====================

    /** 三区任务列表 + 配额面板 */
    public Map<String, Object> listZones() {
        List<MediaJob> running = jobMapper.selectByStatus(MediaJob.STATUS_RUNNING);
        List<MediaJob> pending = jobMapper.selectByStatus(MediaJob.STATUS_PENDING);
        List<MediaJob> stopped = jobMapper.selectByStatus(MediaJob.STATUS_STOPPED);

        List<MediaJob> all = new ArrayList<>();
        all.addAll(running);
        all.addAll(pending);
        all.addAll(stopped);
        Map<Long, Map<String, Integer>> counts = loadCounts(all);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("running", toJobMaps(running, counts));
        result.put("pending", toJobMaps(pending, counts));
        result.put("stopped", toJobMaps(stopped, counts));
        result.put("quotas", buildQuotas(running));
        // 兼容旧字段：默认 SS 账号配额面板
        result.put("quota", buildQuota());
        result.put("currentJobId", scheduler.currentJobId());
        result.put("currentJobIds", scheduler.currentJobIds());
        return result;
    }

    /** 任务详情（含 items 与失败 URL 列表） */
    public Map<String, Object> detail(Long id) {
        MediaJob job = jobMapper.selectJobById(id);
        if (job == null) {
            throw new NoSuchElementException("任务不存在: id=" + id);
        }
        Map<String, Object> data = toJobMap(job, loadCounts(List.of(job)));
        List<MediaJobItem> items = itemMapper.selectItemsByJobId(id);
        List<Map<String, Object>> itemMaps = new ArrayList<>();
        if (items != null) {
            for (MediaJobItem it : items) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", it.getId());
                m.put("jobId", it.getJobId());
                m.put("gameId", it.getGameId());
                m.put("gameName", it.getGameName());
                m.put("platformId", it.getPlatformId());
                m.put("status", it.getStatus());
                m.put("errorMessage", it.getErrorMessage());
                m.put("orderIndex", it.getOrderIndex());
                m.put("failedUrls", parseFailedUrlList(it.getFailedUrls()));
                m.put("createdAt", it.getCreatedAt());
                m.put("updatedAt", it.getUpdatedAt());
                itemMaps.add(m);
            }
        }
        data.put("items", itemMaps);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("data", data);
        return result;
    }

    // ==================== 任务操作 ====================

    /** 停止任务：PENDING 直接进停止区；RUNNING 等当前文件完成（B3） */
    public void stop(Long id) {
        MediaJob job = jobMapper.selectJobById(id);
        if (job == null) {
            throw new NoSuchElementException("任务不存在: id=" + id);
        }
        String status = job.getStatus();
        if (MediaJob.STATUS_PENDING.equals(status)) {
            int updated = jobMapper.updateStatusFrom(id, MediaJob.STATUS_PENDING, MediaJob.STATUS_STOPPED, null);
            if (updated > 0) {
                return;
            }
            // 并发：刚被调度器启动
            MediaJob fresh = jobMapper.selectJobById(id);
            if (fresh != null && MediaJob.STATUS_RUNNING.equals(fresh.getStatus())) {
                scheduler.requestStop(id);
                return;
            }
            throw new IllegalArgumentException("任务状态已变化，无法停止");
        }
        if (MediaJob.STATUS_RUNNING.equals(status)) {
            boolean ok = scheduler.requestStop(id);
            if (!ok) {
                MediaJob fresh = jobMapper.selectJobById(id);
                if (fresh != null && MediaJob.STATUS_RUNNING.equals(fresh.getStatus())) {
                    jobMapper.updateStatusFrom(id, MediaJob.STATUS_RUNNING, MediaJob.STATUS_STOPPED, null);
                } else {
                    throw new IllegalArgumentException("任务当前不在运行中");
                }
            }
            return;
        }
        throw new IllegalArgumentException("当前状态无法停止: " + status);
    }

    /** 恢复任务：仅 STOPPED；重置未终结项 PENDING、排入待下载区队尾；并发由调度器启动时重新声明（R8） */
    public void resume(Long id) {
        MediaJob job = jobMapper.selectJobById(id);
        if (job == null) {
            throw new NoSuchElementException("任务不存在: id=" + id);
        }
        if (!MediaJob.STATUS_STOPPED.equals(job.getStatus())) {
            throw new IllegalArgumentException("只有已停止的任务可以恢复，当前状态: " + job.getStatus());
        }
        // 先取待下载区队尾位置（此时本任务仍在 STOPPED，不计入统计）
        Integer maxSort = jobMapper.selectMaxSortOrder(MediaJob.STATUS_PENDING);
        int tailSort = maxSort != null ? maxSort + 1 : 0;
        int updated = jobMapper.updateStatusFrom(id, MediaJob.STATUS_STOPPED, MediaJob.STATUS_PENDING, null);
        if (updated == 0) {
            throw new IllegalArgumentException("任务状态已变化，无法恢复");
        }
        itemMapper.resetItemsForResume(id);
        jobMapper.refreshProgressFromItems(id);
        jobMapper.updateSortOrder(id, tailSort);
        scheduler.tryStartNext();
    }

    /** 删除任务：运行中直接中止；deleteDownloaded=true 时清理已下载媒体并清空 game 媒体字段 */
    public void delete(Long id, boolean deleteDownloaded) {
        MediaJob job = jobMapper.selectJobById(id);
        if (job == null) {
            throw new NoSuchElementException("任务不存在: id=" + id);
        }
        if (MediaJob.STATUS_RUNNING.equals(job.getStatus()) || scheduler.isRunning(id)) {
            scheduler.abortAndWait(id, 15_000L);
        }
        if (deleteDownloaded) {
            try {
                cleanupDownloadedMedia(job);
            } catch (Exception e) {
                logger.warn("删除任务已下载媒体失败(继续删任务记录): jobId={}, err={}", id, e.getMessage(), e);
            }
        }
        itemMapper.deleteByJobId(id);
        jobMapper.deleteJob(id);
        logger.info("删除媒体任务: jobId={}, deleteDownloaded={}", id, deleteDownloaded);
        scheduler.tryStartNext();
    }

    /** 全局暂停：所有 RUNNING 任务（各账号并行）进停止区 */
    public Map<String, Object> pauseAll() {
        List<Long> stoppedIds = new ArrayList<>();
        for (Long runningId : scheduler.currentJobIds()) {
            if (scheduler.requestStop(runningId)) {
                stoppedIds.add(runningId);
            }
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("stoppedJobIds", stoppedIds);
        r.put("stoppedJobId", stoppedIds.isEmpty() ? null : stoppedIds.get(0));
        r.put("message", stoppedIds.isEmpty()
                ? "当前没有运行中的任务"
                : "已请求停止 " + stoppedIds.size() + " 个运行中的任务（等待当前文件完成）");
        return r;
    }

    /** 全局恢复：停止区最近一个任务恢复进待下载区 */
    public Map<String, Object> resumeAll() {
        MediaJob latest = jobMapper.selectLatestStopped();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        if (latest == null) {
            r.put("message", "停止区没有可恢复的任务");
            return r;
        }
        resume(latest.getId());
        r.put("resumedJobId", latest.getId());
        r.put("message", "已恢复任务 #" + latest.getId());
        return r;
    }

    // ==================== 拖拽整表 ====================

    /**
     * 拖拽整表提交（跨区/区内），按账号独立调度（设计文档 §5.2）。
     * <ul>
     *   <li>拖入 RUNNING 区：该账号若正跑其它任务则令其让位降回待下载区顶部（sort=top），
     *       目标置 PENDING 优先位（sort=top-1），调度器在该账号空闲后优先启动；</li>
     *   <li>同账号多条拖入 RUNNING：第一条生效，其余按待下载队尾处理；</li>
     *   <li>RUNNING 被拖出：收尾后按 payload 的区/位置落位；</li>
     *   <li>STOPPED → PENDING：重置未终结项（恢复语义）。</li>
     * </ul>
     */
    public void reorder(List<ReorderEntry> entries) {
        if (entries == null || entries.isEmpty()) {
            return;
        }
        // 规范化：缺失 sortOrder 用数组下标
        Map<Long, ReorderEntry> map = new LinkedHashMap<>();
        int implicit = 0;
        for (ReorderEntry e : entries) {
            if (e == null || e.getId() == null || isBlank(e.getStatus())) {
                continue;
            }
            if (e.getSortOrder() == null) {
                e.setSortOrder(implicit);
            }
            implicit += 10;
            map.put(e.getId(), e);
        }
        if (map.isEmpty()) {
            return;
        }

        // 调度器当前在跑任务：jobId → accountId；反向 accountId → jobId
        Map<Long, Long> runningAccountByJob = scheduler.runningAccountByJob();
        Map<Long, Long> accountToRunningJob = new HashMap<>();
        for (Map.Entry<Long, Long> en : runningAccountByJob.entrySet()) {
            accountToRunningJob.putIfAbsent(en.getValue(), en.getKey());
        }

        int top = scheduler.nextTopSort();
        Set<Long> handledRunning = new HashSet<>();
        Set<Long> accountTargetChosen = new HashSet<>();

        // 1) 运行中的任务被拖出运行区：收尾后按 payload 落位
        for (ReorderEntry e : map.values()) {
            if (!scheduler.isRunning(e.getId())) {
                continue;
            }
            String target = e.getStatus();
            if (!MediaJob.STATUS_PENDING.equals(target) && !MediaJob.STATUS_STOPPED.equals(target)) {
                continue;
            }
            MediaJob job = jobMapper.selectJobById(e.getId());
            if (job == null || isTerminal(job.getStatus())) {
                continue;
            }
            scheduler.requestStopWithPostState(e.getId(), target, e.getSortOrder(), null);
            handledRunning.add(e.getId());
            logger.info("拖拽移出运行区: runningJobId={} 目标状态={}", e.getId(), target);
        }

        // 2) 其它 entry 落库（含拖入运行区/同账号让位）
        for (ReorderEntry e : map.values()) {
            MediaJob job = jobMapper.selectJobById(e.getId());
            if (job == null) {
                continue;
            }
            String st = job.getStatus();
            if (isTerminal(st)) {
                continue; // 终态不可拖
            }
            String target = e.getStatus();
            boolean runningNow = scheduler.isRunning(e.getId());
            Long accountId = resolveAccountIdForJob(job, parseParams(job.getParamsJson()));
            if (MediaJob.STATUS_RUNNING.equals(target)) {
                if (runningNow) {
                    if (!handledRunning.contains(e.getId())) {
                        // 已在运行且未要求移出：保持运行，并占住所属账号
                        if (accountId != null) {
                            accountTargetChosen.add(accountId);
                        }
                    }
                    // 已被让位/拖出的运行中任务：收尾落位已确定，不重复处理
                    continue;
                }
                if (accountId != null && !accountTargetChosen.add(accountId)) {
                    // 同账号多条拖入运行区：第一条生效，其余按待下载队尾处理
                    moveToPendingTail(e.getId(), st);
                    continue;
                }
                // 让位：该账号当前任务（若与目标不同且未被用户拖出）降回待下载区顶部
                Long cur = accountId != null ? accountToRunningJob.get(accountId) : null;
                if (cur != null && !cur.equals(e.getId()) && !handledRunning.contains(cur)) {
                    scheduler.requestStopWithPostState(cur, MediaJob.STATUS_PENDING, top, null);
                    handledRunning.add(cur);
                    logger.info("拖拽让位: runningJobId={} 降回待下载区, newTarget={}", cur, e.getId());
                }
                // 目标置待下载区优先位（比让位任务更靠前）→ 账号空闲后调度器优先启动
                if (MediaJob.STATUS_STOPPED.equals(st)) {
                    itemMapper.resetItemsForResume(e.getId());
                    jobMapper.refreshProgressFromItems(e.getId());
                }
                jobMapper.updateStatusAndSortOrder(e.getId(), MediaJob.STATUS_PENDING, top - 1);
                continue;
            }
            if (MediaJob.STATUS_PENDING.equals(target) || MediaJob.STATUS_STOPPED.equals(target)) {
                if (runningNow || handledRunning.contains(e.getId())) {
                    continue; // 已由第 1 步按 payload 让出
                }
                if (MediaJob.STATUS_STOPPED.equals(target) && MediaJob.STATUS_PENDING.equals(st)) {
                    jobMapper.updateStatusAndSortOrder(e.getId(), MediaJob.STATUS_STOPPED, e.getSortOrder());
                } else if (MediaJob.STATUS_PENDING.equals(target) && MediaJob.STATUS_STOPPED.equals(st)) {
                    itemMapper.resetItemsForResume(e.getId());
                    jobMapper.refreshProgressFromItems(e.getId());
                    jobMapper.updateStatusAndSortOrder(e.getId(), MediaJob.STATUS_PENDING, e.getSortOrder());
                } else if (st.equals(target)) {
                    jobMapper.updateSortOrder(e.getId(), e.getSortOrder());
                } else {
                    jobMapper.updateStatusAndSortOrder(e.getId(), target, e.getSortOrder());
                }
            }
        }

        scheduler.tryStartNext();
    }

    /** 把任务放回待下载区队尾（同账号多条 RUNNING 目标时的第 2 条起） */
    private void moveToPendingTail(Long jobId, String currentStatus) {
        MediaJob job = jobMapper.selectJobById(jobId);
        if (job == null) {
            return;
        }
        String st = currentStatus != null ? currentStatus : job.getStatus();
        if (MediaJob.STATUS_STOPPED.equals(st)) {
            itemMapper.resetItemsForResume(jobId);
            jobMapper.refreshProgressFromItems(jobId);
        }
        Integer max = jobMapper.selectMaxSortOrder(MediaJob.STATUS_PENDING);
        jobMapper.updateStatusAndSortOrder(jobId, MediaJob.STATUS_PENDING, max != null ? max + 1 : 0);
    }

    private static boolean isTerminal(String status) {
        return MediaJob.STATUS_COMPLETED.equals(status) || MediaJob.STATUS_FAILED.equals(status);
    }

    /** options 中是否勾选了媒体（scrapeAllMedia=true 或 mediaTypes 非空） */
    private static boolean optionsHasMedia(Map<String, Object> options) {
        if (options == null || options.isEmpty()) {
            return false;
        }
        if (optionsScrapeAll(options)) {
            return true;
        }
        return optionsMediaTypes(options) != null && !optionsMediaTypes(options).isEmpty();
    }

    private static boolean optionsScrapeAll(Map<String, Object> options) {
        if (options == null) {
            return false;
        }
        Object v = options.get("scrapeAllMedia");
        if (v instanceof Boolean b) {
            return b;
        }
        return v != null && Boolean.parseBoolean(v.toString());
    }

    private static List<String> optionsMediaTypes(Map<String, Object> options) {
        if (options == null) {
            return null;
        }
        Object v = options.get("mediaTypes");
        if (!(v instanceof java.util.Collection<?> c)) {
            return null;
        }
        List<String> out = new ArrayList<>();
        for (Object o : c) {
            if (o != null) {
                out.add(o.toString());
            }
        }
        return out;
    }

    // ==================== 删除已下载媒体 ====================

    private void cleanupDownloadedMedia(MediaJob job) {
        MediaJobParams params = parseParams(job.getParamsJson());
        if (params == null) {
            return;
        }
        // 任务绑定源（params.source 优先，回退 job.source）
        String jobSource = !isBlank(params.getSource()) ? params.getSource().trim()
                : (job != null && !isBlank(job.getSource()) ? job.getSource().trim() : null);
        boolean all = Boolean.TRUE.equals(params.getScrapeAllMedia()) || optionsScrapeAll(params.getOptions());
        List<String> mediaTypeList = params.getMediaTypes();
        if ((mediaTypeList == null || mediaTypeList.isEmpty()) && params.getOptions() != null) {
            mediaTypeList = optionsMediaTypes(params.getOptions());
        }
        Set<String> requestedTypes = new HashSet<>();
        if (!all && mediaTypeList != null) {
            for (String t : mediaTypeList) {
                if (t == null) {
                    continue;
                }
                requestedTypes.add(t);
                String mapped = GameMediaLinker.mapMediaType(t);
                if (mapped != null) {
                    requestedTypes.add(mapped);
                }
                String field = GameMediaLinker.mapMediaTypeToGameField(t);
                if (field != null) {
                    requestedTypes.add(field);
                }
            }
        }

        List<MediaJobItem> items = itemMapper.selectItemsByJobId(job.getId());
        if (items == null || items.isEmpty()) {
            return;
        }
        for (MediaJobItem item : items) {
            Game game = gameService.getGameById(item.getGameId());
            if (game == null) {
                continue;
            }
            Integer sysId = resolveSystemId(game);
            if (sysId == null || sysId <= 0) {
                continue;
            }
            // 按任务绑定源只清对应源目录（ss → ss/{sys}/{id}；tgdb → tgdb/{sys}/{id}；无源 ID 时 local/{sys}/{stem}）
            Path dir = resolveCleanupDir(game, jobSource, sysId);
            if (!Files.isDirectory(dir)) {
                continue;
            }
            String dirDb = PathResolver.normalizeForDb(dir);
            boolean fieldChanged = false;
            for (MediaType mt : MediaType.values()) {
                if (mt.isIgnorable()) {
                    continue;
                }
                boolean inScope = all || requestedTypes.contains(mt.getNomcourt())
                        || requestedTypes.contains(mt.getDbColumn());
                if (!inScope) {
                    continue;
                }
                deleteTypeFiles(dir, mt.getNomcourt());
                String current = gameMediaLinker.readMediaField(game, mt);
                if (current != null) {
                    String normalized = current.replace('\\', '/');
                    if (normalized.startsWith(dirDb)) {
                        gameMediaLinker.writeMediaField(game, mt, null);
                        fieldChanged = true;
                    }
                }
            }
            if (fieldChanged) {
                try {
                    gameService.updateGame(game);
                } catch (Exception e) {
                    logger.warn("清空游戏媒体字段失败: gameId={}, err={}", game.getId(), e.getMessage());
                }
            }
            // 空目录清理
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
                if (!stream.iterator().hasNext()) {
                    Files.deleteIfExists(dir);
                }
            } catch (IOException ignore) {
                // 忽略
            }
        }
    }

    /** 任务清理定位的媒体目录：有源侧 ID 时清对应源目录，否则回退 local 目录 */
    private Path resolveCleanupDir(Game game, String source, Integer sysId) {
        if (!isBlank(source)) {
            String sourceGameId = resolveSourceGameId(game, source);
            if (!isBlank(sourceGameId)) {
                return PathResolver.resolveGameMediaDir(game, sysId, source, sourceGameId);
            }
        }
        return PathResolver.resolveLocalMediaDir(game, sysId);
    }

    private String resolveSourceGameId(Game game, String source) {
        if (game == null || isBlank(source)) {
            return null;
        }
        if (GameIdentityService.SOURCE_SS.equals(source) && game.getSsGameId() != null) {
            return String.valueOf(game.getSsGameId());
        }
        try {
            GameIdentity identity = gameIdentityService.findIdentity(game);
            if (identity != null && identity.getId() != null) {
                for (IdentitySourceId sid : gameIdentityService.findSourceIds(identity.getId())) {
                    if (sid != null && source.equals(sid.getSource()) && !isBlank(sid.getSourceGameId())) {
                        return sid.getSourceGameId().trim();
                    }
                }
            }
        } catch (Exception e) {
            logger.debug("查询任务源侧 ID 失败(忽略): gameId={}, source={}, err={}",
                    game.getId(), source, e.getMessage());
        }
        return null;
    }

    private void deleteTypeFiles(Path dir, String nomcourt) {
        if (nomcourt == null || nomcourt.isBlank()) {
            return;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, nomcourt + ".*")) {
            for (Path f : stream) {
                if (Files.isRegularFile(f)) {
                    try {
                        Files.deleteIfExists(f);
                        logger.info("删除任务媒体文件: {}", f);
                    } catch (IOException e) {
                        logger.warn("删除媒体文件失败: {}, err={}", f, e.getMessage());
                    }
                }
            }
        } catch (IOException e) {
            logger.warn("遍历媒体目录失败: {}, err={}", dir, e.getMessage());
        }
    }

    private Integer resolveSystemId(Game game) {
        if (game == null || game.getPlatformId() == null) {
            return null;
        }
        Platform platform = platformService.getPlatformById(game.getPlatformId());
        return platform != null ? platform.getSystemId() : null;
    }

    // ==================== 内部工具 ====================

    private List<Map<String, Object>> toJobMaps(List<MediaJob> jobs, Map<Long, Map<String, Integer>> counts) {
        List<Map<String, Object>> list = new ArrayList<>();
        if (jobs != null) {
            for (MediaJob j : jobs) {
                list.add(toJobMap(j, counts));
            }
        }
        return list;
    }

    private Map<String, Object> toJobMap(MediaJob job, Map<Long, Map<String, Integer>> counts) {
        Map<String, Object> m = new LinkedHashMap<>();
        MediaJobParams params = parseParams(job.getParamsJson());
        Long accountId = resolveAccountIdForJob(job, params);
        MediaSourceAccount accountRow = accountId != null ? accountService.getById(accountId) : null;
        SourceDescriptor desc = registry.descriptor(job.getSource());
        m.put("id", job.getId());
        m.put("source", job.getSource());
        m.put("sourceName", desc != null && desc.getDisplayName() != null ? desc.getDisplayName() : job.getSource());
        m.put("accountId", accountId);
        m.put("accountLabel", accountRow != null ? accountRow.getLabel() : null);
        m.put("status", job.getStatus());
        m.put("sortOrder", job.getSortOrder());
        m.put("totalGames", job.getTotalGames());
        m.put("doneGames", job.getDoneGames());
        m.put("failedGames", job.getFailedGames());
        m.put("errorMessage", job.getErrorMessage());
        m.put("params", params);
        m.put("itemCounts", counts.getOrDefault(job.getId(), Collections.emptyMap()));
        m.put("createdAt", job.getCreatedAt());
        m.put("startedAt", job.getStartedAt());
        m.put("finishedAt", job.getFinishedAt());
        m.put("updatedAt", job.getUpdatedAt());
        return m;
    }

    private Map<Long, Map<String, Integer>> loadCounts(List<MediaJob> jobs) {
        Map<Long, Map<String, Integer>> result = new HashMap<>();
        if (jobs == null || jobs.isEmpty()) {
            return result;
        }
        List<Long> ids = new ArrayList<>();
        for (MediaJob j : jobs) {
            if (j.getId() != null) {
                ids.add(j.getId());
            }
        }
        for (int i = 0; i < ids.size(); i += BATCH_SIZE) {
            List<Long> chunk = ids.subList(i, Math.min(i + BATCH_SIZE, ids.size()));
            List<MediaJobItemStatusCount> rows = itemMapper.selectStatusCountsByJobIds(chunk);
            if (rows == null) {
                continue;
            }
            for (MediaJobItemStatusCount row : rows) {
                if (row.getJobId() == null || row.getStatus() == null) {
                    continue;
                }
                Map<String, Integer> map = result.computeIfAbsent(row.getJobId(), k -> new LinkedHashMap<>());
                map.put(row.getStatus(), row.getCnt() != null ? row.getCnt().intValue() : 0);
            }
        }
        return result;
    }

    /** 兼容旧字段配额面板：取默认 SS 账号的 QuotaSnapshot 映射为旧字段名 */
    private Map<String, Object> buildQuota() {
        QuotaSnapshot snap = null;
        try {
            MediaSourceProvider ss = registry.get(MediaSourceAccountService.SOURCE_SS);
            MediaSourceAccount def = accountService.getDefaultAccount(MediaSourceAccountService.SOURCE_SS);
            if (ss != null && def != null) {
                snap = ss.quotaSnapshot(accountService.toRuntimeAccount(def));
            }
        } catch (Exception e) {
            logger.debug("读取默认 SS 账号配额快照失败(忽略): {}", e.getMessage());
        }
        Map<String, Object> extras = snap != null && snap.getExtras() != null
                ? snap.getExtras() : Collections.emptyMap();
        Map<String, Object> quota = new LinkedHashMap<>();
        quota.put("maxThreads", snap != null && snap.getConcurrency() != null ? snap.getConcurrency() : 0);
        quota.put("requestsToday", snap != null && snap.getUsed() != null ? snap.getUsed() : 0);
        quota.put("maxRequestsPerDay", snap != null && snap.getLimit() != null ? snap.getLimit() : 0);
        quota.put("maxRequestsPerMin", snap != null && snap.getPerMinuteLimit() != null ? snap.getPerMinuteLimit() : 0);
        quota.put("maxDownloadSpeed", extras.getOrDefault("maxDownloadSpeed", 0));
        quota.put("requestsKoToday", extras.getOrDefault("requestsKoToday", 0));
        quota.put("userNiveau", extras.getOrDefault("userNiveau", ""));
        quota.put("userContribution", extras.getOrDefault("userContribution", ""));
        return quota;
    }

    /** 按账号配额面板（媒体下载页每账号一行）：账号状态 + 并发 + 配额快照 */
    private List<Map<String, Object>> buildQuotas(List<MediaJob> runningJobs) {
        Set<Long> inUseAccounts = new HashSet<>(scheduler.runningAccountIds());
        if (runningJobs != null) {
            for (MediaJob j : runningJobs) {
                Long aid = resolveAccountIdForJob(j, parseParams(j.getParamsJson()));
                if (aid != null) {
                    inUseAccounts.add(aid);
                }
            }
        }
        List<Map<String, Object>> list = new ArrayList<>();
        for (MediaSourceAccount row : accountService.listAll()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("accountId", row.getId());
            m.put("source", row.getSource());
            SourceDescriptor desc = registry.descriptor(row.getSource());
            m.put("displayName", desc != null && desc.getDisplayName() != null
                    ? desc.getDisplayName() : row.getSource());
            m.put("label", row.getLabel());
            boolean enabled = Boolean.TRUE.equals(row.getEnabled());
            m.put("enabled", enabled);
            m.put("isDefault", Boolean.TRUE.equals(row.getIsDefault()));
            String state = !enabled ? "DISABLED"
                    : (inUseAccounts.contains(row.getId()) ? "IN_USE" : "IDLE");
            m.put("state", state);
            QuotaSnapshot snap = null;
            MediaSourceProvider provider = registry.get(row.getSource());
            if (provider != null) {
                try {
                    snap = provider.quotaSnapshot(accountService.toRuntimeAccount(row));
                } catch (Exception e) {
                    logger.debug("读取账号配额快照失败(忽略): accountId={}, err={}", row.getId(), e.getMessage());
                }
            }
            Integer concurrency = snap != null && snap.getConcurrency() != null
                    ? snap.getConcurrency() : row.getConcurrency();
            m.put("concurrency", concurrency);
            m.put("quota", toQuotaMap(snap));
            list.add(m);
        }
        return list;
    }

    private static Map<String, Object> toQuotaMap(QuotaSnapshot q) {
        if (q == null) {
            return null;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("source", q.getSource());
        m.put("accountId", q.getAccountId());
        m.put("limit", q.getLimit());
        m.put("used", q.getUsed());
        m.put("remaining", q.getRemaining());
        m.put("unit", q.getUnit());
        m.put("perMinuteLimit", q.getPerMinuteLimit());
        m.put("concurrency", q.getConcurrency());
        m.put("resetAtEpochMs", q.getResetAtEpochMs());
        m.put("extras", q.getExtras());
        m.put("updatedAtEpochMs", q.getUpdatedAtEpochMs());
        return m;
    }

    /** 解析任务绑定的账号 ID（params.accountId 优先；否则取该源默认账号）；无则 null */
    private Long resolveAccountIdForJob(MediaJob job, MediaJobParams params) {
        if (params != null && params.getAccountId() != null) {
            return params.getAccountId();
        }
        MediaSourceAccount def = accountService.getDefaultAccount(job.getSource());
        return def != null ? def.getId() : null;
    }

    private MediaJobParams parseParams(String json) {
        if (isBlank(json)) {
            return null;
        }
        try {
            return objectMapper.readValue(json, MediaJobParams.class);
        } catch (Exception e) {
            return null;
        }
    }

    private List<FailedUrl> parseFailedUrlList(String json) {
        if (isBlank(json)) {
            return null;
        }
        try {
            FailedUrl[] arr = objectMapper.readValue(json, FailedUrl[].class);
            if (arr == null) {
                return null;
            }
            List<FailedUrl> list = new ArrayList<>();
            Collections.addAll(list, arr);
            return list;
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    // ==================== 拖拽条目 DTO ====================

    /** PUT /api/media-jobs/reorder 整表条目：{id, status, sortOrder} */
    public static class ReorderEntry {
        private Long id;
        private String status;
        private Integer sortOrder;

        public Long getId() {
            return id;
        }

        public void setId(Long id) {
            this.id = id;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
        }

        public Integer getSortOrder() {
            return sortOrder;
        }

        public void setSortOrder(Integer sortOrder) {
            this.sortOrder = sortOrder;
        }
    }
}

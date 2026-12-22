package com.gamelist.service.media;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.gamelist.mapper.MediaJobItemMapper;
import com.gamelist.mapper.MediaJobMapper;

/**
 * 重启恢复（B2，设计文档 §5.2）：
 * 应用启动时把残留 RUNNING 的任务/项全部置 STOPPED，PENDING 保持原顺序不动。
 * 不自动开始任何任务（等用户手动恢复），仅打日志。
 */
@Component
public class MediaJobStartupRecovery {

    private static final Logger logger = LoggerFactory.getLogger(MediaJobStartupRecovery.class);

    private final MediaJobMapper jobMapper;
    private final MediaJobItemMapper itemMapper;

    public MediaJobStartupRecovery(MediaJobMapper jobMapper, MediaJobItemMapper itemMapper) {
        this.jobMapper = jobMapper;
        this.itemMapper = itemMapper;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recoverOnStartup() {
        try {
            int jobs = jobMapper.recoverRunningToStopped("有未完成的媒体刮削任务因意外停止");
            int items = itemMapper.recoverRunningToStopped();
            if (jobs > 0 || items > 0) {
                logger.warn("有未完成的媒体刮削任务因意外停止：{} 个任务置回停止区，{} 个处理项标记停止（不自动开始，等待手动恢复）",
                        jobs, items);
            }
        } catch (Exception e) {
            logger.error("启动恢复媒体任务失败: {}", e.getMessage(), e);
        }
    }
}

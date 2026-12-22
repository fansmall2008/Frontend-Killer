package com.gamelist.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.gamelist.mapper.BackgroundTaskMapper;

/**
 * 应用启动时的任务恢复初始化器
 *
 * 处理断电、异常关闭等情况下遗留的后台任务状态：
 * 将 RUNNING 状态的后台任务标记为 FAILED（因为应用重启后它们不可能继续）。
 * 媒体任务（media_job）的重启恢复由 MediaJobStartupRecovery 负责。
 */
@Component
@Order(10) // 在数据库初始化之后执行
public class TaskRecoveryInitializer implements ApplicationRunner {

    private static final Logger logger = LoggerFactory.getLogger(TaskRecoveryInitializer.class);

    private final BackgroundTaskMapper backgroundTaskMapper;

    public TaskRecoveryInitializer(BackgroundTaskMapper backgroundTaskMapper) {
        this.backgroundTaskMapper = backgroundTaskMapper;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            int runningReset = backgroundTaskMapper.resetRunningTasks();
            if (runningReset > 0) {
                logger.info("已标记 {} 个中断的后台任务为失败 (RUNNING → FAILED)", runningReset);
            }
        } catch (Exception e) {
            logger.error("任务恢复检查失败: {}", e.getMessage(), e);
        }
    }
}

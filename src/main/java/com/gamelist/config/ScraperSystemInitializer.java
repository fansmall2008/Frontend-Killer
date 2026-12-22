package com.gamelist.config;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import com.gamelist.model.ScraperSystem;
import com.gamelist.service.ScraperSystemService;
import com.gamelist.service.ScreenScraperApiService;

/**
 * 系统字典启动初始化（R13）。
 * 数据源唯一 = 内置 /data/system-baseline.json，启动时全量落库，无网络调用。
 */
@Component
public class ScraperSystemInitializer implements ApplicationRunner {

    private static final Logger logger = LoggerFactory.getLogger(ScraperSystemInitializer.class);

    public static final int STATUS_NOT_INIT = 0;
    public static final int STATUS_INITIALIZING = 1;
    public static final int STATUS_COMPLETED = 2;
    public static final int STATUS_FAILED = 3;

    private static final AtomicBoolean initializing = new AtomicBoolean(false);
    private static final AtomicInteger initStatus = new AtomicInteger(STATUS_NOT_INIT);
    private static final AtomicInteger systemsCount = new AtomicInteger(-1);
    private static String lastError = "";

    @Autowired
    private ScraperSystemService scraperSystemService;

    @Autowired
    private ScreenScraperApiService screenScraperApiService;

    @Override
    public void run(ApplicationArguments args) {
        logger.info("=== Starting SCRAPER_SYSTEM local dictionary initialization ===");

        // 系统字典以内置 /data/system-baseline.json 为唯一数据源，启动时始终从本地全量落库（无网络调用）
        initStatus.set(STATUS_INITIALIZING);
        initializing.set(true);

        new Thread(() -> {
            try {
                List<ScraperSystem> baselineSystems = screenScraperApiService.loadBaselineSystems();
                if (baselineSystems.isEmpty()) {
                    initializing.set(false);
                    initStatus.set(STATUS_FAILED);
                    lastError = "内置系统基础数据为空";
                    logger.error("Builtin system baseline is empty, dictionary not loaded");
                    return;
                }

                int saved = scraperSystemService.batchInsert(baselineSystems);
                systemsCount.set(saved);
                initializing.set(false);
                initStatus.set(STATUS_COMPLETED);
                logger.info("Loaded {} systems from builtin baseline JSON", saved);
            } catch (Exception e) {
                logger.error("Builtin system baseline load failed", e);
                initializing.set(false);
                initStatus.set(STATUS_FAILED);
                lastError = e.getMessage();
            }
        }, "SystemInit-Thread").start();
    }

    public static boolean isInitializing() {
        return initializing.get();
    }

    public static int getInitStatus() {
        return initStatus.get();
    }

    public static int getSystemsCount() {
        return systemsCount.get();
    }

    public static String getLastError() {
        return lastError;
    }

    public static boolean isReady() {
        return initStatus.get() == STATUS_COMPLETED;
    }
}

package com.gamelist.config;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import com.gamelist.service.GameManifestService;
import com.gamelist.service.SsRomIndexService;

/**
 * 启动一次性本地回填 ss_rom_index（B3）：索引为空且存在 game_manifest 缓存时，
 * 从本地 manifest 零请求重建索引。
 *
 * <p>在守护线程延时执行，避开 DatabaseInitializer 的建表时序；任何失败只告警不影响启动。
 */
@Component
public class SsRomIndexBackfillInitializer implements ApplicationRunner {

    private static final Logger logger = LoggerFactory.getLogger(SsRomIndexBackfillInitializer.class);

    /** 启动延时（毫秒）：等待 DatabaseInitializer 完成存量库幂等 DDL */
    private static final long STARTUP_DELAY_MS = 3000L;

    @Autowired
    private SsRomIndexService ssRomIndexService;

    @Autowired
    private GameManifestService gameManifestService;

    @Override
    public void run(ApplicationArguments args) {
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(STARTUP_DELAY_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            try {
                if (!ssRomIndexService.isIndexEmpty()) {
                    return;
                }
                if (gameManifestService.countManifests() <= 0) {
                    return;
                }
                Map<String, Object> result = ssRomIndexService.rebuildAll();
                logger.info("SS ROM 索引启动回填完成（零请求）: {}", result);
            } catch (Exception e) {
                logger.warn("SS ROM 索引启动回填失败(忽略): {}", e.getMessage());
            }
        }, "ss-rom-index-backfill");
        t.setDaemon(true);
        t.start();
    }
}

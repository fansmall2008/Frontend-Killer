package com.gamelist.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * 缓存清理范围判定测试：只清刮削/下载缓存，模板导入媒体不属于缓存。
 */
class CacheCleanupServiceTest {

    private static final Path CWD = Paths.get("").toAbsolutePath().normalize();

    private static final List<Path> ROOTS = List.of(
            CWD.resolve("data").resolve("scraper").resolve("games"),
            CWD.resolve("data").resolve("scraper").resolve("system"),
            CWD.resolve("media"));

    @Test
    void detectsScrapedCachePaths() {
        // data/scraper 下相对/绝对、正反斜杠均识别为缓存（含已丢失文件的死链）
        assertTrue(CacheCleanupService.isCacheMediaPath("./data/scraper/games/82/87576/box-2D.png", ROOTS));
        assertTrue(CacheCleanupService.isCacheMediaPath("data\\scraper\\games\\82\\87576\\box-2D.png", ROOTS));
        assertTrue(CacheCleanupService.isCacheMediaPath("data/scraper/system/12/wor/icon/icon.png", ROOTS));
        assertTrue(CacheCleanupService.isCacheMediaPath(
                CWD.resolve("data").resolve("scraper").resolve("games").resolve("82").resolve("x.png").toString(), ROOTS));
    }

    @Test
    void keepsTemplateImportedMediaFields() {
        // 模板导入：相对平台目录的 media/...（正反斜杠），不属于缓存
        assertFalse(CacheCleanupService.isCacheMediaPath("media/__unit_test_missing__/boxfront.png", ROOTS));
        assertFalse(CacheCleanupService.isCacheMediaPath("media\\__unit_test_missing__\\boxfront.png", ROOTS));
        assertFalse(CacheCleanupService.isCacheMediaPath("./media/__unit_test_missing__/video.mp4", ROOTS));
        assertFalse(CacheCleanupService.isCacheMediaPath("images/box.png", ROOTS));
        // 平台目录绝对路径也不属于缓存
        assertFalse(CacheCleanupService.isCacheMediaPath("Z:/emu/out/OPENBOR/media/ya/boxfront.png", ROOTS));
    }

    @Test
    void ignoresBlankAndInvalidValues() {
        assertFalse(CacheCleanupService.isCacheMediaPath(null, ROOTS));
        assertFalse(CacheCleanupService.isCacheMediaPath("   ", ROOTS));
        assertFalse(CacheCleanupService.isCacheMediaPath("data/scraper/games/x.png", List.of()));
    }
}

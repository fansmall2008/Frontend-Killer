package com.gamelist.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * 媒体目录布局迁移测试（刮削重写 P7）：
 * <ul>
 *   <li>{@link MediaPathLayoutMigration#rewriteMediaPath(String)} 旧前缀改写规则（含 ./、反斜杠、幂等）；</li>
 *   <li>使用临时目录 + 临时 H2 文件库跑完整 {@code migrate()}：备份、搬移、DB 重写、marker、报告、ack、幂等；</li>
 *   <li>冲突合并（保留两边）、备份失败中止与下次续跑。</li>
 * </ul>
 * 所有测试均在 JUnit 临时目录内进行，不触碰工作区真实 data 目录。
 */
class MediaPathLayoutMigrationTest {

    @TempDir
    Path tempDir;

    private final List<JdbcTemplate> opened = new ArrayList<>();

    @AfterEach
    void shutdownDatabases() {
        for (JdbcTemplate jt : opened) {
            try {
                jt.execute("SHUTDOWN");
            } catch (Exception ignore) {
                // 忽略关闭异常
            }
        }
        opened.clear();
    }

    // ==================== rewriteMediaPath 单元用例 ====================

    @Test
    void rewriteMediaPath_mapsOldLayoutsToSourceNamespaces() {
        // 旧的 SS 匹配目录 → ss/{sys}/{id}
        assertEquals("./data/scraper/games/ss/82/87576/box-2D.png",
                MediaPathLayoutMigration.rewriteMediaPath("./data/scraper/games/82/87576/box-2D.png"));
        // unknown 系统目录同样归入 ss
        assertEquals("./data/scraper/games/ss/unknown/123/wheel.png",
                MediaPathLayoutMigration.rewriteMediaPath("./data/scraper/games/unknown/123/wheel.png"));
        // 旧的 local 目录 → local/{sys}/{stem}
        assertEquals("./data/scraper/games/local/82/My Game/box-2D.png",
                MediaPathLayoutMigration.rewriteMediaPath("./data/scraper/games/82/local/My Game/box-2D.png"));
        assertEquals("./data/scraper/games/local/unknown/MyGame/image.png",
                MediaPathLayoutMigration.rewriteMediaPath("./data/scraper/games/unknown/local/MyGame/image.png"));
        // 不带 ./ 前缀的写法（兼容）
        assertEquals("data/scraper/games/ss/82/87576/video.mp4",
                MediaPathLayoutMigration.rewriteMediaPath("data/scraper/games/82/87576/video.mp4"));
        assertEquals("data/scraper/games/local/82/MyGame/video.mp4",
                MediaPathLayoutMigration.rewriteMediaPath("data/scraper/games/82/local/MyGame/video.mp4"));
    }

    @Test
    void rewriteMediaPath_normalizesBackslashesForCachePaths() {
        assertEquals("./data/scraper/games/ss/82/87576/box-2D.png",
                MediaPathLayoutMigration.rewriteMediaPath(".\\data\\scraper\\games\\82\\87576\\box-2D.png"));
        assertEquals("data/scraper/games/ss/82/87576/box-2D.png",
                MediaPathLayoutMigration.rewriteMediaPath("data\\scraper\\games\\82\\87576\\box-2D.png"));
        assertEquals("./data/scraper/games/local/82/MyGame/box-2D.png",
                MediaPathLayoutMigration.rewriteMediaPath(".\\data\\scraper\\games\\82\\local\\MyGame\\box-2D.png"));
    }

    @Test
    void rewriteMediaPath_keepsNewLayoutsAndNonCachePathsUnchanged() {
        String[] unchanged = {
                "./data/scraper/games/ss/82/87576/box-2D.png",
                "./data/scraper/games/tgdb/82/123/box-2D.png",
                "./data/scraper/games/local/82/My Game/box-2D.png",
                "./data/scraper/games/libretro/82/x.png",
                // 非数字 id / 非数字 sys / 层级不足
                "./data/scraper/games/82/abc/box-2D.png",
                "./data/scraper/games/foo/87576/box-2D.png",
                "./data/scraper/games/82/87576",
                "data/scraper/games/x.png",
                // 非刮削缓存路径（模板导入 media/... 等）
                "media/MyGame/boxfront.png",
                "./media/MyGame/video.mp4",
                "media\\MyGame\\boxfront.png",
                "images/box.png",
                "C:/emu/out/OPENBOR/media/ya/boxfront.png",
                "https://example.com/box.png"
        };
        for (String raw : unchanged) {
            assertEquals(raw, MediaPathLayoutMigration.rewriteMediaPath(raw), "不应改写: " + raw);
        }
        assertNull(MediaPathLayoutMigration.rewriteMediaPath(null));
        assertEquals("", MediaPathLayoutMigration.rewriteMediaPath(""));
    }

    @Test
    void rewriteMediaPath_isIdempotent() {
        String[] samples = {
                "./data/scraper/games/82/87576/box-2D.png",
                "./data/scraper/games/82/local/My Game/image.png",
                "data/scraper/games/unknown/42/a.png",
                ".\\data\\scraper\\games\\82\\local\\MyGame\\a.png"
        };
        for (String s : samples) {
            String once = MediaPathLayoutMigration.rewriteMediaPath(s);
            assertEquals(once, MediaPathLayoutMigration.rewriteMediaPath(once), "幂等失败: " + s);
        }
    }

    // ==================== 迁移集成（临时目录 + 临时 H2 文件库） ====================

    @Test
    void migrate_movesFilesRewritesDbWritesMarkerReportAndIsIdempotent() throws Exception {
        Path mediaBase = tempDir.resolve("data/scraper/games");
        Path backupDir = tempDir.resolve("data/backup");
        writeFile(mediaBase.resolve("82/87576/box-2D.png"), "ss-box");
        writeFile(mediaBase.resolve("82/87576/video.mp4"), "ss-video");
        writeFile(mediaBase.resolve("82/local/My Game/box-2D.png"), "local-box");
        writeFile(mediaBase.resolve("82/local/My Game/extra.png"), "local-extra");
        writeFile(mediaBase.resolve("unknown/123/wheel.png"), "unknown-wheel");
        // 新命名空间与未知目录不应被动
        writeFile(mediaBase.resolve("tgdb/82/555/box-2D.png"), "tgdb-box");
        writeFile(mediaBase.resolve("custom/keep.txt"), "keep");

        JdbcTemplate jt = newJdbcTemplate();
        jt.execute("CREATE TABLE game (id BIGINT PRIMARY KEY, name VARCHAR(100), ss_game_id BIGINT, "
                + "box_2d VARCHAR(500), image VARCHAR(500), video VARCHAR(500))");
        jt.execute("CREATE TABLE media_asset (id BIGINT PRIMARY KEY, source VARCHAR(20), "
                + "file_path VARCHAR(500), updated_at TIMESTAMP)");
        jt.update("INSERT INTO game (id, name, ss_game_id, box_2d, image, video) VALUES (?,?,?,?,?,?)",
                1L, "Game1", 87576L,
                "./data/scraper/games/82/87576/box-2D.png",
                "./data/scraper/games/82/87576/box-2D.png",
                "./data/scraper/games/82/87576/video.mp4");
        jt.update("INSERT INTO game (id, name, ss_game_id, box_2d, image, video) VALUES (?,?,?,?,?,?)",
                2L, "Game2", null,
                "./data/scraper/games/82/local/My Game/box-2D.png",
                "media/keep/cover.png", null);
        jt.update("INSERT INTO media_asset (id, source, file_path) VALUES (?,?,?)",
                10L, "ss", "./data/scraper/games/82/87576/box-2D.png");
        jt.update("INSERT INTO media_asset (id, source, file_path) VALUES (?,?,?)",
                11L, "tgdb", "./data/scraper/games/tgdb/82/555/box-2D.png");

        MediaPathLayoutMigration migration = new MediaPathLayoutMigration(
                jt, new DataSourceTransactionManager(jt.getDataSource()), mediaBase, backupDir, "data/backup");
        migration.migrate();

        // Phase 1：文件已搬到新命名空间，旧目录清空
        assertTrue(Files.isRegularFile(mediaBase.resolve("ss/82/87576/box-2D.png")));
        assertTrue(Files.isRegularFile(mediaBase.resolve("ss/82/87576/video.mp4")));
        assertTrue(Files.isRegularFile(mediaBase.resolve("local/82/My Game/box-2D.png")));
        assertTrue(Files.isRegularFile(mediaBase.resolve("local/82/My Game/extra.png")));
        assertTrue(Files.isRegularFile(mediaBase.resolve("ss/unknown/123/wheel.png")));
        assertFalse(Files.exists(mediaBase.resolve("82")));
        assertFalse(Files.exists(mediaBase.resolve("unknown")));
        // 新布局与未知目录保持不动
        assertTrue(Files.isRegularFile(mediaBase.resolve("tgdb/82/555/box-2D.png")));
        assertTrue(Files.isRegularFile(mediaBase.resolve("custom/keep.txt")));

        // Phase 2：DB 路径重写
        Map<String, Object> g1 = jt.queryForMap("SELECT box_2d, image, video FROM game WHERE id = 1");
        assertEquals("./data/scraper/games/ss/82/87576/box-2D.png", g1.get("box_2d"));
        assertEquals("./data/scraper/games/ss/82/87576/box-2D.png", g1.get("image"));
        assertEquals("./data/scraper/games/ss/82/87576/video.mp4", g1.get("video"));
        Map<String, Object> g2 = jt.queryForMap("SELECT box_2d, image FROM game WHERE id = 2");
        assertEquals("./data/scraper/games/local/82/My Game/box-2D.png", g2.get("box_2d"));
        assertEquals("media/keep/cover.png", g2.get("image"));
        assertEquals("./data/scraper/games/ss/82/87576/box-2D.png",
                jt.queryForObject("SELECT file_path FROM media_asset WHERE id = 10", String.class));
        assertEquals("./data/scraper/games/tgdb/82/555/box-2D.png",
                jt.queryForObject("SELECT file_path FROM media_asset WHERE id = 11", String.class));

        // Phase 3：marker + 报告 JSON + H2 备份 zip
        Integer marker = jt.queryForObject(
                "SELECT COUNT(*) FROM app_schema_migration WHERE id = ?", Integer.class,
                MediaPathLayoutMigration.MARKER_ID);
        assertEquals(1, marker);
        Map<String, Object> report = migration.latestReport();
        assertNotNull(report);
        assertEquals("SUCCESS", report.get("status"));
        assertEquals(3, ((Number) report.get("dirs")).intValue());
        assertEquals(2, ((Number) report.get("gameRows")).intValue());
        assertEquals(1, ((Number) report.get("assetRows")).intValue());
        assertEquals(0, ((Number) report.get("conflicts")).intValue());
        String backupFile = String.valueOf(report.get("backupFile"));
        assertTrue(backupFile.startsWith("data/backup/pre-media-path-"), "backupFile=" + backupFile);
        assertTrue(backupFile.endsWith(".zip"));
        Path zip = backupDir.resolve(Path.of(backupFile).getFileName().toString());
        assertTrue(Files.isRegularFile(zip));
        assertTrue(Files.size(zip) > 0);
        Path reportFile = backupDir.resolve(Path.of(String.valueOf(report.get("reportFile"))).getFileName());
        assertTrue(Files.isRegularFile(reportFile));

        // 已读状态：初始未读，ack 后已读
        assertFalse(migration.isAcked());
        Map<String, Object> status = migration.migrationStatus();
        assertEquals(Boolean.TRUE, status.get("success"));
        assertEquals(Boolean.FALSE, status.get("acked"));
        assertNotNull(status.get("report"));
        migration.ack();
        assertTrue(migration.isAcked());
        assertEquals(Boolean.TRUE, migration.migrationStatus().get("acked"));

        // 重复启动幂等：marker 存在直接跳过，DB 不变且不产生新报告
        String reportIdBefore = String.valueOf(report.get("reportFile"));
        migration.migrate();
        assertEquals("./data/scraper/games/ss/82/87576/box-2D.png",
                jt.queryForObject("SELECT box_2d FROM game WHERE id = 1", String.class));
        assertEquals(reportIdBefore, String.valueOf(migration.latestReport().get("reportFile")));
    }

    @Test
    void migrate_mergesConflictKeepingBothCopiesAndLeavingOldDir() throws Exception {
        Path mediaBase = tempDir.resolve("data/scraper/games");
        Path backupDir = tempDir.resolve("data/backup");
        writeFile(mediaBase.resolve("82/87576/box-2D.png"), "old-copy");
        writeFile(mediaBase.resolve("82/87576/wheel.png"), "old-wheel");
        // 目标已有同名文件 → 冲突：保留目标，两边保留
        writeFile(mediaBase.resolve("ss/82/87576/box-2D.png"), "new-copy");

        JdbcTemplate jt = newJdbcTemplate();
        jt.execute("CREATE TABLE game (id BIGINT PRIMARY KEY, image VARCHAR(500))");
        jt.update("INSERT INTO game (id, image) VALUES (1, ?)", "./data/scraper/games/82/87576/box-2D.png");

        MediaPathLayoutMigration migration = new MediaPathLayoutMigration(
                jt, new DataSourceTransactionManager(jt.getDataSource()), mediaBase, backupDir, "data/backup");
        migration.migrate();

        // 非冲突文件搬入，冲突文件保留目标
        assertEquals("old-wheel", Files.readString(mediaBase.resolve("ss/82/87576/wheel.png")));
        assertEquals("new-copy", Files.readString(mediaBase.resolve("ss/82/87576/box-2D.png")));
        // 冲突源文件仍保留在旧目录（两边保留），旧目录不删除
        assertEquals("old-copy", Files.readString(mediaBase.resolve("82/87576/box-2D.png")));
        assertTrue(Files.isDirectory(mediaBase.resolve("82")));

        Map<String, Object> report = migration.latestReport();
        assertNotNull(report);
        assertEquals("SUCCESS", report.get("status"));
        assertEquals(1, ((Number) report.get("conflicts")).intValue());
        // DB 仍按规则改写前缀（文件冲突不影响路径映射）
        assertEquals("./data/scraper/games/ss/82/87576/box-2D.png",
                jt.queryForObject("SELECT image FROM game WHERE id = 1", String.class));
    }

    @Test
    void migrate_abortsOnBackupFailureWithoutMarkerAndResumesNextTime() throws Exception {
        Path mediaBase = tempDir.resolve("data/scraper/games");
        Path backupDir = tempDir.resolve("data/backup");
        writeFile(mediaBase.resolve("82/87576/box-2D.png"), "v");
        // 用普通文件占住备份目录路径，使备份阶段必然失败
        Files.createDirectories(backupDir.getParent());
        writeFile(backupDir, "not-a-directory");

        JdbcTemplate jt = newJdbcTemplate();
        jt.execute("CREATE TABLE game (id BIGINT PRIMARY KEY, image VARCHAR(500))");
        jt.update("INSERT INTO game (id, image) VALUES (1, ?)", "./data/scraper/games/82/87576/box-2D.png");

        MediaPathLayoutMigration migration = new MediaPathLayoutMigration(
                jt, new DataSourceTransactionManager(jt.getDataSource()), mediaBase, backupDir, "data/backup");
        migration.migrate();

        // 备份失败：中止迁移、不写 marker、文件与 DB 原样未动
        assertTrue(Files.isRegularFile(mediaBase.resolve("82/87576/box-2D.png")));
        assertFalse(Files.exists(mediaBase.resolve("ss")));
        assertEquals("./data/scraper/games/82/87576/box-2D.png",
                jt.queryForObject("SELECT image FROM game WHERE id = 1", String.class));
        Integer marker = jt.queryForObject(
                "SELECT COUNT(*) FROM app_schema_migration WHERE id = ?", Integer.class,
                MediaPathLayoutMigration.MARKER_ID);
        assertEquals(0, marker);
        assertNull(migration.latestReport());

        // 修复后下次重启续跑成功
        Files.delete(backupDir);
        migration.migrate();
        assertTrue(Files.isRegularFile(mediaBase.resolve("ss/82/87576/box-2D.png")));
        assertFalse(Files.exists(mediaBase.resolve("82")));
        assertEquals("./data/scraper/games/ss/82/87576/box-2D.png",
                jt.queryForObject("SELECT image FROM game WHERE id = 1", String.class));
        assertEquals("SUCCESS", migration.latestReport().get("status"));
    }

    @Test
    void migrate_skipsEverythingWhenNoOldLayoutData() throws Exception {
        Path mediaBase = tempDir.resolve("data/scraper/games");
        Path backupDir = tempDir.resolve("data/backup");
        writeFile(mediaBase.resolve("ss/82/87576/box-2D.png"), "new");

        JdbcTemplate jt = newJdbcTemplate();
        jt.execute("CREATE TABLE game (id BIGINT PRIMARY KEY, image VARCHAR(500))");
        jt.update("INSERT INTO game (id, image) VALUES (1, ?)", "./data/scraper/games/ss/82/87576/box-2D.png");

        MediaPathLayoutMigration migration = new MediaPathLayoutMigration(
                jt, new DataSourceTransactionManager(jt.getDataSource()), mediaBase, backupDir, "data/backup");
        migration.migrate();

        // 无旧布局：直接写 marker，不做备份、不写报告
        Integer marker = jt.queryForObject(
                "SELECT COUNT(*) FROM app_schema_migration WHERE id = ?", Integer.class,
                MediaPathLayoutMigration.MARKER_ID);
        assertEquals(1, marker);
        assertFalse(Files.exists(backupDir));
        assertNull(migration.latestReport());
        assertFalse(migration.isAcked());
    }

    // ==================== 辅助方法 ====================

    private JdbcTemplate newJdbcTemplate() {
        String dbPath = tempDir.resolve("db/test").toAbsolutePath().toString().replace('\\', '/');
        DriverManagerDataSource ds = new DriverManagerDataSource(
                "jdbc:h2:file:" + dbPath + ";DB_CLOSE_DELAY=0", "sa", "");
        JdbcTemplate jt = new JdbcTemplate(ds);
        jt.execute("SELECT 1");
        opened.add(jt);
        return jt;
    }

    private static void writeFile(Path file, String content) throws Exception {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }
}

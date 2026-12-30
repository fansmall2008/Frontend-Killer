package com.gamelist.config;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.SmartLifecycle;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gamelist.util.PathResolver;

/**
 * 媒体目录布局迁移（多源刮削 P7）：旧布局 → 源优先命名空间布局。
 *
 * <pre>
 * 旧：{MEDIA_BASE}/{sys}/{ssGameId}/...            新：{MEDIA_BASE}/ss/{sys}/{ssGameId}/...
 * 旧：{MEDIA_BASE}/{sys}/local/{stem}/...          新：{MEDIA_BASE}/local/{sys}/{stem}/...
 * </pre>
 *
 * <p>启动期、Web 端口对外服务之前执行（SmartLifecycle phase 早于 WebServerStartStopLifecycle）；
 * 幂等 + marker（{@code app_schema_migration} 的 {@code media_path_source_ns_v1}）：
 * <ul>
 *   <li>Phase 0 探测：无旧目录且 DB 无旧前缀路径 → 直接落 marker 结束；</li>
 *   <li>备份：H2 原生 {@code BACKUP TO ./data/backup/pre-media-path-<ts>.zip}，失败中止（不写 marker）；</li>
 *   <li>Phase 1 文件搬移（同盘 rename，冲突逐文件合并且保留两边）；</li>
 *   <li>Phase 2 DB 路径重写（game 全部媒体列 + media_asset.file_path，分批 500 行单批事务）；</li>
 *   <li>Phase 3 写 marker + 报告 JSON（{@code data/backup/pre-media-path-<ts>.json}）+ 日志横幅。</li>
 * </ul>
 * 任一阶段失败仅告警不阻断启动（不写 marker，下次重启自动续跑），并写 FAILED 报告供首页提示条展示。
 */
@Component
public class MediaPathLayoutMigration implements SmartLifecycle {

    private static final Logger logger = LoggerFactory.getLogger(MediaPathLayoutMigration.class);

    public static final String MARKER_ID = "media_path_source_ns_v1";
    public static final String ACK_MARKER_ID = "media_path_source_ns_v1_ack";

    private static final int BATCH_SIZE = 500;
    private static final String MEDIA_PREFIX = "data/scraper/games/";
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final DateTimeFormatter AT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private static final String BACKUP_DIR = "data/backup";
    private static final String REPORT_PREFIX = "pre-media-path-";

    /** 新命名空间目录（不当作旧 {sys} 目录处理） */
    private static final Set<String> NEW_NAMESPACES = Set.of("ss", "tgdb", "local", "libretro");

    /** game 表全部媒体路径列（含 deprecated 遗留列；运行时按实际列集合取交集） */
    private static final List<String> GAME_MEDIA_COLUMNS = List.of(
            "image", "video", "marquee", "thumbnail", "manual",
            "box_front", "box_back", "box_spine", "box_full", "cartridge", "logo", "bezel", "panel",
            "cabinet_left", "cabinet_right", "tile", "banner", "steam", "poster", "background", "music",
            "screenshot", "titlescreen", "box3d", "steamgrid", "fanart", "boxtexture", "supporttexture",
            "videonormalized", "wheelcarbon", "wheelsteel", "screenmarqueesmall", "boxside", "figurine",
            "pictoliste", "pictomonochrome", "pictomonochromesvg", "pictocouleur", "wallpaper",
            "box_2d", "box_2d_back", "box_2d_side", "box_texture", "box_scan", "support_2d",
            "support_texture", "support_scan", "wheel", "wheel_hd", "wheel_carbon", "wheel_steel",
            "screenmarquee", "ss", "sstitle", "overlay", "video_normalized", "flyer", "manuel", "maps",
            "bezel_4_3", "bezel_4_3_v", "bezel_4_3_cocktail", "bezel_16_9", "bezel_16_9_v",
            "bezel_16_9_cocktail", "mixrbv1", "mixrbv2", "themehb", "themehs", "ssdmd",
            "ssfronton16_9", "ssfronton1_1", "ssfronton4_3", "sstable", "sstopper", "videodmd",
            "videofronton4_3", "videofronton16_9", "videotable", "videotable4k", "videotopper",
            "wheel_tarcisios");

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Path mediaBase;
    private final Path backupDir;
    private final String backupDirDisplay;

    private volatile boolean running = false;

    @Autowired
    public MediaPathLayoutMigration(JdbcTemplate jdbcTemplate, PlatformTransactionManager transactionManager) {
        this(jdbcTemplate, transactionManager,
                Paths.get(PathResolver.MEDIA_BASE), Paths.get(BACKUP_DIR), BACKUP_DIR);
    }

    /** 可注入路径的构造器（测试用：隔离真实 data 目录） */
    MediaPathLayoutMigration(JdbcTemplate jdbcTemplate, PlatformTransactionManager transactionManager,
                             Path mediaBase, Path backupDir, String backupDirDisplay) {
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.mediaBase = mediaBase;
        this.backupDir = backupDir;
        this.backupDirDisplay = backupDirDisplay != null ? backupDirDisplay.replace('\\', '/') : BACKUP_DIR;
    }

    // ==================== SmartLifecycle（早于 WebServer 对外服务） ====================

    @Override
    public void start() {
        running = true;
        try {
            migrate();
        } catch (Exception e) {
            logger.warn("媒体目录布局迁移异常（不影响启动）: {}", e.getMessage(), e);
        }
    }

    @Override
    public void stop() {
        running = false;
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        // Spring Boot WebServerStartStopLifecycle phase = Integer.MAX_VALUE - 1
        return Integer.MAX_VALUE - 2;
    }

    // ==================== 迁移流程 ====================

    void migrate() {
        ensureMarkerTable();
        if (hasMarker(MARKER_ID)) {
            return;
        }

        long startMs = System.currentTimeMillis();

        // Phase 0 探测
        List<Path> oldSysDirs = scanOldSysDirs(mediaBase);
        List<String> mediaColumns = tableExists("game") ? resolveGameMediaColumns() : Collections.emptyList();
        boolean hasDbWork = hasDbWork(mediaColumns);
        if (oldSysDirs.isEmpty() && !hasDbWork) {
            jdbcTemplate.update("MERGE INTO app_schema_migration (id) KEY (id) VALUES (?)", MARKER_ID);
            logger.info("媒体目录布局迁移：无旧布局数据，直接跳过（标记 {} 已写入）", MARKER_ID);
            return;
        }

        MigrationStats stats = new MigrationStats();
        String stamp = LocalDateTime.now().format(TS_FMT);
        Path backupFile = backupDir.resolve(REPORT_PREFIX + stamp + ".zip");
        try {
            // 数据库安全备份（失败则中止，不写 marker）
            Files.createDirectories(backupDir);
            doBackup(backupFile);
            stats.backupFile = backupDirDisplay + "/" + backupFile.getFileName();

            // Phase 1：文件搬移（未全部成功则不执行 Phase 2）
            phase1MoveFiles(mediaBase, oldSysDirs, stats);

            // Phase 2：DB 路径重写
            phase2RewriteDb(mediaColumns, stats);

            // Phase 3：写 marker + 报告 + 日志横幅
            jdbcTemplate.update("MERGE INTO app_schema_migration (id) KEY (id) VALUES (?)", MARKER_ID);
            stats.status = "SUCCESS";
            stats.elapsedMs = System.currentTimeMillis() - startMs;
            try {
                writeReport(stamp, stats);
            } catch (Exception e) {
                logger.warn("媒体目录布局迁移：写报告文件失败(忽略): {}", e.getMessage());
            }
            logBanner(stats);
        } catch (Exception e) {
            stats.status = "FAILED";
            stats.error = e.getMessage();
            stats.elapsedMs = System.currentTimeMillis() - startMs;
            logger.warn("媒体目录布局迁移失败：未迁移完成、旧数据未丢失、下次重启重试（原因: {}）", e.getMessage(), e);
            logFailureBanner(stats);
            try {
                writeReport(stamp, stats);
            } catch (Exception ignore) {
                // 报告写失败忽略
            }
        }
    }

    private void ensureMarkerTable() {
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS app_schema_migration ("
                + "id VARCHAR(100) PRIMARY KEY, "
                + "applied_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
    }

    private boolean hasMarker(String id) {
        try {
            Integer n = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM app_schema_migration WHERE id = ?", Integer.class, id);
            return n != null && n > 0;
        } catch (Exception e) {
            logger.warn("读取迁移标记失败(按未迁移处理): id={}, err={}", id, e.getMessage());
            return false;
        }
    }

    private boolean tableExists(String table) {
        try {
            Integer n = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE UPPER(TABLE_NAME) = ?",
                    Integer.class, table.toUpperCase(Locale.ROOT));
            return n != null && n > 0;
        } catch (Exception e) {
            return false;
        }
    }

    /** 读取 game 表实际存在的媒体路径列（与白名单取交集） */
    private List<String> resolveGameMediaColumns() {
        final Set<String> existing = new HashSet<>();
        try {
            // 注意：必须用 ResultSetExtractor（0 行时 RowCallbackHandler 不会回调，拿不到元数据）
            jdbcTemplate.query("SELECT * FROM game WHERE 1 = 0", (ResultSetExtractor<Void>) rs -> {
                ResultSetMetaData md = rs.getMetaData();
                for (int i = 1; i <= md.getColumnCount(); i++) {
                    String label = md.getColumnLabel(i);
                    if (label != null) {
                        existing.add(label.toLowerCase(Locale.ROOT));
                    }
                }
                return null;
            });
        } catch (Exception e) {
            logger.warn("读取 game 表列信息失败: {}", e.getMessage());
            return Collections.emptyList();
        }
        List<String> cols = new ArrayList<>();
        for (String c : GAME_MEDIA_COLUMNS) {
            if (existing.contains(c)) {
                cols.add(c);
            }
        }
        return cols;
    }

    // ==================== Phase 0：探测 ====================

    private List<Path> scanOldSysDirs(Path mediaBase) {
        List<Path> out = new ArrayList<>();
        if (!Files.isDirectory(mediaBase)) {
            return out;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(mediaBase)) {
            for (Path child : stream) {
                if (!Files.isDirectory(child)) {
                    continue;
                }
                String name = child.getFileName().toString();
                if (NEW_NAMESPACES.contains(name)) {
                    continue;
                }
                if (isDigitsOrUnknown(name)) {
                    out.add(child);
                } else {
                    logger.info("媒体目录布局迁移：跳过未知目录（保持不动）: {}", child);
                }
            }
        } catch (IOException e) {
            logger.warn("媒体目录布局迁移：扫描媒体根目录失败: {}", e.getMessage());
        }
        out.sort(Comparator.comparing(p -> p.getFileName().toString()));
        return out;
    }

    /** DB 是否仍有旧布局前缀路径（只读扫描，用于判断是否需要备份/迁移） */
    private boolean hasDbWork(List<String> mediaColumns) {
        if (mediaColumns != null && !mediaColumns.isEmpty()) {
            String cols = String.join(", ", mediaColumns);
            long lastId = 0L;
            while (true) {
                List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                        "SELECT id, " + cols + " FROM game WHERE id > ? ORDER BY id LIMIT " + BATCH_SIZE, lastId);
                if (rows.isEmpty()) {
                    break;
                }
                for (Map<String, Object> row : rows) {
                    Long id = toLong(row.get("id"));
                    if (id != null) {
                        lastId = id;
                    }
                    for (String col : mediaColumns) {
                        Object v = row.get(col);
                        if (v instanceof String s && !rewriteMediaPath(s).equals(s)) {
                            return true;
                        }
                    }
                }
                if (rows.size() < BATCH_SIZE) {
                    break;
                }
            }
        }
        if (tableExists("media_asset")) {
            long lastId = 0L;
            while (true) {
                List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                        "SELECT id, file_path FROM media_asset WHERE id > ? ORDER BY id LIMIT " + BATCH_SIZE, lastId);
                if (rows.isEmpty()) {
                    break;
                }
                for (Map<String, Object> row : rows) {
                    Long id = toLong(row.get("id"));
                    if (id != null) {
                        lastId = id;
                    }
                    Object v = row.get("file_path");
                    if (v instanceof String s && !rewriteMediaPath(s).equals(s)) {
                        return true;
                    }
                }
                if (rows.size() < BATCH_SIZE) {
                    break;
                }
            }
        }
        return false;
    }

    // ==================== 备份 ====================

    private void doBackup(Path backupFile) {
        String abs = backupFile.toAbsolutePath().normalize().toString().replace('\\', '/');
        jdbcTemplate.execute("BACKUP TO '" + abs.replace("'", "''") + "'");
        if (!Files.isRegularFile(backupFile) || sizeOf(backupFile) <= 0) {
            throw new IllegalStateException("H2 备份未生成有效文件: " + abs);
        }
        logger.info("媒体目录布局迁移：H2 备份完成 -> {}", abs);
    }

    // ==================== Phase 1：文件搬移 ====================

    private void phase1MoveFiles(Path mediaBase, List<Path> oldSysDirs, MigrationStats stats) throws IOException {
        for (Path sysDir : oldSysDirs) {
            String sys = sysDir.getFileName().toString();
            List<Path> children = new ArrayList<>();
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(sysDir)) {
                for (Path c : stream) {
                    children.add(c);
                }
            }
            for (Path child : children) {
                String name = child.getFileName().toString();
                if (!Files.isDirectory(child)) {
                    logger.warn("媒体目录布局迁移：保留无法识别的旧目录内容 {}", child);
                    continue;
                }
                if ("local".equals(name)) {
                    List<Path> stems = new ArrayList<>();
                    try (DirectoryStream<Path> stream = Files.newDirectoryStream(child)) {
                        for (Path s : stream) {
                            stems.add(s);
                        }
                    }
                    for (Path stemDir : stems) {
                        if (!Files.isDirectory(stemDir)) {
                            logger.warn("媒体目录布局迁移：保留 local 下非目录项 {}", stemDir);
                            continue;
                        }
                        Path target = mediaBase.resolve("local").resolve(sys).resolve(stemDir.getFileName());
                        if (moveOrMergeDir(stemDir, target, stats)) {
                            stats.dirs++;
                        }
                    }
                    deleteIfEmpty(child);
                } else if (isDigits(name)) {
                    Path target = mediaBase.resolve("ss").resolve(sys).resolve(name);
                    if (moveOrMergeDir(child, target, stats)) {
                        stats.dirs++;
                    }
                } else {
                    logger.warn("媒体目录布局迁移：跳过无法识别的旧子目录 {}", child);
                }
            }
            if (isDirEmpty(sysDir)) {
                try {
                    Files.deleteIfExists(sysDir);
                } catch (IOException e) {
                    logger.warn("媒体目录布局迁移：删除空旧目录失败 {}: {}", sysDir, e.getMessage());
                }
            } else {
                logger.warn("媒体目录布局迁移：旧目录未清空（含冲突/未知内容），保留: {}", sysDir);
            }
        }
    }

    /** 搬移或合并一个旧游戏目录；返回旧目录是否已清除（完全迁移成功） */
    private boolean moveOrMergeDir(Path src, Path dst, MigrationStats stats) {
        try {
            if (!Files.exists(dst)) {
                Path parent = dst.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                moveOrCopy(src, dst);
                return !Files.exists(src);
            }
            // 目标已存在（续跑 / 用户已有内容）：逐文件合并，目标已有则保留两边并记冲突
            mergeDirectory(src, dst, stats);
            deleteIfEmpty(src);
            return !Files.exists(src);
        } catch (Exception e) {
            logger.warn("媒体目录布局迁移：搬移目录失败（保留旧数据，下次重试）: src={}, dst={}, err={}",
                    src, dst, e.getMessage());
            return false;
        }
    }

    private void mergeDirectory(Path srcDir, Path dstDir, MigrationStats stats) throws IOException {
        Files.createDirectories(dstDir);
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(srcDir)) {
            for (Path src : stream) {
                Path dst = dstDir.resolve(src.getFileName());
                if (Files.isDirectory(src)) {
                    mergeDirectory(src, dst, stats);
                    deleteIfEmpty(src);
                } else if (Files.exists(dst)) {
                    stats.conflicts++;
                    logger.warn("媒体目录布局迁移：目标已存在，保留目标（冲突，两边保留）: src={}, dst={}", src, dst);
                } else {
                    moveOrCopy(src, dst);
                }
            }
        }
    }

    /** 同盘直接 move；跨盘等失败时回退为复制后删源 */
    private void moveOrCopy(Path src, Path dst) throws IOException {
        try {
            Files.move(src, dst);
        } catch (IOException moveErr) {
            if (Files.exists(dst)) {
                throw moveErr;
            }
            copyRecursively(src, dst);
            deleteRecursively(src);
        }
    }

    private void copyRecursively(Path src, Path dst) throws IOException {
        if (Files.isDirectory(src)) {
            Files.createDirectories(dst);
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(src)) {
                for (Path c : stream) {
                    copyRecursively(c, dst.resolve(c.getFileName()));
                }
            }
        } else {
            Path parent = dst.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.copy(src, dst);
        }
    }

    private void deleteRecursively(Path p) throws IOException {
        if (Files.isDirectory(p)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(p)) {
                for (Path c : stream) {
                    deleteRecursively(c);
                }
            }
        }
        Files.deleteIfExists(p);
    }

    private void deleteIfEmpty(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return;
        }
        if (isDirEmpty(dir)) {
            try {
                Files.deleteIfExists(dir);
            } catch (IOException e) {
                logger.debug("删除空目录失败(忽略): {}, err={}", dir, e.getMessage());
            }
        }
    }

    private boolean isDirEmpty(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return false;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            return !stream.iterator().hasNext();
        } catch (IOException e) {
            return false;
        }
    }

    // ==================== Phase 2：DB 路径重写 ====================

    private void phase2RewriteDb(List<String> mediaColumns, MigrationStats stats) {
        if (mediaColumns != null && !mediaColumns.isEmpty()) {
            rewriteGameTable(mediaColumns, stats);
        }
        if (tableExists("media_asset")) {
            rewriteMediaAssetTable(stats);
        }
    }

    private void rewriteGameTable(List<String> columns, MigrationStats stats) {
        final String updateSql = buildGameUpdateSql(columns);
        long lastId = 0L;
        while (true) {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT id, " + String.join(", ", columns) + " FROM game WHERE id > ? ORDER BY id LIMIT " + BATCH_SIZE,
                    lastId);
            if (rows.isEmpty()) {
                break;
            }
            final List<Object[]> args = new ArrayList<>();
            for (Map<String, Object> row : rows) {
                Long id = toLong(row.get("id"));
                if (id == null) {
                    continue;
                }
                lastId = id;
                Object[] values = new Object[columns.size() + 1];
                boolean changed = false;
                for (int i = 0; i < columns.size(); i++) {
                    Object v = row.get(columns.get(i));
                    if (v instanceof String s) {
                        String nv = rewriteMediaPath(s);
                        if (!nv.equals(s)) {
                            changed = true;
                        }
                        values[i] = nv;
                    } else {
                        values[i] = v;
                    }
                }
                if (changed) {
                    values[columns.size()] = id;
                    args.add(values);
                }
            }
            if (!args.isEmpty()) {
                transactionTemplate.executeWithoutResult(tx -> jdbcTemplate.batchUpdate(updateSql, args));
                stats.gameRows += args.size();
            }
            if (rows.size() < BATCH_SIZE) {
                break;
            }
        }
    }

    private String buildGameUpdateSql(List<String> columns) {
        StringBuilder sb = new StringBuilder("UPDATE game SET ");
        for (int i = 0; i < columns.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(columns.get(i)).append(" = ?");
        }
        sb.append(" WHERE id = ?");
        return sb.toString();
    }

    private void rewriteMediaAssetTable(MigrationStats stats) {
        long lastId = 0L;
        while (true) {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT id, file_path FROM media_asset WHERE id > ? ORDER BY id LIMIT " + BATCH_SIZE, lastId);
            if (rows.isEmpty()) {
                break;
            }
            final List<Object[]> args = new ArrayList<>();
            for (Map<String, Object> row : rows) {
                Long id = toLong(row.get("id"));
                if (id != null) {
                    lastId = id;
                }
                String fp = toStr(row.get("file_path"));
                if (id == null || fp == null) {
                    continue;
                }
                String nv = rewriteMediaPath(fp);
                if (!nv.equals(fp)) {
                    args.add(new Object[]{nv, id});
                }
            }
            if (!args.isEmpty()) {
                transactionTemplate.executeWithoutResult(tx -> {
                    for (Object[] a : args) {
                        try {
                            jdbcTemplate.update(
                                    "UPDATE media_asset SET file_path = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?", a);
                            stats.assetRows++;
                        } catch (Exception e) {
                            // 唯一键 (source, file_path) 冲突等：忽略该行并记日志
                            stats.conflicts++;
                            logger.warn("媒体目录布局迁移：重写 media_asset 失败（已跳过）: id={}, err={}",
                                    a[1], e.getMessage());
                        }
                    }
                });
            }
            if (rows.size() < BATCH_SIZE) {
                break;
            }
        }
    }

    // ==================== 路径重写规则（包内可见便于测试） ====================

    /** 单值路径重写（不匹配旧布局时原样返回；幂等） */
    public static String rewriteMediaPath(String raw) {
        if (raw == null || raw.isEmpty()) {
            return raw;
        }
        String p = raw.replace('\\', '/');
        boolean dot = p.startsWith("./");
        String rest = dot ? p.substring(2) : p;
        if (!rest.startsWith(MEDIA_PREFIX)) {
            return raw;
        }
        String tail = rest.substring(MEDIA_PREFIX.length());
        String[] parts = tail.split("/");
        if (parts.length < 3) {
            return raw;
        }
        String head = dot ? "./" : "";
        // {sys}/local/{stem}/... → local/{sys}/{stem}/...
        if ("local".equals(parts[1]) && isDigitsOrUnknown(parts[0]) && parts.length >= 4) {
            return head + MEDIA_PREFIX + "local/" + parts[0] + "/" + joinParts(parts, 2);
        }
        // {sys}/{numericId}/... → ss/{sys}/{numericId}/...
        if (isDigitsOrUnknown(parts[0]) && isDigits(parts[1])) {
            return head + MEDIA_PREFIX + "ss/" + parts[0] + "/" + joinParts(parts, 1);
        }
        return raw;
    }

    private static String joinParts(String[] parts, int from) {
        return String.join("/", Arrays.copyOfRange(parts, from, parts.length));
    }

    private static boolean isDigits(String s) {
        if (s == null || s.isEmpty()) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isDigit(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isDigitsOrUnknown(String s) {
        return "unknown".equals(s) || isDigits(s);
    }

    // ==================== 报告与告知（控制器/首页提示条使用） ====================

    /** 读取最近一次迁移报告（data/backup/pre-media-path-*.json，按修改时间取最新）；无则 null */
    public Map<String, Object> latestReport() {
        Path dir = backupDir;
        if (!Files.isDirectory(dir)) {
            return null;
        }
        Path latest = null;
        long latestMtime = Long.MIN_VALUE;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, REPORT_PREFIX + "*.json")) {
            for (Path p : stream) {
                if (!Files.isRegularFile(p)) {
                    continue;
                }
                long mt = Files.getLastModifiedTime(p).toMillis();
                if (mt > latestMtime) {
                    latestMtime = mt;
                    latest = p;
                }
            }
        } catch (IOException e) {
            logger.debug("扫描迁移报告目录失败: {}", e.getMessage());
            return null;
        }
        if (latest == null) {
            return null;
        }
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> report = objectMapper.readValue(latest.toFile(), LinkedHashMap.class);
            report.put("reportFile", backupDirDisplay + "/" + latest.getFileName());
            return report;
        } catch (Exception e) {
            logger.debug("读取迁移报告失败: file={}, err={}", latest, e.getMessage());
            return null;
        }
    }

    /** 迁移报告的已读状态（marker: media_path_source_ns_v1_ack） */
    public boolean isAcked() {
        try {
            return hasMarker(ACK_MARKER_ID);
        } catch (Exception e) {
            return false;
        }
    }

    /** 记录已读（首页提示条点「知道了」调用） */
    public void ack() {
        ensureMarkerTable();
        jdbcTemplate.update("MERGE INTO app_schema_migration (id) KEY (id) VALUES (?)", ACK_MARKER_ID);
    }

    /** GET /api/system/media-path-migration 数据：最近报告 + 已读状态 */
    public Map<String, Object> migrationStatus() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("success", true);
        out.put("acked", isAcked());
        out.put("report", latestReport());
        return out;
    }

    // ==================== 日志与报告输出 ====================

    private void logBanner(MigrationStats stats) {
        logger.info("================================================================");
        logger.info("媒体目录布局迁移完成（源优先命名空间 v1）");
        logger.info("  H2 备份: {}", stats.backupFile);
        logger.info("  搬移目录: {} 个", stats.dirs);
        logger.info("  重写 game 行: {} 条", stats.gameRows);
        logger.info("  重写 media_asset 行: {} 条", stats.assetRows);
        logger.info("  冲突: {} 个", stats.conflicts);
        logger.info("  耗时: {} ms", stats.elapsedMs);
        logger.info("  提示: 迁移后不可直接降级旧版本；回滚请用备份 zip 恢复 DB 并手工搬回旧目录");
        logger.info("================================================================");
    }

    private void logFailureBanner(MigrationStats stats) {
        logger.warn("================================================================");
        logger.warn("媒体目录布局迁移未完成（旧数据未丢失，已完成的进度下次重启自动续跑）");
        logger.warn("  H2 备份: {}", stats.backupFile != null ? stats.backupFile : "(未生成/未知)");
        logger.warn("  已搬移目录: {} 个 / 已重写 game: {} 条 / media_asset: {} 条 / 冲突: {} 个",
                stats.dirs, stats.gameRows, stats.assetRows, stats.conflicts);
        logger.warn("  原因: {}", stats.error);
        logger.warn("================================================================");
    }

    private void writeReport(String stamp, MigrationStats stats) throws IOException {
        Path dir = backupDir;
        Files.createDirectories(dir);
        Path reportFile = dir.resolve(REPORT_PREFIX + stamp + ".json");
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("at", LocalDateTime.now().format(AT_FMT));
        report.put("dirs", stats.dirs);
        report.put("gameRows", stats.gameRows);
        report.put("assetRows", stats.assetRows);
        report.put("conflicts", stats.conflicts);
        report.put("backupFile", stats.backupFile);
        report.put("status", stats.status);
        report.put("elapsedMs", stats.elapsedMs);
        if (stats.error != null) {
            report.put("error", stats.error);
        }
        objectMapper.writerWithDefaultPrettyPrinter().writeValue(reportFile.toFile(), report);
    }

    // ==================== 内部工具 ====================

    private static Long toLong(Object v) {
        return v instanceof Number ? ((Number) v).longValue() : null;
    }

    private static String toStr(Object v) {
        return v == null ? null : String.valueOf(v);
    }

    private static long sizeOf(Path p) {
        try {
            return Files.size(p);
        } catch (IOException e) {
            return 0L;
        }
    }

    /** 迁移统计（报告字段：at/dirs/gameRows/assetRows/conflicts/backupFile/status） */
    private static class MigrationStats {
        int dirs;
        int gameRows;
        int assetRows;
        int conflicts;
        long elapsedMs;
        String backupFile;
        String status;
        String error;
    }
}

package com.gamelist.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.gamelist.model.MediaType;
import com.gamelist.service.media.SsProvider;
import com.gamelist.util.PathResolver;
import com.gamelist.util.PathUtil;
import com.gamelist.variant.ExternalToolSettings;
import com.gamelist.variant.FormatRegistry;
import com.gamelist.variant.SystemPipelineLibrary;

/**
 * 系统缓存清理服务：统计占用 + 一键「清理所有缓存」。
 *
 * <p>默认（{@code clearMedia=false}）仅清理可再生成的缓存，<b>不触碰已刮削成果与媒体库</b>：
 * <ul>
 *   <li>数据库缓存表：game_manifest（SS 游戏信息缓存）、ss_rom_index（本地 ROM 匹配索引）、
 *       platform_stats_cache（平台体量统计快照）；</li>
 *   <li>缓存状态标记：game.cached 复位（仅反映 manifest 是否已缓存）；</li>
 *   <li>内存缓存：SsProvider maxthreads 缓存、规则库/格式表缓存、外部工具设置缓存。</li>
 * </ul>
 *
 * <p>可选（{@code clearMedia=true}）额外清理已关联的媒体缓存文件（需用户显式勾选确认）：
 * <ul>
 *   <li>清空 game 表中指向缓存目录的媒体字段（避免死链，仅限解析后落在缓存目录内的路径）；</li>
 *   <li>清空 media_asset（媒体资产索引，仅含 ss / libretro 缓存源）；</li>
 *   <li>删除磁盘媒体缓存目录内容：data/scraper/games、data/scraper/system、旧版工作目录 media 目录。</li>
 * </ul>
 * 勾选后已刮削游戏将不再显示媒体，需要重新刮削/下载或重新关联缓存文件。
 *
 * <p>模板导入的媒体文件（位于平台/ROM 目录，如 {@code <平台目录>/media/...}，以及 game 表中
 * 指向它们的相对路径字段）属于用户自有资料、不属于缓存，无论是否勾选都不会被删除或清空字段。
 *
 * <p>无论是否勾选，都不会删除/修改：platform / game 记录、已写入的文字信息、field_translation、rom_db、
 * game_identity、任务记录（media_job）与数据库备份。
 */
@Service
public class CacheCleanupService {

    private static final Logger logger = LoggerFactory.getLogger(CacheCleanupService.class);

    private final JdbcTemplate jdbcTemplate;
    private final SsProvider ssProvider;
    private final FormatRegistry formatRegistry;
    private final SystemPipelineLibrary systemPipelineLibrary;
    private final ExternalToolSettings externalToolSettings;

    public CacheCleanupService(JdbcTemplate jdbcTemplate,
                               SsProvider ssProvider,
                               FormatRegistry formatRegistry,
                               SystemPipelineLibrary systemPipelineLibrary,
                               ExternalToolSettings externalToolSettings) {
        this.jdbcTemplate = jdbcTemplate;
        this.ssProvider = ssProvider;
        this.formatRegistry = formatRegistry;
        this.systemPipelineLibrary = systemPipelineLibrary;
        this.externalToolSettings = externalToolSettings;
    }

    /** game 表中所有可能存放媒体文件路径的列（标准媒体类型列 + 历史遗留列），用于清理死链 */
    private static final List<String> MEDIA_COLUMNS = buildMediaColumns();

    private static List<String> buildMediaColumns() {
        Set<String> cols = new LinkedHashSet<>();
        for (MediaType mt : MediaType.values()) {
            cols.add(mt.getDbColumn());
        }
        cols.addAll(List.of(
                "image", "video", "marquee", "thumbnail", "manual",
                "box_front", "box_back", "box_spine", "box_full", "cartridge",
                "logo", "bezel", "panel", "cabinet_left", "cabinet_right",
                "tile", "banner", "steam", "poster", "background", "music",
                "screenshot", "titlescreen", "box3d", "steamgrid", "fanart",
                "boxtexture", "supporttexture", "videonormalized",
                "wheelcarbon", "wheelsteel", "screenmarqueesmall", "boxside",
                "figurine", "pictoliste", "pictomonochrome", "pictomonochromesvg",
                "pictocouleur", "wallpaper"));
        return new ArrayList<>(cols);
    }

    // ==================== 缓存统计 ====================

    /** 当前缓存占用统计（供系统设置页展示与确认提示使用） */
    public Map<String, Object> stats() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("manifestRows", count("game_manifest"));
        data.put("romIndexRows", count("ss_rom_index"));
        data.put("mediaAssetRows", count("media_asset"));
        data.put("platformStatsRows", count("platform_stats_cache"));
        data.put("runningJobs", countWhere("media_job", "status = 'RUNNING'"));

        FileStat total = new FileStat();
        List<Map<String, Object>> dirs = new ArrayList<>();
        for (Path dir : cacheDirs()) {
            FileStat fs = scanDir(dir);
            total.add(fs);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("path", dir.toString());
            row.put("exists", Files.isDirectory(dir));
            row.put("files", fs.files);
            row.put("sizeBytes", fs.bytes);
            dirs.add(row);
        }
        data.put("mediaFiles", total.files);
        data.put("mediaSizeBytes", total.bytes);
        data.put("cacheDirs", dirs);
        return data;
    }

    // ==================== 清理所有缓存 ====================

    /** 清理所有缓存（不清理已关联的媒体文件） */
    public Map<String, Object> clearAll() {
        return clearAll(false);
    }

    /**
     * 清理所有缓存。
     *
     * @param clearMedia 是否同时清理已关联的媒体文件（删除本地媒体缓存文件、清空游戏媒体字段与媒体资产索引）
     * @throws IllegalStateException 有刮削/下载任务正在运行时拒绝清理
     */
    public Map<String, Object> clearAll(boolean clearMedia) {
        int running = countWhere("media_job", "status = 'RUNNING'");
        if (running > 0) {
            throw new IllegalStateException("有刮削/下载任务正在运行，请先停止后再清理缓存");
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("clearMedia", clearMedia);

        // 1) 内存缓存
        List<String> memory = new ArrayList<>();
        if (ssProvider != null) {
            ssProvider.clearCachedMaxThreads();
            memory.add("ssProvider");
        }
        if (formatRegistry != null) {
            formatRegistry.invalidate();
            memory.add("formatRegistry");
        }
        if (systemPipelineLibrary != null) {
            systemPipelineLibrary.invalidate();
            memory.add("systemPipelineLibrary");
        }
        if (externalToolSettings != null) {
            externalToolSettings.reload();
            memory.add("externalToolSettings");
        }
        result.put("inMemoryCaches", memory);

        // 2) 数据库缓存表：SS 游戏信息缓存 + 本地 ROM 匹配索引
        int manifestRows = count("game_manifest");
        truncate("game_manifest");
        int romIndexRows = count("ss_rom_index");
        truncate("ss_rom_index");
        int cachedReset = 0;
        try {
            cachedReset = jdbcTemplate.update("UPDATE game SET cached = FALSE WHERE cached = TRUE");
        } catch (Exception e) {
            logger.warn("复位 game.cached 标记失败: {}", e.getMessage());
        }
        result.put("manifestRows", manifestRows);
        result.put("romIndexRows", romIndexRows);
        result.put("cachedFlagsReset", cachedReset);

        // 3) 平台统计快照（会按需重新计算）
        int platformStatsRows = count("platform_stats_cache");
        try {
            jdbcTemplate.update("DELETE FROM platform_stats_cache");
        } catch (Exception e) {
            logger.warn("清空 platform_stats_cache 失败: {}", e.getMessage());
        }
        result.put("platformStatsRows", platformStatsRows);

        // 4) 可选：清理已关联的媒体文件
        int mediaAssetRows = 0;
        int mediaFieldsCleared = 0;
        FileStat deleted = new FileStat();
        if (clearMedia) {
            mediaAssetRows = count("media_asset");
            truncate("media_asset");
            result.put("mediaAssetRows", mediaAssetRows);

            mediaFieldsCleared = clearCacheMediaFields();
            result.put("mediaFieldsCleared", mediaFieldsCleared);

            for (Path dir : cacheDirs()) {
                FileStat fs = deleteContents(dir);
                deleted.add(fs);
                if (fs.files > 0 || fs.bytes > 0) {
                    logger.info("清理媒体缓存目录: dir={}, files={}, bytes={}", dir, fs.files, fs.bytes);
                }
            }
            result.put("mediaFiles", deleted.files);
            result.put("mediaFreedBytes", deleted.bytes);
        }

        if (clearMedia) {
            logger.info("清理所有缓存完成（含已关联媒体文件）: manifest={}, romIndex={}, cachedReset={}, platformStats={}, "
                            + "mediaAsset={}, mediaFields={}, mediaFiles={}, freedBytes={}, memory={}",
                    manifestRows, romIndexRows, cachedReset, platformStatsRows, mediaAssetRows,
                    mediaFieldsCleared, deleted.files, deleted.bytes, memory);
        } else {
            logger.info("清理所有缓存完成（保留媒体文件）: manifest={}, romIndex={}, cachedReset={}, platformStats={}, memory={}",
                    manifestRows, romIndexRows, cachedReset, platformStatsRows, memory);
        }
        return result;
    }

    // ==================== 内部实现 ====================

    /** 媒体缓存目录（去重后的绝对路径）：data/scraper/games、data/scraper/system、旧版 media */
    private List<Path> cacheDirs() {
        Set<Path> dirs = new LinkedHashSet<>();
        dirs.add(Paths.get(PathResolver.MEDIA_BASE).toAbsolutePath().normalize());
        dirs.add(Paths.get(PathUtil.getDataPath(), "scraper", "system").toAbsolutePath().normalize());
        dirs.add(Paths.get("media").toAbsolutePath().normalize());
        return new ArrayList<>(dirs);
    }

    /**
     * 清空 game 表媒体字段中指向缓存目录（本次会被删除的目录）的路径，返回受影响字段数。
     * <p>仅处理解析后落在缓存目录内的值（data/scraper/games、data/scraper/system、旧版工作目录 media）；
     * 模板导入的媒体字段（如 {@code media/boxFront.png}，相对路径按平台目录解析）不属于缓存，保持不变。
     */
    private int clearCacheMediaFields() {
        List<String> columns = existingMediaColumns();
        if (columns.isEmpty()) {
            return 0;
        }
        List<Path> cacheRoots = new ArrayList<>();
        for (Path dir : cacheDirs()) {
            cacheRoots.add(dir.toAbsolutePath().normalize());
        }
        Map<String, List<Long>> targets = new LinkedHashMap<>();
        String sql = "SELECT id" + columns.stream().map(c -> ", " + c).collect(Collectors.joining()) + " FROM game";
        jdbcTemplate.query(sql, rs -> {
            long id = rs.getLong("id");
            for (String col : columns) {
                String value = rs.getString(col);
                if (value == null || value.trim().isEmpty()) {
                    continue;
                }
                if (isCacheMediaPath(value, cacheRoots)) {
                    targets.computeIfAbsent(col, k -> new ArrayList<>()).add(id);
                }
            }
        });
        int total = 0;
        for (Map.Entry<String, List<Long>> entry : targets.entrySet()) {
            List<Long> ids = entry.getValue();
            for (int i = 0; i < ids.size(); i += 500) {
                List<Long> batch = ids.subList(i, Math.min(i + 500, ids.size()));
                String placeholders = batch.stream().map(x -> "?").collect(Collectors.joining(","));
                try {
                    total += jdbcTemplate.update("UPDATE game SET " + entry.getKey() + " = NULL WHERE id IN (" + placeholders + ")",
                            batch.toArray());
                } catch (Exception e) {
                    logger.warn("清空缓存媒体字段 {} 失败: {}", entry.getKey(), e.getMessage());
                }
            }
        }
        return total;
    }

    /** game 表中实际存在的媒体列（与 MEDIA_COLUMNS 取交集，避免历史缺失列导致 SQL 报错） */
    private List<String> existingMediaColumns() {
        List<String> columns = new ArrayList<>();
        Set<String> existing = new LinkedHashSet<>();
        try {
            jdbcTemplate.query("SELECT UPPER(COLUMN_NAME) AS COL FROM INFORMATION_SCHEMA.COLUMNS WHERE UPPER(TABLE_NAME) = 'GAME'",
                    (org.springframework.jdbc.core.RowCallbackHandler) rs -> existing.add(rs.getString("COL")));
        } catch (Exception e) {
            logger.warn("读取 game 表列信息失败: {}", e.getMessage());
            return columns;
        }
        for (String col : MEDIA_COLUMNS) {
            if (existing.contains(col.toUpperCase())) {
                columns.add(col);
            }
        }
        return columns;
    }

    /**
     * 判断媒体字段值是否指向缓存目录（清理时需置空）。
     * <ul>
     *   <li>绝对路径：落在缓存根目录内即视为缓存；</li>
     *   <li>相对路径：按工作目录解析（刮削/旧版缓存路径，如 data/scraper/games/...）——
     *       位于 data/scraper 下的一律视为缓存（含已丢失文件的死链）；旧版工作目录 media 下的
     *       仅在文件确实存在于工作目录时视为缓存（解析优先级先命中工作目录）；</li>
     *   <li>其余相对路径（如模板导入的 media/xxx.png，实际解析到平台目录）不属于缓存，返回 false。</li>
     * </ul>
     */
    static boolean isCacheMediaPath(String rawPath, List<Path> cacheRoots) {
        if (rawPath == null || cacheRoots == null || cacheRoots.isEmpty()) {
            return false;
        }
        String norm = rawPath.trim().replace('\\', '/');
        if (norm.startsWith("./")) {
            norm = norm.substring(2);
        }
        if (norm.isEmpty()) {
            return false;
        }
        Path path;
        try {
            path = Paths.get(norm);
        } catch (Exception e) {
            return false;
        }
        boolean absolute = path.isAbsolute();
        Path abs = (absolute ? path : path.toAbsolutePath()).normalize();
        boolean underCacheRoot = false;
        for (Path root : cacheRoots) {
            if (abs.startsWith(root)) {
                underCacheRoot = true;
                break;
            }
        }
        if (!underCacheRoot) {
            return false;
        }
        if (absolute) {
            return true;
        }
        if (norm.startsWith("data/scraper/")) {
            return true;
        }
        return Files.exists(abs);
    }

    private int count(String table) {
        return countWhere(table, null);
    }

    private int countWhere(String table, String where) {
        try {
            String sql = "SELECT COUNT(*) FROM " + table + (where == null ? "" : " WHERE " + where);
            Integer n = jdbcTemplate.queryForObject(sql, Integer.class);
            return n == null ? 0 : n;
        } catch (Exception e) {
            logger.debug("统计 {} 失败（按 0 处理）: {}", table, e.getMessage());
            return 0;
        }
    }

    private void truncate(String table) {
        try {
            jdbcTemplate.execute("TRUNCATE TABLE " + table);
        } catch (Exception e) {
            logger.warn("TRUNCATE TABLE {} 失败，回退 DELETE: {}", table, e.getMessage());
            try {
                jdbcTemplate.update("DELETE FROM " + table);
            } catch (Exception ex) {
                logger.error("清空缓存表 {} 失败: {}", table, ex.getMessage());
            }
        }
    }

    private FileStat scanDir(Path dir) {
        FileStat stat = new FileStat();
        if (dir == null || !Files.isDirectory(dir)) {
            return stat;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.filter(Files::isRegularFile).forEach(p -> {
                try {
                    stat.files++;
                    stat.bytes += Files.size(p);
                } catch (IOException ignored) {
                    // 单个文件读取失败不影响整体统计
                }
            });
        } catch (IOException e) {
            logger.warn("扫描缓存目录失败: dir={}, err={}", dir, e.getMessage());
        }
        return stat;
    }

    /** 递归删除目录下的全部内容（保留根目录本身） */
    private FileStat deleteContents(Path dir) {
        FileStat stat = new FileStat();
        if (dir == null || !Files.isDirectory(dir)) {
            return stat;
        }
        List<Path> paths;
        try (Stream<Path> walk = Files.walk(dir)) {
            paths = walk.filter(p -> !p.equals(dir))
                    .sorted(Comparator.reverseOrder())
                    .collect(Collectors.toList());
        } catch (IOException e) {
            logger.warn("扫描缓存目录失败: dir={}, err={}", dir, e.getMessage());
            return stat;
        }
        for (Path p : paths) {
            try {
                if (Files.isRegularFile(p)) {
                    long size = Files.size(p);
                    if (Files.deleteIfExists(p)) {
                        stat.files++;
                        stat.bytes += size;
                    }
                } else {
                    Files.deleteIfExists(p);
                }
            } catch (Exception e) {
                logger.warn("删除缓存文件失败: path={}, err={}", p, e.getMessage());
            }
        }
        return stat;
    }

    /** 文件数 / 字节数累计 */
    private static class FileStat {
        long files;
        long bytes;

        void add(FileStat other) {
            this.files += other.files;
            this.bytes += other.bytes;
        }
    }
}

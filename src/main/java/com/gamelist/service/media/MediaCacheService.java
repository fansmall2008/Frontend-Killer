package com.gamelist.service.media;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.gamelist.mapper.ScraperSystemMapper;
import com.gamelist.model.Game;
import com.gamelist.model.GameIdentity;
import com.gamelist.model.IdentityKey;
import com.gamelist.model.IdentitySourceId;
import com.gamelist.model.MediaAsset;
import com.gamelist.model.MediaSourceAccount;
import com.gamelist.model.MediaType;
import com.gamelist.model.Platform;
import com.gamelist.model.ScraperSystem;
import com.gamelist.service.GameIdentityService;
import com.gamelist.service.GameService;
import com.gamelist.service.MediaSourceAccountService;
import com.gamelist.service.PlatformService;
import com.gamelist.util.PathResolver;

/**
 * 媒体缓存服务（刮削重写 P3 / R3、R4、R5）：缓存导入 + 关联缓存文件。
 *
 * <ul>
 *   <li>{@link #listSources()}：可用 source 列表（R3 下拉用）；</li>
 *   <li>{@link #importLibretro}：Libretro Thumbnails 导入（R4）——仅复制入缓存 + 登记
 *       media_asset(source='libretro')，不动 game 表媒体字段；</li>
 *   <li>{@link #relink}：关联媒体缓存文件（R3）——按匹配链临查 identity → 找所选 source
 *       的缓存文件 → 只写 game 媒体字段（默认只补缺失，overwrite 覆盖）。</li>
 * </ul>
 */
@Service
public class MediaCacheService {

    private static final Logger logger = LoggerFactory.getLogger(MediaCacheService.class);

    public static final String SOURCE_SS = "ss";
    public static final String SOURCE_TGDB = "tgdb";
    public static final String SOURCE_LIBRETRO = "libretro";

    /** Libretro Thumbnails 目录 → MediaType.nomcourt（设计 §8.2） */
    private static final Map<String, String> LIBRETRO_TYPE_DIRS = new LinkedHashMap<>();
    static {
        LIBRETRO_TYPE_DIRS.put("Named_Boxarts", "box-2D");
        LIBRETRO_TYPE_DIRS.put("Named_Snaps", "ss");
        LIBRETRO_TYPE_DIRS.put("Named_Titles", "sstitle");
        LIBRETRO_TYPE_DIRS.put("Named_Logos", "wheel");
    }

    private final GameService gameService;
    private final PlatformService platformService;
    private final GameIdentityService gameIdentityService;
    private final GameMediaLinker gameMediaLinker;
    private final MediaAssetService mediaAssetService;
    private final MediaSourceProviderRegistry registry;
    private final ScraperSystemMapper scraperSystemMapper;
    private final MediaSourceAccountService accountService;

    public MediaCacheService(GameService gameService,
                             PlatformService platformService,
                             GameIdentityService gameIdentityService,
                             GameMediaLinker gameMediaLinker,
                             MediaAssetService mediaAssetService,
                             MediaSourceProviderRegistry registry,
                             ScraperSystemMapper scraperSystemMapper,
                             MediaSourceAccountService accountService) {
        this.gameService = gameService;
        this.platformService = platformService;
        this.gameIdentityService = gameIdentityService;
        this.gameMediaLinker = gameMediaLinker;
        this.mediaAssetService = mediaAssetService;
        this.registry = registry;
        this.scraperSystemMapper = scraperSystemMapper;
        this.accountService = accountService;
    }

    // ==================== 可用源列表 ====================

    /** GET /api/media-cache/sources：可用 source 列表（R3 下拉用） */
    public Map<String, Object> listSources() {
        List<Map<String, Object>> sources = new ArrayList<>();

        // 已注册的刮削源（ss / tgdb / ...）：按源遍历，不硬编码具体源
        for (MediaSourceProvider provider : registry.all()) {
            if (provider == null || isBlank(provider.sourceId())) {
                continue;
            }
            String sourceId = provider.sourceId();
            Map<String, Object> srcMap = new LinkedHashMap<>();
            srcMap.put("id", sourceId);
            srcMap.put("name", !isBlank(provider.displayName()) ? provider.displayName() : sourceId);
            boolean available = false;
            try {
                MediaSourceAccount def = accountService.getDefaultAccount(sourceId);
                if (def != null) {
                    available = provider.isAvailable(
                            SourceAccount.from(def, accountService.getCredentials(def.getId())));
                }
            } catch (Exception e) {
                logger.debug("检查缓存源可用性失败(忽略): source={}, err={}", sourceId, e.getMessage());
            }
            srcMap.put("available", available);
            srcMap.put("assetCount", mediaAssetService.countBySource(sourceId));
            sources.add(srcMap);
        }

        // libretro = 本地缓存源（导入入口，始终可用）
        Map<String, Object> lrMap = new LinkedHashMap<>();
        lrMap.put("id", SOURCE_LIBRETRO);
        lrMap.put("name", "Libretro Thumbnails");
        lrMap.put("available", true);
        lrMap.put("assetCount", mediaAssetService.countBySource(SOURCE_LIBRETRO));
        sources.add(lrMap);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("sources", sources);
        return result;
    }

    // ==================== R3：关联媒体缓存文件 ====================

    /**
     * POST /api/media-cache/relink：按 source 把缓存文件写入游戏媒体字段（只动媒体，不动文字）。
     *
     * @param source    数据源（ss / libretro）
     * @param gameId    单游戏
     * @param gameIds   批量
     * @param platformId 整个平台
     * @param overwrite true=覆盖已有字段；false=只补缺失（默认）
     */
    public Map<String, Object> relink(String source, Long gameId, List<Long> gameIds, Long platformId,
                                      boolean overwrite) {
        if (isBlank(source)) {
            throw new IllegalArgumentException("缺少数据源 source");
        }
        String src = source.trim();
        boolean isLibretro = SOURCE_LIBRETRO.equals(src);
        if (!isLibretro && !registry.contains(src)) {
            throw new IllegalArgumentException("不支持的数据源: " + source);
        }
        List<Game> games = resolveGames(gameId, gameIds, platformId);
        if (games.isEmpty()) {
            throw new IllegalArgumentException("未找到符合条件的游戏");
        }

        int gamesWithLinks = 0;
        int linkedFields = 0;
        int skippedFields = 0;
        int gamesWithoutCache = 0;
        List<Map<String, Object>> details = new ArrayList<>();

        for (Game game : games) {
            GameIdentity identity = null;
            try {
                identity = gameIdentityService.resolveOrCreate(game);
            } catch (Exception e) {
                logger.warn("关联缓存：解析游戏身份失败(忽略): gameId={}, err={}", game.getId(), e.getMessage());
            }
            Long identityId = identity != null ? identity.getId() : null;

            Map<MediaType, Path> candidates = new LinkedHashMap<>();
            try {
                if (isLibretro) {
                    collectLibretroCandidates(game, identity, candidates);
                } else {
                    collectProviderCandidates(src, game, identity, candidates);
                }
            } catch (Exception e) {
                logger.warn("关联缓存：扫描候选文件失败: gameId={}, source={}, err={}", game.getId(), src, e.getMessage());
            }

            Map<String, String> linked = new LinkedHashMap<>();
            List<String> skipped = new ArrayList<>();
            boolean changed = false;
            for (Map.Entry<MediaType, Path> e : candidates.entrySet()) {
                MediaType mt = e.getKey();
                Path file = e.getValue();
                if (file == null || !Files.isRegularFile(file)) {
                    continue;
                }
                String dbPath = PathResolver.normalizeForDb(file);
                String existing = gameMediaLinker.readMediaField(game, mt);
                boolean hasExisting = !isBlank(existing);
                if (hasExisting && samePath(dbPath, existing)) {
                    // 已指向同一文件：不重写字段、不计 linked/skipped，仅补登记索引（同源重复 relink 幂等）
                    mediaAssetService.indexFile(src, identityId, mt.getNomcourt(), null, dbPath);
                    continue;
                }
                if (hasExisting && !overwrite) {
                    skipped.add(mt.getNomcourt());
                    skippedFields++;
                    continue;
                }
                gameMediaLinker.writeMediaField(game, mt, dbPath);
                linked.put(mt.getNomcourt(), dbPath);
                linkedFields++;
                changed = true;
                mediaAssetService.indexFile(src, identityId, mt.getNomcourt(), null, dbPath);
            }
            if (changed) {
                try {
                    gameService.updateGame(game);
                } catch (Exception e) {
                    logger.warn("关联缓存：保存游戏媒体字段失败: gameId={}, err={}", game.getId(), e.getMessage());
                }
            }
            if (!linked.isEmpty()) {
                gamesWithLinks++;
            }
            if (candidates.isEmpty()) {
                gamesWithoutCache++;
            }

            Map<String, Object> d = new LinkedHashMap<>();
            d.put("gameId", game.getId());
            d.put("gameName", game.getName());
            d.put("identityId", identityId);
            d.put("linked", linked);
            d.put("skipped", skipped);
            details.add(d);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("source", src);
        result.put("overwrite", overwrite);
        result.put("totalGames", games.size());
        result.put("gamesWithLinks", gamesWithLinks);
        result.put("linkedFields", linkedFields);
        result.put("skippedFields", skippedFields);
        result.put("gamesWithoutCache", gamesWithoutCache);
        result.put("details", details);
        return result;
    }

    /** 比较两个 DB 路径是否指向同一文件（忽略斜杠方向与 "./" 前缀差异） */
    private static boolean samePath(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        String na = a.replace('\\', '/');
        String nb = b.replace('\\', '/');
        if (na.startsWith("./")) {
            na = na.substring(2);
        }
        if (nb.startsWith("./")) {
            nb = nb.substring(2);
        }
        return na.equals(nb);
    }

    private List<Game> resolveGames(Long gameId, List<Long> gameIds, Long platformId) {
        List<Game> out = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        if (gameId != null) {
            Game g = gameService.getGameById(gameId);
            if (g == null) {
                throw new IllegalArgumentException("游戏不存在: id=" + gameId);
            }
            addGame(out, seen, g);
            return out;
        }
        if (gameIds != null && !gameIds.isEmpty()) {
            for (Long gid : gameIds) {
                if (gid == null) {
                    continue;
                }
                addGame(out, seen, gameService.getGameById(gid));
            }
            return out;
        }
        if (platformId != null) {
            List<Game> list = gameService.getGamesByPlatformId(platformId);
            if (list != null) {
                for (Game g : list) {
                    addGame(out, seen, g);
                }
            }
            return out;
        }
        throw new IllegalArgumentException("缺少关联范围：gameId / gameIds / platformId");
    }

    private static void addGame(List<Game> out, Set<Long> seen, Game g) {
        if (g != null && g.getId() != null && seen.add(g.getId())) {
            out.add(g);
        }
    }

    // ==================== 候选文件收集：源优先布局（ss / tgdb / ...） ====================

    /**
     * 刮削源候选：布局目录 {MEDIA_BASE}/{source}/{sys}/{sourceGameId}/
     * + local 兜底 {MEDIA_BASE}/local/{sys}/{stem}/
     * + media_asset(identityId, source) 补漏。
     */
    private void collectProviderCandidates(String source, Game game, GameIdentity identity,
                                           Map<MediaType, Path> candidates) {
        if (isBlank(source)) {
            return;
        }
        Integer platformSysId = resolvePlatformSystemId(game.getPlatformId());
        String defaultSys = platformSysId != null && platformSysId > 0
                ? String.valueOf(platformSysId) : "unknown";

        // 源侧 ID 对：[systemId, sourceGameId]
        List<String[]> pairs = new ArrayList<>();
        Set<String> pairKeys = new HashSet<>();
        if (identity != null && identity.getId() != null) {
            for (IdentitySourceId sid : gameIdentityService.findSourceIds(identity.getId())) {
                if (sid == null || !source.equals(sid.getSource()) || isBlank(sid.getSourceGameId())) {
                    continue;
                }
                String sys = defaultSys;
                // SS 的 extra 为 systemId；其它源（如 TGDB，extra 存源平台 ID）路径仍用本地 systemId
                if (SOURCE_SS.equals(source) && !isBlank(sid.getExtra())) {
                    sys = sid.getExtra().trim();
                }
                if (pairKeys.add(sys + "/" + sid.getSourceGameId().trim())) {
                    pairs.add(new String[]{sys, sid.getSourceGameId().trim()});
                }
            }
        }
        // SS 兼容旧字段 ssGameId + 平台 systemId
        if (SOURCE_SS.equals(source) && game.getSsGameId() != null && platformSysId != null && platformSysId > 0) {
            String sys = String.valueOf(platformSysId);
            String ssId = String.valueOf(game.getSsGameId());
            if (pairKeys.add(sys + "/" + ssId)) {
                pairs.add(new String[]{sys, ssId});
            }
        }

        // 1) 布局目录：{MEDIA_BASE}/{source}/{sys}/{sourceGameId}/
        for (String[] pair : pairs) {
            scanMediaDir(Paths.get(PathResolver.MEDIA_BASE, source, pair[0], pair[1]), candidates);
        }

        // 2) local 兜底目录：{MEDIA_BASE}/local/{sys}/{stem}/
        String stem = PathResolver.extractGameStem(game);
        if (!isBlank(stem) && !"unknown".equals(stem)) {
            scanMediaDir(Paths.get(PathResolver.MEDIA_BASE, "local", defaultSys, stem), candidates);
        }

        // 3) media_asset(identityId, source) 补漏（文件需存在）
        if (identity != null && identity.getId() != null) {
            for (MediaAsset asset : mediaAssetService.listByIdentityAndSource(identity.getId(), source)) {
                if (asset == null || isBlank(asset.getFilePath())) {
                    continue;
                }
                MediaType mt = resolveMediaType(asset.getMediaType());
                if (mt == null || mt.isIgnorable() || candidates.containsKey(mt)) {
                    continue;
                }
                try {
                    Path p = Paths.get(asset.getFilePath());
                    if (Files.isRegularFile(p)) {
                        candidates.put(mt, p);
                    }
                } catch (Exception ignore) {
                    // 非法路径忽略
                }
            }
        }
    }

    // ==================== 候选文件收集：Libretro ====================

    /** Libretro 候选：media_asset(identityId, 'libretro') 优先 + 布局目录兜底 */
    private void collectLibretroCandidates(Game game, GameIdentity identity, Map<MediaType, Path> candidates) {
        // 1) media_asset 索引
        if (identity != null && identity.getId() != null) {
            for (MediaAsset asset : mediaAssetService.listByIdentityAndSource(identity.getId(), SOURCE_LIBRETRO)) {
                if (asset == null || isBlank(asset.getFilePath())) {
                    continue;
                }
                MediaType mt = resolveMediaType(asset.getMediaType());
                if (mt == null || mt.isIgnorable() || candidates.containsKey(mt)) {
                    continue;
                }
                try {
                    Path p = Paths.get(asset.getFilePath());
                    if (Files.isRegularFile(p)) {
                        candidates.put(mt, p);
                    }
                } catch (Exception ignore) {
                    // 非法路径忽略
                }
            }
        }

        // 2) 布局兜底：{MEDIA_BASE}/libretro/{libretroPlatform}/{stem}/
        String stem = PathResolver.extractGameStem(game);
        if (isBlank(stem) || "unknown".equals(stem)) {
            return;
        }
        String sanitizedStem = sanitize(stem);
        Path libretroRoot = Paths.get(PathResolver.MEDIA_BASE, SOURCE_LIBRETRO);
        if (!Files.isDirectory(libretroRoot)) {
            return;
        }
        try (DirectoryStream<Path> platforms = Files.newDirectoryStream(libretroRoot)) {
            for (Path platformDir : platforms) {
                if (!Files.isDirectory(platformDir)) {
                    continue;
                }
                Path stemDir = findStemDir(platformDir, stem, sanitizedStem);
                if (stemDir != null) {
                    scanMediaDir(stemDir, candidates);
                }
            }
        } catch (IOException e) {
            logger.debug("扫描 libretro 缓存目录失败: err={}", e.getMessage());
        }
    }

    private Path findStemDir(Path platformDir, String stem, String sanitizedStem) {
        Path exact = platformDir.resolve(stem);
        if (Files.isDirectory(exact)) {
            return exact;
        }
        if (sanitizedStem != null && !sanitizedStem.equals(stem)) {
            Path san = platformDir.resolve(sanitizedStem);
            if (Files.isDirectory(san)) {
                return san;
            }
        }
        try (DirectoryStream<Path> children = Files.newDirectoryStream(platformDir)) {
            for (Path c : children) {
                if (!Files.isDirectory(c)) {
                    continue;
                }
                String n = c.getFileName().toString();
                if (n.equalsIgnoreCase(stem) || (sanitizedStem != null && n.equalsIgnoreCase(sanitizedStem))) {
                    return c;
                }
            }
        } catch (IOException ignore) {
            // 忽略
        }
        return null;
    }

    // ==================== 目录扫描工具 ====================

    /** 扫描目录内文件：{nomcourt}.{ext} → 候选（每类型取首个，非 ignorable） */
    private void scanMediaDir(Path dir, Map<MediaType, Path> candidates) {
        if (dir == null || !Files.isDirectory(dir)) {
            return;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path p : stream) {
                if (!Files.isRegularFile(p)) {
                    continue;
                }
                String name = p.getFileName().toString();
                if (name.startsWith(".") || name.toLowerCase(Locale.ROOT).endsWith(".tmp")) {
                    continue;
                }
                int dot = name.lastIndexOf('.');
                if (dot <= 0) {
                    continue;
                }
                String prefix = name.substring(0, dot);
                MediaType mt = resolveMediaType(prefix);
                if (mt == null || mt.isIgnorable()) {
                    continue;
                }
                candidates.putIfAbsent(mt, p);
            }
        } catch (IOException e) {
            logger.debug("扫描媒体目录失败: dir={}, err={}", dir, e.getMessage());
        }
    }

    private static MediaType resolveMediaType(String name) {
        if (isBlank(name)) {
            return null;
        }
        MediaType mt = MediaType.fromNomcourt(name);
        if (mt != null) {
            return mt;
        }
        mt = MediaType.fromNomcourtLenient(name);
        if (mt != null) {
            return mt;
        }
        String mapped = GameMediaLinker.mapMediaType(name);
        if (mapped != null) {
            mt = MediaType.fromNomcourt(mapped);
        }
        return mt;
    }

    private Integer resolvePlatformSystemId(Long platformId) {
        if (platformId == null) {
            return null;
        }
        Platform platform = platformService.getPlatformById(platformId);
        return platform != null ? platform.getSystemId() : null;
    }

    // ==================== R4：Libretro Thumbnails 导入 ====================

    /**
     * POST /api/media-cache/libretro/import：把 Libretro Thumbnails 包目录复制入缓存
     * （{MEDIA_BASE}/libretro/{libretroPlatform}/{stem}/{nomcourt}.{ext}）并登记 media_asset；
     * 不动 game 表媒体字段。
     *
     * @param path       Libretro 包目录（单平台目录 或 含多平台子目录的根目录）
     * @param platformId 可选：限定某平台（过滤不匹配目录 + 用平台锚点匹配身份）
     */
    public Map<String, Object> importLibretro(String path, Long platformId) {
        if (isBlank(path)) {
            throw new IllegalArgumentException("缺少 Libretro 缩略图目录 path");
        }
        Path root = Paths.get(path.trim());
        if (!Files.isDirectory(root)) {
            throw new IllegalArgumentException("目录不存在: " + path);
        }

        // 用户指定平台 → 平台锚点信息
        Integer userSystemId = null;
        if (platformId != null) {
            Platform platform = platformService.getPlatformById(platformId);
            if (platform == null) {
                throw new IllegalArgumentException("平台不存在: id=" + platformId);
            }
            userSystemId = platform.getSystemId();
        }

        // 平台目录识别：单平台目录 or 根目录（子目录为平台目录）
        List<Path> platformDirs = new ArrayList<>();
        if (isLibretroPlatformDir(root)) {
            platformDirs.add(root);
        } else {
            try (DirectoryStream<Path> children = Files.newDirectoryStream(root)) {
                for (Path c : children) {
                    if (!Files.isDirectory(c) || c.getFileName().toString().startsWith(".")) {
                        continue;
                    }
                    if (isLibretroPlatformDir(c)) {
                        platformDirs.add(c);
                    }
                }
            } catch (IOException e) {
                throw new IllegalArgumentException("读取目录失败: " + e.getMessage());
            }
        }
        if (platformDirs.isEmpty()) {
            throw new IllegalArgumentException(
                    "目录中未找到 Libretro Thumbnails 结构（Named_Boxarts / Named_Snaps / Named_Titles / Named_Logos）");
        }

        List<ScraperSystem> systems = null;
        int totalFiles = 0;
        int copied = 0;
        int skipped = 0;
        int indexed = 0;
        int matchedIdentity = 0;
        Map<String, Integer> byType = new LinkedHashMap<>();
        List<Map<String, Object>> platformSummaries = new ArrayList<>();
        List<String> errors = new ArrayList<>();

        for (Path platformDir : platformDirs) {
            String libretroPlatform = platformDir.getFileName().toString();
            if (systems == null) {
                systems = scraperSystemMapper.selectAll();
                if (systems == null) {
                    systems = List.of();
                }
            }
            Integer dirSystemId = resolveSystemId(libretroPlatform, systems);

            // 用户指定平台：目录可识别系统且与指定平台系统编号不一致 → 跳过该目录
            if (platformId != null && dirSystemId != null && userSystemId != null && userSystemId > 0
                    && !dirSystemId.equals(userSystemId)) {
                Map<String, Object> ps = new LinkedHashMap<>();
                ps.put("dir", platformDir.toString());
                ps.put("libretroPlatform", libretroPlatform);
                ps.put("systemId", dirSystemId);
                ps.put("skippedDir", true);
                ps.put("reason", "目录系统编号 " + dirSystemId + " 与指定平台系统编号 " + userSystemId + " 不一致");
                platformSummaries.add(ps);
                continue;
            }

            // 身份匹配锚点：用户指定平台优先（systemId 或 "p"+platformId）；否则用目录名推断的 systemId
            boolean anchorFromUser = platformId != null;
            String anchorKey;
            if (anchorFromUser) {
                anchorKey = userSystemId != null && userSystemId > 0
                        ? String.valueOf(userSystemId) : ("p" + platformId);
            } else {
                anchorKey = dirSystemId != null && dirSystemId > 0 ? String.valueOf(dirSystemId) : null;
            }

            int pFiles = 0;
            int pCopied = 0;
            int pSkipped = 0;
            int pMatched = 0;
            for (Map.Entry<String, String> typeEntry : LIBRETRO_TYPE_DIRS.entrySet()) {
                Path typeDir = findChildDirIgnoreCase(platformDir, typeEntry.getKey());
                if (typeDir == null) {
                    continue;
                }
                String nomcourt = typeEntry.getValue();
                try (DirectoryStream<Path> files = Files.newDirectoryStream(typeDir)) {
                    for (Path file : files) {
                        if (!Files.isRegularFile(file)) {
                            continue;
                        }
                        String fileName = file.getFileName().toString();
                        if (fileName.startsWith(".")) {
                            continue;
                        }
                        int dot = fileName.lastIndexOf('.');
                        if (dot <= 0) {
                            continue;
                        }
                        String stem = fileName.substring(0, dot);
                        String ext = fileName.substring(dot + 1);
                        if (ext.isEmpty() || ext.equalsIgnoreCase("tmp")) {
                            continue;
                        }

                        totalFiles++;
                        pFiles++;
                        byType.merge(nomcourt, 1, Integer::sum);

                        Path targetDir = Paths.get(PathResolver.MEDIA_BASE, SOURCE_LIBRETRO,
                                sanitize(libretroPlatform), sanitize(stem));
                        Path target = targetDir.resolve(nomcourt + "." + ext);
                        String dbPath = PathResolver.normalizeForDb(target);
                        if (Files.exists(target)) {
                            skipped++;
                            pSkipped++;
                        } else {
                            try {
                                Files.createDirectories(targetDir);
                                copyAtomically(file, target);
                                copied++;
                                pCopied++;
                            } catch (Exception e) {
                                errors.add(file.getFileName() + ": " + e.getMessage());
                                logger.warn("Libretro 导入复制失败: src={}, target={}, err={}",
                                        file, target, e.getMessage());
                                continue;
                            }
                        }

                        Long identityId = null;
                        try {
                            GameIdentity identity = matchIdentityByStem(stem, anchorKey, anchorFromUser);
                            identityId = identity != null ? identity.getId() : null;
                        } catch (Exception e) {
                            logger.debug("Libretro 导入匹配身份失败(忽略): stem={}, err={}", stem, e.getMessage());
                        }
                        mediaAssetService.indexFile(SOURCE_LIBRETRO, identityId, nomcourt, null, dbPath);
                        indexed++;
                        if (identityId != null) {
                            matchedIdentity++;
                            pMatched++;
                        }
                    }
                } catch (IOException e) {
                    errors.add(typeDir + ": " + e.getMessage());
                }
            }

            Map<String, Object> ps = new LinkedHashMap<>();
            ps.put("dir", platformDir.toString());
            ps.put("libretroPlatform", libretroPlatform);
            ps.put("systemId", dirSystemId);
            ps.put("files", pFiles);
            ps.put("copied", pCopied);
            ps.put("skipped", pSkipped);
            ps.put("matchedIdentity", pMatched);
            platformSummaries.add(ps);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("path", path);
        result.put("totalFiles", totalFiles);
        result.put("copied", copied);
        result.put("skipped", skipped);
        result.put("indexed", indexed);
        result.put("matchedIdentity", matchedIdentity);
        result.put("byType", byType);
        result.put("platforms", platformSummaries);
        result.put("errors", errors);
        return result;
    }

    /** 原子落盘：{target}.{uuid}.tmp → ATOMIC_MOVE；失败清 tmp */
    private static void copyAtomically(Path source, Path target) throws IOException {
        Path tmp = target.resolveSibling(target.getFileName().toString() + "." + UUID.randomUUID() + ".tmp");
        try {
            Files.copy(source, tmp, StandardCopyOption.REPLACE_EXISTING);
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            try {
                Files.deleteIfExists(tmp);
            } catch (IOException ignore) {
                // 忽略
            }
            throw e;
        }
    }

    // ==================== 身份匹配（Libretro stem → identity） ====================

    /**
     * 按 stem 匹配 identity：
     * <ol>
     *   <li>有锚点 → 精确查 "{anchor}:{stemLower}"；</li>
     *   <li>用户指定平台且未命中 → 不跨平台，返回 null；</li>
     *   <li>无锚点或目录名推断锚点未命中 → stem 后缀兜底，仅当命中身份唯一时采用。</li>
     * </ol>
     */
    private GameIdentity matchIdentityByStem(String stem, String anchorKey, boolean anchorFromUser) {
        if (isBlank(stem)) {
            return null;
        }
        String stemLower = stem.toLowerCase(Locale.ROOT);
        if (!isBlank(anchorKey)) {
            GameIdentity hit = gameIdentityService.findIdentityByKey(
                    IdentityKey.TYPE_STEM, anchorKey + ":" + stemLower);
            if (hit != null) {
                return hit;
            }
            if (anchorFromUser) {
                return null;
            }
        }
        List<IdentityKey> keys = gameIdentityService.findStemKeysBySuffix(stemLower);
        Set<Long> ids = new LinkedHashSet<>();
        for (IdentityKey k : keys) {
            if (k != null && k.getIdentityId() != null) {
                ids.add(k.getIdentityId());
            }
        }
        if (ids.size() == 1) {
            return gameIdentityService.findIdentityById(ids.iterator().next());
        }
        return null;
    }

    // ==================== Libretro 平台名 → 本地系统编号 ====================

    /**
     * 归一化匹配 Libretro 平台目录名 → scraper_system.systemId：
     * 全名强匹配唯一优先；否则按 " - " 拆段匹配唯一；多命中/无命中返回 null。
     */
    private Integer resolveSystemId(String libretroPlatform, List<ScraperSystem> systems) {
        if (isBlank(libretroPlatform) || systems == null || systems.isEmpty()) {
            return null;
        }
        String normFull = normalizePlatformName(libretroPlatform);
        if (normFull.isEmpty()) {
            return null;
        }

        // 1) 全名强匹配
        Set<Integer> strongHits = new LinkedHashSet<>();
        for (ScraperSystem sys : systems) {
            if (sys == null || sys.getSystemId() == null) {
                continue;
            }
            for (String candidate : systemAliases(sys)) {
                if (normalizePlatformName(candidate).equals(normFull)) {
                    strongHits.add(sys.getSystemId());
                    break;
                }
            }
        }
        if (strongHits.size() == 1) {
            return strongHits.iterator().next();
        }
        if (strongHits.size() > 1) {
            return null;
        }

        // 2) 段名匹配（"Nintendo - Game Boy Color" → ["nintendo", "game boy color"]）
        Set<String> segments = new LinkedHashSet<>();
        for (String part : libretroPlatform.split("\\s+-\\s+")) {
            String seg = normalizePlatformName(part);
            if (!seg.isEmpty()) {
                segments.add(seg);
            }
        }
        if (segments.isEmpty()) {
            return null;
        }
        Set<Integer> segHits = new LinkedHashSet<>();
        for (ScraperSystem sys : systems) {
            if (sys == null || sys.getSystemId() == null) {
                continue;
            }
            outer:
            for (String candidate : systemAliases(sys)) {
                String norm = normalizePlatformName(candidate);
                if (norm.isEmpty()) {
                    continue;
                }
                for (String seg : segments) {
                    if (norm.equals(seg)) {
                        segHits.add(sys.getSystemId());
                        break outer;
                    }
                }
            }
        }
        return segHits.size() == 1 ? segHits.iterator().next() : null;
    }

    private static List<String> systemAliases(ScraperSystem sys) {
        List<String> out = new ArrayList<>();
        addAlias(out, sys.getName());
        addAlias(out, sys.getNameEn());
        addAlias(out, sys.getNameFr());
        addAlias(out, sys.getNameJp());
        addAlias(out, sys.getNameCn());
        addAlias(out, sys.getNomEu());
        addAlias(out, sys.getNomLaunchbox());
        addSplitAliases(out, sys.getNomHyperspin());
        addAlias(out, sys.getNomRecalbox());
        addAlias(out, sys.getNomRetropie());
        addSplitAliases(out, sys.getNomsCommun());
        return out;
    }

    private static void addAlias(List<String> out, String v) {
        if (v != null && !v.isBlank()) {
            out.add(v.trim());
        }
    }

    private static void addSplitAliases(List<String> out, String v) {
        if (v == null || v.isBlank()) {
            return;
        }
        for (String part : v.split("[,;|/]")) {
            if (!part.isBlank()) {
                out.add(part.trim());
            }
        }
    }

    /** 归一化平台名：小写、非字母数字 → 空格、压缩空格、trim */
    private static String normalizePlatformName(String s) {
        if (s == null) {
            return "";
        }
        String lower = s.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                sb.append(c);
            } else {
                sb.append(' ');
            }
        }
        return sb.toString().trim().replaceAll("\\s+", " ");
    }

    // ==================== 目录结构工具 ====================

    private static boolean isLibretroPlatformDir(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return false;
        }
        for (String typeDirName : LIBRETRO_TYPE_DIRS.keySet()) {
            if (findChildDirIgnoreCase(dir, typeDirName) != null) {
                return true;
            }
        }
        return false;
    }

    private static Path findChildDirIgnoreCase(Path parent, String name) {
        Path exact = parent.resolve(name);
        if (Files.isDirectory(exact)) {
            return exact;
        }
        try (DirectoryStream<Path> children = Files.newDirectoryStream(parent)) {
            for (Path c : children) {
                if (Files.isDirectory(c) && c.getFileName().toString().equalsIgnoreCase(name)) {
                    return c;
                }
            }
        } catch (IOException ignore) {
            // 忽略
        }
        return null;
    }

    /** 目录名安全化：Windows 非法字符 → _，去尾部点/空格，防 .. */
    private static String sanitize(String name) {
        if (name == null) {
            return "unknown";
        }
        String s = name.trim();
        s = s.replaceAll("[<>:\"/\\\\|?*\\x00-\\x1F]", "_");
        while (s.endsWith(".") || s.endsWith(" ")) {
            s = s.substring(0, s.length() - 1);
        }
        if (s.isEmpty() || ".".equals(s) || "..".equals(s)) {
            return "unknown";
        }
        return s;
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}

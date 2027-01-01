package com.gamelist.agent;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gamelist.mapper.AgentMapper;
import com.gamelist.mapper.GameMapper;
import com.gamelist.mapper.PlatformMapper;
import com.gamelist.model.Game;
import com.gamelist.model.MediaType;
import com.gamelist.model.Platform;
import com.gamelist.model.WebPlayerSystem;
import com.gamelist.service.BiosService;
import com.gamelist.service.GameLaunchException;
import com.gamelist.service.LaunchVersionService;
import com.gamelist.service.WebPlayerCatalogService;
import com.gamelist.util.PathUtil;

/**
 * Agent 游戏服务只读数据层：元信息、平台目录、游戏分页/详情、版本文件清单、fileId 解析、BIOS 与媒体解析。
 * 契约见 {@code docs/agent-api-v1.md} 第 4 节。
 */
@Service
public class AgentLibraryService {

    private static final Logger logger = LoggerFactory.getLogger(AgentLibraryService.class);

    public static final String PROTOCOL = "v1";
    public static final String SERVER_NAME = "Frontend-Killer";
    private static final String MEDIA_URL_PREFIX = "/api/agent/v1/media/";
    private static final List<String> CAPABILITIES =
            List.of("platforms", "games", "gameFiles", "bios", "files", "media", "heartbeat", "control");
    /** 列表封面优先级（与契约 4.7 一致） */
    private static final String[] COVER_PRIORITY =
            { "box2d", "steamgrid", "image", "thumbnail", "ss", "box3D", "fanart", "wheel" };
    private static final String[] ICON_EXTENSIONS = { ".png", ".jpg", ".jpeg", ".webp", ".svg" };
    private static final int MAX_PAGE_SIZE = 200;
    private static final String DEFAULT_VERSION_LABEL = "默认格式";

    /** 游戏详情 media 键集合：image / thumbnail / manual 在前，其余为可下载 MediaType 的 Java 字段名 */
    private static final List<String> MEDIA_FIELDS = buildMediaFields();

    @Value("${app.version:2.1}")
    private String serverVersion;

    @Autowired
    private GameMapper gameMapper;

    @Autowired
    private PlatformMapper platformMapper;

    @Autowired
    private AgentMapper agentMapper;

    @Autowired
    private LaunchVersionService launchVersionService;

    @Autowired
    private BiosService biosService;

    @Autowired
    private WebPlayerCatalogService catalogService;

    @Autowired
    private ObjectMapper objectMapper;

    /** 解析后的可下载文件 */
    public record ResolvedFile(Path path, String fileName) {
    }

    private record DiscEntry(Path path, String fileName, String relativePath) {
    }

    // ==================== 元信息 ====================

    public Map<String, Object> serverInfo() {
        Map<String, Object> server = new LinkedHashMap<>();
        server.put("name", SERVER_NAME);
        server.put("version", serverVersion);
        return server;
    }

    public String getServerVersion() {
        return serverVersion;
    }

    /** GET /meta：能力协商与库版本指纹 */
    public Map<String, Object> buildMeta() {
        long platforms = agentMapper.countAllPlatforms();
        long games = agentMapper.countAllGames();
        Long maxGameId = agentMapper.maxGameId();
        long variants = agentMapper.countAllVariants();
        Long maxVariantId = agentMapper.maxVariantId();
        String revision = serverVersion + ":p" + platforms + ":g" + games + ":" + (maxGameId == null ? 0 : maxGameId)
                + ":v" + variants + ":" + (maxVariantId == null ? 0 : maxVariantId);
        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("platforms", platforms);
        counts.put("games", games);
        counts.put("variants", variants);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("success", true);
        meta.put("protocol", PROTOCOL);
        meta.put("server", serverInfo());
        meta.put("serviceEnabled", true);
        meta.put("capabilities", CAPABILITIES);
        meta.put("libraryRevision", revision);
        meta.put("counts", counts);
        meta.put("serverTime", System.currentTimeMillis());
        return meta;
    }

    // ==================== 平台 ====================

    /** GET /platforms：仅返回至少有一个游戏的平台 */
    public Map<String, Object> listPlatforms() {
        List<Platform> platforms = platformMapper.selectAllPlatforms();
        List<Map<String, Object>> items = new ArrayList<>();
        if (platforms != null) {
            for (Platform platform : platforms) {
                if (platform == null || platform.getId() == null) {
                    continue;
                }
                int gameCount = gameMapper.countGamesByPlatformId(platform.getId());
                if (gameCount <= 0) {
                    continue;
                }
                WebPlayerSystem system = resolveSystem(platform);
                boolean hasIcon = findPlatformIcon(platform) != null;
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", platform.getId());
                item.put("name", platform.getName());
                item.put("system", platform.getSystem());
                item.put("systemId", platform.getSystemId());
                item.put("systemKey", system != null ? system.getKey() : null);
                item.put("gameCount", gameCount);
                item.put("iconUrl", hasIcon ? "/api/agent/v1/platforms/" + platform.getId() + "/icon" : null);
                items.add(item);
            }
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("platforms", items);
        return resp;
    }

    /** 平台图标文件：data/scraper/system/{systemId}/wor/icon/icon.{ext} */
    public Path resolvePlatformIcon(long platformId) {
        Platform platform = platformMapper.selectPlatformById(platformId);
        if (platform == null) {
            throw new AgentApiException("PLATFORM_NOT_FOUND", 404, "平台不存在");
        }
        Path icon = findPlatformIcon(platform);
        if (icon == null) {
            throw new AgentApiException("NOT_FOUND", 404, "平台图标不存在");
        }
        return icon;
    }

    /** GET /platforms/{id}/bios：平台（机种）BIOS 需求与已安装情况 */
    public Map<String, Object> getPlatformBios(long platformId) {
        Platform platform = platformMapper.selectPlatformById(platformId);
        if (platform == null) {
            throw new AgentApiException("PLATFORM_NOT_FOUND", 404, "平台不存在");
        }
        WebPlayerSystem system = resolveSystem(platform);
        Map<String, Object> status = system != null ? biosService.getSystemStatus(system.getKey()) : null;
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("platformId", platformId);
        if (system == null || status == null) {
            resp.put("systemKey", system != null ? system.getKey() : null);
            resp.put("hasBiosTable", false);
            resp.put("biosRequiredSatisfied", true);
            resp.put("missingRequired", new ArrayList<>());
            resp.put("entries", new ArrayList<>());
            return resp;
        }
        List<Map<String, Object>> entries = new ArrayList<>();
        if (status.get("entries") instanceof List<?> rows) {
            for (Object row : rows) {
                if (!(row instanceof Map<?, ?> entry)) {
                    continue;
                }
                String file = str(entry.get("file"));
                boolean installed = Boolean.TRUE.equals(entry.get("installed"));
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("file", file);
                item.put("desc", entry.get("desc"));
                item.put("requirement", entry.get("requirement"));
                item.put("md5", entry.get("md5"));
                item.put("note", entry.get("note"));
                item.put("region", entry.get("region"));
                item.put("coreOnly", entry.get("coreOnly"));
                item.put("alias", entry.get("alias"));
                item.put("installed", installed);
                item.put("verification", entry.get("verification"));
                if (installed) {
                    item.put("sizeBytes", entry.get("size"));
                    item.put("fileMd5", entry.get("fileMd5"));
                    if (file != null && !file.isBlank()) {
                        item.put("fileId", encodeBiosFileId(system.getKey(), file));
                    }
                }
                entries.add(item);
            }
        }
        resp.put("systemKey", system.getKey());
        resp.put("hasBiosTable", Boolean.TRUE.equals(status.get("hasBiosTable")));
        resp.put("biosRequiredSatisfied", Boolean.TRUE.equals(status.get("biosRequiredSatisfied")));
        resp.put("missingRequired", status.get("missingRequired") != null ? status.get("missingRequired") : new ArrayList<>());
        resp.put("entries", entries);
        return resp;
    }

    // ==================== 游戏 ====================

    /** GET /games：分页游戏列表（pageSize 截断 1..200） */
    public Map<String, Object> listGames(Long platformId, String rawSearch, int page, int pageSize) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        String search = trimToNull(rawSearch);
        long total = agentMapper.countGames(platformId, search);
        long totalPages = total == 0 ? 0 : (total + safeSize - 1) / safeSize;
        List<Game> games = new ArrayList<>();
        long offsetLong = (long) (safePage - 1) * safeSize;
        if (total > 0 && offsetLong <= Integer.MAX_VALUE) {
            games = agentMapper.selectGamesPage(platformId, search, safeSize, (int) offsetLong);
        }
        Map<Long, Platform> platformCache = new HashMap<>();
        Map<Long, String> systemKeyCache = new HashMap<>();
        List<Map<String, Object>> items = new ArrayList<>();
        for (Game game : games) {
            Platform platform = findPlatform(game.getPlatformId(), platformCache);
            String systemKey = resolveSystemKey(platform, systemKeyCache);
            Path main = launchVersionService.resolveMainPath(game, platform);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", game.getId());
            item.put("name", game.getName());
            item.put("platformId", game.getPlatformId());
            item.put("platformName", platform != null ? platform.getName() : null);
            item.put("systemKey", systemKey);
            item.put("fileName", mainFileName(game, main));
            item.put("fileExists", main != null && Files.isRegularFile(main));
            item.put("coverUrl", resolveCoverUrl(game, platform));
            items.add(item);
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("page", safePage);
        resp.put("pageSize", safeSize);
        resp.put("total", total);
        resp.put("totalPages", totalPages);
        resp.put("games", items);
        return resp;
    }

    /** GET /games/{id}：游戏详情（含版本列表与实际存在的媒体） */
    public Map<String, Object> getGameDetail(Long gameId) {
        Game game = requireGame(gameId);
        Platform platform = findPlatformById(game.getPlatformId());
        WebPlayerSystem system = resolveSystem(platform);
        Path main = launchVersionService.resolveMainPath(game, platform);
        Map<String, Object> media = new LinkedHashMap<>();
        for (String field : MEDIA_FIELDS) {
            String value = getMediaFieldValue(game, field);
            if (value == null) {
                continue;
            }
            if (resolveMediaPath(game, platform, value) != null) {
                media.put(field, MEDIA_URL_PREFIX + gameId + "/" + field);
            }
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("id", game.getId());
        detail.put("gameId", game.getGameId());
        detail.put("name", game.getName());
        detail.put("translatedName", game.getTranslatedName());
        detail.put("desc", game.getDesc());
        detail.put("translatedDesc", game.getTranslatedDesc());
        detail.put("platformId", game.getPlatformId());
        detail.put("platformName", platform != null ? platform.getName() : null);
        detail.put("systemId", platform != null ? platform.getSystemId() : null);
        detail.put("systemKey", system != null ? system.getKey() : null);
        detail.put("developer", game.getDeveloper());
        detail.put("publisher", game.getPublisher());
        detail.put("genre", game.getGenre());
        detail.put("players", game.getPlayers());
        detail.put("rating", game.getRating());
        detail.put("releaseDate", game.getReleasedate());
        detail.put("fileName", mainFileName(game, main));
        detail.put("multiFile", Boolean.TRUE.equals(game.getMultiFile()));
        detail.put("versions", launchVersionService.listVersions(game, platform));
        detail.put("media", media);
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("game", detail);
        return resp;
    }

    /** GET /games/{id}/files：运行文件清单（主文件 + 默认格式多盘条目） */
    public Map<String, Object> getGameFiles(Long gameId, String rawVersion) {
        Game game = requireGame(gameId);
        Platform platform = findPlatformById(game.getPlatformId());
        String requested = launchVersionService.normalizeFormat(rawVersion);
        LaunchVersionService.ResolvedVersion resolved;
        try {
            resolved = launchVersionService.resolve(game, platform, requested);
        } catch (GameLaunchException e) {
            throw new AgentApiException(e.getCode(), e.getHttpStatus(), e.getMessage());
        }
        String version = resolved.getFormat();
        boolean defaultVersion = version.isEmpty();
        boolean multiFile = Boolean.TRUE.equals(game.getMultiFile());
        List<Map<String, Object>> files = new ArrayList<>();

        String mainRelative;
        if (defaultVersion && multiFile) {
            Path romRoot = resolveRomRoot(game, platform);
            mainRelative = romRoot != null ? relativeToRoot(romRoot, resolved.getPath()) : resolved.getFileName();
        } else {
            mainRelative = resolved.getFileName();
        }
        Map<String, Object> mainItem = new LinkedHashMap<>();
        mainItem.put("fileId", encodeGameFileId(gameId, version, 0));
        mainItem.put("role", "main");
        mainItem.put("fileName", resolved.getFileName());
        mainItem.put("relativePath", mainRelative);
        mainItem.put("sizeBytes", resolved.getSize());
        mainItem.put("modifiedAt", lastModifiedMillis(resolved.getPath()));
        mainItem.put("md5", defaultVersion ? blankToNull(game.getMd5()) : null);
        mainItem.put("crc32", defaultVersion ? blankToNull(game.getCrc32()) : null);
        files.add(mainItem);

        if (defaultVersion && multiFile) {
            List<DiscEntry> discs = resolveDiscEntries(game, platform, resolved.getPath());
            int index = 1;
            for (DiscEntry disc : discs) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("fileId", encodeGameFileId(gameId, version, index++));
                item.put("role", "disc");
                item.put("fileName", disc.fileName());
                item.put("relativePath", disc.relativePath());
                item.put("sizeBytes", fileSize(disc.path()));
                item.put("modifiedAt", lastModifiedMillis(disc.path()));
                item.put("md5", null);
                item.put("crc32", null);
                files.add(item);
            }
        }

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("gameId", gameId);
        resp.put("version", version);
        resp.put("versionLabel", resolved.getLabel() != null ? resolved.getLabel() : DEFAULT_VERSION_LABEL);
        resp.put("multiFile", multiFile);
        resp.put("files", files);
        return resp;
    }

    // ==================== 文件下载（ROM / 多盘 / BIOS） ====================

    /** 解析 fileId 为实际磁盘文件（不存在抛 FILE_NOT_FOUND / 版本类错误） */
    public ResolvedFile resolveFile(String fileId) {
        if (fileId == null || fileId.isBlank() || fileId.length() > 2048) {
            throw invalidFileId();
        }
        JsonNode node;
        try {
            byte[] decoded = Base64.getUrlDecoder().decode(fileId.trim());
            node = objectMapper.readTree(decoded);
        } catch (Exception e) {
            throw invalidFileId();
        }
        if (node == null || !node.isObject()) {
            throw invalidFileId();
        }
        String type = node.path("t").asText("");
        if ("g".equals(type)) {
            return resolveGameFile(node);
        }
        if ("b".equals(type)) {
            return resolveBiosFile(node);
        }
        throw invalidFileId();
    }

    /** 解析游戏媒体文件路径（mediaType 为详情 media 的键；不存在抛 MEDIA_NOT_FOUND） */
    public Path resolveGameMedia(long gameId, String mediaType) {
        Game game = requireGame(gameId);
        String canonical = canonicalMediaType(mediaType);
        if (canonical == null) {
            throw new AgentApiException("MEDIA_NOT_FOUND", 404, "媒体不存在");
        }
        Platform platform = findPlatformById(game.getPlatformId());
        Path path = resolveMediaPath(game, platform, getMediaFieldValue(game, canonical));
        if (path == null) {
            throw new AgentApiException("MEDIA_NOT_FOUND", 404, "媒体不存在");
        }
        return path;
    }

    // ==================== fileId 编解码 ====================

    public String encodeGameFileId(long gameId, String version, int index) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("t", "g");
        payload.put("g", gameId);
        payload.put("v", version == null ? "" : version);
        payload.put("i", index);
        return base64UrlJson(payload);
    }

    public String encodeBiosFileId(String systemKey, String file) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("t", "b");
        payload.put("s", systemKey);
        payload.put("f", file);
        return base64UrlJson(payload);
    }

    private String base64UrlJson(Map<String, Object> payload) {
        try {
            byte[] bytes = objectMapper.writeValueAsBytes(payload);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        } catch (Exception e) {
            throw new IllegalStateException("fileId 编码失败", e);
        }
    }

    private AgentApiException invalidFileId() {
        return new AgentApiException("INVALID_FILE_ID", 400, "无效的文件标识（fileId）");
    }

    private ResolvedFile resolveGameFile(JsonNode node) {
        long gameId = node.path("g").asLong(0L);
        String version = node.path("v").asText("");
        int index = node.path("i").asInt(0);
        if (gameId <= 0 || index < 0) {
            throw invalidFileId();
        }
        Game game = gameMapper.selectGameById(gameId);
        if (game == null) {
            throw new AgentApiException("FILE_NOT_FOUND", 404, "文件不存在（游戏已被删除）");
        }
        Platform platform = findPlatformById(game.getPlatformId());
        if (index == 0) {
            LaunchVersionService.ResolvedVersion resolved;
            try {
                resolved = launchVersionService.resolve(game, platform, version);
            } catch (GameLaunchException e) {
                String code = "GAME_FILE_MISSING".equals(e.getCode()) ? "FILE_NOT_FOUND" : e.getCode();
                throw new AgentApiException(code, e.getHttpStatus(), e.getMessage());
            }
            return new ResolvedFile(resolved.getPath(), resolved.getFileName());
        }
        if (!launchVersionService.normalizeFormat(version).isEmpty()) {
            throw new AgentApiException("FILE_NOT_FOUND", 404, "多盘条目仅默认格式提供");
        }
        Path main = launchVersionService.resolveMainPath(game, platform);
        List<DiscEntry> discs = resolveDiscEntries(game, platform, main);
        if (index > discs.size()) {
            throw new AgentApiException("FILE_NOT_FOUND", 404, "文件不存在");
        }
        DiscEntry disc = discs.get(index - 1);
        return new ResolvedFile(disc.path(), disc.fileName());
    }

    private ResolvedFile resolveBiosFile(JsonNode node) {
        String systemKey = node.path("s").asText("");
        String file = node.path("f").asText("");
        if (systemKey.isBlank() || file.isBlank()) {
            throw invalidFileId();
        }
        Map<String, Object> status = biosService.getSystemStatus(systemKey);
        if (status == null || status.get("biosDir") == null) {
            throw new AgentApiException("FILE_NOT_FOUND", 404, "BIOS 文件不存在");
        }
        String relative = null;
        if (status.get("entries") instanceof List<?> rows) {
            for (Object row : rows) {
                if (!(row instanceof Map<?, ?> entry)) {
                    continue;
                }
                Object entryFile = entry.get("file");
                Object path = entry.get("path");
                if (file.equals(entryFile) && path != null && !String.valueOf(path).isBlank()) {
                    relative = String.valueOf(path);
                    break;
                }
            }
        }
        if (relative == null) {
            throw new AgentApiException("FILE_NOT_FOUND", 404, "BIOS 文件不存在");
        }
        Path baseDir = Paths.get(String.valueOf(status.get("biosDir"))).toAbsolutePath().normalize();
        Path target = baseDir.resolve(relative).normalize();
        if (!target.startsWith(baseDir) || !Files.isRegularFile(target)) {
            throw new AgentApiException("FILE_NOT_FOUND", 404, "BIOS 文件不存在");
        }
        return new ResolvedFile(target, file);
    }

    // ==================== 多盘条目 / 路径解析 ====================

    /**
     * 解析多盘条目：multiFileContent 每行一个相对 romRoot 的路径；跳过空行/# 注释、缺失文件与主文件本身。
     * 与 {@code getGameFiles} 及 {@code resolveFile} 共用，保证 fileId 中 index 一致。
     */
    private List<DiscEntry> resolveDiscEntries(Game game, Platform platform, Path mainPath) {
        List<DiscEntry> result = new ArrayList<>();
        if (game == null || !Boolean.TRUE.equals(game.getMultiFile())) {
            return result;
        }
        String content = game.getMultiFileContent();
        if (content == null || content.isBlank()) {
            return result;
        }
        Path romRoot = resolveRomRoot(game, platform);
        if (romRoot == null) {
            return result;
        }
        Path normalizedMain = mainPath != null ? mainPath.toAbsolutePath().normalize() : null;
        boolean mainSkipped = false;
        for (String line : content.split("\\r?\\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) {
                continue;
            }
            if (t.startsWith("./") || t.startsWith(".\\")) {
                t = t.substring(2);
            }
            t = t.replace('\\', '/');
            Path resolved;
            try {
                Path raw = Paths.get(t);
                resolved = (raw.isAbsolute() ? raw : romRoot.resolve(t)).normalize();
            } catch (Exception e) {
                logger.debug("多盘条目路径非法: gameId={}, entry={}", game.getId(), t);
                continue;
            }
            if (!resolved.startsWith(romRoot)) {
                continue;
            }
            if (!Files.isRegularFile(resolved)) {
                continue;
            }
            if (!mainSkipped && normalizedMain != null && resolved.toAbsolutePath().normalize().equals(normalizedMain)) {
                mainSkipped = true;
                continue;
            }
            String fileName = resolved.getFileName() != null ? resolved.getFileName().toString() : t;
            result.add(new DiscEntry(resolved, fileName, t));
        }
        return result;
    }

    /** 平台 ROM 根目录：game.platformPath → absolutePath 首行父目录 → platform.folderPath */
    private Path resolveRomRoot(Game game, Platform platform) {
        String platformPath = game.getPlatformPath();
        if (platformPath != null && !platformPath.isBlank()) {
            try {
                return Paths.get(platformPath.trim()).toAbsolutePath().normalize();
            } catch (Exception ignored) {
                // fallthrough
            }
        }
        String absolutePath = game.getAbsolutePath();
        if (absolutePath != null && !absolutePath.isBlank()) {
            String first = absolutePath.split("\\r?\\n")[0].trim();
            if (!first.isEmpty()) {
                try {
                    Path parent = Paths.get(first).toAbsolutePath().getParent();
                    if (parent != null) {
                        return parent.normalize();
                    }
                } catch (Exception ignored) {
                    // fallthrough
                }
            }
        }
        if (platform != null && platform.getFolderPath() != null && !platform.getFolderPath().isBlank()) {
            try {
                return Paths.get(platform.getFolderPath().trim()).toAbsolutePath().normalize();
            } catch (Exception ignored) {
                // fallthrough
            }
        }
        return null;
    }

    private String relativeToRoot(Path root, Path path) {
        if (path == null) {
            return null;
        }
        try {
            Path abs = path.toAbsolutePath().normalize();
            if (abs.startsWith(root)) {
                String rel = root.relativize(abs).toString().replace('\\', '/');
                if (!rel.isEmpty()) {
                    return rel;
                }
            }
        } catch (Exception ignored) {
            // fallthrough
        }
        return path.getFileName() != null ? path.getFileName().toString() : path.toString();
    }

    /**
     * 解析媒体路径（与 MediaController.resolveMediaPath 同口径）：
     * 绝对路径 → 工作目录相对路径 → game.platformPath → platform.folderPath；外链/空值返回 null。
     */
    private Path resolveMediaPath(Game game, Platform platform, String rawValue) {
        if (rawValue == null) {
            return null;
        }
        String clean = rawValue.trim().replace("\\", "/");
        if (clean.startsWith("./")) {
            clean = clean.substring(2);
        }
        if (clean.isEmpty() || clean.startsWith("http://") || clean.startsWith("https://")) {
            return null;
        }
        try {
            Path abs = Paths.get(clean);
            if (abs.isAbsolute() && Files.isRegularFile(abs)) {
                return abs;
            }
        } catch (Exception ignored) {
            // fallthrough
        }
        try {
            Path workDir = Paths.get(clean).toAbsolutePath().normalize();
            if (Files.isRegularFile(workDir)) {
                return workDir;
            }
        } catch (Exception ignored) {
            // fallthrough
        }
        String platformPath = game != null ? game.getPlatformPath() : null;
        if (platformPath != null && !platformPath.isBlank()) {
            try {
                Path p = Paths.get(platformPath.trim(), clean).normalize();
                if (Files.isRegularFile(p)) {
                    return p;
                }
            } catch (Exception ignored) {
                // fallthrough
            }
        }
        if (platform != null && platform.getFolderPath() != null && !platform.getFolderPath().isBlank()) {
            try {
                Path p = Paths.get(platform.getFolderPath().trim(), clean).normalize();
                if (Files.isRegularFile(p)) {
                    return p;
                }
            } catch (Exception ignored) {
                // fallthrough
            }
        }
        return null;
    }

    private String resolveCoverUrl(Game game, Platform platform) {
        if (game == null || game.getId() == null) {
            return null;
        }
        for (String field : COVER_PRIORITY) {
            String value = getMediaFieldValue(game, field);
            if (value == null) {
                continue;
            }
            if (resolveMediaPath(game, platform, value) != null) {
                return MEDIA_URL_PREFIX + game.getId() + "/" + field;
            }
        }
        return null;
    }

    private static List<String> buildMediaFields() {
        List<String> fields = new ArrayList<>();
        fields.add("image");
        fields.add("thumbnail");
        fields.add("manual");
        for (MediaType mt : MediaType.getDownloadableTypes()) {
            String f = mt.getJavaField();
            if ("manuel".equals(f)) {
                continue; // 与 manual 同值的兼容字段，统一用 manual
            }
            if (!fields.contains(f)) {
                fields.add(f);
            }
        }
        return fields;
    }

    private String canonicalMediaType(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        if (value.isEmpty()) {
            return null;
        }
        if ("manuel".equalsIgnoreCase(value)) {
            return "manual";
        }
        for (String field : MEDIA_FIELDS) {
            if (field.equalsIgnoreCase(value)) {
                return field;
            }
        }
        return null;
    }

    private String getMediaFieldValue(Game game, String field) {
        if (game == null || field == null) {
            return null;
        }
        try {
            Object value;
            switch (field) {
                case "image":
                    value = game.getImage();
                    break;
                case "thumbnail":
                    value = game.getThumbnail();
                    break;
                case "manual":
                    value = game.getManual();
                    if (value == null || value.toString().trim().isEmpty()) {
                        value = game.getManuel();
                    }
                    break;
                default:
                    MediaType mt = MediaType.fromJavaField(field);
                    if (mt == null) {
                        return null;
                    }
                    Method getter = findMediaGetter(mt);
                    if (getter == null) {
                        return null;
                    }
                    value = getter.invoke(game);
                    break;
            }
            if (value == null) {
                return null;
            }
            String s = value.toString().trim();
            return s.isEmpty() ? null : s;
        } catch (Exception e) {
            return null;
        }
    }

    private Method findMediaGetter(MediaType mt) {
        String name = mt.getGetterName();
        try {
            return Game.class.getMethod(name);
        } catch (NoSuchMethodException ignored) {
            // 兼容 getBox3d 命名
        }
        try {
            String alt = name.replace("getBox3D", "getBox3d");
            if (!alt.equals(name)) {
                return Game.class.getMethod(alt);
            }
        } catch (NoSuchMethodException ignored) {
            // ignore
        }
        return null;
    }

    // ==================== 通用辅助 ====================

    private Game requireGame(Long gameId) {
        Game game = gameId == null ? null : gameMapper.selectGameById(gameId);
        if (game == null) {
            throw new AgentApiException("GAME_NOT_FOUND", 404, "游戏不存在");
        }
        return game;
    }

    private Platform findPlatformById(Long platformId) {
        return platformId == null ? null : platformMapper.selectPlatformById(platformId);
    }

    private Platform findPlatform(Long platformId, Map<Long, Platform> cache) {
        if (platformId == null) {
            return null;
        }
        if (cache.containsKey(platformId)) {
            return cache.get(platformId);
        }
        Platform platform = platformMapper.selectPlatformById(platformId);
        cache.put(platformId, platform);
        return platform;
    }

    private WebPlayerSystem resolveSystem(Platform platform) {
        if (platform == null || platform.getSystemId() == null) {
            return null;
        }
        return catalogService.findByFkSystemId(platform.getSystemId());
    }

    private String resolveSystemKey(Platform platform, Map<Long, String> cache) {
        if (platform == null || platform.getId() == null) {
            return null;
        }
        if (cache.containsKey(platform.getId())) {
            return cache.get(platform.getId());
        }
        WebPlayerSystem system = resolveSystem(platform);
        String key = system != null ? system.getKey() : null;
        cache.put(platform.getId(), key);
        return key;
    }

    private Path findPlatformIcon(Platform platform) {
        if (platform == null || platform.getSystemId() == null) {
            return null;
        }
        String base = PathUtil.getDataPath() + "/scraper/system/" + platform.getSystemId() + "/wor/icon/icon";
        for (String ext : ICON_EXTENSIONS) {
            Path candidate = Paths.get(base + ext);
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private String mainFileName(Game game, Path main) {
        if (main != null) {
            return main.getFileName() != null ? main.getFileName().toString() : main.toString();
        }
        String path = game.getPath();
        if (path != null && !path.isBlank()) {
            String first = path.split("\\r?\\n")[0].trim();
            int hash = first.indexOf('#');
            if (hash >= 0) {
                first = first.substring(0, hash);
            }
            int slash = Math.max(first.lastIndexOf('/'), first.lastIndexOf('\\'));
            String name = slash >= 0 ? first.substring(slash + 1) : first;
            if (!name.isEmpty()) {
                return name;
            }
        }
        return null;
    }

    private static long lastModifiedMillis(Path path) {
        try {
            return Files.getLastModifiedTime(path).toMillis();
        } catch (IOException e) {
            return 0L;
        }
    }

    private static Long fileSize(Path path) {
        try {
            return Files.size(path);
        } catch (IOException e) {
            return null;
        }
    }

    private static String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String t = value.trim();
        return t.isEmpty() ? null : t;
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String t = value.trim();
        return t.isEmpty() ? null : t;
    }
}

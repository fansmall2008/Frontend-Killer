package com.gamelist.service.impl;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriUtils;

import com.gamelist.mapper.GameMapper;
import com.gamelist.mapper.GameWebPlayerMapper;
import com.gamelist.mapper.PlatformMapper;
import com.gamelist.mapper.PlatformWebPlayerMapper;
import com.gamelist.mapper.SystemWebPlayerMapper;
import com.gamelist.model.Game;
import com.gamelist.model.GameWebPlayer;
import com.gamelist.model.Platform;
import com.gamelist.model.PlatformWebPlayer;
import com.gamelist.model.SystemWebPlayer;
import com.gamelist.model.WebPlayerBiosGroup;
import com.gamelist.model.WebPlayerBiosProfile;
import com.gamelist.model.WebPlayerSystem;
import com.gamelist.model.WebPlayerSystemSettings;
import com.gamelist.service.BiosService;
import com.gamelist.service.GameLaunchException;
import com.gamelist.service.GameLaunchService;
import com.gamelist.service.LaunchVersionService;
import com.gamelist.service.WebPlayerCatalogService;
import com.gamelist.service.WebPlayerCoreService;

/**
 * 游戏模式启动服务实现：校验平台启用 / 核心已安装 / ROM 文件存在 / 必需 BIOS 已满足，
 * 组装播放页所需的启动参数。
 */
@Service
public class GameLaunchServiceImpl implements GameLaunchService {

    private static final String BIOS_MODE_MANUAL = "manual";
    private static final String RUNTIME_PATH = "/emulatorjs/";
    /** genesis_plus_gx 的 EmulatorJS 构建 ROM 上限（core/loadrom.h MAXROMSIZE） */
    private static final long GENESIS_PLUS_GX_MAX_ROM_SIZE = 10485760L;

    @Autowired
    private GameMapper gameMapper;

    @Autowired
    private PlatformMapper platformMapper;

    @Autowired
    private PlatformWebPlayerMapper platformWebPlayerMapper;

    @Autowired
    private SystemWebPlayerMapper systemWebPlayerMapper;

    @Autowired
    private GameWebPlayerMapper gameWebPlayerMapper;

    @Autowired
    private WebPlayerCatalogService catalogService;

    @Autowired
    private WebPlayerCoreService coreService;

    @Autowired
    private BiosService biosService;

    @Autowired
    private LaunchVersionService launchVersionService;

    @Override
    public Map<String, Object> buildLaunch(Long gameId) {
        return buildLaunch(gameId, false, null);
    }

    @Override
    public Map<String, Object> buildLaunch(Long gameId, boolean force) {
        return buildLaunch(gameId, force, null);
    }

    @Override
    public Map<String, Object> buildLaunch(Long gameId, boolean force, String format) {
        if (gameId == null) {
            throw new GameLaunchException("GAME_NOT_FOUND", 404, "游戏不存在");
        }
        Game game = gameMapper.selectGameById(gameId);
        if (game == null) {
            throw new GameLaunchException("GAME_NOT_FOUND", 404, "游戏不存在: " + gameId);
        }
        Platform platform = resolvePlatform(game);
        if (platform == null) {
            throw new GameLaunchException("PLATFORM_NOT_FOUND", 404, "游戏未关联有效平台");
        }
        WebPlayerSystem system = catalogService.findByFkSystemId(platform.getSystemId());
        if (system == null) {
            throw new GameLaunchException("UNSUPPORTED_SYSTEM", 400,
                    "该平台对应的机种未被 EmulatorJS 支持（刮削系统 ID=" + platform.getSystemId() + "）");
        }
        PlatformWebPlayer config = platformWebPlayerMapper.selectByPlatformId(platform.getId());
        if (config == null || !Boolean.TRUE.equals(config.getEnabled())) {
            throw new GameLaunchException("PLATFORM_DISABLED", 400,
                    "平台「" + platform.getName() + "」尚未在游戏模式中启用，请先在「选择平台」中启用");
        }
        // 三级设置解析：游戏设置 > 平台设置 > 系统设置 > 内置默认
        SystemWebPlayer systemConfig = systemWebPlayerMapper.selectBySystemKey(system.getKey());
        GameWebPlayer gameConfig = gameWebPlayerMapper.selectByGameId(game.getId());
        WebPlayerSettingsResolver.EffectiveSettings eff = WebPlayerSettingsResolver.resolve(
                system, systemConfig, config, gameConfig);

        String core = eff.core;
        if (core == null) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("forceUnavailable", true);
            throw new GameLaunchException("CORE_MISSING", 400, "该机种未配置可用的运行核心", details);
        }
        if (!force && !coreService.isInstalled(core)) {
            throw new GameLaunchException("CORE_MISSING", 400,
                    "运行核心 " + core + " 尚未安装，请先在系统设置、平台设置或游戏设置中导入核心文件（data/webplayer/cores）");
        }
        LaunchVersionService.ResolvedVersion version;
        try {
            version = launchVersionService.resolve(game, platform, format);
        } catch (GameLaunchException e) {
            if ("VERSION_NOT_FOUND".equals(e.getCode()) || "VERSION_UNAVAILABLE".equals(e.getCode())) {
                Map<String, Object> details = new LinkedHashMap<>();
                if (e.getDetails() != null) {
                    details.putAll(e.getDetails());
                }
                details.put("versionFormat", launchVersionService.normalizeFormat(format));
                details.put("versions", launchVersionService.listVersions(game, platform));
                throw new GameLaunchException(e.getCode(), e.getHttpStatus(), e.getMessage(), details);
            }
            throw e;
        }
        Path romFile = version.getPath();
        String fileName = version.getFileName();
        long romSize;
        long romLastModified;
        try {
            romSize = version.getSize();
            romLastModified = Files.getLastModifiedTime(romFile).toMillis();
        } catch (Exception e) {
            romSize = -1L;
            romLastModified = -1L;
        }

        // genesis_plus_gx 的 EmulatorJS 构建 ROM 上限为 10MB（MAXROMSIZE=10485760），超限 ROM 会被核心拒绝加载；
        // PicoDrive 无此上限且超过 4MB 自动使用 SSF2 mapper，检测到超限（如 ★阿斯特堡的恶魔）时自动切换并提示
        String coreSwitchWarning = null;
        if ("genesis_plus_gx".equalsIgnoreCase(core) && isGenesisCartridgeSystem(system.getKey())) {
            long payloadSize = detectRomPayloadSize(romFile, romSize);
            if (payloadSize > GENESIS_PLUS_GX_MAX_ROM_SIZE
                    && system.getCores() != null && system.getCores().contains("picodrive")
                    && coreService.isInstalled("picodrive")) {
                core = "picodrive";
                coreSwitchWarning = String.format(Locale.ROOT,
                        "ROM 解压后约 %.1f MB，超过 genesis_plus_gx 核心的 10 MB 上限，已自动切换为 picodrive 核心运行",
                        payloadSize / 1048576.0);
            }
        }
        // 强制运行：本地未安装核心时跳过校验（force=true），由 EmulatorJS 运行时自行尝试从官方 CDN 获取核心
        boolean forcedCore = !coreService.isInstalled(core);
        // 街机选择 MAME 系核心时 EJS_core 必须为 mame（arcade 机种不识别 MAME 核心）
        WebPlayerSystem effectiveSystem = catalogService.resolveCoreSystem(system, core);

        // BIOS 必选性校验：仅当必需 BIOS 未满足时拦截（可选/条件 BIOS 与 MD5 不一致仅作警告）
        Map<String, Object> biosStatus = biosService.getSystemStatus(effectiveSystem.getKey());
        if (biosStatus != null && Boolean.FALSE.equals(biosStatus.get("biosRequiredSatisfied"))) {
            List<String> missing = new ArrayList<>();
            if (biosStatus.get("missingRequired") instanceof List) {
                for (Object row : (List<?>) biosStatus.get("missingRequired")) {
                    if (row instanceof Map) {
                        Object file = ((Map<?, ?>) row).get("file");
                        if (file != null) {
                            missing.add(String.valueOf(file));
                        }
                    }
                }
            }
            String message = missing.isEmpty()
                    ? "缺少必需 BIOS，请先在系统设置、平台设置或游戏设置中导入 BIOS 文件"
                    : "缺少必需 BIOS: " + String.join(", ", missing);
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("missingBiosFiles", missing);
            details.put("biosDir", biosStatus.get("biosDir"));
            throw new GameLaunchException("BIOS_REQUIRED_MISSING", 400, message, details);
        }

        List<Map<String, Object>> warnings = new ArrayList<>();
        if (forcedCore) {
            Map<String, Object> warning = new LinkedHashMap<>();
            warning.put("code", "CORE_CDN_FALLBACK");
            warning.put("message", "本地未安装核心 " + core
                    + "，已强制运行：EmulatorJS 将尝试从官方 CDN（cdn.emulatorjs.org）在线获取核心，需要能访问外网；若获取失败，请到系统设置「导入核心（Core）」导入本地核心文件");
            warnings.add(warning);
        }
        if (coreSwitchWarning != null) {
            Map<String, Object> warning = new LinkedHashMap<>();
            warning.put("code", "CORE_AUTO_SWITCHED");
            warning.put("message", coreSwitchWarning);
            warnings.add(warning);
        }
        if (biosStatus != null && biosStatus.get("warnings") instanceof List) {
            for (Object warning : (List<?>) biosStatus.get("warnings")) {
                if (warning instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> typed = (Map<String, Object>) warning;
                    warnings.add(typed);
                }
            }
        }
        warnings.addAll(eff.warnings);

        String biosMode = eff.biosMode;
        List<String> savedBiosFiles = eff.biosFiles;
        // 三级合并后的生效核心选项（内置 defaultOptions ← 系统 ← 平台 ← 游戏）
        Map<String, Object> options = new LinkedHashMap<>(eff.options);
        List<String> biosFiles;
        WebPlayerSystemSettings systemSettings = effectiveSystem.getSettings();
        boolean biosApplicable = WebPlayerBiosSchemaSupport.isBiosApplicableToCore(effectiveSystem, core);
        if (systemSettings != null && systemSettings.hasBiosGroups()) {
            if (!biosApplicable) {
                // 当前核心不使用 BIOS（如 NDS 的 desmume 核心），跳过 schema 校验与 BIOS 注入
                biosFiles = new ArrayList<>();
            } else {
                // 机种差异化 schema：按分组选择/校验 BIOS（one 组任一满足，all 组全部满足，profile 组按机型档案），只注入实际选中的文件
                Map<String, Map<String, Object>> entryMap = WebPlayerBiosSchemaSupport.entriesByFile(biosStatus);
                List<String> candidate = BIOS_MODE_MANUAL.equals(biosMode)
                        ? savedBiosFiles
                        : WebPlayerBiosSchemaSupport.resolveAutoSelection(effectiveSystem, entryMap, core, options);
                List<WebPlayerBiosGroup> missingGroups = WebPlayerBiosSchemaSupport.findUnsatisfiedRequiredGroups(
                        effectiveSystem, candidate, entryMap, core, options);
                if (!missingGroups.isEmpty()) {
                    WebPlayerBiosGroup group = missingGroups.get(0);
                    String title = group.getTitle() != null ? group.getTitle() : group.getId();
                    List<String> groupItems;
                    String message;
                    if (WebPlayerBiosSchemaSupport.isProfileGroup(group)) {
                        WebPlayerBiosProfile profile = WebPlayerBiosSchemaSupport.resolveActiveProfile(group, options);
                        String profileTitle = profile != null && profile.getTitle() != null
                                ? " · " + profile.getTitle() : "";
                        List<String> missingItems = WebPlayerBiosSchemaSupport.missingRequiredItems(
                                group, candidate, effectiveSystem, entryMap, core, options);
                        groupItems = missingItems.isEmpty()
                                ? WebPlayerBiosSchemaSupport.activeActionItems(group, options) : missingItems;
                        message = "缺少必选 BIOS「" + title + profileTitle + "」所需的文件"
                                + (groupItems.isEmpty() ? "" : "：" + String.join(", ", groupItems))
                                + "；请先在系统设置、平台设置或游戏设置中安装并勾选所选机型所需的全部 BIOS";
                    } else {
                        groupItems = group.getItems() == null
                                ? new ArrayList<>() : new ArrayList<>(group.getItems());
                        message = "缺少必选 BIOS「" + title + "」：请先在系统设置、平台设置或游戏设置中选择或上传组内任一个 BIOS 文件"
                                + (groupItems.isEmpty() ? "" : "（如 " + groupItems.get(0) + "）");
                    }
                    Map<String, Object> details = new LinkedHashMap<>();
                    details.put("missingBiosFiles", groupItems);
                    details.put("biosGroupId", group.getId());
                    if (biosStatus != null) {
                        details.put("biosDir", biosStatus.get("biosDir"));
                    }
                    throw new GameLaunchException("BIOS_REQUIRED_MISSING", 400, message, details);
                }
                biosFiles = WebPlayerBiosSchemaSupport.filterAvailable(effectiveSystem, candidate, entryMap, core);
            }
        } else {
            biosFiles = BIOS_MODE_MANUAL.equals(biosMode)
                    ? savedBiosFiles
                    : computeAvailableBiosFiles(effectiveSystem, biosStatus, core);
        }
        String biosUrl = buildBiosUrl(effectiveSystem, biosStatus, biosFiles);
        String displayMode = eff.displayMode;
        // 机型档案组：确保透传当前生效机型声明的核心选项（如 melonds_console_mode=DS / DSi）
        if (systemSettings != null && systemSettings.hasBiosGroups()) {
            for (WebPlayerBiosGroup group : systemSettings.getBiosGroups()) {
                if (group == null || !WebPlayerBiosSchemaSupport.isProfileGroup(group)) {
                    continue;
                }
                WebPlayerBiosProfile activeProfile = WebPlayerBiosSchemaSupport.resolveActiveProfile(group, options);
                if (activeProfile != null && activeProfile.getOptions() != null) {
                    options.putAll(activeProfile.getOptions());
                }
            }
        }

        String displayName = game.getTranslatedName() != null && !game.getTranslatedName().isBlank()
                ? game.getTranslatedName() : game.getName();
        String romUrl = "/api/gamemode/rom/" + game.getId() + "/"
                + UriUtils.encodePathSegment(fileName, StandardCharsets.UTF_8);
        if (!version.isDefault()) {
            romUrl = romUrl + "?format=" + UriUtils.encodeQueryParam(version.getFormat(), StandardCharsets.UTF_8);
        }
        List<Map<String, Object>> versions = launchVersionService.listVersions(game, platform);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("gameId", game.getId());
        result.put("gameName", displayName);
        result.put("platformId", platform.getId());
        result.put("platformName", platform.getName());
        result.put("systemKey", effectiveSystem.getKey());
        result.put("systemName", effectiveSystem.getName());
        result.put("core", core);
        result.put("coreForced", forcedCore);
        result.put("romFileName", fileName);
        result.put("romUrl", romUrl);
        result.put("romSize", romSize);
        // ROM 版本标识：供前端拼接到 romUrl 查询串，规避 EmulatorJS 仅按 content-length 复用旧缓存
        result.put("romVersion", romSize + "-" + romLastModified);
        result.put("runtimePath", RUNTIME_PATH);
        result.put("displayMode", displayMode);
        result.put("biosMode", biosMode);
        result.put("biosFiles", biosFiles);
        result.put("biosUrl", biosUrl);
        result.put("options", options);
        result.put("warnings", warnings);
        result.put("versionFormat", version.getFormat());
        result.put("versionLabel", version.getLabel());
        result.put("versions", versions);
        return result;
    }

    @Override
    public RomFile resolveRom(Long gameId) {
        return resolveRom(gameId, null);
    }

    @Override
    public RomFile resolveRom(Long gameId, String format) {
        if (gameId == null) {
            throw new GameLaunchException("GAME_NOT_FOUND", 404, "游戏不存在");
        }
        Game game = gameMapper.selectGameById(gameId);
        if (game == null) {
            throw new GameLaunchException("GAME_NOT_FOUND", 404, "游戏不存在: " + gameId);
        }
        Platform platform = resolvePlatform(game);
        LaunchVersionService.ResolvedVersion version = launchVersionService.resolve(game, platform, format);
        return new RomFile(version.getPath(), version.getFileName(), version.getSize());
    }

    // ==================== 内部辅助 ====================

    /** 与 ExportOrchestrator.resolveSourcePath 相同口径：优先 absolutePath，否则 folderPath + path */
    private Platform resolvePlatform(Game game) {
        if (game.getPlatformId() == null) {
            return null;
        }
        return platformMapper.selectPlatformById(game.getPlatformId());
    }

    /** genesis_plus_gx 以卡带方式加载 ROM 的 Sega 机种（CD 镜像经 cdd_load 加载，不受 MAXROMSIZE 限制） */
    private boolean isGenesisCartridgeSystem(String systemKey) {
        return "segaMD".equalsIgnoreCase(systemKey)
                || "segaMS".equalsIgnoreCase(systemKey)
                || "segaGG".equalsIgnoreCase(systemKey);
    }

    /** 估算交给模拟器的实际 ROM 体积：ZIP 包取包内最大条目未压缩大小，其余按文件本身大小 */
    private long detectRomPayloadSize(Path romFile, long fileSize) {
        if (fileSize <= 0) {
            return 0L;
        }
        if (romFile.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip")) {
            // 中文 Windows 打包的 ZIP 条目名可能是 GBK（未置 UTF-8 标志），JDK 默认 UTF-8 会拒绝解析，需回退 GBK
            long maxEntry = readZipMaxEntrySize(romFile, StandardCharsets.UTF_8);
            if (maxEntry <= 0) {
                maxEntry = readZipMaxEntrySize(romFile, Charset.forName("GBK"));
            }
            if (maxEntry > 0) {
                return maxEntry;
            }
        }
        return fileSize;
    }

    private long readZipMaxEntrySize(Path romFile, Charset charset) {
        try (ZipFile zip = new ZipFile(romFile.toFile(), charset)) {
            long maxEntry = 0L;
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry != null && !entry.isDirectory() && entry.getSize() > maxEntry) {
                    maxEntry = entry.getSize();
                }
            }
            return maxEntry;
        } catch (Exception ignored) {
            return 0L;
        }
    }

    private List<String> computeAvailableBiosFiles(WebPlayerSystem system, Map<String, Object> biosStatus,
            String effectiveCore) {
        List<String> files = new ArrayList<>();
        if (biosStatus == null) {
            return files;
        }
        String systemCoreOnly = system.getBiosCoreOnly();
        if (systemCoreOnly != null && !systemCoreOnly.equalsIgnoreCase(effectiveCore)) {
            return files;
        }
        Object entries = biosStatus.get("entries");
        if (!(entries instanceof List)) {
            return files;
        }
        for (Object row : (List<?>) entries) {
            if (!(row instanceof Map)) {
                continue;
            }
            Map<?, ?> entry = (Map<?, ?>) row;
            Object coreOnly = entry.get("coreOnly");
            if (coreOnly != null && !String.valueOf(coreOnly).equalsIgnoreCase(effectiveCore)) {
                continue;
            }
            if (Boolean.TRUE.equals(entry.get("satisfied"))) {
                String file = String.valueOf(entry.get("file"));
                if (!files.contains(file)) {
                    files.add(file);
                }
            }
        }
        return files;
    }

    /**
     * 组装供 EmulatorJS（EJS_biosUrl）下载的 BIOS 地址：
     * 单文件直接指向 /bios/{相对路径}；自定义文件名（注入别名 injectName 与文件名不同）时
     * 指向 /api/gamemode/bios/inject/{systemKey}/{injectName}?source={文件名}，使 URL 末段为核心可识别的规范名；
     * 多文件指向后端实时打包的 ZIP 流（EJS_biosUrl 只接受单个 URL，ZIP 会在浏览器端解压写入虚拟文件系统）。
     * 无已安装的可用文件时返回 null。
     */
    private String buildBiosUrl(WebPlayerSystem system, Map<String, Object> biosStatus, List<String> biosFiles) {
        if (system == null || biosFiles == null || biosFiles.isEmpty() || biosStatus == null) {
            return null;
        }
        Map<String, String> fileToPath = new LinkedHashMap<>();
        Map<String, String> fileToMd5 = new LinkedHashMap<>();
        Map<String, String> fileToInjectName = new LinkedHashMap<>();
        if (biosStatus.get("entries") instanceof List) {
            for (Object row : (List<?>) biosStatus.get("entries")) {
                if (!(row instanceof Map)) {
                    continue;
                }
                Map<?, ?> entry = (Map<?, ?>) row;
                Object file = entry.get("file");
                Object path = entry.get("path");
                if (file == null || path == null || String.valueOf(path).isBlank()) {
                    continue;
                }
                String key = String.valueOf(file);
                fileToPath.put(key, String.valueOf(path));
                // 版本号优先用实际文件 MD5（替换自定义文件后可失效缓存），其次官方 MD5
                Object fileMd5 = entry.get("fileMd5");
                Object md5 = fileMd5 != null ? fileMd5 : entry.get("md5");
                if (md5 != null) {
                    fileToMd5.put(key, String.valueOf(md5));
                }
                Object injectName = entry.get("injectName");
                if (injectName != null && !String.valueOf(injectName).isBlank()) {
                    fileToInjectName.put(key, String.valueOf(injectName));
                }
            }
        }
        List<String> resolved = new ArrayList<>();
        List<String> versions = new ArrayList<>();
        for (String file : biosFiles) {
            if (file != null && fileToPath.containsKey(file) && !resolved.contains(file)) {
                resolved.add(file);
                String md5 = fileToMd5.get(file);
                versions.add(file + ":" + (md5 != null ? md5 : ""));
            }
        }
        if (resolved.isEmpty()) {
            return null;
        }
        String version = Integer.toUnsignedString(String.join("|", versions).hashCode(), 36);
        if (resolved.size() == 1) {
            String file = resolved.get(0);
            String relativePath = fileToPath.get(file);
            String baseName = relativePath;
            int slash = baseName.lastIndexOf('/');
            if (slash >= 0) {
                baseName = baseName.substring(slash + 1);
            }
            String injectName = fileToInjectName.get(file);
            if (injectName != null && !injectName.isBlank() && !injectName.equals(baseName)) {
                return "/api/gamemode/bios/inject/"
                        + UriUtils.encodePathSegment(system.getKey(), StandardCharsets.UTF_8) + "/"
                        + UriUtils.encodePathSegment(injectName, StandardCharsets.UTF_8)
                        + "?source=" + UriUtils.encodeQueryParam(file, StandardCharsets.UTF_8)
                        + "&v=" + version;
            }
            StringBuilder url = new StringBuilder("/bios/");
            boolean first = true;
            for (String segment : relativePath.split("/")) {
                if (segment.isEmpty()) {
                    continue;
                }
                if (!first) {
                    url.append('/');
                }
                url.append(UriUtils.encodePathSegment(segment, StandardCharsets.UTF_8));
                first = false;
            }
            url.append("?v=").append(version);
            return url.toString();
        }
        return "/api/gamemode/bios/bundle?systemKey=" + UriUtils.encodeQueryParam(system.getKey(), StandardCharsets.UTF_8)
                + "&files=" + UriUtils.encodeQueryParam(String.join(",", resolved), StandardCharsets.UTF_8)
                + "&v=" + version;
    }
}

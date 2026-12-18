package com.gamelist.service.impl;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import com.gamelist.model.WebPlayerBiosEntry;
import com.gamelist.model.WebPlayerBiosGroup;
import com.gamelist.model.WebPlayerBiosProfile;
import com.gamelist.model.WebPlayerCoreOption;
import com.gamelist.model.WebPlayerSystem;
import com.gamelist.model.WebPlayerSystemSettings;
import com.gamelist.service.BiosService;
import com.gamelist.service.GameModeFolderService;
import com.gamelist.service.GameModeSettingsService;
import com.gamelist.service.WebPlayerCatalogService;
import com.gamelist.service.WebPlayerCoreService;

@Service
public class GameModeSettingsServiceImpl implements GameModeSettingsService {

    private static final Logger logger = LoggerFactory.getLogger(GameModeSettingsServiceImpl.class);

    private static final String BIOS_MODE_AUTO = "auto";
    private static final String BIOS_MODE_MANUAL = "manual";
    private static final String DISPLAY_FULLSCREEN = "fullscreen";
    private static final String DISPLAY_WINDOW = "window";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private PlatformMapper platformMapper;

    @Autowired
    private PlatformWebPlayerMapper platformWebPlayerMapper;

    @Autowired
    private SystemWebPlayerMapper systemWebPlayerMapper;

    @Autowired
    private GameWebPlayerMapper gameWebPlayerMapper;

    @Autowired
    private GameMapper gameMapper;

    @Autowired
    private WebPlayerCatalogService catalogService;

    @Autowired
    private BiosService biosService;

    @Autowired
    private WebPlayerCoreService coreService;

    @Autowired
    private GameModeFolderService folderService;

    @Override
    public List<Map<String, Object>> listPlatforms() {
        Map<String, Map<String, Object>> statusByKey = collectBiosStatusByKey();
        Map<Long, PlatformWebPlayer> configById = new LinkedHashMap<>();
        for (PlatformWebPlayer config : platformWebPlayerMapper.selectAll()) {
            if (config.getPlatformId() != null) {
                configById.put(config.getPlatformId(), config);
            }
        }
        Map<String, SystemWebPlayer> systemConfigByKey = loadSystemConfigs();
        Map<Long, Long> folderByPlatform = folderService.platformFolderMap();

        List<Map<String, Object>> result = new ArrayList<>();
        List<Platform> platforms = platformMapper.selectAllPlatforms();
        if (platforms != null) {
            for (Platform platform : platforms) {
                WebPlayerSystem system = catalogService.findByFkSystemId(platform.getSystemId());
                // 仅展示已绑定 EmulatorJS 支持机种的平台，未绑定/不支持的平台不显示
                if (system == null) {
                    continue;
                }
                Map<String, Object> biosStatus = statusByKey.get(system.getKey());
                result.add(buildPlatformItem(platform, configById.get(platform.getId()),
                        systemConfigByKey.get(system.getKey()), system, biosStatus,
                        folderByPlatform.get(platform.getId())));
            }
        }
        return result;
    }

    @Override
    public Map<String, Object> getPlatformSettings(Long platformId) {
        if (platformId == null) {
            return null;
        }
        Platform platform = platformMapper.selectPlatformById(platformId);
        if (platform == null) {
            return null;
        }
        WebPlayerSystem system = catalogService.findByFkSystemId(platform.getSystemId());
        PlatformWebPlayer config = platformWebPlayerMapper.selectByPlatformId(platformId);
        SystemWebPlayer systemConfig = system == null ? null : systemWebPlayerMapper.selectBySystemKey(system.getKey());
        Map<String, Object> biosStatus = system == null ? null : biosService.getSystemStatus(system.getKey());
        return buildPlatformItem(platform, config, systemConfig, system, biosStatus, folderService.folderIdOf(platformId));
    }

    /** 一次性取回全部机种的 BIOS 状态，按 systemKey 建立索引 */
    private Map<String, Map<String, Object>> collectBiosStatusByKey() {
        Map<String, Map<String, Object>> statusByKey = new LinkedHashMap<>();
        if (biosService == null) {
            return statusByKey;
        }
        Object systemsStatus = biosService.getStatus().get("systems");
        if (systemsStatus instanceof List) {
            for (Object row : (List<?>) systemsStatus) {
                if (row instanceof Map) {
                    Map<?, ?> map = (Map<?, ?>) row;
                    Object key = map.get("key");
                    if (key != null) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> typed = (Map<String, Object>) map;
                        statusByKey.put(String.valueOf(key), typed);
                    }
                }
            }
        }
        return statusByKey;
    }

    /** 一次性取回全部系统级配置，按 systemKey 建立索引 */
    private Map<String, SystemWebPlayer> loadSystemConfigs() {
        Map<String, SystemWebPlayer> configByKey = new LinkedHashMap<>();
        for (SystemWebPlayer config : systemWebPlayerMapper.selectAll()) {
            if (config.getSystemKey() != null) {
                configByKey.put(config.getSystemKey(), config);
            }
        }
        return configByKey;
    }

    @Override
    public Map<String, Object> savePlatformSettings(Long platformId, Map<String, Object> body) {
        if (platformId == null) {
            return null;
        }
        Platform platform = platformMapper.selectPlatformById(platformId);
        if (platform == null) {
            return null;
        }
        WebPlayerSystem system = catalogService.findByFkSystemId(platform.getSystemId());
        if (system == null) {
            throw new IllegalArgumentException("该平台未匹配到 EmulatorJS 支持的机种（scraper system_id="
                    + platform.getSystemId() + "）");
        }
        PlatformWebPlayer existing = platformWebPlayerMapper.selectByPlatformId(platformId);
        SystemWebPlayer systemConfig = systemWebPlayerMapper.selectBySystemKey(system.getKey());
        Map<String, Object> request = body == null ? Collections.emptyMap() : body;

        boolean enabled = existing != null && Boolean.TRUE.equals(existing.getEnabled());
        if (request.containsKey("enabled")) {
            enabled = parseBoolean(request.get("enabled"), "enabled");
        }
        ScopeValues values = resolveScopeValues(request, system, existing == null ? null
                : ownOf(existing.getCore(), existing.getDisplayMode(), existing.getBiosMode(),
                        existing.getBiosFiles(), existing.getOptions()));
        // 平台层校验：合并 内置默认 ← 系统层 ← 平台层（待保存值）
        validateScopeValues(system, values, WebPlayerSettingsResolver.mergeOptions(system,
                systemConfig == null ? null : systemConfig.getOptions(), values.optionsJson, null));

        if (!values.hasOverrides() && !enabled) {
            if (existing != null) {
                platformWebPlayerMapper.deleteByPlatformId(platformId);
            }
        } else {
            PlatformWebPlayer row = new PlatformWebPlayer();
            row.setPlatformId(platformId);
            row.setEnabled(enabled);
            row.setCore(values.core);
            row.setBiosMode(values.biosMode);
            row.setBiosFiles(values.biosFilesJson);
            row.setDisplayMode(values.displayMode);
            row.setOptions(values.optionsJson);
            platformWebPlayerMapper.upsert(row);
        }

        logger.info("平台网页游戏设置已保存: platformId={}, enabled={}, core={}, biosMode={}, displayMode={}",
                platformId, enabled, values.core, values.biosMode, values.displayMode);
        return getPlatformSettings(platformId);
    }

    @Override
    public Map<String, Object> resetPlatformSettings(Long platformId) {
        if (platformId == null) {
            return null;
        }
        Platform platform = platformMapper.selectPlatformById(platformId);
        if (platform == null) {
            return null;
        }
        PlatformWebPlayer existing = platformWebPlayerMapper.selectByPlatformId(platformId);
        if (existing != null) {
            if (Boolean.TRUE.equals(existing.getEnabled())) {
                // 重置平台设置只清空覆盖字段（恢复继承上级），保留启用状态与所属目录
                PlatformWebPlayer row = new PlatformWebPlayer();
                row.setPlatformId(platformId);
                row.setEnabled(true);
                platformWebPlayerMapper.upsert(row);
            } else {
                platformWebPlayerMapper.deleteByPlatformId(platformId);
            }
        }
        logger.info("平台网页游戏设置已重置为继承上级: platformId={}", platformId);
        return getPlatformSettings(platformId);
    }

    // ==================== 系统级设置 ====================

    @Override
    public List<Map<String, Object>> listSystems() {
        Map<String, Map<String, Object>> statusByKey = collectBiosStatusByKey();
        Map<String, SystemWebPlayer> configByKey = loadSystemConfigs();
        Map<String, List<String>> platformNamesBySystem = collectPlatformNamesBySystem();
        List<Map<String, Object>> result = new ArrayList<>();
        for (WebPlayerSystem system : catalogService.getSystems()) {
            if (system == null || system.getKey() == null) {
                continue;
            }
            List<String> platformNames = platformNamesBySystem.getOrDefault(system.getKey(), new ArrayList<>());
            result.add(buildSystemItem(system, configByKey.get(system.getKey()),
                    statusByKey.get(system.getKey()), platformNames));
        }
        return result;
    }

    @Override
    public Map<String, Object> getSystemSettings(String systemKey) {
        WebPlayerSystem system = systemKey == null ? null : catalogService.findByKey(systemKey);
        if (system == null) {
            return null;
        }
        SystemWebPlayer config = systemWebPlayerMapper.selectBySystemKey(system.getKey());
        Map<String, Object> biosStatus = biosService.getSystemStatus(system.getKey());
        return buildSystemItem(system, config, biosStatus, platformNamesOf(system.getKey()));
    }

    @Override
    public Map<String, Object> saveSystemSettings(String systemKey, Map<String, Object> body) {
        WebPlayerSystem system = systemKey == null ? null : catalogService.findByKey(systemKey);
        if (system == null) {
            return null;
        }
        SystemWebPlayer existing = systemWebPlayerMapper.selectBySystemKey(system.getKey());
        Map<String, Object> request = body == null ? Collections.emptyMap() : body;
        ScopeValues values = resolveScopeValues(request, system, existing == null ? null
                : ownOf(existing.getCore(), existing.getDisplayMode(), existing.getBiosMode(),
                        existing.getBiosFiles(), existing.getOptions()));
        // 系统层校验：合并 内置默认 ← 系统层（待保存值）
        validateScopeValues(system, values, WebPlayerSettingsResolver.mergeOptions(system, values.optionsJson, null, null));
        if (!values.hasOverrides()) {
            if (existing != null) {
                systemWebPlayerMapper.deleteBySystemKey(system.getKey());
            }
        } else {
            SystemWebPlayer row = new SystemWebPlayer();
            row.setSystemKey(system.getKey());
            row.setCore(values.core);
            row.setBiosMode(values.biosMode);
            row.setBiosFiles(values.biosFilesJson);
            row.setDisplayMode(values.displayMode);
            row.setOptions(values.optionsJson);
            systemWebPlayerMapper.upsert(row);
        }
        logger.info("系统网页游戏设置已保存: systemKey={}, core={}, biosMode={}, displayMode={}",
                system.getKey(), values.core, values.biosMode, values.displayMode);
        return getSystemSettings(system.getKey());
    }

    @Override
    public Map<String, Object> resetSystemSettings(String systemKey) {
        WebPlayerSystem system = systemKey == null ? null : catalogService.findByKey(systemKey);
        if (system == null) {
            return null;
        }
        systemWebPlayerMapper.deleteBySystemKey(system.getKey());
        logger.info("系统网页游戏设置已重置为内置默认: systemKey={}", system.getKey());
        return getSystemSettings(system.getKey());
    }

    /** 按机种聚合已绑定平台名称（用于系统设置列表展示平台使用情况） */
    private Map<String, List<String>> collectPlatformNamesBySystem() {
        Map<String, List<String>> result = new LinkedHashMap<>();
        List<Platform> platforms = platformMapper.selectAllPlatforms();
        if (platforms == null) {
            return result;
        }
        for (Platform platform : platforms) {
            WebPlayerSystem system = catalogService.findByFkSystemId(platform.getSystemId());
            if (system == null || system.getKey() == null) {
                continue;
            }
            result.computeIfAbsent(system.getKey(), k -> new ArrayList<>()).add(platform.getName());
        }
        return result;
    }

    private List<String> platformNamesOf(String systemKey) {
        List<String> names = new ArrayList<>();
        if (systemKey == null) {
            return names;
        }
        List<Platform> platforms = platformMapper.selectAllPlatforms();
        if (platforms == null) {
            return names;
        }
        for (Platform platform : platforms) {
            WebPlayerSystem system = catalogService.findByFkSystemId(platform.getSystemId());
            if (system != null && systemKey.equals(system.getKey())) {
                names.add(platform.getName());
            }
        }
        return names;
    }

    // ==================== 游戏级设置 ====================

    @Override
    public Map<String, Object> getGameSettings(Long gameId) {
        if (gameId == null) {
            return null;
        }
        Game game = gameMapper.selectGameById(gameId);
        if (game == null) {
            return null;
        }
        Platform platform = game.getPlatformId() == null ? null : platformMapper.selectPlatformById(game.getPlatformId());
        WebPlayerSystem system = platform == null ? null : catalogService.findByFkSystemId(platform.getSystemId());
        if (platform == null || system == null) {
            return buildUnsupportedGameItem(game, platform);
        }
        GameWebPlayer gameConfig = gameWebPlayerMapper.selectByGameId(gameId);
        PlatformWebPlayer platformConfig = platformWebPlayerMapper.selectByPlatformId(platform.getId());
        SystemWebPlayer systemConfig = systemWebPlayerMapper.selectBySystemKey(system.getKey());
        Map<String, Object> biosStatus = biosService.getSystemStatus(system.getKey());
        return buildGameItem(game, platform, system, gameConfig, platformConfig, systemConfig, biosStatus);
    }

    @Override
    public Map<String, Object> saveGameSettings(Long gameId, Map<String, Object> body) {
        if (gameId == null) {
            return null;
        }
        Game game = gameMapper.selectGameById(gameId);
        if (game == null) {
            return null;
        }
        Platform platform = game.getPlatformId() == null ? null : platformMapper.selectPlatformById(game.getPlatformId());
        if (platform == null) {
            throw new IllegalArgumentException("游戏未关联有效平台");
        }
        WebPlayerSystem system = catalogService.findByFkSystemId(platform.getSystemId());
        if (system == null) {
            throw new IllegalArgumentException("该平台未匹配到 EmulatorJS 支持的机种（scraper system_id="
                    + platform.getSystemId() + "）");
        }
        GameWebPlayer existing = gameWebPlayerMapper.selectByGameId(gameId);
        PlatformWebPlayer platformConfig = platformWebPlayerMapper.selectByPlatformId(platform.getId());
        SystemWebPlayer systemConfig = systemWebPlayerMapper.selectBySystemKey(system.getKey());
        Map<String, Object> request = body == null ? Collections.emptyMap() : body;
        ScopeValues values = resolveScopeValues(request, system, existing == null ? null
                : ownOf(existing.getCore(), existing.getDisplayMode(), existing.getBiosMode(),
                        existing.getBiosFiles(), existing.getOptions()));
        // 游戏层校验：合并 内置默认 ← 系统层 ← 平台层 ← 游戏层（待保存值）
        validateScopeValues(system, values, WebPlayerSettingsResolver.mergeOptions(system,
                systemConfig == null ? null : systemConfig.getOptions(),
                platformConfig == null ? null : platformConfig.getOptions(),
                values.optionsJson));
        if (!values.hasOverrides()) {
            if (existing != null) {
                gameWebPlayerMapper.deleteByGameId(gameId);
            }
        } else {
            GameWebPlayer row = new GameWebPlayer();
            row.setGameId(gameId);
            row.setCore(values.core);
            row.setBiosMode(values.biosMode);
            row.setBiosFiles(values.biosFilesJson);
            row.setDisplayMode(values.displayMode);
            row.setOptions(values.optionsJson);
            gameWebPlayerMapper.upsert(row);
        }
        logger.info("游戏网页游戏设置已保存: gameId={}, core={}, biosMode={}, displayMode={}",
                gameId, values.core, values.biosMode, values.displayMode);
        return getGameSettings(gameId);
    }

    @Override
    public Map<String, Object> resetGameSettings(Long gameId) {
        if (gameId == null) {
            return null;
        }
        Game game = gameMapper.selectGameById(gameId);
        if (game == null) {
            return null;
        }
        gameWebPlayerMapper.deleteByGameId(gameId);
        logger.info("游戏网页游戏设置已重置为继承平台: gameId={}", gameId);
        return getGameSettings(gameId);
    }

    @Override
    public List<Long> listGameOverrideIds(Long platformId) {
        if (platformId == null) {
            List<Long> ids = new ArrayList<>();
            for (GameWebPlayer row : gameWebPlayerMapper.selectAll()) {
                if (row.getGameId() != null && WebPlayerSettingsResolver.hasOverrides(row.getCore(),
                        row.getDisplayMode(), row.getBiosMode(), row.getBiosFiles(), row.getOptions())) {
                    ids.add(row.getGameId());
                }
            }
            return ids;
        }
        return gameWebPlayerMapper.selectGameIdsByPlatformId(platformId);
    }

    private Map<String, Object> buildUnsupportedGameItem(Game game, Platform platform) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("scope", WebPlayerSettingsResolver.SCOPE_GAME);
        item.put("gameId", game.getId());
        item.put("gameName", displayNameOf(game));
        item.put("platformId", platform == null ? game.getPlatformId() : platform.getId());
        item.put("platformName", platform == null ? null : platform.getName());
        item.put("supported", false);
        item.put("saved", false);
        item.put("hasOverrides", false);
        List<Map<String, Object>> warnings = new ArrayList<>();
        warnings.add(warning("UNSUPPORTED_SYSTEM", "该游戏所属平台未绑定刮削系统或对应机种未被 EmulatorJS 支持"));
        item.put("warnings", warnings);
        return item;
    }

    // ==================== 单层设置解析与校验（三层共用） ====================

    /** 单层设置的保存值（null / 空表示继承上级） */
    private static final class ScopeValues {
        String core;
        String displayMode;
        String biosMode;
        String biosFilesJson;
        String optionsJson;

        boolean hasOverrides() {
            return WebPlayerSettingsResolver.hasOverrides(core, displayMode, biosMode, biosFilesJson, optionsJson);
        }
    }

    private ScopeValues ownOf(String core, String displayMode, String biosMode, String biosFiles, String options) {
        ScopeValues values = new ScopeValues();
        values.core = trimToNull(core);
        values.displayMode = trimToNull(displayMode);
        values.biosMode = trimToNull(biosMode);
        values.biosFilesJson = trimToNull(biosFiles);
        values.optionsJson = trimToNull(options);
        return values;
    }

    /** 按请求体解析单层设置：缺省字段保留原值；null 或空串清除覆盖（继承上级） */
    private ScopeValues resolveScopeValues(Map<String, Object> request, WebPlayerSystem system, ScopeValues existing) {
        ScopeValues values = new ScopeValues();
        if (existing != null) {
            values.core = existing.core;
            values.displayMode = existing.displayMode;
            values.biosMode = existing.biosMode;
            values.biosFilesJson = existing.biosFilesJson;
            values.optionsJson = existing.optionsJson;
        }
        if (request.containsKey("core")) {
            String core = trimToNull(asString(request.get("core"), "core"));
            if (core != null && !system.getCores().contains(core)) {
                throw new IllegalArgumentException("核心不受支持: " + core
                        + "（可选: " + String.join(", ", system.getCores()) + "）");
            }
            values.core = core;
        }
        if (request.containsKey("displayMode")) {
            String displayMode = trimToNull(asString(request.get("displayMode"), "displayMode"));
            if (displayMode != null && !isDisplayMode(displayMode)) {
                throw new IllegalArgumentException("displayMode 仅支持 fullscreen / window");
            }
            values.displayMode = displayMode;
        }
        if (request.containsKey("biosMode")) {
            String biosMode = trimToNull(asString(request.get("biosMode"), "biosMode"));
            if (biosMode != null && !isBiosMode(biosMode)) {
                throw new IllegalArgumentException("biosMode 仅支持 auto / manual");
            }
            values.biosMode = biosMode;
        }
        List<String> requestedFiles = request.containsKey("biosFiles")
                ? parseBiosFilesInput(request.get("biosFiles"))
                : parseStringList(values.biosFilesJson);
        // BIOS 模式与文件成对继承：仅当本层显式选择 manual 时才保存文件列表
        if (BIOS_MODE_MANUAL.equals(values.biosMode)) {
            values.biosFilesJson = requestedFiles.isEmpty() ? null : writeJson(requestedFiles);
        } else {
            values.biosFilesJson = null;
        }
        if (request.containsKey("options")) {
            values.optionsJson = normalizeOptions(request.get("options"));
        }
        return values;
    }

    /** 校验单层待保存设置：BIOS 文件归属/已安装/分组校验 + 核心选项取值校验（在合并后的生效选项上） */
    private void validateScopeValues(WebPlayerSystem system, ScopeValues values, Map<String, Object> effectiveOptions) {
        WebPlayerSystemSettings systemSettings = system.getSettings();
        boolean schemaSystem = systemSettings != null && systemSettings.hasBiosGroups();
        Map<String, Map<String, Object>> schemaEntries = schemaSystem
                ? WebPlayerBiosSchemaSupport.entriesByFile(biosService.getSystemStatus(system.getKey())) : null;
        if (BIOS_MODE_MANUAL.equals(values.biosMode)) {
            List<String> requestedFiles = parseStringList(values.biosFilesJson);
            List<String> normalizedFiles = validateBiosFiles(system, requestedFiles, schemaEntries);
            // schema 机种允许可选分组在下拉框选择「不使用」（biosMode=manual 且列表为空），必选分组由 validateSchemaSelection 校验
            if (normalizedFiles.isEmpty() && !schemaSystem) {
                throw new IllegalArgumentException("biosMode=manual 时至少需要选择一个已安装的 BIOS 文件");
            }
            values.biosFilesJson = normalizedFiles.isEmpty() ? null : writeJson(normalizedFiles);
            validateSchemaSelection(system, normalizedFiles, schemaEntries, effectiveOptions);
        } else {
            values.biosFilesJson = null;
        }
        validateCoreOptions(systemSettings, effectiveOptions);
    }

    // ==================== 构建返回结构 ====================

    private Map<String, Object> buildPlatformItem(Platform platform, PlatformWebPlayer config,
            SystemWebPlayer systemConfig, WebPlayerSystem system, Map<String, Object> biosStatus, Long folderId) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("scope", WebPlayerSettingsResolver.SCOPE_PLATFORM);
        item.put("platformId", platform.getId());
        item.put("platformName", platform.getName());
        item.put("scraperSystemId", platform.getSystemId());
        item.put("supported", system != null);
        item.put("folderId", folderId);
        if (system == null) {
            item.put("enabled", false);
            item.put("saved", false);
            item.put("hasOverrides", false);
            List<Map<String, Object>> warnings = new ArrayList<>();
            warnings.add(warning("UNSUPPORTED_SYSTEM", "该平台未绑定刮削系统或对应机种未被 EmulatorJS 支持"));
            item.put("warnings", warnings);
            return item;
        }
        boolean saved = config != null;
        item.put("enabled", saved && Boolean.TRUE.equals(config.getEnabled()));

        WebPlayerSettingsResolver.EffectiveSettings eff = WebPlayerSettingsResolver.resolve(system, systemConfig, config, null);
        // 继承视图 = 去掉本层后的生效值（系统层 + 内置默认）
        WebPlayerSettingsResolver.EffectiveSettings inherited = WebPlayerSettingsResolver.resolve(system, systemConfig, null, null);
        Map<String, Object> own = WebPlayerSettingsResolver.ownView(
                config == null ? null : config.getCore(),
                config == null ? null : config.getDisplayMode(),
                config == null ? null : config.getBiosMode(),
                config == null ? null : config.getBiosFiles(),
                config == null ? null : config.getOptions());
        boolean hasOverrides = config != null && WebPlayerSettingsResolver.hasOverrides(
                config.getCore(), config.getDisplayMode(), config.getBiosMode(),
                config.getBiosFiles(), config.getOptions());
        applyScopeCommon(item, system, biosStatus, saved, hasOverrides, own, inherited, eff,
                config == null ? null : config.getUpdatedAt());
        return item;
    }

    private Map<String, Object> buildSystemItem(WebPlayerSystem system, SystemWebPlayer config,
            Map<String, Object> biosStatus, List<String> platformNames) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("scope", WebPlayerSettingsResolver.SCOPE_SYSTEM);
        item.put("systemKey", system.getKey());
        item.put("platformCount", platformNames == null ? 0 : platformNames.size());
        item.put("platformNames", platformNames == null ? new ArrayList<>() : platformNames);
        boolean saved = config != null;
        WebPlayerSettingsResolver.EffectiveSettings eff = WebPlayerSettingsResolver.resolve(system, config, null, null);
        // 继承视图 = 内置默认
        WebPlayerSettingsResolver.EffectiveSettings inherited = WebPlayerSettingsResolver.resolve(system, null, null, null);
        Map<String, Object> own = WebPlayerSettingsResolver.ownView(
                config == null ? null : config.getCore(),
                config == null ? null : config.getDisplayMode(),
                config == null ? null : config.getBiosMode(),
                config == null ? null : config.getBiosFiles(),
                config == null ? null : config.getOptions());
        boolean hasOverrides = config != null && WebPlayerSettingsResolver.hasOverrides(
                config.getCore(), config.getDisplayMode(), config.getBiosMode(),
                config.getBiosFiles(), config.getOptions());
        applyScopeCommon(item, system, biosStatus, saved, hasOverrides, own, inherited, eff,
                config == null ? null : config.getUpdatedAt());
        return item;
    }

    private Map<String, Object> buildGameItem(Game game, Platform platform, WebPlayerSystem system,
            GameWebPlayer gameConfig, PlatformWebPlayer platformConfig, SystemWebPlayer systemConfig,
            Map<String, Object> biosStatus) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("scope", WebPlayerSettingsResolver.SCOPE_GAME);
        item.put("gameId", game.getId());
        item.put("gameName", displayNameOf(game));
        item.put("platformId", platform.getId());
        item.put("platformName", platform.getName());
        item.put("supported", true);
        boolean saved = gameConfig != null;
        WebPlayerSettingsResolver.EffectiveSettings eff = WebPlayerSettingsResolver.resolve(
                system, systemConfig, platformConfig, gameConfig);
        // 继承视图 = 去掉游戏层后的生效值（平台层 + 系统层 + 内置默认）
        WebPlayerSettingsResolver.EffectiveSettings inherited = WebPlayerSettingsResolver.resolve(
                system, systemConfig, platformConfig, null);
        Map<String, Object> own = WebPlayerSettingsResolver.ownView(
                gameConfig == null ? null : gameConfig.getCore(),
                gameConfig == null ? null : gameConfig.getDisplayMode(),
                gameConfig == null ? null : gameConfig.getBiosMode(),
                gameConfig == null ? null : gameConfig.getBiosFiles(),
                gameConfig == null ? null : gameConfig.getOptions());
        boolean hasOverrides = gameConfig != null && WebPlayerSettingsResolver.hasOverrides(
                gameConfig.getCore(), gameConfig.getDisplayMode(), gameConfig.getBiosMode(),
                gameConfig.getBiosFiles(), gameConfig.getOptions());
        applyScopeCommon(item, system, biosStatus, saved, hasOverrides, own, inherited, eff,
                gameConfig == null ? null : gameConfig.getUpdatedAt());
        return item;
    }

    private String displayNameOf(Game game) {
        if (game == null) {
            return null;
        }
        if (game.getTranslatedName() != null && !game.getTranslatedName().isBlank()) {
            return game.getTranslatedName();
        }
        return game.getName();
    }

    /** 公共部分：机种能力、own/inherited/effective/sources、兼容旧字段、BIOS 决议与警告 */
    private void applyScopeCommon(Map<String, Object> item, WebPlayerSystem system, Map<String, Object> biosStatus,
            boolean saved, boolean hasOverrides, Map<String, Object> own,
            WebPlayerSettingsResolver.EffectiveSettings inherited,
            WebPlayerSettingsResolver.EffectiveSettings eff, String updatedAt) {
        String effectiveCore = eff.core;
        boolean effectiveCoreInstalled = effectiveCore != null && coreService.isInstalled(effectiveCore);
        List<String> installedCores = coreService.listInstalledCores();

        item.put("systemKey", system.getKey());
        item.put("systemName", system.getName());
        item.put("docUrl", system.getDocUrl());
        item.put("hasBiosTable", system.hasBiosTable());
        item.put("cores", system.getCores());
        item.put("defaultCore", system.getDefaultCore());
        if ("arcade".equalsIgnoreCase(system.getKey())) {
            List<Map<String, Object>> coreGroups = buildCoreGroups(system);
            if (!coreGroups.isEmpty()) {
                item.put("coreGroups", coreGroups);
            }
        }
        if (system.getCoreNotes() != null) {
            item.put("coreNotes", system.getCoreNotes());
        }
        if (system.getDefaultCoreNote() != null) {
            item.put("defaultCoreNote", system.getDefaultCoreNote());
        }
        if (system.getBiosCoreOnly() != null) {
            item.put("biosCoreOnly", system.getBiosCoreOnly());
        }
        item.put("installedCores", installedCores);
        item.put("saved", saved);
        item.put("hasOverrides", hasOverrides);
        if (updatedAt != null) {
            item.put("updatedAt", updatedAt);
        }

        List<String> availableBiosFiles = computeAvailableBiosFiles(system, biosStatus, effectiveCore);
        WebPlayerSystemSettings systemSettings = system.getSettings();
        boolean schemaSystem = systemSettings != null && systemSettings.hasBiosGroups();
        boolean biosApplicable = WebPlayerBiosSchemaSupport.isBiosApplicableToCore(system, effectiveCore);
        Map<String, Map<String, Object>> schemaEntries = schemaSystem
                ? WebPlayerBiosSchemaSupport.entriesByFile(biosStatus) : null;
        List<String> resolvedBiosFiles;
        if (schemaSystem) {
            if (BIOS_MODE_MANUAL.equals(eff.biosMode)) {
                resolvedBiosFiles = new ArrayList<>(eff.biosFiles);
            } else {
                resolvedBiosFiles = biosApplicable
                        ? WebPlayerBiosSchemaSupport.resolveAutoSelection(system, schemaEntries, effectiveCore, eff.options)
                        : new ArrayList<>();
            }
        } else if (BIOS_MODE_MANUAL.equals(eff.biosMode)) {
            resolvedBiosFiles = new ArrayList<>(eff.biosFiles);
        } else {
            resolvedBiosFiles = new ArrayList<>(availableBiosFiles);
        }

        Map<String, Object> effectiveView = new LinkedHashMap<>();
        effectiveView.put("core", effectiveCore);
        effectiveView.put("coreInstalled", effectiveCoreInstalled);
        effectiveView.put("displayMode", eff.displayMode);
        effectiveView.put("biosMode", eff.biosMode);
        effectiveView.put("biosFiles", new ArrayList<>(eff.biosFiles));
        effectiveView.put("options", new LinkedHashMap<>(eff.options));
        effectiveView.put("availableBiosFiles", availableBiosFiles);
        effectiveView.put("resolvedBiosFiles", resolvedBiosFiles);

        Map<String, Object> sources = new LinkedHashMap<>();
        sources.put("core", eff.coreSource);
        sources.put("displayMode", eff.displayModeSource);
        sources.put("biosMode", eff.biosModeSource);
        sources.put("biosFiles", eff.biosFilesSource);
        sources.put("options", eff.optionsSource);

        item.put("own", own);
        item.put("inherited", WebPlayerSettingsResolver.snapshotView(inherited));
        item.put("effective", effectiveView);
        item.put("sources", sources);

        // 兼容旧平台设置字段（取生效值）
        item.put("core", own.get("core"));
        item.put("effectiveCore", effectiveCore);
        item.put("effectiveCoreInstalled", effectiveCoreInstalled);
        item.put("biosMode", eff.biosMode);
        item.put("biosFiles", new ArrayList<>(eff.biosFiles));
        item.put("displayMode", eff.displayMode);
        item.put("options", new LinkedHashMap<>(eff.options));
        item.put("availableBiosFiles", availableBiosFiles);
        item.put("resolvedBiosFiles", resolvedBiosFiles);

        if (systemSettings != null && (schemaSystem || systemSettings.hasCoreOptions())) {
            item.put("settings", buildSettingsView(systemSettings, schemaEntries));
        }

        List<Map<String, Object>> warnings = new ArrayList<>();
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
        if (effectiveCore != null && !effectiveCoreInstalled) {
            warnings.add(warning("CORE_MISSING", "运行核心 " + effectiveCore
                    + " 尚未安装，请先导入核心文件（data/webplayer/cores）"));
        }
        if (BIOS_MODE_MANUAL.equals(eff.biosMode)) {
            List<String> missingSelection = new ArrayList<>();
            for (String file : eff.biosFiles) {
                if (!isEntrySatisfied(biosStatus, file)) {
                    missingSelection.add(file);
                }
            }
            if (!missingSelection.isEmpty()) {
                warnings.add(warning("BIOS_SELECTION_MISSING",
                        "已选择的 BIOS 文件未安装: " + String.join(", ", missingSelection)));
            }
        }
        if (biosApplicable && schemaSystem && schemaEntries != null) {
            for (WebPlayerBiosGroup group : WebPlayerBiosSchemaSupport.findUnsatisfiedRequiredGroups(
                    system, resolvedBiosFiles, schemaEntries, effectiveCore, eff.options)) {
                String title = group.getTitle() != null ? group.getTitle() : group.getId();
                if (WebPlayerBiosSchemaSupport.isProfileGroup(group)) {
                    WebPlayerBiosProfile profile = WebPlayerBiosSchemaSupport.resolveActiveProfile(group, eff.options);
                    String profileTitle = profile != null && profile.getTitle() != null ? " · " + profile.getTitle() : "";
                    warnings.add(warning("MISSING_REQUIRED_BIOS",
                            "缺少必选 BIOS「" + title + profileTitle + "」所需的文件：请在下方机型档案中安装或上传缺失的 BIOS 文件"));
                } else {
                    warnings.add(warning("MISSING_REQUIRED_BIOS",
                            "缺少必选 BIOS「" + title + "」：请在下方选择或上传组内任一个 BIOS 文件"));
                }
            }
        }
        item.put("warnings", warnings);
        item.put("biosStatus", biosStatus);
    }

    /** 机种 settings.biosGroups 的返回视图：附上每个候选条目的安装/校验状态供前端渲染下拉框/列表 */
    private Map<String, Object> buildSettingsView(WebPlayerSystemSettings settings,
            Map<String, Map<String, Object>> entryMap) {
        Map<String, Object> view = new LinkedHashMap<>();
        List<Map<String, Object>> groupsView = new ArrayList<>();
        if (settings.getBiosGroups() != null) {
            for (WebPlayerBiosGroup group : settings.getBiosGroups()) {
                if (group == null) {
                    continue;
                }
                String groupType = group.getType() == null ? "one" : group.getType();
                Map<String, Object> groupView = new LinkedHashMap<>();
                groupView.put("id", group.getId());
                groupView.put("title", group.getTitle());
                groupView.put("type", groupType);
                groupView.put("required", group.isRequired());
                groupView.put("allowCustom", group.isAllowCustom());
                List<String> customExtensions = WebPlayerBiosSchemaSupport.normalizedCustomExtensions(group);
                if (!customExtensions.isEmpty()) {
                    groupView.put("customExtensions", customExtensions);
                }
                if (group.getDefaultFile() != null) {
                    groupView.put("defaultFile", group.getDefaultFile());
                }
                if (group.getNote() != null) {
                    groupView.put("note", group.getNote());
                }
                if (WebPlayerBiosSchemaSupport.isProfileGroup(group)) {
                    // 机型档案组：输出 profiles 列表，每个机型含自己的必需/可选 BIOS 与核心选项映射
                    if (group.getDefaultProfile() != null) {
                        groupView.put("defaultProfile", group.getDefaultProfile());
                    }
                    List<Map<String, Object>> profilesView = new ArrayList<>();
                    if (group.getProfiles() != null) {
                        for (WebPlayerBiosProfile profile : group.getProfiles()) {
                            if (profile == null) {
                                continue;
                            }
                            Map<String, Object> profileView = new LinkedHashMap<>();
                            profileView.put("id", profile.getId());
                            profileView.put("title", profile.getTitle() != null ? profile.getTitle() : profile.getId());
                            putIfNotNull(profileView, "note", profile.getNote());
                            if (profile.getOptions() != null && !profile.getOptions().isEmpty()) {
                                profileView.put("options", new LinkedHashMap<>(profile.getOptions()));
                            }
                            profileView.put("items", buildSchemaItemViews(profile.getItems(), entryMap));
                            if (profile.getOptionalItems() != null && !profile.getOptionalItems().isEmpty()) {
                                List<Map<String, Object>> optionalViews = buildSchemaItemViews(
                                        profile.getOptionalItems(), entryMap);
                                for (Map<String, Object> optionalView : optionalViews) {
                                    optionalView.put("optional", true);
                                }
                                profileView.put("optionalItems", optionalViews);
                            }
                            profilesView.add(profileView);
                        }
                    }
                    groupView.put("profiles", profilesView);
                    groupView.put("items", new ArrayList<>());
                    groupsView.add(groupView);
                    continue;
                }
                List<Map<String, Object>> itemsView = buildSchemaItemViews(group.getItems(), entryMap);
                // allowCustom 的 one 组：把已安装的自定义上传文件追加为候选（按文件名排序）
                if (group.isAllowCustom() && !"all".equalsIgnoreCase(groupType)
                        && !"multi".equalsIgnoreCase(groupType) && entryMap != null) {
                    List<String> customFiles = new ArrayList<>();
                    for (Map.Entry<String, Map<String, Object>> row : entryMap.entrySet()) {
                        Map<String, Object> entry = row.getValue();
                        if (entry == null || !Boolean.TRUE.equals(entry.get("custom"))
                                || !Boolean.TRUE.equals(entry.get("satisfied"))) {
                            continue;
                        }
                        if (group.getItems() != null && group.getItems().contains(row.getKey())) {
                            continue;
                        }
                        if (!WebPlayerBiosSchemaSupport.isCustomExtensionAllowed(group, row.getKey())) {
                            continue;
                        }
                        customFiles.add(row.getKey());
                    }
                    Collections.sort(customFiles, String.CASE_INSENSITIVE_ORDER);
                    for (String file : customFiles) {
                        Map<String, Object> entry = entryMap.get(file);
                        Map<String, Object> itemView = new LinkedHashMap<>();
                        itemView.put("file", file);
                        itemView.put("custom", true);
                        putIfNotNull(itemView, "desc", entry.get("desc"));
                        putIfNotNull(itemView, "md5", entry.get("md5"));
                        putIfNotNull(itemView, "requirement", entry.get("requirement"));
                        putIfNotNull(itemView, "note", entry.get("note"));
                        itemView.put("installed", true);
                        itemView.put("satisfied", true);
                        itemView.put("verification", entry.get("verification") != null
                                ? entry.get("verification") : "unchecked");
                        itemsView.add(itemView);
                    }
                }
                groupView.put("items", itemsView);
                groupsView.add(groupView);
            }
        }
        view.put("biosGroups", groupsView);
        if (settings.hasCoreOptions()) {
            List<WebPlayerCoreOption> optionViews = new ArrayList<>();
            for (WebPlayerCoreOption option : settings.getCoreOptions()) {
                if (option != null && option.getKey() != null && !option.getKey().isBlank()) {
                    optionViews.add(option);
                }
            }
            view.put("coreOptions", optionViews);
        }
        return view;
    }

    /**
     * 校验机种 settings.coreOptions 声明的核心选项取值：设置页下拉框只提供合法取值，
     * 手动编辑 JSON 时防止写错（未声明的键不限制，仍可透传任意 EmulatorJS 选项）。
     */
    private void validateCoreOptions(WebPlayerSystemSettings settings, Map<String, Object> options) {
        if (settings == null || !settings.hasCoreOptions() || options == null || options.isEmpty()) {
            return;
        }
        for (WebPlayerCoreOption option : settings.getCoreOptions()) {
            if (option == null || option.getKey() == null || !options.containsKey(option.getKey())) {
                continue;
            }
            if (option.getChoices() == null || option.getChoices().isEmpty()) {
                continue;
            }
            Object raw = options.get(option.getKey());
            if (raw == null) {
                continue;
            }
            String value = String.valueOf(raw);
            List<String> allowed = new ArrayList<>();
            boolean matched = false;
            for (WebPlayerCoreOption.Choice choice : option.getChoices()) {
                if (choice == null || choice.getValue() == null) {
                    continue;
                }
                allowed.add(choice.getValue());
                if (choice.getValue().equals(value)) {
                    matched = true;
                }
            }
            if (!allowed.isEmpty() && !matched) {
                throw new IllegalArgumentException("核心选项「"
                        + (option.getTitle() != null ? option.getTitle() : option.getKey())
                        + "」(" + option.getKey() + ") 不支持取值: " + value
                        + "（可选: " + String.join(", ", allowed) + "）");
            }
        }
    }

    /** 把 schema 中的 BIOS 文件名列表转为带安装/校验状态的视图条目 */
    private List<Map<String, Object>> buildSchemaItemViews(List<String> files,
            Map<String, Map<String, Object>> entryMap) {
        List<Map<String, Object>> itemsView = new ArrayList<>();
        if (files == null) {
            return itemsView;
        }
        for (String file : files) {
            if (file == null || file.isBlank()) {
                continue;
            }
            Map<String, Object> itemView = new LinkedHashMap<>();
            itemView.put("file", file);
            Map<String, Object> entry = entryMap == null ? null : entryMap.get(file);
            if (entry != null) {
                putIfNotNull(itemView, "desc", entry.get("desc"));
                putIfNotNull(itemView, "md5", entry.get("md5"));
                putIfNotNull(itemView, "requirement", entry.get("requirement"));
                putIfNotNull(itemView, "note", entry.get("note"));
                putIfNotNull(itemView, "coreOnly", entry.get("coreOnly"));
                itemView.put("installed", Boolean.TRUE.equals(entry.get("installed")));
                itemView.put("satisfied", Boolean.TRUE.equals(entry.get("satisfied")));
                itemView.put("verification", entry.get("verification") != null
                        ? entry.get("verification") : "missing");
            } else {
                itemView.put("installed", false);
                itemView.put("satisfied", false);
                itemView.put("verification", "missing");
            }
            itemsView.add(itemView);
        }
        return itemsView;
    }

    private void putIfNotNull(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }

    /**
     * 街机（arcade）的 cores 合并了 FBA/FBNeo 与 MAME 两系，按 mame 机种的核心清单拆成两组供前端分组展示。
     */
    private List<Map<String, Object>> buildCoreGroups(WebPlayerSystem system) {
        List<Map<String, Object>> groups = new ArrayList<>();
        if (system.getCores() == null) {
            return groups;
        }
        WebPlayerSystem mame = catalogService.findByKey("mame");
        Set<String> mameCores = mame == null || mame.getCores() == null
                ? Collections.emptySet() : new LinkedHashSet<>(mame.getCores());
        List<String> fbaCores = new ArrayList<>();
        List<String> mameGroupCores = new ArrayList<>();
        for (String core : system.getCores()) {
            if (mameCores.contains(core)) {
                mameGroupCores.add(core);
            } else {
                fbaCores.add(core);
            }
        }
        if (!fbaCores.isEmpty()) {
            Map<String, Object> group = new LinkedHashMap<>();
            group.put("key", "fba");
            group.put("cores", fbaCores);
            groups.add(group);
        }
        if (!mameGroupCores.isEmpty()) {
            Map<String, Object> group = new LinkedHashMap<>();
            group.put("key", "mame");
            group.put("cores", mameGroupCores);
            groups.add(group);
        }
        return groups;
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

    private boolean isEntrySatisfied(Map<String, Object> biosStatus, String file) {
        if (biosStatus == null || file == null) {
            return false;
        }
        Object entries = biosStatus.get("entries");
        if (!(entries instanceof List)) {
            return false;
        }
        for (Object row : (List<?>) entries) {
            if (!(row instanceof Map)) {
                continue;
            }
            Map<?, ?> entry = (Map<?, ?>) row;
            if (file.equals(entry.get("file")) && Boolean.TRUE.equals(entry.get("satisfied"))) {
                return true;
            }
        }
        return false;
    }

    // ==================== 参数校验与解析 ====================

    /**
     * 按机种 settings.biosGroups 校验手动选择的 BIOS 文件：
     * one 组至多且（required 时）至少选择一个（allowCustom 时扩展名匹配的自定义文件也计入）；
     * all 组 required 时必须全部选择；multi 组可多选（required 时至少选择一个）；
     * profile 组按平台 options 匹配当前机型，required 时需选择该机型全部必选 items，
     * 且不能混入其他机型的 BIOS 文件；
     * 每个选中的文件都必须归属至少一个分组。
     */
    private void validateSchemaSelection(WebPlayerSystem system, List<String> files,
            Map<String, Map<String, Object>> schemaEntries, Map<String, Object> options) {
        WebPlayerSystemSettings settings = system.getSettings();
        if (settings == null || !settings.hasBiosGroups()) {
            return;
        }
        Set<String> covered = new LinkedHashSet<>();
        for (WebPlayerBiosGroup group : settings.getBiosGroups()) {
            if (group == null) {
                continue;
            }
            String title = group.getTitle() != null ? group.getTitle() : group.getId();
            if (WebPlayerBiosSchemaSupport.isProfileGroup(group)) {
                WebPlayerBiosProfile active = WebPlayerBiosSchemaSupport.resolveActiveProfile(group, options);
                if (active == null) {
                    continue;
                }
                String activeTitle = active.getTitle() != null ? active.getTitle() : active.getId();
                List<String> required = active.getItems() == null ? Collections.emptyList() : active.getItems();
                List<String> optional = active.getOptionalItems() == null
                        ? Collections.emptyList() : active.getOptionalItems();
                boolean allRequired = true;
                for (String item : required) {
                    if (files.contains(item)) {
                        covered.add(item);
                    } else {
                        allRequired = false;
                    }
                }
                for (String item : optional) {
                    if (files.contains(item)) {
                        covered.add(item);
                    }
                }
                if (group.isRequired() && !allRequired) {
                    throw new IllegalArgumentException("BIOS 机型「" + title + " / " + activeTitle
                            + "」需要选择全部必需文件: " + String.join(", ", required));
                }
                // 拒绝混入其他机型的 BIOS 文件
                if (group.getProfiles() != null) {
                    for (WebPlayerBiosProfile other : group.getProfiles()) {
                        if (other == null || (active.getId() != null && active.getId().equals(other.getId()))) {
                            continue;
                        }
                        for (String item : WebPlayerBiosSchemaSupport.profileAllItems(other)) {
                            if (!files.contains(item) || covered.contains(item)) {
                                continue;
                            }
                            String otherTitle = other.getTitle() != null ? other.getTitle() : other.getId();
                            throw new IllegalArgumentException("BIOS 文件属于其他机型「" + otherTitle
                                    + "」，不属于当前机型「" + activeTitle + "」: " + item);
                        }
                    }
                }
                continue;
            }
            if (group.getItems() == null || group.getItems().isEmpty()) {
                continue;
            }
            int selectedCount = 0;
            boolean allSelected = true;
            for (String item : group.getItems()) {
                if (files.contains(item)) {
                    selectedCount++;
                    covered.add(item);
                } else {
                    allSelected = false;
                }
            }
            boolean isAllGroup = "all".equalsIgnoreCase(group.getType());
            boolean isMultiGroup = "multi".equalsIgnoreCase(group.getType());
            if (isAllGroup) {
                if (group.isRequired() && !allSelected) {
                    throw new IllegalArgumentException("BIOS 分组「" + title + "」需要选择全部文件: "
                            + String.join(", ", group.getItems()));
                }
            } else {
                List<String> customSelected = new ArrayList<>();
                if (group.isAllowCustom()) {
                    for (String file : files) {
                        if (group.getItems().contains(file)) {
                            continue;
                        }
                        if (!isCustomEntry(schemaEntries, file)) {
                            continue;
                        }
                        if (!WebPlayerBiosSchemaSupport.isCustomExtensionAllowed(group, file)) {
                            continue;
                        }
                        customSelected.add(file);
                    }
                }
                selectedCount += customSelected.size();
                covered.addAll(customSelected);
                if (!isMultiGroup && selectedCount > 1) {
                    throw new IllegalArgumentException("BIOS 分组「" + title + "」只能选择一个 BIOS 文件");
                }
                if (group.isRequired() && selectedCount == 0) {
                    throw new IllegalArgumentException("BIOS 分组「" + title + "」至少需要选择一个已安装的 BIOS 文件");
                }
            }
        }
        for (String file : files) {
            if (!covered.contains(file)) {
                throw new IllegalArgumentException("BIOS 文件不属于任何 BIOS 分组: " + file);
            }
        }
    }

    private boolean isCustomEntry(Map<String, Map<String, Object>> schemaEntries, String file) {
        if (schemaEntries == null || file == null) {
            return false;
        }
        Map<String, Object> entry = schemaEntries.get(file);
        return entry != null && Boolean.TRUE.equals(entry.get("custom"))
                && Boolean.TRUE.equals(entry.get("satisfied"));
    }

    private List<String> validateBiosFiles(WebPlayerSystem system, List<String> requested,
            Map<String, Map<String, Object>> schemaEntries) {
        Set<String> canonicalFiles = new LinkedHashSet<>();
        for (WebPlayerBiosEntry entry : system.getBios()) {
            if (entry.getFile() != null) {
                canonicalFiles.add(entry.getFile());
            }
        }
        List<String> result = new ArrayList<>();
        for (String raw : requested) {
            if (raw == null) {
                continue;
            }
            String file = raw.trim();
            if (file.isEmpty() || result.contains(file)) {
                continue;
            }
            if (canonicalFiles.contains(file)) {
                if (!biosService.isInstalled(system.getKey(), file)) {
                    throw new IllegalArgumentException("BIOS 文件未安装: " + file);
                }
                result.add(file);
                continue;
            }
            // 非规范文件名：仅接受已安装且属于机种允许的自定义候选
            if (isCustomEntry(schemaEntries, file)) {
                result.add(file);
                continue;
            }
            throw new IllegalArgumentException("BIOS 文件不属于机种 " + system.getName() + ": " + file);
        }
        return result;
    }

    private List<String> parseBiosFilesInput(Object raw) {
        List<String> result = new ArrayList<>();
        if (raw == null) {
            return result;
        }
        if (raw instanceof Collection) {
            for (Object element : (Collection<?>) raw) {
                if (element != null) {
                    result.add(String.valueOf(element));
                }
            }
            return result;
        }
        if (raw instanceof String) {
            String text = ((String) raw).trim();
            if (text.isEmpty()) {
                return result;
            }
            if (text.startsWith("[")) {
                return parseStringList(text);
            }
            for (String part : text.split(",")) {
                if (!part.isBlank()) {
                    result.add(part.trim());
                }
            }
            return result;
        }
        throw new IllegalArgumentException("biosFiles 必须是文件名数组");
    }

    private String normalizeOptions(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof Map) {
            return writeJson(raw);
        }
        if (raw instanceof String) {
            String text = ((String) raw).trim();
            if (text.isEmpty()) {
                return null;
            }
            try {
                objectMapper.readValue(text, new TypeReference<Map<String, Object>>() { });
            } catch (Exception e) {
                throw new IllegalArgumentException("options 不是合法的 JSON 对象: " + e.getMessage());
            }
            return text;
        }
        throw new IllegalArgumentException("options 必须是 JSON 对象");
    }

    private Map<String, Object> parseOptions(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, Object> parsed = objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() { });
            return parsed == null ? new LinkedHashMap<>() : parsed;
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    private List<String> parseStringList(String json) {
        List<String> result = new ArrayList<>();
        if (json == null || json.isBlank()) {
            return result;
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            if (node != null && node.isArray()) {
                for (JsonNode element : node) {
                    if (element != null && element.isTextual() && !element.asText().isBlank()) {
                        result.add(element.asText());
                    }
                }
            }
        } catch (Exception ignored) {
            // 历史脏数据按空列表处理
        }
        return result;
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("序列化 JSON 失败: " + e.getMessage());
        }
    }

    private boolean parseBoolean(Object raw, String field) {
        if (raw instanceof Boolean) {
            return (Boolean) raw;
        }
        if (raw instanceof String) {
            String text = ((String) raw).trim();
            if ("true".equalsIgnoreCase(text)) {
                return true;
            }
            if ("false".equalsIgnoreCase(text)) {
                return false;
            }
        }
        throw new IllegalArgumentException(field + " 必须是布尔值");
    }

    private String asString(Object raw, String field) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof String) {
            return (String) raw;
        }
        throw new IllegalArgumentException(field + " 必须是字符串");
    }

    private boolean isDisplayMode(String value) {
        return DISPLAY_FULLSCREEN.equals(value) || DISPLAY_WINDOW.equals(value);
    }

    private boolean isBiosMode(String value) {
        return BIOS_MODE_AUTO.equals(value) || BIOS_MODE_MANUAL.equals(value);
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private Map<String, Object> warning(String code, String message) {
        Map<String, Object> warning = new LinkedHashMap<>();
        warning.put("code", code);
        warning.put("message", message);
        return warning;
    }
}

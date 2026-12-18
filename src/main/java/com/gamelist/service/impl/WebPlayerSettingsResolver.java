package com.gamelist.service.impl;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gamelist.model.GameWebPlayer;
import com.gamelist.model.PlatformWebPlayer;
import com.gamelist.model.SystemWebPlayer;
import com.gamelist.model.WebPlayerSystem;

/**
 * 网页游戏设置三级解析器：游戏设置 > 平台设置 > 系统设置 > 内置默认。
 * <p>
 * 每层字段为空（null / 空列表 / 空选项对象）表示继承上一级；
 * BIOS 按「biosMode + biosFiles」成对继承，取第一个显式设置该字段的层级；
 * options 逐键合并（内置 defaultOptions ← 系统 ← 平台 ← 游戏）。
 */
public final class WebPlayerSettingsResolver {

    public static final String SCOPE_GAME = "game";
    public static final String SCOPE_PLATFORM = "platform";
    public static final String SCOPE_SYSTEM = "system";
    public static final String SCOPE_DEFAULT = "default";

    public static final String BIOS_MODE_AUTO = "auto";
    public static final String BIOS_MODE_MANUAL = "manual";
    public static final String DISPLAY_FULLSCREEN = "fullscreen";
    public static final String DISPLAY_WINDOW = "window";

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private WebPlayerSettingsResolver() {
    }

    /** 三层配置合成后的生效设置与各字段来源 */
    public static final class EffectiveSettings {
        public String core;
        public String coreSource = SCOPE_DEFAULT;
        public String displayMode = DISPLAY_FULLSCREEN;
        public String displayModeSource = SCOPE_DEFAULT;
        public String biosMode = BIOS_MODE_AUTO;
        public String biosModeSource = SCOPE_DEFAULT;
        public List<String> biosFiles = new ArrayList<>();
        public String biosFilesSource = SCOPE_DEFAULT;
        public Map<String, Object> options = new LinkedHashMap<>();
        public String optionsSource = SCOPE_DEFAULT;
        public Map<String, Object> systemOwnOptions = new LinkedHashMap<>();
        public Map<String, Object> platformOwnOptions = new LinkedHashMap<>();
        public Map<String, Object> gameOwnOptions = new LinkedHashMap<>();
        public List<Map<String, Object>> warnings = new ArrayList<>();
    }

    /**
     * 按 游戏 > 平台 > 系统 > 内置默认 解析生效设置。
     * systemCfg / platformCfg / gameCfg 传 null 表示该层未配置（全部继承）。
     */
    public static EffectiveSettings resolve(WebPlayerSystem system, SystemWebPlayer systemCfg,
            PlatformWebPlayer platformCfg, GameWebPlayer gameCfg) {
        EffectiveSettings eff = new EffectiveSettings();
        List<String> validCores = (system == null || system.getCores() == null)
                ? new ArrayList<>() : system.getCores();

        String gameCore = gameCfg == null ? null : trimToNull(gameCfg.getCore());
        String platCore = platformCfg == null ? null : trimToNull(platformCfg.getCore());
        String sysCore = systemCfg == null ? null : trimToNull(systemCfg.getCore());

        // ---- 核心：游戏 → 平台 → 系统 → 机种默认核心 → 核心列表第一个 ----
        String core = null;
        String coreSource = SCOPE_DEFAULT;
        if (gameCore != null) {
            if (validCores.contains(gameCore)) {
                core = gameCore;
                coreSource = SCOPE_GAME;
            } else {
                eff.warnings.add(coreInvalidWarning(gameCore, SCOPE_GAME));
            }
        }
        if (core == null && platCore != null) {
            if (validCores.contains(platCore)) {
                core = platCore;
                coreSource = SCOPE_PLATFORM;
            } else {
                eff.warnings.add(coreInvalidWarning(platCore, SCOPE_PLATFORM));
            }
        }
        if (core == null && sysCore != null) {
            if (validCores.contains(sysCore)) {
                core = sysCore;
                coreSource = SCOPE_SYSTEM;
            } else {
                eff.warnings.add(coreInvalidWarning(sysCore, SCOPE_SYSTEM));
            }
        }
        if (core == null) {
            String defaultCore = system == null ? null : trimToNull(system.getDefaultCore());
            if (defaultCore != null) {
                core = defaultCore;
            } else if (!validCores.isEmpty()) {
                core = validCores.get(0);
            }
            coreSource = SCOPE_DEFAULT;
        }
        eff.core = core;
        eff.coreSource = coreSource;

        // ---- 显示模式：游戏 → 平台 → 系统 → 全屏 ----
        String gameDisplay = gameCfg == null ? null : trimToNull(gameCfg.getDisplayMode());
        String platDisplay = platformCfg == null ? null : trimToNull(platformCfg.getDisplayMode());
        String sysDisplay = systemCfg == null ? null : trimToNull(systemCfg.getDisplayMode());
        if (isDisplayMode(gameDisplay)) {
            eff.displayMode = gameDisplay;
            eff.displayModeSource = SCOPE_GAME;
        } else if (isDisplayMode(platDisplay)) {
            eff.displayMode = platDisplay;
            eff.displayModeSource = SCOPE_PLATFORM;
        } else if (isDisplayMode(sysDisplay)) {
            eff.displayMode = sysDisplay;
            eff.displayModeSource = SCOPE_SYSTEM;
        } else {
            eff.displayMode = DISPLAY_FULLSCREEN;
            eff.displayModeSource = SCOPE_DEFAULT;
        }

        // ---- BIOS 模式 + 文件：取第一个显式设置该字段的层级（成对继承）----
        String[][] biosLayers = new String[][] {
            { SCOPE_GAME, gameCfg == null ? null : trimToNull(gameCfg.getBiosMode()),
                gameCfg == null ? null : gameCfg.getBiosFiles() },
            { SCOPE_PLATFORM, platformCfg == null ? null : trimToNull(platformCfg.getBiosMode()),
                platformCfg == null ? null : platformCfg.getBiosFiles() },
            { SCOPE_SYSTEM, systemCfg == null ? null : trimToNull(systemCfg.getBiosMode()),
                systemCfg == null ? null : systemCfg.getBiosFiles() }
        };
        for (String[] layer : biosLayers) {
            String scope = layer[0];
            String rawMode = layer[1];
            List<String> files = parseStringList(layer[2]);
            String mode = isBiosMode(rawMode) ? rawMode : null;
            if (mode == null && files.isEmpty()) {
                continue;
            }
            if (mode == null) {
                // 历史数据仅有文件列表没有模式：按手动选择处理
                mode = BIOS_MODE_MANUAL;
            }
            eff.biosMode = mode;
            eff.biosModeSource = scope;
            if (BIOS_MODE_MANUAL.equals(mode)) {
                eff.biosFiles = files;
                eff.biosFilesSource = scope;
            } else {
                eff.biosFiles = new ArrayList<>();
                eff.biosFilesSource = SCOPE_DEFAULT;
            }
            break;
        }

        // ---- 核心选项：内置 defaultOptions ← 系统 ← 平台 ← 游戏（逐键覆盖）----
        Map<String, Object> systemOpts = parseOptions(systemCfg == null ? null : systemCfg.getOptions());
        Map<String, Object> platOpts = parseOptions(platformCfg == null ? null : platformCfg.getOptions());
        Map<String, Object> gameOpts = parseOptions(gameCfg == null ? null : gameCfg.getOptions());
        eff.systemOwnOptions = systemOpts;
        eff.platformOwnOptions = platOpts;
        eff.gameOwnOptions = gameOpts;
        eff.options = mergeOptions(system, systemOpts, platOpts, gameOpts);
        if (!gameOpts.isEmpty()) {
            eff.optionsSource = SCOPE_GAME;
        } else if (!platOpts.isEmpty()) {
            eff.optionsSource = SCOPE_PLATFORM;
        } else if (!systemOpts.isEmpty()) {
            eff.optionsSource = SCOPE_SYSTEM;
        } else {
            eff.optionsSource = SCOPE_DEFAULT;
        }
        return eff;
    }

    /** 合并内置默认选项与三层自有选项（system/platform/game 的 JSON 字符串，null/空串视为未设置） */
    public static Map<String, Object> mergeOptions(WebPlayerSystem system, String systemOptionsJson,
            String platformOptionsJson, String gameOptionsJson) {
        return mergeOptions(system, parseOptions(systemOptionsJson), parseOptions(platformOptionsJson),
                parseOptions(gameOptionsJson));
    }

    private static Map<String, Object> mergeOptions(WebPlayerSystem system, Map<String, Object> systemOpts,
            Map<String, Object> platOpts, Map<String, Object> gameOpts) {
        Map<String, Object> merged = new LinkedHashMap<>();
        if (system != null && system.getDefaultOptions() != null) {
            merged.putAll(system.getDefaultOptions());
        }
        if (systemOpts != null) {
            merged.putAll(systemOpts);
        }
        if (platOpts != null) {
            merged.putAll(platOpts);
        }
        if (gameOpts != null) {
            merged.putAll(gameOpts);
        }
        return merged;
    }

    /** 当前层自有设置的返回视图（空/缺省表示继承上级） */
    public static Map<String, Object> ownView(String core, String displayMode, String biosMode, String biosFiles,
            String options) {
        Map<String, Object> own = new LinkedHashMap<>();
        own.put("core", trimToNull(core));
        own.put("displayMode", trimToNull(displayMode));
        own.put("biosMode", trimToNull(biosMode));
        own.put("biosFiles", parseStringList(biosFiles));
        own.put("options", parseOptions(options));
        return own;
    }

    /** 当前层是否存在任意显式覆盖（全部为空表示完全继承上级） */
    public static boolean hasOverrides(String core, String displayMode, String biosMode, String biosFiles,
            String options) {
        return trimToNull(core) != null || trimToNull(displayMode) != null || trimToNull(biosMode) != null
                || !parseStringList(biosFiles).isEmpty() || !parseOptions(options).isEmpty();
    }

    /** 生效结果视图（供前端展示"当前生效值"与继承占位） */
    public static Map<String, Object> snapshotView(EffectiveSettings eff) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("core", eff.core);
        view.put("displayMode", eff.displayMode);
        view.put("biosMode", eff.biosMode);
        view.put("biosFiles", new ArrayList<>(eff.biosFiles));
        view.put("options", new LinkedHashMap<>(eff.options));
        return view;
    }

    // ==================== 解析工具 ====================

    public static Map<String, Object> parseOptions(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, Object> parsed = OBJECT_MAPPER.readValue(json,
                    new TypeReference<LinkedHashMap<String, Object>>() { });
            return parsed == null ? new LinkedHashMap<>() : parsed;
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    public static List<String> parseStringList(String json) {
        List<String> result = new ArrayList<>();
        if (json == null || json.isBlank()) {
            return result;
        }
        try {
            JsonNode node = OBJECT_MAPPER.readTree(json);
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

    public static String writeJson(Object value) {
        try {
            return OBJECT_MAPPER.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("序列化 JSON 失败: " + e.getMessage());
        }
    }

    public static boolean isDisplayMode(String value) {
        return DISPLAY_FULLSCREEN.equals(value) || DISPLAY_WINDOW.equals(value);
    }

    public static boolean isBiosMode(String value) {
        return BIOS_MODE_AUTO.equals(value) || BIOS_MODE_MANUAL.equals(value);
    }

    public static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static Map<String, Object> coreInvalidWarning(String rawCore, String scope) {
        Map<String, Object> warning = new LinkedHashMap<>();
        warning.put("code", "CORE_INVALID");
        warning.put("message", "核心「" + rawCore + "」不受该机种支持，已忽略（来源：" + layerLabel(scope) + "）");
        return warning;
    }

    public static String layerLabel(String scope) {
        if (SCOPE_GAME.equals(scope)) {
            return "游戏设置";
        }
        if (SCOPE_PLATFORM.equals(scope)) {
            return "平台设置";
        }
        if (SCOPE_SYSTEM.equals(scope)) {
            return "系统设置";
        }
        return "内置默认";
    }
}

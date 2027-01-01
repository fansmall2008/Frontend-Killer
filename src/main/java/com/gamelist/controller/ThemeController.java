package com.gamelist.controller;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.gamelist.service.SystemSettingsService;

/**
 * 主题包管理 API
 * <p>
 * 主题包存放在 data/themes/ 目录下，每个主题一个子目录，
 * 目录内包含 theme.json 描述文件，可选 sounds/ 和 fonts/ 子目录。
 */
@RestController
@RequestMapping("/api/themes")
public class ThemeController {

    private static final Logger logger = LoggerFactory.getLogger(ThemeController.class);
    private static final String THEMES_DIR = "./data/themes";
    private static final String DEFAULT_THEME_ID = "default";
    private static final String CLASSPATH_DEFAULT_THEME = "themes/default/theme.json";
    private static final String CLASSPATH_THEMES_INDEX = "themes/index.json";
    private static final String CLASSPATH_THEMES_ROOT = "themes/";

    @Autowired
    private SystemSettingsService settingsService;

    /* ========== 列出所有可用主题包 ========== */
    @GetMapping
    public ResponseEntity<List<Map<String, Object>>> listThemes() {
        List<Map<String, Object>> themes = new ArrayList<>();
        try {
            Path themesPath = Paths.get(THEMES_DIR);
            if (!Files.exists(themesPath)) {
                Files.createDirectories(themesPath);
            }

            // 如果目录下没有任何主题，释放默认主题
            if (isThemesDirEmpty(themesPath)) {
                extractDefaultTheme();
            }

            List<String> seen = new ArrayList<>();

            // 1. 内置主题（classpath themes/index.json，随包分发）
            for (String builtinId : builtinThemeIds()) {
                String json = readThemeJson(builtinId);
                if (json == null) {
                    continue;
                }
                try {
                    JSONObject obj = new JSONObject(json);
                    themes.add(buildThemeInfo(obj, builtinId, classpathThemeExists(builtinId)));
                    seen.add(builtinId);
                    seen.add(obj.optString("id", builtinId));
                } catch (Exception e) {
                    logger.warn("解析内置主题失败: {}", builtinId, e);
                }
            }

            // 2. data/themes 下的用户主题（同名内置主题已列出时跳过）
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(themesPath, Files::isDirectory)) {
                for (Path themeDir : stream) {
                    String dirId = themeDir.getFileName().toString();
                    if (seen.contains(dirId)) {
                        continue;
                    }
                    Path themeJson = themeDir.resolve("theme.json");
                    if (!Files.exists(themeJson)) {
                        continue;
                    }
                    try {
                        String json = Files.readString(themeJson, StandardCharsets.UTF_8);
                        JSONObject obj = new JSONObject(json);
                        String id = obj.optString("id", dirId);
                        if (seen.contains(id)) {
                            continue;
                        }
                        themes.add(buildThemeInfo(obj, dirId, classpathThemeExists(dirId)));
                        seen.add(dirId);
                        seen.add(id);
                    } catch (Exception e) {
                        logger.warn("解析主题包失败: {}", dirId, e);
                    }
                }
            }
        } catch (Exception e) {
            logger.error("列出主题包失败", e);
        }
        return ResponseEntity.ok(themes);
    }

    /* ========== 获取指定主题包完整 JSON ========== */
    @GetMapping("/{themeId}")
    public ResponseEntity<String> getTheme(@PathVariable String themeId) {
        if (!isSafeThemeId(themeId)) {
            return ResponseEntity.badRequest().build();
        }
        try {
            String json = readThemeJson(themeId);
            if (json != null) {
                return ResponseEntity.ok(json);
            }
            // 请求默认主题时尝试从 classpath 读取（兜底）
            if (DEFAULT_THEME_ID.equals(themeId)) {
                return readClasspathTheme();
            }
            return ResponseEntity.notFound().build();
        } catch (Exception e) {
            logger.error("读取主题包失败: {}", themeId, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    /* ========== 获取当前应用的主题 ========== */
    @GetMapping("/current")
    public ResponseEntity<String> getCurrentTheme() {
        String themeId = settingsService.get("active_theme", DEFAULT_THEME_ID);
        try {
            if (isSafeThemeId(themeId)) {
                String json = readThemeJson(themeId);
                if (json != null) {
                    return ResponseEntity.ok(json);
                }
            }
        } catch (Exception e) {
            logger.error("读取当前主题失败", e);
        }
        // 兜底返回默认主题
        String defaultJson = readThemeJson(DEFAULT_THEME_ID);
        if (defaultJson != null) {
            return ResponseEntity.ok(defaultJson);
        }
        return ResponseEntity.ok(buildHardcodedDefaultTheme());
    }

    /* ========== 应用主题包 ========== */
    @PostMapping("/apply")
    public ResponseEntity<Map<String, Object>> applyTheme(@RequestParam String themeId) {
        Map<String, Object> resp = new HashMap<>();
        try {
            if (!isSafeThemeId(themeId) || (readThemeJson(themeId) == null && !DEFAULT_THEME_ID.equals(themeId))) {
                resp.put("success", false);
                resp.put("message", "主题包不存在: " + themeId);
                return ResponseEntity.ok(resp);
            }
            settingsService.set("active_theme", themeId);
            resp.put("success", true);
            resp.put("message", "主题已应用");
            resp.put("themeId", themeId);
            return ResponseEntity.ok(resp);
        } catch (Exception e) {
            logger.error("应用主题失败", e);
            resp.put("success", false);
            resp.put("message", e.getMessage());
            return ResponseEntity.ok(resp);
        }
    }

    /* ========== 提供主题音效文件 ========== */
    @GetMapping("/{themeId}/sounds/{fileName}")
    public ResponseEntity<byte[]> getSoundFile(
            @PathVariable String themeId,
            @PathVariable String fileName) {
        try {
            if (!isSafeThemeId(themeId) || !isSafeFileName(fileName)) {
                return ResponseEntity.badRequest().build();
            }
            byte[] data = readThemeAsset(themeId, "sounds/" + fileName);
            if (data == null) {
                return ResponseEntity.notFound().build();
            }
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_TYPE, guessAudioContentType(fileName))
                    .body(data);
        } catch (Exception e) {
            logger.error("读取音效文件失败", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    /* ========== 提供主题字体文件 ========== */
    @GetMapping("/{themeId}/fonts/{fileName}")
    public ResponseEntity<byte[]> getFontFile(
            @PathVariable String themeId,
            @PathVariable String fileName) {
        try {
            if (!isSafeThemeId(themeId) || !isSafeFileName(fileName)) {
                return ResponseEntity.badRequest().build();
            }
            byte[] data = readThemeAsset(themeId, "fonts/" + fileName);
            if (data == null) {
                return ResponseEntity.notFound().build();
            }
            String ext = fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase();
            String contentType = switch (ext) {
                case "woff2" -> "font/woff2";
                case "woff"  -> "font/woff";
                case "ttf"   -> "font/ttf";
                case "otf"   -> "font/otf";
                default      -> "application/octet-stream";
            };
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_TYPE, contentType)
                    .body(data);
        } catch (Exception e) {
            logger.error("读取字体文件失败", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    /* ========== 提供主题样式表（固定为主题目录下的 theme.css） ========== */
    @GetMapping("/{themeId}/theme.css")
    public ResponseEntity<byte[]> getThemeCss(@PathVariable String themeId) {
        try {
            if (!isSafeThemeId(themeId)) {
                return ResponseEntity.badRequest().build();
            }
            byte[] data = readThemeAsset(themeId, "theme.css");
            if (data == null) {
                return ResponseEntity.notFound().build();
            }
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_TYPE, "text/css; charset=utf-8")
                    .header(HttpHeaders.CACHE_CONTROL, "no-cache")
                    .body(data);
        } catch (Exception e) {
            logger.error("读取主题样式表失败: {}", themeId, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    /* ========== 提供主题静态资源（assets/ 下的 svg/png 等装饰元素） ========== */
    @GetMapping("/{themeId}/assets/{fileName}")
    public ResponseEntity<byte[]> getThemeAsset(
            @PathVariable String themeId,
            @PathVariable String fileName) {
        try {
            if (!isSafeThemeId(themeId) || !isSafeFileName(fileName)) {
                return ResponseEntity.badRequest().build();
            }
            byte[] data = readThemeAsset(themeId, "assets/" + fileName);
            if (data == null) {
                return ResponseEntity.notFound().build();
            }
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_TYPE, guessImageContentType(fileName))
                    .header(HttpHeaders.CACHE_CONTROL, "public, max-age=3600")
                    .body(data);
        } catch (Exception e) {
            logger.error("读取主题资源失败: {}/{}", themeId, fileName, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    // ===================== 内部方法 =====================

    private boolean isSafeThemeId(String themeId) {
        return themeId != null && !themeId.isEmpty() && !themeId.contains("..")
                && themeId.matches("[A-Za-z0-9_.-]+");
    }

    private boolean isSafeFileName(String fileName) {
        return fileName != null && !fileName.isEmpty() && !fileName.contains("..")
                && !fileName.contains("/") && !fileName.contains("\\");
    }

    private boolean isSafeRelativePath(String path) {
        if (path == null) {
            return false;
        }
        String p = path.trim();
        if (p.isEmpty() || p.startsWith("/") || p.contains("\\") || p.contains("..")) {
            return false;
        }
        return p.matches("[A-Za-z0-9_./-]+");
    }

    private boolean classpathThemeExists(String themeId) {
        return isSafeThemeId(themeId)
                && new ClassPathResource(CLASSPATH_THEMES_ROOT + themeId + "/theme.json").exists();
    }

    /**
     * 读取内置主题索引（classpath themes/index.json）
     */
    private List<String> builtinThemeIds() {
        List<String> ids = new ArrayList<>();
        try {
            ClassPathResource res = new ClassPathResource(CLASSPATH_THEMES_INDEX);
            if (res.exists()) {
                try (InputStream is = res.getInputStream()) {
                    String text = new String(is.readAllBytes(), StandardCharsets.UTF_8);
                    JSONArray arr = null;
                    if (text.trim().startsWith("[")) {
                        arr = new JSONArray(text);
                    } else {
                        JSONObject root = new JSONObject(text);
                        arr = root.optJSONArray("themes");
                    }
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            String id = arr.optString(i, "").trim();
                            if (isSafeThemeId(id) && !ids.contains(id)) {
                                ids.add(id);
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            logger.warn("读取内置主题索引失败", e);
        }
        if (ids.isEmpty()) {
            ids.add(DEFAULT_THEME_ID);
        }
        return ids;
    }

    /**
     * 读取主题 JSON：data/themes 优先，其次 classpath 内置主题
     */
    private String readThemeJson(String themeId) {
        if (!isSafeThemeId(themeId)) {
            return null;
        }
        try {
            Path themeJson = Paths.get(THEMES_DIR, themeId, "theme.json");
            if (Files.isRegularFile(themeJson)) {
                return Files.readString(themeJson, StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            logger.warn("读取 data 主题失败: {}", themeId, e);
        }
        try {
            ClassPathResource res = new ClassPathResource(CLASSPATH_THEMES_ROOT + themeId + "/theme.json");
            if (res.exists()) {
                try (InputStream is = res.getInputStream()) {
                    return new String(is.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        } catch (Exception e) {
            logger.warn("读取 classpath 主题失败: {}", themeId, e);
        }
        return null;
    }

    /**
     * 读取主题目录内的资源文件：data/themes 优先，其次 classpath 内置主题
     */
    private byte[] readThemeAsset(String themeId, String relativePath) {
        if (!isSafeThemeId(themeId) || !isSafeRelativePath(relativePath)) {
            return null;
        }
        try {
            Path themeRoot = Paths.get(THEMES_DIR, themeId).normalize();
            Path dataFile = themeRoot.resolve(relativePath).normalize();
            if (dataFile.startsWith(themeRoot) && Files.isRegularFile(dataFile)) {
                return Files.readAllBytes(dataFile);
            }
        } catch (Exception e) {
            logger.warn("读取 data 主题资源失败: {}/{}", themeId, relativePath, e);
        }
        try {
            ClassPathResource res = new ClassPathResource(CLASSPATH_THEMES_ROOT + themeId + "/" + relativePath);
            if (res.exists()) {
                try (InputStream is = res.getInputStream()) {
                    return is.readAllBytes();
                }
            }
        } catch (Exception e) {
            logger.warn("读取 classpath 主题资源失败: {}/{}", themeId, relativePath, e);
        }
        return null;
    }

    private Map<String, Object> buildThemeInfo(JSONObject obj, String fallbackId, boolean builtin) {
        Map<String, Object> info = new HashMap<>();
        info.put("id", obj.optString("id", fallbackId));
        info.put("name", obj.optString("name", "Unknown"));
        info.put("nameEn", obj.optString("nameEn", ""));
        info.put("nameJa", obj.optString("nameJa", ""));
        info.put("description", obj.optString("description", ""));
        info.put("version", obj.optString("version", "1.0"));
        info.put("author", obj.optString("author", ""));
        info.put("hasSounds", obj.has("sounds"));
        JSONObject fonts = obj.optJSONObject("fonts");
        info.put("hasCustomFonts", fonts != null && !fonts.isEmpty());
        String css = obj.optString("css", "");
        info.put("hasCss", css != null && !css.trim().isEmpty());
        info.put("builtin", builtin);
        return info;
    }

    private boolean isThemesDirEmpty(Path themesPath) throws IOException {
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(themesPath, Files::isDirectory)) {
            return !stream.iterator().hasNext();
        }
    }

    /**
     * 将 classpath 中的默认主题释放到 data/themes/default/
     */
    private void extractDefaultTheme() {
        try {
            Path defaultDir = Paths.get(THEMES_DIR, DEFAULT_THEME_ID);
            Files.createDirectories(defaultDir);
            ClassPathResource res = new ClassPathResource(CLASSPATH_DEFAULT_THEME);
            if (res.exists()) {
                try (InputStream is = res.getInputStream()) {
                    Files.copy(is, defaultDir.resolve("theme.json"));
                }
                logger.info("已释放默认主题包到 {}", defaultDir);
            } else {
                // classpath 也没有，直接写一份硬编码的
                Files.writeString(defaultDir.resolve("theme.json"),
                        buildHardcodedDefaultTheme(), StandardCharsets.UTF_8);
                logger.info("已写入硬编码默认主题包到 {}", defaultDir);
            }
        } catch (Exception e) {
            logger.error("释放默认主题失败", e);
        }
    }

    private ResponseEntity<String> readClasspathTheme() {
        try {
            ClassPathResource res = new ClassPathResource(CLASSPATH_DEFAULT_THEME);
            if (res.exists()) {
                try (InputStream is = res.getInputStream()) {
                    String json = new String(is.readAllBytes(), StandardCharsets.UTF_8);
                    return ResponseEntity.ok(json);
                }
            }
        } catch (Exception e) {
            logger.error("读取 classpath 主题失败", e);
        }
        return ResponseEntity.ok(buildHardcodedDefaultTheme());
    }

    private String guessAudioContentType(String fileName) {
        String ext = fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase();
        return switch (ext) {
            case "mp3"  -> "audio/mpeg";
            case "wav"  -> "audio/wav";
            case "ogg"  -> "audio/ogg";
            case "m4a"  -> "audio/mp4";
            default     -> "application/octet-stream";
        };
    }

    private String guessImageContentType(String fileName) {
        String ext = fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase();
        return switch (ext) {
            case "svg"  -> "image/svg+xml";
            case "png"  -> "image/png";
            case "jpg", "jpeg" -> "image/jpeg";
            case "webp" -> "image/webp";
            case "gif"  -> "image/gif";
            case "ico"  -> "image/x-icon";
            default     -> "application/octet-stream";
        };
    }

    /**
     * 硬编码的默认主题 JSON（兜底方案）
     */
    private String buildHardcodedDefaultTheme() {
        return """
        {
          "id": "default",
          "name": "默认",
          "nameEn": "Default",
          "nameJa": "デフォルト",
          "description": "简洁高效的默认主题，轻柔的合成音效",
          "version": "1.0",
          "author": "Frontend-Killer",
          "sounds": {
            "click":          { "type": "synth", "freq": 880,  "freqEnd": 700,  "wave": "sine",     "duration": 0.05, "volume": 0.25 },
            "success":        { "type": "synth", "freq": 523,  "freqEnd": 1047, "wave": "sine",     "duration": 0.3,  "volume": 0.35 },
            "error":          { "type": "synth", "freq": 400,  "freqEnd": 200,  "wave": "sawtooth", "duration": 0.3,  "volume": 0.25 },
            "notification":   { "type": "synth", "freq": 660,  "freqEnd": 880,  "wave": "sine",     "duration": 0.15, "volume": 0.30 },
            "task_complete":  { "type": "synth", "freq": 440,  "freqEnd": 880,  "wave": "triangle", "duration": 0.4,  "volume": 0.35 },
            "task_fail":      { "type": "synth", "freq": 350,  "freqEnd": 150,  "wave": "sawtooth", "duration": 0.4,  "volume": 0.25 },
            "warning":        { "type": "synth", "freq": 600,  "freqEnd": 400,  "wave": "square",   "duration": 0.2,  "volume": 0.20 },
            "theme_switch":   { "type": "synth", "freq": 440,  "freqEnd": 880,  "wave": "sine",     "duration": 0.5,  "volume": 0.30 }
          }
        }
        """;
    }
}

package com.gamelist.controller;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gamelist.model.WebPlayerSystem;
import com.gamelist.service.BiosService;
import com.gamelist.service.GameLaunchException;
import com.gamelist.service.GameLaunchService;
import com.gamelist.service.GameModeFolderService;
import com.gamelist.service.GameModeSettingsService;
import com.gamelist.service.WebPlayerCatalogService;
import com.gamelist.service.WebPlayerCoreService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 游戏模式（EmulatorJS）后端 API：机种目录、BIOS 导入/状态、平台游戏设置。
 * <p>
 * 仅提供玩家自有 BIOS 文件的识别与规范命名归档，不提供也不下载任何 BIOS 内容。
 */
@RestController
@RequestMapping("/api/gamemode")
public class GameModeController {

    private static final Logger logger = LoggerFactory.getLogger(GameModeController.class);

    @Autowired
    private WebPlayerCatalogService catalogService;

    @Autowired
    private BiosService biosService;

    @Autowired
    private GameModeSettingsService settingsService;

    @Autowired
    private GameModeFolderService folderService;

    @Autowired
    private WebPlayerCoreService coreService;

    @Autowired
    private GameLaunchService gameLaunchService;

    @Autowired
    private ObjectMapper objectMapper;

    /** EmulatorJS 机种目录（全部官方系统文档机种，含无 BIOS 表的机种） */
    @GetMapping("/systems")
    public ResponseEntity<Map<String, Object>> getSystems() {
        List<WebPlayerSystem> systems = catalogService.getSystems();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.putAll(catalogService.getMeta());
        result.put("count", systems.size());
        result.put("systems", systems);
        return ResponseEntity.ok(result);
    }

    /** BIOS 状态：data/bios（按机种分文件夹 + 旧版根目录兼容）已安装文件清单 + 各机种 BIOS 项检测结果/缺失提醒 */
    @GetMapping("/bios/status")
    public ResponseEntity<Map<String, Object>> getBiosStatus() {
        return ResponseEntity.ok(biosService.getStatus());
    }

    /** 单个机种的 BIOS 状态 */
    @GetMapping("/bios/status/{systemKey}")
    public ResponseEntity<Map<String, Object>> getBiosSystemStatus(@PathVariable String systemKey) {
        Map<String, Object> status = biosService.getSystemStatus(systemKey);
        if (status == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(error("未知机种: " + systemKey));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("system", status);
        return ResponseEntity.ok(result);
    }

    /**
     * 批量导入 BIOS：同时支持 ZIP 与文件夹（多文件），逐文件按 MD5 → 规范文件名/别名 → 归一化命名 → 正则提取命名识别，
     * 并按机种写入 data/bios/{systemKey}/{规范文件名}。
     * <p>
     * multipart 字段名支持 {@code files}（多文件/文件夹）、{@code file}（单文件）、{@code zip}（单个 ZIP）。
     * 文件名以 .zip 结尾的按压缩包展开扫描，其余按单个 BIOS 候选文件处理。
     */
    @PostMapping("/bios/upload")
    public ResponseEntity<Map<String, Object>> uploadBios(
            @RequestParam(value = "files", required = false) MultipartFile[] files,
            @RequestParam(value = "file", required = false) MultipartFile singleFile,
            @RequestParam(value = "zip", required = false) MultipartFile zipFile) {
        List<MultipartFile> collected = new ArrayList<>();
        if (files != null) {
            for (MultipartFile file : files) {
                if (file != null) {
                    collected.add(file);
                }
            }
        }
        if (singleFile != null) {
            collected.add(singleFile);
        }
        if (zipFile != null) {
            collected.add(zipFile);
        }
        if (collected.isEmpty()) {
            return ResponseEntity.badRequest().body(error("请选择要导入的 BIOS 文件、ZIP 或文件夹"));
        }
        try {
            Map<String, Object> report = biosService.importFiles(collected.toArray(new MultipartFile[0]));
            return ResponseEntity.ok(report);
        } catch (Exception e) {
            logger.error("BIOS 导入失败: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(error("BIOS 导入失败: " + e.getMessage()));
        }
    }

    /**
     * 按平台手动精确指定导入 BIOS：把文件按指定机种的指定 BIOS 条目写入 data/bios/{systemKey}/。
     * <p>
     * 不匹配 MD5/文件名，只检查扩展名是否属于该机种 BIOS 表（含别名）允许的扩展名集合，不做 MD5 验证；
     * 入库后标记为手动指定（verification=manual），不产生哈希不一致告警，并可在平台设置中选用。
     * multipart 字段：{@code systemKey}（机种 key）、{@code targetFile}（该机种 BIOS 条目规范文件名）、{@code file}。
     */
    @PostMapping("/bios/assign")
    public ResponseEntity<Map<String, Object>> assignBios(
            @RequestParam(value = "systemKey", required = false) String systemKey,
            @RequestParam(value = "targetFile", required = false) String targetFile,
            @RequestParam(value = "file", required = false) MultipartFile file) {
        if (systemKey == null || systemKey.isBlank()) {
            return ResponseEntity.badRequest().body(error("请指定机种 systemKey"));
        }
        String key = systemKey.trim();
        if (catalogService.findByKey(key) == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error("未知机种: " + systemKey));
        }
        if (file == null) {
            return ResponseEntity.badRequest().body(error("请选择要导入的 BIOS 文件（multipart 字段 file）"));
        }
        try {
            Map<String, Object> report = biosService.assignBios(key, targetFile, file);
            return ResponseEntity.ok(report);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(error(e.getMessage()));
        } catch (Exception e) {
            logger.error("BIOS 手动指定导入失败: systemKey={}, targetFile={}, {}", key, targetFile, e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(error("BIOS 手动指定导入失败: " + e.getMessage()));
        }
    }

    /**
     * 按平台（机种）上传 BIOS：需指定机种 systemKey，可选分组 groupId（单分组机种可省略）。
     * 文件名/别名或 MD5 命中该机种 BIOS 表时按规范条目入库；未命中且分组 allowCustom、扩展名允许时，
     * 保留清洗后的原文件名存入 data/bios/{systemKey}/ 作为自定义候选，上传后出现在平台设置下拉框中。
     */
    @PostMapping("/bios/system-upload")
    public ResponseEntity<Map<String, Object>> uploadSystemBios(
            @RequestParam(value = "systemKey", required = false) String systemKey,
            @RequestParam(value = "groupId", required = false) String groupId,
            @RequestParam(value = "file", required = false) MultipartFile file) {
        if (systemKey == null || systemKey.isBlank()) {
            return ResponseEntity.badRequest().body(error("请指定机种 systemKey"));
        }
        String key = systemKey.trim();
        if (catalogService.findByKey(key) == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error("未知机种: " + systemKey));
        }
        if (file == null || file.isEmpty()) {
            return ResponseEntity.badRequest().body(error("请选择要上传的 BIOS 文件（multipart 字段 file）"));
        }
        try {
            return ResponseEntity.ok(biosService.uploadSystemBios(key, groupId, file));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(error(e.getMessage()));
        } catch (Exception e) {
            logger.error("BIOS 平台上传失败: systemKey={}, groupId={}, {}", key, groupId, e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(error("BIOS 平台上传失败: " + e.getMessage()));
        }
    }

    /**
     * 自定义 BIOS 注入别名：把 data/bios/{systemKey}/ 下已安装的 BIOS 文件（含自定义文件名）
     * 以核心可识别的规范文件名（injectName）作为 URL 末段返回，供 EmulatorJS 按规范名写入虚拟文件系统。
     * source 必须对应该机种当前已安装的条目（entries[].file），路径必须位于 BIOS 目录内。支持 HEAD。
     */
    @GetMapping("/bios/inject/{systemKey}/{injectName}")
    public void injectBios(@PathVariable String systemKey, @PathVariable String injectName,
            @RequestParam(value = "source", required = false) String source,
            HttpServletRequest request, HttpServletResponse response) throws IOException {
        Map<String, Object> status = systemKey == null || systemKey.isBlank()
                ? null : biosService.getSystemStatus(systemKey.trim());
        if (status == null) {
            writeJsonError(response, HttpServletResponse.SC_NOT_FOUND, "未知机种: " + systemKey);
            return;
        }
        if (source == null || source.isBlank()) {
            writeJsonError(response, HttpServletResponse.SC_BAD_REQUEST, "请指定 BIOS 文件（source）");
            return;
        }
        String relative = null;
        if (status.get("entries") instanceof List) {
            for (Object row : (List<?>) status.get("entries")) {
                if (!(row instanceof Map)) {
                    continue;
                }
                Map<?, ?> entry = (Map<?, ?>) row;
                Object file = entry.get("file");
                Object path = entry.get("path");
                if (source.equals(file) && path != null && !String.valueOf(path).isBlank()) {
                    relative = String.valueOf(path);
                    break;
                }
            }
        }
        if (relative == null) {
            writeJsonError(response, HttpServletResponse.SC_NOT_FOUND, "未找到已安装的 BIOS 文件: " + source);
            return;
        }
        Path baseDir = Paths.get(String.valueOf(status.get("biosDir"))).toAbsolutePath().normalize();
        Path target = baseDir.resolve(relative).normalize();
        if (!target.startsWith(baseDir) || !Files.isRegularFile(target)) {
            writeJsonError(response, HttpServletResponse.SC_NOT_FOUND, "BIOS 文件不存在: " + source);
            return;
        }
        long length;
        try {
            length = Files.size(target);
        } catch (IOException e) {
            writeJsonError(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "读取 BIOS 文件失败: " + e.getMessage());
            return;
        }
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType("application/octet-stream");
        response.setHeader("Cache-Control", "no-cache");
        response.setContentLengthLong(length);
        if ("HEAD".equalsIgnoreCase(request.getMethod()) || length <= 0) {
            return;
        }
        try (InputStream in = Files.newInputStream(target)) {
            OutputStream out = response.getOutputStream();
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            out.flush();
        } catch (IOException e) {
            logger.debug("BIOS 注入流传输中断: systemKey={}, source={}, {}", systemKey, source, e.getMessage());
        }
    }

    /**
     * 游戏模式 BIOS 打包流：把指定机种已安装的多个 BIOS 条目打成一个扁平 ZIP，
     * 供 EmulatorJS 通过单个 EJS_biosUrl 下载后在浏览器端解压写入虚拟文件系统。
     * ZIP 条目名使用条目 injectName（自定义文件以规范别名注入），否则用条目文件名；
     * 仅允许打包该机种 BIOS 表内且当前已安装的规范文件，未知或未安装的条目会被忽略。
     * 支持 HEAD（EmulatorJS 会先 HEAD 校验缓存）。
     */
    @GetMapping("/bios/bundle")
    public void bundleBios(@RequestParam(value = "systemKey", required = false) String systemKey,
            @RequestParam(value = "files", required = false) String files,
            HttpServletRequest request, HttpServletResponse response) throws IOException {
        String key = systemKey == null ? "" : systemKey.trim();
        Map<String, Object> status = key.isEmpty() ? null : biosService.getSystemStatus(key);
        if (status == null) {
            writeJsonError(response, HttpServletResponse.SC_NOT_FOUND, "未知机种: " + systemKey);
            return;
        }
        Map<String, String> installedPaths = new LinkedHashMap<>();
        Map<String, String> installedInjectNames = new LinkedHashMap<>();
        if (status.get("entries") instanceof List) {
            for (Object row : (List<?>) status.get("entries")) {
                if (!(row instanceof Map)) {
                    continue;
                }
                Map<?, ?> entry = (Map<?, ?>) row;
                Object file = entry.get("file");
                Object path = entry.get("path");
                if (file != null && path != null && !String.valueOf(path).isBlank()) {
                    installedPaths.put(String.valueOf(file), String.valueOf(path));
                    Object injectName = entry.get("injectName");
                    if (injectName != null && !String.valueOf(injectName).isBlank()) {
                        installedInjectNames.put(String.valueOf(file), String.valueOf(injectName));
                    }
                }
            }
        }
        List<String> requested = new ArrayList<>();
        if (files != null) {
            for (String part : files.split(",")) {
                String trimmed = part.trim();
                if (!trimmed.isEmpty() && !requested.contains(trimmed)) {
                    requested.add(trimmed);
                }
            }
        }
        if (requested.isEmpty()) {
            writeJsonError(response, HttpServletResponse.SC_BAD_REQUEST, "请指定要打包的 BIOS 文件（files）");
            return;
        }
        Path baseDir = Paths.get(String.valueOf(status.get("biosDir"))).toAbsolutePath().normalize();
        List<String> names = new ArrayList<>();
        List<Path> paths = new ArrayList<>();
        for (String file : requested) {
            String relative = installedPaths.get(file);
            if (relative == null) {
                continue;
            }
            String injectName = installedInjectNames.get(file);
            String entryName = injectName != null && !injectName.isBlank() ? injectName : file;
            if (names.contains(entryName)) {
                continue;
            }
            Path target = baseDir.resolve(relative).normalize();
            if (!target.startsWith(baseDir) || !Files.isRegularFile(target)) {
                continue;
            }
            names.add(entryName);
            paths.add(target);
        }
        if (paths.isEmpty()) {
            writeJsonError(response, HttpServletResponse.SC_NOT_FOUND, "未找到可打包的已安装 BIOS 文件");
            return;
        }
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(buffer)) {
            for (int i = 0; i < paths.size(); i++) {
                zip.putNextEntry(new ZipEntry(names.get(i)));
                Files.copy(paths.get(i), zip);
                zip.closeEntry();
            }
        }
        byte[] payload = buffer.toByteArray();
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType("application/zip");
        response.setHeader("Cache-Control", "no-cache");
        response.setContentLength(payload.length);
        if ("HEAD".equalsIgnoreCase(request.getMethod())) {
            return;
        }
        OutputStream out = response.getOutputStream();
        out.write(payload);
        out.flush();
    }

    // ==================== 核心（Core）管理 ====================

    /** 核心目录状态：已安装核心清单与种子已知但缺失的核心 */
    @GetMapping("/cores/status")
    public ResponseEntity<Map<String, Object>> getCoresStatus() {
        return ResponseEntity.ok(coreService.getStatus());
    }

    /**
     * 导入核心（Core）文件：支持多文件 / 单个 ZIP 压缩包。
     * 按 EmulatorJS 规范命名归档到 data/webplayer/cores/（*-wasm.data、reports/{core}.json、ppsspp-assets.zip）。
     * multipart 字段名支持 {@code files}（多文件）、{@code file}（单文件）。
     */
    @PostMapping("/cores/upload")
    public ResponseEntity<Map<String, Object>> uploadCores(
            @RequestParam(value = "files", required = false) MultipartFile[] files,
            @RequestParam(value = "file", required = false) MultipartFile singleFile) {
        List<MultipartFile> collected = new ArrayList<>();
        if (files != null) {
            for (MultipartFile file : files) {
                if (file != null) {
                    collected.add(file);
                }
            }
        }
        if (singleFile != null) {
            collected.add(singleFile);
        }
        if (collected.isEmpty()) {
            return ResponseEntity.badRequest().body(error("请选择要导入的核心（Core）文件或 ZIP 压缩包"));
        }
        try {
            Map<String, Object> report = coreService.importFiles(collected.toArray(new MultipartFile[0]));
            return ResponseEntity.ok(report);
        } catch (Exception e) {
            logger.error("核心导入失败: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(error("核心导入失败: " + e.getMessage()));
        }
    }

    // ==================== 游戏启动与 ROM 流 ====================

    /**
     * 启动链接口：校验平台启用 / 核心已安装 / ROM 文件存在 / 必需 BIOS 已满足，
     * 返回播放页所需的 EmulatorJS 启动参数。
     * force=true（强制运行）跳过本地核心已安装校验，交由 EmulatorJS 尝试从官方 CDN 获取核心。
     */
    @GetMapping("/games/{gameId}/launch")
    public ResponseEntity<Map<String, Object>> launchGame(@PathVariable Long gameId,
            @RequestParam(value = "force", required = false, defaultValue = "false") boolean force,
            @RequestParam(value = "format", required = false) String format) {
        try {
            return ResponseEntity.ok(gameLaunchService.buildLaunch(gameId, force, format));
        } catch (GameLaunchException e) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("success", false);
            body.put("code", e.getCode());
            body.put("message", e.getMessage());
            if (e.getDetails() != null) {
                body.putAll(e.getDetails());
            }
            return ResponseEntity.status(e.getHttpStatus()).body(body);
        } catch (Exception e) {
            logger.error("构建游戏启动信息失败: gameId={}, {}", gameId, e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error("启动失败: " + e.getMessage()));
        }
    }

    /** ROM 流（不带文件名）：支持 HEAD 与 HTTP Range */
    @GetMapping("/rom/{gameId}")
    public void streamRom(@PathVariable Long gameId, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        serveRom(gameId, request, response);
    }

    /** ROM 流（带文件名，供 EmulatorJS 文件名识别与 IndexedDB 缓存）：支持 HEAD 与 HTTP Range */
    @GetMapping("/rom/{gameId}/{filename}")
    public void streamRomNamed(@PathVariable Long gameId, @PathVariable String filename,
            HttpServletRequest request, HttpServletResponse response) throws IOException {
        serveRom(gameId, request, response);
    }

    private void serveRom(Long gameId, HttpServletRequest request, HttpServletResponse response) throws IOException {
        GameLaunchService.RomFile rom;
        try {
            rom = gameLaunchService.resolveRom(gameId, request.getParameter("format"));
        } catch (GameLaunchException e) {
            response.setStatus(e.getHttpStatus());
            response.setContentType("application/json;charset=UTF-8");
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("success", false);
            body.put("code", e.getCode());
            body.put("message", e.getMessage());
            if (e.getDetails() != null) {
                body.putAll(e.getDetails());
            }
            response.getWriter().write(objectMapper.writeValueAsString(body));
            return;
        }

        long length = rom.getSize();
        long start = 0;
        long end = length - 1;
        boolean partial = false;
        String rangeHeader = request.getHeader("Range");
        if (rangeHeader != null && !rangeHeader.isBlank()
                && rangeHeader.trim().toLowerCase(Locale.ROOT).startsWith("bytes=")) {
            long[] range = parseRange(rangeHeader.trim().substring(6), length);
            if (range == null) {
                response.setStatus(HttpServletResponse.SC_REQUESTED_RANGE_NOT_SATISFIABLE);
                response.setHeader("Accept-Ranges", "bytes");
                response.setHeader("Content-Range", "bytes */" + length);
                return;
            }
            start = range[0];
            end = range[1];
            partial = true;
        }

        long contentLength = partial ? (end - start + 1) : Math.max(length, 0);
        response.setHeader("Accept-Ranges", "bytes");
        response.setHeader("Cache-Control", "no-cache");
        response.setContentType("application/octet-stream");
        if (partial) {
            response.setStatus(HttpServletResponse.SC_PARTIAL_CONTENT);
            response.setHeader("Content-Range", "bytes " + start + "-" + end + "/" + length);
        } else {
            response.setStatus(HttpServletResponse.SC_OK);
        }
        response.setContentLengthLong(contentLength);

        if ("HEAD".equalsIgnoreCase(request.getMethod()) || contentLength <= 0) {
            return;
        }

        try (RandomAccessFile raf = new RandomAccessFile(rom.getPath().toFile(), "r")) {
            raf.seek(start);
            OutputStream out = response.getOutputStream();
            byte[] buffer = new byte[64 * 1024];
            long remaining = contentLength;
            while (remaining > 0) {
                int read = raf.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                if (read < 0) {
                    break;
                }
                out.write(buffer, 0, read);
                remaining -= read;
            }
            out.flush();
        } catch (IOException e) {
            // 客户端中止下载（拖动进度 / 切换核心）属常见场景，仅 debug 记录
            logger.debug("ROM 流传输中断: gameId={}, {}", gameId, e.getMessage());
        }
    }

    /** 解析单个字节范围（bytes=start-end / start- / -suffix）；不可满足或非法时返回 null */
    private long[] parseRange(String spec, long length) {
        if (spec == null || spec.isEmpty() || length <= 0) {
            return null;
        }
        String trimmed = spec.trim();
        int comma = trimmed.indexOf(',');
        if (comma >= 0) {
            trimmed = trimmed.substring(0, comma).trim();
        }
        int dash = trimmed.indexOf('-');
        if (dash < 0) {
            return null;
        }
        String startStr = trimmed.substring(0, dash).trim();
        String endStr = trimmed.substring(dash + 1).trim();
        try {
            long start;
            long end;
            if (startStr.isEmpty()) {
                if (endStr.isEmpty()) {
                    return null;
                }
                long suffix = Long.parseLong(endStr);
                if (suffix <= 0) {
                    return null;
                }
                start = Math.max(0, length - suffix);
                end = length - 1;
            } else {
                start = Long.parseLong(startStr);
                if (start < 0 || start >= length) {
                    return null;
                }
                if (endStr.isEmpty()) {
                    end = length - 1;
                } else {
                    end = Long.parseLong(endStr);
                    if (end < start) {
                        return null;
                    }
                    if (end >= length) {
                        end = length - 1;
                    }
                }
            }
            return new long[] { start, end };
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 平台列表（含 EmulatorJS 机种映射、设置与 BIOS 就绪状态；仅包含已绑定支持机种的平台） */
    @GetMapping("/settings/platforms")
    public ResponseEntity<Map<String, Object>> listPlatformSettings() {
        List<Map<String, Object>> platforms = settingsService.listPlatforms();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("count", platforms.size());
        result.put("platforms", platforms);
        result.put("folders", folderService.listFolders());
        return ResponseEntity.ok(result);
    }

    /** 单个平台设置 */
    @GetMapping("/settings/platforms/{platformId}")
    public ResponseEntity<Map<String, Object>> getPlatformSettings(@PathVariable Long platformId) {
        Map<String, Object> platform = settingsService.getPlatformSettings(platformId);
        if (platform == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error("平台不存在: " + platformId));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("platform", platform);
        return ResponseEntity.ok(result);
    }

    /** 保存平台设置 */
    @PutMapping("/settings/platforms/{platformId}")
    public ResponseEntity<Map<String, Object>> savePlatformSettings(@PathVariable Long platformId,
            @RequestBody(required = false) Map<String, Object> body) {
        try {
            Map<String, Object> platform = settingsService.savePlatformSettings(platformId, body);
            if (platform == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error("平台不存在: " + platformId));
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("message", "平台设置已保存");
            result.put("platform", platform);
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(error(e.getMessage()));
        } catch (Exception e) {
            logger.error("保存平台设置失败: platformId={}, {}", platformId, e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(error("保存平台设置失败: " + e.getMessage()));
        }
    }

    /** 重置平台设置为默认值 */
    @DeleteMapping("/settings/platforms/{platformId}")
    public ResponseEntity<Map<String, Object>> resetPlatformSettings(@PathVariable Long platformId) {
        try {
            Map<String, Object> platform = settingsService.resetPlatformSettings(platformId);
            if (platform == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error("平台不存在: " + platformId));
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("message", "平台设置已重置为默认值");
            result.put("platform", platform);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            logger.error("重置平台设置失败: platformId={}, {}", platformId, e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(error("重置平台设置失败: " + e.getMessage()));
        }
    }

    // ==================== 系统默认设置 ====================

    /** 系统列表：全部 EmulatorJS 支持的机种及当前默认设置 */
    @GetMapping("/settings/systems")
    public ResponseEntity<Map<String, Object>> listSystemSettings() {
        List<Map<String, Object>> systems = settingsService.listSystems();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("count", systems.size());
        result.put("systems", systems);
        return ResponseEntity.ok(result);
    }

    /** 单个系统默认设置 */
    @GetMapping("/settings/systems/{systemKey}")
    public ResponseEntity<Map<String, Object>> getSystemSettings(@PathVariable String systemKey) {
        Map<String, Object> system = settingsService.getSystemSettings(systemKey);
        if (system == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error("机种不存在: " + systemKey));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("system", system);
        return ResponseEntity.ok(result);
    }

    /** 保存系统默认设置 */
    @PutMapping("/settings/systems/{systemKey}")
    public ResponseEntity<Map<String, Object>> saveSystemSettings(@PathVariable String systemKey,
            @RequestBody(required = false) Map<String, Object> body) {
        try {
            Map<String, Object> system = settingsService.saveSystemSettings(systemKey, body);
            if (system == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error("机种不存在: " + systemKey));
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("message", "系统设置已保存");
            result.put("system", system);
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(error(e.getMessage()));
        } catch (Exception e) {
            logger.error("保存系统设置失败: systemKey={}, {}", systemKey, e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(error("保存系统设置失败: " + e.getMessage()));
        }
    }

    /** 重置系统设置为内置默认 */
    @DeleteMapping("/settings/systems/{systemKey}")
    public ResponseEntity<Map<String, Object>> resetSystemSettings(@PathVariable String systemKey) {
        try {
            Map<String, Object> system = settingsService.resetSystemSettings(systemKey);
            if (system == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error("机种不存在: " + systemKey));
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("message", "系统设置已重置为内置默认");
            result.put("system", system);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            logger.error("重置系统设置失败: systemKey={}, {}", systemKey, e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(error("重置系统设置失败: " + e.getMessage()));
        }
    }

    // ==================== 游戏级设置 ====================

    /** 存在游戏级覆盖的游戏 ID 列表（可按平台过滤） */
    @GetMapping("/settings/games/overrides")
    public ResponseEntity<Map<String, Object>> listGameOverrides(
            @RequestParam(value = "platformId", required = false) Long platformId) {
        List<Long> gameIds = settingsService.listGameOverrideIds(platformId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("platformId", platformId);
        result.put("gameIds", gameIds);
        return ResponseEntity.ok(result);
    }

    /** 单个游戏设置（含平台与系统继承信息） */
    @GetMapping("/settings/games/{gameId}")
    public ResponseEntity<Map<String, Object>> getGameSettings(@PathVariable Long gameId) {
        Map<String, Object> game = settingsService.getGameSettings(gameId);
        if (game == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error("游戏不存在: " + gameId));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("game", game);
        return ResponseEntity.ok(result);
    }

    /** 保存游戏设置 */
    @PutMapping("/settings/games/{gameId}")
    public ResponseEntity<Map<String, Object>> saveGameSettings(@PathVariable Long gameId,
            @RequestBody(required = false) Map<String, Object> body) {
        try {
            Map<String, Object> game = settingsService.saveGameSettings(gameId, body);
            if (game == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error("游戏不存在: " + gameId));
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("message", "游戏设置已保存");
            result.put("game", game);
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(error(e.getMessage()));
        } catch (Exception e) {
            logger.error("保存游戏设置失败: gameId={}, {}", gameId, e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(error("保存游戏设置失败: " + e.getMessage()));
        }
    }

    /** 重置游戏设置为继承平台 */
    @DeleteMapping("/settings/games/{gameId}")
    public ResponseEntity<Map<String, Object>> resetGameSettings(@PathVariable Long gameId) {
        try {
            Map<String, Object> game = settingsService.resetGameSettings(gameId);
            if (game == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error("游戏不存在: " + gameId));
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("message", "游戏设置已重置为继承平台");
            result.put("game", game);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            logger.error("重置游戏设置失败: gameId={}, {}", gameId, e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(error("重置游戏设置失败: " + e.getMessage()));
        }
    }

    // ==================== 平台目录层次 ====================

    /** 全部平台目录 */
    @GetMapping("/settings/folders")
    public ResponseEntity<Map<String, Object>> listFolders() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("folders", folderService.listFolders());
        return ResponseEntity.ok(result);
    }

    /** 新建平台目录 */
    @PostMapping("/settings/folders")
    public ResponseEntity<Map<String, Object>> createFolder(@RequestBody(required = false) Map<String, Object> body) {
        try {
            Map<String, Object> folder = folderService.createFolder(body);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("message", "目录已创建");
            result.put("folder", folder);
            result.put("folders", folderService.listFolders());
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(error(e.getMessage()));
        } catch (Exception e) {
            logger.error("新建平台目录失败: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(error("新建平台目录失败: " + e.getMessage()));
        }
    }

    /** 编辑平台目录（重命名 / 移动到其它上级目录） */
    @PutMapping("/settings/folders/{folderId}")
    public ResponseEntity<Map<String, Object>> updateFolder(@PathVariable Long folderId,
            @RequestBody(required = false) Map<String, Object> body) {
        try {
            Map<String, Object> folder = folderService.updateFolder(folderId, body);
            if (folder == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error("目录不存在: " + folderId));
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("message", "目录已更新");
            result.put("folder", folder);
            result.put("folders", folderService.listFolders());
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(error(e.getMessage()));
        } catch (Exception e) {
            logger.error("编辑平台目录失败: folderId={}, {}", folderId, e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(error("编辑平台目录失败: " + e.getMessage()));
        }
    }

    /** 删除平台目录（子目录与平台归属迁移到上一级目录） */
    @DeleteMapping("/settings/folders/{folderId}")
    public ResponseEntity<Map<String, Object>> deleteFolder(@PathVariable Long folderId) {
        try {
            boolean deleted = folderService.deleteFolder(folderId);
            if (!deleted) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error("目录不存在: " + folderId));
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("message", "目录已删除");
            result.put("folders", folderService.listFolders());
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            logger.error("删除平台目录失败: folderId={}, {}", folderId, e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(error("删除平台目录失败: " + e.getMessage()));
        }
    }

    /** 设置平台所属目录（folderId 为空表示移出目录 / 未归类） */
    @PutMapping("/settings/platforms/{platformId}/folder")
    public ResponseEntity<Map<String, Object>> assignPlatformFolder(@PathVariable Long platformId,
            @RequestBody(required = false) Map<String, Object> body) {
        try {
            Map<String, Object> assigned = folderService.assignPlatformFolder(platformId, body);
            if (assigned == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error("平台不存在: " + platformId));
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("message", "所属目录已更新");
            result.put("platformId", assigned.get("platformId"));
            result.put("folderId", assigned.get("folderId"));
            result.put("folders", folderService.listFolders());
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(error(e.getMessage()));
        } catch (Exception e) {
            logger.error("设置平台目录归属失败: platformId={}, {}", platformId, e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(error("设置平台目录归属失败: " + e.getMessage()));
        }
    }

    private Map<String, Object> error(String message) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", false);
        result.put("message", message);
        return result;
    }

    private void writeJsonError(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(objectMapper.writeValueAsString(error(message)));
    }
}

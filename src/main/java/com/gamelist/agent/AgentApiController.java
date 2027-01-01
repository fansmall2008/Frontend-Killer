package com.gamelist.agent;

import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Agent API v1（只读游戏服务端接口），契约见 {@code docs/agent-api-v1.md} 第 4 节。
 * 除 {@code POST /register} 外全部由 {@link AgentAuthFilter} 完成 Bearer Token 鉴权，
 * 鉴权通过后的调用方身份见 {@link AgentPrincipal#REQUEST_ATTR}。
 */
@RestController
@RequestMapping("/api/agent/v1")
public class AgentApiController {

    private static final Logger logger = LoggerFactory.getLogger(AgentApiController.class);
    private static final int BUFFER_SIZE = 64 * 1024;

    private final AgentLibraryService libraryService;
    private final AgentAuthService authService;
    private final AgentControlService controlService;
    private final AgentCommandService commandService;
    private final ObjectMapper objectMapper;

    public AgentApiController(AgentLibraryService libraryService, AgentAuthService authService,
            AgentControlService controlService, AgentCommandService commandService, ObjectMapper objectMapper) {
        this.libraryService = libraryService;
        this.authService = authService;
        this.controlService = controlService;
        this.commandService = commandService;
        this.objectMapper = objectMapper;
    }

    // ==================== 注册 / 元信息 / 心跳 ====================

    /** POST /register：设备注册（唯一匿名接口，受服务开关与 IP 限速保护） */
    @PostMapping("/register")
    public ResponseEntity<Map<String, Object>> register(@RequestBody(required = false) Map<String, Object> body,
            HttpServletRequest request) {
        if (!authService.isServiceEnabled()) {
            throw new AgentApiException("SERVICE_DISABLED", 403, "FK 游戏服务未开启");
        }
        String ip = request.getRemoteAddr();
        authService.checkRegisterRateLimit(ip);
        String pairCode = body == null ? null : asString(body.get("pairCode"));
        if (pairCode == null || pairCode.isBlank()) {
            throw new AgentApiException("PAIR_CODE_INVALID", 400, "注册码无效");
        }
        AgentAuthService.RegisterResult result = authService.register(pairCode,
                asString(body.get("name")), asString(body.get("os")), asString(body.get("arch")),
                asString(body.get("hostname")), asString(body.get("agentVersion")),
                ip, request.getHeader("User-Agent"));
        Map<String, Object> device = new LinkedHashMap<>();
        device.put("id", result.deviceUid());
        device.put("name", result.name());
        device.put("createdAt", result.createdAtIso());
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("protocol", AgentLibraryService.PROTOCOL);
        resp.put("server", libraryService.serverInfo());
        resp.put("device", device);
        resp.put("token", result.token());
        return ResponseEntity.ok(resp);
    }

    /** GET /meta：服务端元信息与能力协商 */
    @GetMapping("/meta")
    public Map<String, Object> meta() {
        return libraryService.buildMeta();
    }

    /** POST /heartbeat：心跳（可选）；可上报可玩系统 playableSystems 与当前运行游戏 runningGameId */
    @PostMapping("/heartbeat")
    public Map<String, Object> heartbeat(@RequestBody(required = false) Map<String, Object> body,
            HttpServletRequest request) {
        AgentPrincipal principal = principal(request);
        String agentVersion = body == null ? null : asString(body.get("agentVersion"));
        boolean hasPlayableSystems = body != null && body.containsKey("playableSystems");
        List<String> playableSystems = hasPlayableSystems ? parsePlayableSystems(body.get("playableSystems")) : null;
        boolean hasRunningGameId = body != null && body.containsKey("runningGameId");
        Long runningGameId = hasRunningGameId ? parseRunningGameId(body.get("runningGameId")) : null;
        authService.heartbeat(principal.getDeviceId(), agentVersion, request.getRemoteAddr(),
                request.getHeader("User-Agent"), hasPlayableSystems, playableSystems, hasRunningGameId, runningGameId);
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("protocol", AgentLibraryService.PROTOCOL);
        resp.put("serverTime", System.currentTimeMillis());
        return resp;
    }

    // ==================== 控制通道（v1 增量） ====================

    /** GET /control/stream：控制指令流（SSE 长连接，每设备仅保留一个活跃连接） */
    @GetMapping("/control/stream")
    public SseEmitter controlStream(HttpServletRequest request, HttpServletResponse response) {
        AgentPrincipal principal = principal(request);
        response.setContentType("text/event-stream;charset=UTF-8");
        response.setHeader("Cache-Control", "no-cache");
        response.setHeader("Connection", "keep-alive");
        response.setHeader("X-Accel-Buffering", "no");
        return controlService.openStream(principal.getDeviceId());
    }

    /** POST /control/{commandId}/result：控制指令结果回传 */
    @PostMapping("/control/{commandId}/result")
    public Map<String, Object> reportCommandResult(@PathVariable String commandId,
            @RequestBody(required = false) Map<String, Object> body, HttpServletRequest request) {
        AgentPrincipal principal = principal(request);
        return commandService.reportResult(principal.getDeviceId(), commandId, body);
    }

    // ==================== 平台 ====================

    /** GET /platforms：平台目录（仅含有游戏的平台） */
    @GetMapping("/platforms")
    public Map<String, Object> platforms() {
        return libraryService.listPlatforms();
    }

    /** GET /platforms/{platformId}/icon：平台图标（二进制） */
    @GetMapping("/platforms/{platformId}/icon")
    public void platformIcon(@PathVariable Long platformId, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        Path icon = libraryService.resolvePlatformIcon(platformId);
        String fileName = icon.getFileName() != null ? icon.getFileName().toString() : "icon";
        serveBinary(request, response, icon, fileName, false, contentTypeFor(fileName), "private, max-age=86400");
    }

    /** GET /platforms/{platformId}/bios：平台（机种）BIOS 需求与已安装情况 */
    @GetMapping("/platforms/{platformId}/bios")
    public Map<String, Object> platformBios(@PathVariable Long platformId) {
        return libraryService.getPlatformBios(platformId);
    }

    // ==================== 游戏 ====================

    /** GET /games：游戏列表（分页） */
    @GetMapping("/games")
    public Map<String, Object> games(
            @RequestParam(value = "platformId", required = false) Long platformId,
            @RequestParam(value = "search", required = false) String search,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "pageSize", defaultValue = "50") int pageSize) {
        return libraryService.listGames(platformId, search, page, pageSize);
    }

    /** GET /games/{gameId}：游戏详情 */
    @GetMapping("/games/{gameId}")
    public Map<String, Object> gameDetail(@PathVariable Long gameId) {
        return libraryService.getGameDetail(gameId);
    }

    /** GET /games/{gameId}/files：运行文件清单 */
    @GetMapping("/games/{gameId}/files")
    public Map<String, Object> gameFiles(@PathVariable Long gameId,
            @RequestParam(value = "version", required = false) String version) {
        return libraryService.getGameFiles(gameId, version);
    }

    // ==================== 下载与媒体 ====================

    /** GET /files/{fileId}：下载文件（ROM / 多盘文件 / BIOS），支持 HEAD 与单段 Range */
    @GetMapping("/files/{fileId}")
    public void downloadFile(@PathVariable String fileId, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        AgentLibraryService.ResolvedFile file = libraryService.resolveFile(fileId);
        serveBinary(request, response, file.path(), file.fileName(), true, "application/octet-stream",
                "private, no-cache");
    }

    /** GET /media/{gameId}/{mediaType}：游戏媒体（图片/视频/文档） */
    @GetMapping("/media/{gameId}/{mediaType}")
    public void gameMedia(@PathVariable Long gameId, @PathVariable String mediaType,
            HttpServletRequest request, HttpServletResponse response) throws IOException {
        Path path = libraryService.resolveGameMedia(gameId, mediaType);
        String fileName = path.getFileName() != null ? path.getFileName().toString() : mediaType;
        serveBinary(request, response, path, fileName, false, contentTypeFor(fileName), "private, max-age=86400");
    }

    /** 未匹配的 /api/agent/v1/** 路径统一返回契约错误信封 404 NOT_FOUND */
    @RequestMapping("/**")
    public ResponseEntity<Map<String, Object>> unknownEndpoint() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("code", "NOT_FOUND");
        body.put("message", "接口不存在");
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(body);
    }

    // ==================== 二进制流（HEAD / ETag / Range） ====================

    /**
     * 输出文件流：
     * - ETag = "size-mtime"；If-None-Match 命中 → 304
     * - 支持单段 Range（bytes=start-end / bytes=start- / bytes=-suffix）→ 206；越界 → 416 + Content-Range: bytes *&#47;总大小
     * - HEAD 只回响应头不写 body；客户端中断仅记录 debug 日志
     */
    private void serveBinary(HttpServletRequest request, HttpServletResponse response, Path path, String fileName,
            boolean attachment, String contentType, String cacheControl) throws IOException {
        long length;
        long lastModified;
        try {
            length = Files.size(path);
            lastModified = Files.getLastModifiedTime(path).toMillis();
        } catch (IOException e) {
            throw new AgentApiException("FILE_NOT_FOUND", 404, "文件不存在");
        }
        String etag = "\"" + length + "-" + lastModified + "\"";
        response.setHeader("ETag", etag);
        response.setDateHeader("Last-Modified", (lastModified / 1000L) * 1000L);
        response.setHeader("Accept-Ranges", "bytes");
        response.setHeader("Cache-Control", cacheControl);

        String ifNoneMatch = request.getHeader("If-None-Match");
        if (ifNoneMatch != null && etagMatches(ifNoneMatch, etag)) {
            response.setStatus(HttpServletResponse.SC_NOT_MODIFIED);
            return;
        }

        long start = 0;
        long end = length > 0 ? length - 1 : 0;
        boolean partial = false;
        String rangeHeader = request.getHeader("Range");
        if (rangeHeader != null && !rangeHeader.isBlank() && length > 0) {
            long[] range = parseRange(rangeHeader, length);
            if (range == null) {
                writeRangeNotSatisfiable(response, length);
                return;
            }
            start = range[0];
            end = range[1];
            partial = true;
        }
        long contentLength = length == 0 ? 0 : end - start + 1;
        if (partial) {
            response.setStatus(HttpServletResponse.SC_PARTIAL_CONTENT);
            response.setHeader("Content-Range", "bytes " + start + "-" + end + "/" + length);
        } else {
            response.setStatus(HttpServletResponse.SC_OK);
        }
        response.setContentType(contentType);
        response.setHeader("Content-Disposition", contentDisposition(fileName, attachment));
        response.setContentLengthLong(contentLength);
        if ("HEAD".equalsIgnoreCase(request.getMethod()) || contentLength == 0) {
            return;
        }
        try (RandomAccessFile raf = new RandomAccessFile(path.toFile(), "r")) {
            raf.seek(start);
            OutputStream out = response.getOutputStream();
            byte[] buffer = new byte[BUFFER_SIZE];
            long remaining = contentLength;
            while (remaining > 0) {
                int toRead = (int) Math.min(buffer.length, remaining);
                int read = raf.read(buffer, 0, toRead);
                if (read < 0) {
                    break;
                }
                out.write(buffer, 0, read);
                remaining -= read;
            }
            out.flush();
        } catch (IOException e) {
            logger.debug("Agent 文件流传输中断: file={}, {}", path.getFileName(), e.getMessage());
        }
    }

    private void writeRangeNotSatisfiable(HttpServletResponse response, long length) throws IOException {
        response.reset();
        response.setStatus(HttpServletResponse.SC_REQUESTED_RANGE_NOT_SATISFIABLE);
        response.setHeader("Content-Range", "bytes */" + length);
        response.setHeader("Accept-Ranges", "bytes");
        response.setContentType("application/json;charset=UTF-8");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("code", "RANGE_NOT_SATISFIABLE");
        body.put("message", "请求的范围无法满足");
        objectMapper.writeValue(response.getWriter(), body);
    }

    /** 解析单段 Range：返回 [start, end]（闭区间）；无法解析或越界返回 null */
    private long[] parseRange(String rangeHeader, long length) {
        String header = rangeHeader.trim();
        if (!header.startsWith("bytes=")) {
            return null;
        }
        String spec = header.substring("bytes=".length()).split(",")[0].trim();
        int dash = spec.indexOf('-');
        if (dash < 0) {
            return null;
        }
        String startPart = spec.substring(0, dash).trim();
        String endPart = spec.substring(dash + 1).trim();
        try {
            long start;
            long end;
            if (startPart.isEmpty()) {
                if (endPart.isEmpty()) {
                    return null;
                }
                long suffix = Long.parseLong(endPart);
                if (suffix <= 0) {
                    return null;
                }
                start = Math.max(0, length - suffix);
                end = length - 1;
            } else {
                start = Long.parseLong(startPart);
                end = endPart.isEmpty() ? length - 1 : Long.parseLong(endPart);
                if (end >= length) {
                    end = length - 1;
                }
            }
            if (start < 0 || start >= length || end < start) {
                return null;
            }
            return new long[] { start, end };
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private boolean etagMatches(String ifNoneMatch, String etag) {
        for (String part : ifNoneMatch.split(",")) {
            String candidate = part.trim();
            if (candidate.startsWith("W/")) {
                candidate = candidate.substring(2).trim();
            }
            if ("*".equals(candidate) || candidate.equals(etag)) {
                return true;
            }
        }
        return false;
    }

    private String contentDisposition(String fileName, boolean attachment) {
        String safe = fileName == null || fileName.isBlank() ? "file" : fileName;
        String encoded = URLEncoder.encode(safe, StandardCharsets.UTF_8).replace("+", "%20");
        return (attachment ? "attachment" : "inline") + "; filename=\"" + asciiFallback(safe)
                + "\"; filename*=UTF-8''" + encoded;
    }

    private String asciiFallback(String name) {
        StringBuilder sb = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 0x20 || c > 0x7e || c == '"' || c == '\\') {
                sb.append('_');
            } else {
                sb.append(c);
            }
        }
        String s = sb.toString().trim();
        return s.isEmpty() ? "file" : s;
    }

    private String contentTypeFor(String fileName) {
        String lower = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".ico")) return "image/x-icon";
        if (lower.endsWith(".mp4")) return "video/mp4";
        if (lower.endsWith(".avi")) return "video/x-msvideo";
        if (lower.endsWith(".mkv")) return "video/x-matroska";
        if (lower.endsWith(".webm")) return "video/webm";
        if (lower.endsWith(".pdf")) return "application/pdf";
        return "application/octet-stream";
    }

    private AgentPrincipal principal(HttpServletRequest request) {
        Object attr = request.getAttribute(AgentPrincipal.REQUEST_ATTR);
        if (attr instanceof AgentPrincipal principal) {
            return principal;
        }
        throw new AgentApiException("UNAUTHORIZED", 401, "未鉴权");
    }

    private static String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    /** 解析 playableSystems：须为字符串数组（null 视为空数组），逐项去空白、转小写并去重去空 */
    private static List<String> parsePlayableSystems(Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> items)) {
            throw new AgentApiException("BAD_REQUEST", 400, "playableSystems 必须为字符串数组");
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (Object item : items) {
            if (item == null) {
                continue;
            }
            if (!(item instanceof String text)) {
                throw new AgentApiException("BAD_REQUEST", 400, "playableSystems 必须为字符串数组");
            }
            String value = text.trim().toLowerCase(Locale.ROOT);
            if (!value.isEmpty()) {
                normalized.add(value);
            }
        }
        return new ArrayList<>(normalized);
    }

    /** 解析 runningGameId：数字或 null（null 表示空闲） */
    private static Long parseRunningGameId(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof Number number) {
            return number.longValue();
        }
        if (raw instanceof String text) {
            String trimmed = text.trim();
            if (trimmed.isEmpty()) {
                return null;
            }
            try {
                return Long.parseLong(trimmed);
            } catch (NumberFormatException e) {
                throw new AgentApiException("BAD_REQUEST", 400, "runningGameId 必须为数字或 null");
            }
        }
        throw new AgentApiException("BAD_REQUEST", 400, "runningGameId 必须为数字或 null");
    }

    // ==================== 异常处理 ====================

    @ExceptionHandler(AgentApiException.class)
    public ResponseEntity<Map<String, Object>> handleApiException(AgentApiException e) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("code", e.getCode());
        body.put("message", e.getMessage());
        if (e.getDetails() != null) {
            body.putAll(e.getDetails());
        }
        return ResponseEntity.status(e.getHttpStatus()).body(body);
    }

    @ExceptionHandler({ MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class,
            HttpMessageNotReadableException.class })
    public ResponseEntity<Map<String, Object>> handleBadRequest(Exception e) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("code", "BAD_REQUEST");
        body.put("message", "请求参数格式错误");
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleUnexpected(Exception e) {
        logger.error("Agent API 接口异常: {}", e.getMessage(), e);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("code", "INTERNAL_ERROR");
        body.put("message", "服务端内部错误");
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }
}

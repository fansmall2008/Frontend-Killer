package com.gamelist.agent;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * Agent 游戏服务管理端接口（FK 网页「系统设置 › 游戏服务」使用）。
 * 走网页登录 Cookie 鉴权（AuthFilter），不接受 agent Token。
 * 契约见 {@code docs/agent-api-v1.md} 第 5 节。
 */
@RestController
@RequestMapping("/api/agent-admin")
public class AgentAdminController {

    private static final Logger logger = LoggerFactory.getLogger(AgentAdminController.class);

    private final AgentAuthService authService;
    private final AgentLibraryService libraryService;
    private final AgentCommandService commandService;

    public AgentAdminController(AgentAuthService authService, AgentLibraryService libraryService,
            AgentCommandService commandService) {
        this.authService = authService;
        this.libraryService = libraryService;
        this.commandService = commandService;
    }

    /** 概览：服务开关、设备列表、当前有效注册码过期时间 */
    @GetMapping("/overview")
    public Map<String, Object> overview() {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("enabled", authService.isServiceEnabled());
        resp.put("protocol", AgentLibraryService.PROTOCOL);
        resp.put("serverVersion", libraryService.getServerVersion());
        resp.put("pairCode", authService.getActivePairCode());
        resp.put("devices", authService.listDevices());
        return resp;
    }

    /** 开关游戏服务（关闭后除管理端外的所有 agent 接口返回 403 SERVICE_DISABLED） */
    @PutMapping("/settings")
    public Map<String, Object> updateSettings(@RequestBody(required = false) Map<String, Object> body) {
        Boolean enabled = readBoolean(body, "enabled");
        if (enabled == null) {
            throw new AgentApiException("BAD_REQUEST", 400, "缺少 enabled 参数");
        }
        authService.setServiceEnabled(enabled);
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("enabled", enabled);
        return resp;
    }

    /** 生成一次性注册码（作废之前未使用的注册码；明文只返回这一次） */
    @PostMapping("/pair-codes")
    public Map<String, Object> createPairCode() {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.putAll(authService.createPairCode());
        return resp;
    }

    /** 手动添加设备并直接签发 Token（明文只返回这一次） */
    @PostMapping("/devices")
    public Map<String, Object> addDevice(@RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> created = authService.addDeviceManually(readString(body, "name"));
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.putAll(created);
        return resp;
    }

    /** 设备改名 */
    @PostMapping("/devices/{id}/rename")
    public Map<String, Object> renameDevice(@PathVariable Long id,
            @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> device = authService.renameDevice(id, readString(body, "name"));
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("device", device);
        return resp;
    }

    /** 轮换令牌：旧令牌立即失效，返回新令牌明文（只返回这一次） */
    @PostMapping("/devices/{id}/rotate-token")
    public Map<String, Object> rotateToken(@PathVariable Long id) {
        Map<String, Object> rotated = authService.rotateToken(id);
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.putAll(rotated);
        return resp;
    }

    /** 吊销设备及其全部令牌 */
    @PostMapping("/devices/{id}/revoke")
    public Map<String, Object> revokeDevice(@PathVariable Long id) {
        Map<String, Object> device = authService.revokeDevice(id);
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("device", device);
        return resp;
    }

    /** 向设备下发控制指令（目前仅 launch）：设备未连接控制流 → 409 DEVICE_OFFLINE；游戏不存在 → 404 GAME_NOT_FOUND */
    @PostMapping("/devices/{id}/commands")
    public Map<String, Object> createCommand(@PathVariable Long id,
            @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> command = commandService.createCommand(id, body);
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("command", command);
        return resp;
    }

    /** 最近的控制指令列表（可选 deviceId、limit，默认按创建时间倒序最多 50 条） */
    @GetMapping("/commands")
    public Map<String, Object> listCommands(@RequestParam(value = "deviceId", required = false) Long deviceId,
            @RequestParam(value = "limit", required = false) Integer limit) {
        List<Map<String, Object>> commands = commandService.listCommands(deviceId, limit);
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("commands", commands);
        return resp;
    }

    // ==================== 参数与异常处理 ====================

    private static String readString(Map<String, Object> body, String key) {
        if (body == null) {
            return null;
        }
        Object value = body.get(key);
        return value == null ? null : String.valueOf(value);
    }

    private static Boolean readBoolean(Map<String, Object> body, String key) {
        if (body == null) {
            return null;
        }
        Object value = body.get(key);
        if (value instanceof Boolean b) {
            return b;
        }
        if (value instanceof String s) {
            String t = s.trim();
            if ("true".equalsIgnoreCase(t)) {
                return Boolean.TRUE;
            }
            if ("false".equalsIgnoreCase(t)) {
                return Boolean.FALSE;
            }
        }
        return null;
    }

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

    @ExceptionHandler({ MethodArgumentTypeMismatchException.class, HttpMessageNotReadableException.class })
    public ResponseEntity<Map<String, Object>> handleBadRequest(Exception e) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("code", "BAD_REQUEST");
        body.put("message", "请求参数格式错误");
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleUnexpected(Exception e) {
        logger.error("Agent 管理端接口异常: {}", e.getMessage(), e);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("code", "INTERNAL_ERROR");
        body.put("message", "服务端内部错误");
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }
}

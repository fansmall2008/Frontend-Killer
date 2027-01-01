package com.gamelist.agent;

import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.gamelist.service.LaunchVersionService;

import jakarta.annotation.PreDestroy;

/**
 * Agent 控制指令服务（契约 {@code docs/agent-api-v1.md} 4.12 / 4.13 / 5 节）：
 * <ul>
 *   <li>管理端下发 {@code launch} 指令：校验设备在线后写入 {@code agent_command} 并通过控制流推送</li>
 *   <li>agent 结果回传：按状态机推进（ACCEPTED → RUNNING → COMPLETED/FAILED，可直达 FAILED/REJECTED），
 *       同状态幂等、终态后忽略不同状态</li>
 *   <li>超时过期：指令过期前未收到任何结果（PENDING / SENT）则标记为 EXPIRED</li>
 * </ul>
 */
@Service
public class AgentCommandService {

    private static final Logger logger = LoggerFactory.getLogger(AgentCommandService.class);

    /** v1 仅定义 launch 指令 */
    public static final String TYPE_LAUNCH = "launch";
    /** 指令有效期：30 秒内未收到任何结果视为过期 */
    public static final long COMMAND_TTL_MS = 30_000L;
    /** agent 可上报的状态 */
    private static final Set<String> REPORTABLE_STATUSES =
            Set.of("ACCEPTED", "RUNNING", "COMPLETED", "FAILED", "REJECTED");
    /** 终态：后续不同状态上报被忽略 */
    private static final Set<String> TERMINAL_STATUSES = Set.of("COMPLETED", "FAILED", "REJECTED", "EXPIRED");
    /** 尚未收到任何结果的初始状态（超时后标记 EXPIRED） */
    private static final Set<String> PENDING_STATUSES = Set.of("PENDING", "SENT");
    private static final int DEFAULT_LIST_LIMIT = 50;
    private static final int MAX_LIST_LIMIT = 200;
    private static final long EXPIRE_SWEEP_INTERVAL_SECONDS = 5L;
    private static final String EXPIRED_MESSAGE = "指令已过期，未收到设备响应";
    private static final String UNDELIVERED_MESSAGE = "控制流连接已断开，指令未送达";

    private final JdbcTemplate jdbcTemplate;
    private final AgentControlService controlService;
    private final AgentLibraryService libraryService;
    private final LaunchVersionService launchVersionService;
    private final SecureRandom random = new SecureRandom();
    private final ScheduledExecutorService expiryScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "agent-command-expiry");
        thread.setDaemon(true);
        return thread;
    });

    public AgentCommandService(JdbcTemplate jdbcTemplate, AgentControlService controlService,
            AgentLibraryService libraryService, LaunchVersionService launchVersionService) {
        this.jdbcTemplate = jdbcTemplate;
        this.controlService = controlService;
        this.libraryService = libraryService;
        this.launchVersionService = launchVersionService;
        expiryScheduler.scheduleWithFixedDelay(this::expireStaleSafely, EXPIRE_SWEEP_INTERVAL_SECONDS,
                EXPIRE_SWEEP_INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    private record DeviceRow(String name, String status) {
    }

    private record CommandRow(long deviceId, String status) {
    }

    // ==================== 管理端：下发与查询 ====================

    /** 管理端下发控制指令：校验参数/设备/在线状态/游戏后写入 agent_command 并经控制流推送 */
    public Map<String, Object> createCommand(long deviceId, Map<String, Object> body) {
        Object rawType = body == null ? null : body.get("type");
        String type = trimToNull(asString(rawType));
        if (type == null) {
            type = TYPE_LAUNCH;
        }
        if (!TYPE_LAUNCH.equals(type)) {
            throw new AgentApiException("BAD_REQUEST", 400, "不支持的指令类型: " + type);
        }
        Long gameId = readLong(body == null ? null : body.get("gameId"));
        if (gameId == null) {
            throw new AgentApiException("BAD_REQUEST", 400, "缺少有效的 gameId 参数");
        }
        String version = launchVersionService.normalizeFormat(asString(body.get("version")));

        DeviceRow device = requireDevice(deviceId);
        if (!"ACTIVE".equals(device.status())) {
            throw new AgentApiException("BAD_REQUEST", 400, "设备已吊销，无法下发指令");
        }
        if (!controlService.isOnline(deviceId)) {
            throw new AgentApiException("DEVICE_OFFLINE", 409, "设备未连接控制流，无法下发指令");
        }

        Map<String, Object> game = requireGame(gameId);
        String gameName = pickGameName(game);
        Long platformId = readLong(game.get("platformId"));
        String systemKey = trimToNull(asString(game.get("systemKey")));

        String id = "cmd_" + randomHex(8);
        long now = System.currentTimeMillis();
        long expiresAt = now + COMMAND_TTL_MS;
        Timestamp issuedAtTs = new Timestamp(now);
        Timestamp expiresAtTs = new Timestamp(expiresAt);
        jdbcTemplate.update(
                "INSERT INTO agent_command (id, device_id, type, game_id, game_name, platform_id, system_key, version, "
                        + "status, issued_at, expires_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', ?, ?, CURRENT_TIMESTAMP)",
                id, deviceId, type, gameId, truncate(gameName, 255), platformId, truncate(systemKey, 32), version,
                issuedAtTs, expiresAtTs);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", id);
        payload.put("type", type);
        payload.put("gameId", gameId);
        payload.put("gameName", gameName);
        payload.put("platformId", platformId);
        payload.put("systemKey", systemKey);
        payload.put("version", version);
        payload.put("issuedAt", now);
        payload.put("expiresAt", expiresAt);

        boolean sent = controlService.sendCommand(deviceId, payload);
        if (!sent) {
            jdbcTemplate.update(
                    "UPDATE agent_command SET status = 'FAILED', message = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?",
                    UNDELIVERED_MESSAGE, id);
            throw new AgentApiException("DEVICE_OFFLINE", 409, "设备未连接控制流，无法下发指令");
        }
        jdbcTemplate.update(
                "UPDATE agent_command SET status = 'SENT', updated_at = CURRENT_TIMESTAMP WHERE id = ? AND status = 'PENDING'",
                id);
        logger.info("已下发控制指令: id={}, deviceId={}, gameId={}, version={}", id, deviceId, gameId, version);

        Map<String, Object> command = new LinkedHashMap<>();
        command.put("id", id);
        command.put("deviceId", deviceId);
        command.put("deviceName", device.name());
        command.put("type", type);
        command.put("status", "SENT");
        command.put("gameId", gameId);
        command.put("gameName", gameName);
        command.put("platformId", platformId);
        command.put("systemKey", systemKey);
        command.put("version", version);
        command.put("message", null);
        command.put("issuedAt", now);
        command.put("expiresAt", expiresAt);
        command.put("updatedAt", System.currentTimeMillis());
        return command;
    }

    /** 最近的控制指令列表：默认按创建时间倒序最多 50 条，可按设备过滤 */
    public List<Map<String, Object>> listCommands(Long deviceId, Integer limit) {
        int size = limit == null || limit <= 0 ? DEFAULT_LIST_LIMIT : Math.min(limit, MAX_LIST_LIMIT);
        String base = "SELECT c.id, c.device_id, d.name AS device_name, c.type, c.status, c.game_id, c.game_name, "
                + "c.platform_id, c.system_key, c.version, c.message, c.issued_at, c.expires_at, c.updated_at "
                + "FROM agent_command c LEFT JOIN agent_device d ON d.id = c.device_id ";
        if (deviceId == null) {
            return jdbcTemplate.query(base + "ORDER BY c.issued_at DESC, c.id DESC LIMIT ?",
                    (rs, i) -> toCommandView(rs), size);
        }
        return jdbcTemplate.query(base + "WHERE c.device_id = ? ORDER BY c.issued_at DESC, c.id DESC LIMIT ?",
                (rs, i) -> toCommandView(rs), deviceId, size);
    }

    // ==================== Agent：结果回传 ====================

    /**
     * agent 上报指令状态：校验 status 与指令归属后按状态机推进。
     * 同状态重复上报幂等成功；终态后或非法转移的上报被忽略，响应返回当前状态。
     */
    public Map<String, Object> reportResult(long deviceId, String commandId, Map<String, Object> body) {
        String status = trimToNull(asString(body == null ? null : body.get("status")));
        if (status == null || !REPORTABLE_STATUSES.contains(status)) {
            throw new AgentApiException("BAD_REQUEST", 400, "status 缺失或不在允许的取值内");
        }
        String message = truncate(trimToNull(asString(body.get("message"))), 512);
        List<CommandRow> rows = jdbcTemplate.query(
                "SELECT device_id, status FROM agent_command WHERE id = ?",
                (rs, i) -> new CommandRow(rs.getLong("device_id"), rs.getString("status")), commandId);
        if (rows.isEmpty() || rows.get(0).deviceId() != deviceId) {
            throw new AgentApiException("COMMAND_NOT_FOUND", 404, "控制指令不存在");
        }
        String current = rows.get(0).status();
        String next = nextStatus(current, status);
        if (next != null) {
            int updated = jdbcTemplate.update(
                    "UPDATE agent_command SET status = ?, message = COALESCE(?, message), updated_at = CURRENT_TIMESTAMP "
                            + "WHERE id = ? AND status = ?",
                    next, message, commandId, current);
            if (updated > 0) {
                current = next;
                if (TERMINAL_STATUSES.contains(next)) {
                    logger.info("控制指令到达终态: id={}, deviceId={}, status={}, message={}",
                            commandId, deviceId, next, message);
                }
            } else {
                String latest = findCommandStatus(commandId);
                if (latest != null) {
                    current = latest;
                }
            }
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("commandId", commandId);
        resp.put("status", current);
        return resp;
    }

    // ==================== 超时过期 ====================

    private void expireStaleSafely() {
        try {
            int updated = jdbcTemplate.update(
                    "UPDATE agent_command SET status = 'EXPIRED', message = COALESCE(message, ?), updated_at = CURRENT_TIMESTAMP "
                            + "WHERE status IN ('PENDING', 'SENT') AND expires_at < ?",
                    EXPIRED_MESSAGE, new Timestamp(System.currentTimeMillis()));
            if (updated > 0) {
                logger.info("控制指令超时过期: {} 条", updated);
            }
        } catch (Exception e) {
            logger.debug("控制指令过期扫描失败: {}", e.getMessage());
        }
    }

    @PreDestroy
    public void shutdown() {
        expiryScheduler.shutdownNow();
    }

    // ==================== 内部辅助 ====================

    /** 计算状态机推进后的状态；非法转移或无需变更时返回 null */
    private static String nextStatus(String current, String reported) {
        if (TERMINAL_STATUSES.contains(current) || current.equals(reported)) {
            return null;
        }
        boolean allowed = switch (reported) {
            case "ACCEPTED" -> PENDING_STATUSES.contains(current);
            case "RUNNING" -> PENDING_STATUSES.contains(current) || "ACCEPTED".equals(current);
            case "COMPLETED" -> PENDING_STATUSES.contains(current) || "ACCEPTED".equals(current)
                    || "RUNNING".equals(current);
            case "FAILED", "REJECTED" -> true;
            default -> false;
        };
        return allowed ? reported : null;
    }

    private DeviceRow requireDevice(long deviceId) {
        List<DeviceRow> rows = jdbcTemplate.query("SELECT name, status FROM agent_device WHERE id = ?",
                (rs, i) -> new DeviceRow(rs.getString("name"), rs.getString("status")), deviceId);
        if (rows.isEmpty()) {
            throw new AgentApiException("NOT_FOUND", 404, "设备不存在");
        }
        return rows.get(0);
    }

    private Map<String, Object> requireGame(long gameId) {
        Map<String, Object> detailResp = libraryService.getGameDetail(gameId);
        Object gameObj = detailResp == null ? null : detailResp.get("game");
        if (!(gameObj instanceof Map<?, ?> game)) {
            throw new AgentApiException("GAME_NOT_FOUND", 404, "游戏不存在");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> typed = (Map<String, Object>) game;
        return typed;
    }

    private String findCommandStatus(String commandId) {
        List<String> rows = jdbcTemplate.query("SELECT status FROM agent_command WHERE id = ?",
                (rs, i) -> rs.getString(1), commandId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private Map<String, Object> toCommandView(ResultSet rs) throws SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", rs.getString("id"));
        m.put("deviceId", rs.getLong("device_id"));
        m.put("deviceName", rs.getString("device_name"));
        m.put("type", rs.getString("type"));
        m.put("status", rs.getString("status"));
        m.put("gameId", nullableLong(rs, "game_id"));
        m.put("gameName", rs.getString("game_name"));
        m.put("platformId", nullableLong(rs, "platform_id"));
        m.put("systemKey", rs.getString("system_key"));
        m.put("version", rs.getString("version"));
        m.put("message", rs.getString("message"));
        m.put("issuedAt", millis(rs.getTimestamp("issued_at")));
        m.put("expiresAt", millis(rs.getTimestamp("expires_at")));
        m.put("updatedAt", millis(rs.getTimestamp("updated_at")));
        return m;
    }

    private static String pickGameName(Map<?, ?> game) {
        Object translated = game.get("translatedName");
        if (translated != null && !String.valueOf(translated).isBlank()) {
            return String.valueOf(translated).trim();
        }
        Object name = game.get("name");
        return name == null ? null : String.valueOf(name);
    }

    private String randomHex(int byteLength) {
        byte[] buf = new byte[byteLength];
        random.nextBytes(buf);
        return HexFormat.of().formatHex(buf);
    }

    private static Long readLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text) {
            String trimmed = text.trim();
            if (trimmed.isEmpty()) {
                return null;
            }
            try {
                return Long.parseLong(trimmed);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static Long millis(Timestamp ts) {
        return ts == null ? null : ts.getTime();
    }

    private static String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String t = value.trim();
        return t.isEmpty() ? null : t;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}

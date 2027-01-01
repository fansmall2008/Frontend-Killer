package com.gamelist.agent;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.gamelist.service.SystemSettingsService;

/**
 * Agent 游戏服务鉴权底座：服务开关、一次性注册码、多设备/多令牌，以及 Bearer Token 校验。
 * <p>
 * 契约见 {@code docs/agent-api-v1.md}：
 * <ul>
 *   <li>令牌与注册码在库中只存 SHA-256 哈希；明文只在创建时返回一次</li>
 *   <li>同一设备同一时刻仅一个 ACTIVE 令牌，轮换后旧令牌立即变为 ROTATED</li>
 *   <li>设备状态：ACTIVE / REVOKED；令牌状态：ACTIVE / ROTATED / REVOKED；注册码状态：ACTIVE / USED / REVOKED / EXPIRED</li>
 * </ul>
 */
@Service
public class AgentAuthService {

    private static final Logger logger = LoggerFactory.getLogger(AgentAuthService.class);

    /** 游戏服务总开关在 system_settings 表中的键 */
    public static final String SETTING_SERVICE_ENABLED = "agent.service.enabled";
    /** Token 明文前缀 */
    public static final String TOKEN_PREFIX = "fka_";
    /** 注册码字母表：去掉 0/O、1/I 等易混字符 */
    private static final String PAIR_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int PAIR_CODE_LENGTH = 8;
    /** 注册码有效期（秒） */
    public static final long PAIR_CODE_TTL_SECONDS = 600L;
    /** 设备在线判定窗口：5 分钟内访问过视为在线 */
    private static final long ONLINE_WINDOW_MS = 5L * 60 * 1000;
    /** 注册接口按 IP 限速：每分钟最多 10 次尝试 */
    private static final long REGISTER_WINDOW_MS = 60_000L;
    private static final int REGISTER_MAX_PER_WINDOW = 10;
    /** 令牌访问时间刷新节流：同一令牌 30 秒内只写一次库 */
    private static final long TOUCH_INTERVAL_MS = 30_000L;
    /** 设备字段最大长度（与 init.sql 表结构一致） */
    private static final String DEVICE_COLUMNS =
            "id, device_uid, name, os, arch, hostname, agent_version, status, created_at, last_seen_at, last_ip, "
                    + "playable_systems, running_game_id";

    private final JdbcTemplate jdbcTemplate;
    private final SystemSettingsService settingsService;
    private final AgentControlService controlService;
    private final SecureRandom random = new SecureRandom();
    private final ConcurrentHashMap<String, Deque<Long>> registerAttempts = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Long> lastTouchAt = new ConcurrentHashMap<>();

    public AgentAuthService(JdbcTemplate jdbcTemplate, SystemSettingsService settingsService,
            AgentControlService controlService) {
        this.jdbcTemplate = jdbcTemplate;
        this.settingsService = settingsService;
        this.controlService = controlService;
    }

    /** 注册结果（Token 明文只在此返回一次） */
    public record RegisterResult(long deviceId, String deviceUid, String name, String createdAtIso, String token) {
    }

    /** 签发的令牌：明文 + 前缀 */
    public record IssuedToken(String token, String prefix) {
    }

    private record PairCodeRow(long id, String status, Timestamp expiresAt) {
    }

    private record AuthRow(long tokenId, String tokenPrefix, String tokenStatus,
            long deviceId, String deviceUid, String deviceName, String deviceStatus) {
    }

    // ==================== 服务开关 ====================

    public boolean isServiceEnabled() {
        return settingsService.getBoolean(SETTING_SERVICE_ENABLED, false);
    }

    public void setServiceEnabled(boolean enabled) {
        settingsService.set(SETTING_SERVICE_ENABLED, enabled ? "true" : "false");
        if (!enabled) {
            // 关闭服务时断开全部已建立的控制流，agent 重连会收到 403 SERVICE_DISABLED
            controlService.disconnectAll();
        }
        logger.info("Agent 游戏服务开关: {}", enabled ? "开启" : "关闭");
    }

    // ==================== 注册码 ====================

    /** 生成 8 位一次性注册码：作废之前未使用的注册码，返回明文（只返回这一次） */
    @Transactional
    public Map<String, Object> createPairCode() {
        jdbcTemplate.update("UPDATE agent_pair_code SET status = 'REVOKED' WHERE status = 'ACTIVE'");
        String code = randomPairCode();
        String hash = sha256Hex(code);
        long expiresAtMs = System.currentTimeMillis() + PAIR_CODE_TTL_SECONDS * 1000L;
        Timestamp expiresAt = new Timestamp(expiresAtMs);
        jdbcTemplate.update(
                "INSERT INTO agent_pair_code (code_hash, status, expires_at, created_at) VALUES (?, 'ACTIVE', ?, CURRENT_TIMESTAMP)",
                hash, expiresAt);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("code", code);
        result.put("expiresAt", expiresAtMs);
        result.put("expiresAtIso", iso(expiresAt));
        result.put("ttlSeconds", PAIR_CODE_TTL_SECONDS);
        return result;
    }

    /** 当前有效注册码信息（含 expiresAt 毫秒与 ISO）；无或已过期返回 null（顺手把过期码标记为 EXPIRED） */
    public Map<String, Object> getActivePairCode() {
        List<Object[]> rows = jdbcTemplate.query(
                "SELECT id, expires_at FROM agent_pair_code WHERE status = 'ACTIVE' ORDER BY id DESC LIMIT 1",
                (rs, i) -> new Object[] { rs.getLong("id"), rs.getTimestamp("expires_at") });
        if (rows.isEmpty()) {
            return null;
        }
        long id = ((Number) rows.get(0)[0]).longValue();
        Timestamp expiresAt = (Timestamp) rows.get(0)[1];
        long now = System.currentTimeMillis();
        if (expiresAt == null || expiresAt.getTime() <= now) {
            jdbcTemplate.update("UPDATE agent_pair_code SET status = 'EXPIRED' WHERE id = ? AND status = 'ACTIVE'", id);
            return null;
        }
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("active", true);
        info.put("expiresAt", expiresAt.getTime());
        info.put("expiresAtIso", iso(expiresAt));
        return info;
    }

    // ==================== 注册（匿名入口） ====================

    /** 注册接口按 IP 限速（每 IP 每分钟最多 10 次尝试），超限抛 429 RATE_LIMITED */
    public void checkRegisterRateLimit(String ip) {
        String key = ip == null || ip.isBlank() ? "unknown" : ip;
        long now = System.currentTimeMillis();
        Deque<Long> deque = registerAttempts.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (deque) {
            while (!deque.isEmpty() && now - deque.peekFirst() > REGISTER_WINDOW_MS) {
                deque.pollFirst();
            }
            if (deque.size() >= REGISTER_MAX_PER_WINDOW) {
                throw new AgentApiException("RATE_LIMITED", 429, "注册请求过于频繁，请稍后再试");
            }
            deque.addLast(now);
        }
        if (registerAttempts.size() > 512) {
            registerAttempts.entrySet().removeIf(e -> {
                Deque<Long> d = e.getValue();
                synchronized (d) {
                    return d.isEmpty() || now - d.peekLast() > REGISTER_WINDOW_MS;
                }
            });
        }
    }

    /**
     * 用一次性注册码注册设备并签发 Token（同一事务：注册码校验/占用与设备、令牌写入全部成功或全部回滚）。
     * 失败：PAIR_CODE_INVALID(400) / PAIR_CODE_EXPIRED(410)。
     */
    @Transactional
    public RegisterResult register(String rawPairCode, String rawName, String rawOs, String rawArch,
            String rawHostname, String rawAgentVersion, String ip, String userAgent) {
        String pairCode = normalizePairCode(rawPairCode);
        if (pairCode.isEmpty()) {
            throw new AgentApiException("PAIR_CODE_INVALID", 400, "注册码无效");
        }
        String hash = sha256Hex(pairCode);
        List<PairCodeRow> rows = jdbcTemplate.query(
                "SELECT id, status, expires_at FROM agent_pair_code WHERE code_hash = ?",
                (rs, i) -> new PairCodeRow(rs.getLong("id"), rs.getString("status"), rs.getTimestamp("expires_at")),
                hash);
        if (rows.isEmpty()) {
            throw new AgentApiException("PAIR_CODE_INVALID", 400, "注册码无效");
        }
        PairCodeRow pair = rows.get(0);
        Timestamp now = new Timestamp(System.currentTimeMillis());
        if (!"ACTIVE".equals(pair.status())) {
            if ("EXPIRED".equals(pair.status()) || (pair.expiresAt() != null && !pair.expiresAt().after(now))) {
                throw new AgentApiException("PAIR_CODE_EXPIRED", 410, "注册码已过期，请在 FK 系统设置中重新生成");
            }
            throw new AgentApiException("PAIR_CODE_INVALID", 400, "注册码已使用或已作废");
        }
        if (pair.expiresAt() == null || !pair.expiresAt().after(now)) {
            jdbcTemplate.update("UPDATE agent_pair_code SET status = 'EXPIRED' WHERE id = ? AND status = 'ACTIVE'", pair.id());
            throw new AgentApiException("PAIR_CODE_EXPIRED", 410, "注册码已过期，请在 FK 系统设置中重新生成");
        }

        String hostname = truncate(trimToNull(rawHostname), 128);
        String os = truncate(trimToNull(rawOs), 64);
        String arch = truncate(trimToNull(rawArch), 32);
        String agentVersion = truncate(trimToNull(rawAgentVersion), 64);
        String name = truncate(trimToNull(rawName), 128);
        if (name == null) {
            name = hostname != null ? truncate(hostname, 128) : "Agent Device";
        }
        String deviceUid = "dev_" + randomHex(8);
        long deviceId = insertDevice(deviceUid, name, os, arch, hostname, agentVersion, now, ip, userAgent);
        int claimed = jdbcTemplate.update(
                "UPDATE agent_pair_code SET status = 'USED', used_at = CURRENT_TIMESTAMP, used_by_device_id = ? "
                        + "WHERE id = ? AND status = 'ACTIVE' AND expires_at > ?",
                deviceId, pair.id(), now);
        if (claimed == 0) {
            throw new AgentApiException("PAIR_CODE_INVALID", 400, "注册码已被使用或已作废");
        }
        IssuedToken issued = issueToken(deviceId);
        logger.info("Agent 设备注册成功: id={}, uid={}, name={}, ip={}", deviceId, deviceUid, name, ip);
        return new RegisterResult(deviceId, deviceUid, name, iso(now), issued.token());
    }

    // ==================== 管理端：设备与令牌 ====================

    /** 手动添加设备并直接签发 Token（不经注册码，用于测试或离线登记） */
    @Transactional
    public Map<String, Object> addDeviceManually(String rawName) {
        String name = truncate(trimToNull(rawName), 128);
        if (name == null) {
            throw new AgentApiException("BAD_REQUEST", 400, "设备名称不能为空");
        }
        String deviceUid = "dev_" + randomHex(8);
        Timestamp now = new Timestamp(System.currentTimeMillis());
        long deviceId = insertDevice(deviceUid, name, null, null, null, null, now, null, null);
        IssuedToken issued = issueToken(deviceId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("device", requireDeviceView(deviceId));
        result.put("token", issued.token());
        result.put("prefix", issued.prefix());
        return result;
    }

    /** 设备列表（含每个设备最新令牌的摘要，不含明文） */
    public List<Map<String, Object>> listDevices() {
        List<Map<String, Object>> devices = jdbcTemplate.query(
                "SELECT " + DEVICE_COLUMNS + " FROM agent_device ORDER BY id DESC",
                (rs, i) -> toDeviceView(rs));
        Map<Long, Map<String, Object>> latestTokens = new HashMap<>();
        jdbcTemplate.query(
                "SELECT id, device_id, token_prefix, status, created_at, last_used_at FROM agent_token ORDER BY id ASC",
                rs -> {
                    Map<String, Object> t = new LinkedHashMap<>();
                    t.put("tokenPrefix", rs.getString("token_prefix"));
                    t.put("tokenStatus", rs.getString("status"));
                    t.put("tokenCreatedAt", iso(rs.getTimestamp("created_at")));
                    t.put("tokenLastUsedAt", iso(rs.getTimestamp("last_used_at")));
                    latestTokens.put(rs.getLong("device_id"), t);
                });
        for (Map<String, Object> d : devices) {
            long id = ((Number) d.get("id")).longValue();
            Map<String, Object> t = latestTokens.get(id);
            d.put("tokenPrefix", t != null ? t.get("tokenPrefix") : null);
            d.put("tokenStatus", t != null ? t.get("tokenStatus") : null);
            d.put("tokenCreatedAt", t != null ? t.get("tokenCreatedAt") : null);
            d.put("tokenLastUsedAt", t != null ? t.get("tokenLastUsedAt") : null);
        }
        return devices;
    }

    /** 设备改名 */
    public Map<String, Object> renameDevice(long deviceId, String rawName) {
        String name = truncate(trimToNull(rawName), 128);
        if (name == null) {
            throw new AgentApiException("BAD_REQUEST", 400, "设备名称不能为空");
        }
        int updated = jdbcTemplate.update("UPDATE agent_device SET name = ? WHERE id = ?", name, deviceId);
        if (updated == 0) {
            throw new AgentApiException("NOT_FOUND", 404, "设备不存在");
        }
        return requireDeviceView(deviceId);
    }

    /** 轮换令牌：旧 ACTIVE 令牌失效（ROTATED），签发新令牌并返回明文（只返回这一次） */
    @Transactional
    public Map<String, Object> rotateToken(long deviceId) {
        String status = findDeviceStatus(deviceId);
        if (!"ACTIVE".equals(status)) {
            throw new AgentApiException("BAD_REQUEST", 400, "设备已吊销，无法轮换令牌");
        }
        jdbcTemplate.update(
                "UPDATE agent_token SET status = 'ROTATED', revoked_at = CURRENT_TIMESTAMP WHERE device_id = ? AND status = 'ACTIVE'",
                deviceId);
        IssuedToken issued = issueToken(deviceId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("token", issued.token());
        result.put("prefix", issued.prefix());
        return result;
    }

    /** 吊销设备及其全部 ACTIVE 令牌 */
    @Transactional
    public Map<String, Object> revokeDevice(long deviceId) {
        int updated = jdbcTemplate.update("UPDATE agent_device SET status = 'REVOKED' WHERE id = ?", deviceId);
        if (updated == 0) {
            throw new AgentApiException("NOT_FOUND", 404, "设备不存在");
        }
        jdbcTemplate.update(
                "UPDATE agent_token SET status = 'REVOKED', revoked_at = CURRENT_TIMESTAMP WHERE device_id = ? AND status = 'ACTIVE'",
                deviceId);
        controlService.disconnect(deviceId);
        return requireDeviceView(deviceId);
    }

    // ==================== Agent 请求鉴权 ====================

    /**
     * 校验 Bearer Token：无效 UNAUTHORIZED、令牌吊销/轮换 TOKEN_REVOKED、设备吊销 DEVICE_REVOKED。
     * 通过后节流刷新令牌/设备的最近访问时间。
     */
    public AgentPrincipal authenticate(String rawToken, String ip, String userAgent) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new AgentApiException("UNAUTHORIZED", 401, "缺少令牌");
        }
        String hash = sha256Hex(rawToken.trim());
        List<AuthRow> rows = jdbcTemplate.query(
                "SELECT t.id AS token_id, t.token_prefix, t.status AS token_status, t.device_id, "
                        + "d.device_uid, d.name AS device_name, d.status AS device_status "
                        + "FROM agent_token t JOIN agent_device d ON d.id = t.device_id WHERE t.token_hash = ?",
                (rs, i) -> new AuthRow(rs.getLong("token_id"), rs.getString("token_prefix"), rs.getString("token_status"),
                        rs.getLong("device_id"), rs.getString("device_uid"), rs.getString("device_name"),
                        rs.getString("device_status")),
                hash);
        if (rows.isEmpty()) {
            throw new AgentApiException("UNAUTHORIZED", 401, "令牌无效");
        }
        AuthRow row = rows.get(0);
        // 先判设备状态：revokeDevice 会同时吊销设备令牌，设备已吊销时应返回 DEVICE_REVOKED 而不是 TOKEN_REVOKED
        if (!"ACTIVE".equals(row.deviceStatus())) {
            throw new AgentApiException("DEVICE_REVOKED", 401, "设备已吊销");
        }
        if (!"ACTIVE".equals(row.tokenStatus())) {
            throw new AgentApiException("TOKEN_REVOKED", 401, "令牌已失效（已吊销或已轮换）");
        }
        touch(row.tokenId(), row.deviceId(), ip, userAgent);
        return new AgentPrincipal(row.tokenId(), row.tokenPrefix(), row.deviceId(), row.deviceUid(), row.deviceName());
    }

    /** 心跳：刷新设备最近访问时间与 IP；带 agentVersion 时同步更新版本 */
    public void heartbeat(long deviceId, String agentVersion, String ip, String userAgent) {
        heartbeat(deviceId, agentVersion, ip, userAgent, false, null, false, null);
    }

    /**
     * 心跳（v1 全量）：刷新设备最近访问时间与 IP；带 agentVersion 时同步更新版本。
     * {@code updatePlayableSystems} 为真时整体替换可玩系统列表（空列表存为空串，NULL 表示从未上报）；
     * {@code updateRunningGameId} 为真时更新运行中游戏（null 表示空闲）。
     */
    public void heartbeat(long deviceId, String agentVersion, String ip, String userAgent,
            boolean updatePlayableSystems, List<String> playableSystems,
            boolean updateRunningGameId, Long runningGameId) {
        StringBuilder sql = new StringBuilder(
                "UPDATE agent_device SET last_seen_at = CURRENT_TIMESTAMP, last_ip = ?, last_user_agent = ?");
        List<Object> args = new ArrayList<>();
        args.add(truncate(ip, 64));
        args.add(truncate(userAgent, 255));
        String version = truncate(trimToNull(agentVersion), 64);
        if (version != null) {
            sql.append(", agent_version = ?");
            args.add(version);
        }
        if (updatePlayableSystems) {
            String joined = playableSystems == null || playableSystems.isEmpty() ? "" : String.join(",", playableSystems);
            sql.append(", playable_systems = ?");
            args.add(truncate(joined, 4096));
        }
        if (updateRunningGameId) {
            sql.append(", running_game_id = ?");
            args.add(runningGameId);
        }
        sql.append(" WHERE id = ? AND status = 'ACTIVE'");
        args.add(deviceId);
        int updated = jdbcTemplate.update(sql.toString(), args.toArray());
        if (updated == 0) {
            throw new AgentApiException("DEVICE_REVOKED", 401, "设备已吊销");
        }
    }

    // ==================== 内部辅助 ====================

    private void touch(long tokenId, long deviceId, String ip, String userAgent) {
        long now = System.currentTimeMillis();
        Long prev = lastTouchAt.get(tokenId);
        if (prev != null && now - prev < TOUCH_INTERVAL_MS) {
            return;
        }
        lastTouchAt.put(tokenId, now);
        if (lastTouchAt.size() > 4096) {
            lastTouchAt.clear();
        }
        try {
            jdbcTemplate.update("UPDATE agent_token SET last_used_at = CURRENT_TIMESTAMP WHERE id = ?", tokenId);
            jdbcTemplate.update(
                    "UPDATE agent_device SET last_seen_at = CURRENT_TIMESTAMP, last_ip = ?, last_user_agent = ? WHERE id = ?",
                    truncate(ip, 64), truncate(userAgent, 255), deviceId);
        } catch (Exception e) {
            logger.debug("刷新 Agent 访问时间失败: tokenId={}, {}", tokenId, e.getMessage());
        }
    }

    private long insertDevice(String deviceUid, String name, String os, String arch, String hostname,
            String agentVersion, Timestamp now, String ip, String userAgent) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO agent_device (device_uid, name, os, arch, hostname, agent_version, status, created_at, "
                            + "last_seen_at, last_ip, last_user_agent) VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?, ?, ?)",
                    new String[] { "id" });
            ps.setString(1, deviceUid);
            ps.setString(2, name);
            ps.setString(3, os);
            ps.setString(4, arch);
            ps.setString(5, hostname);
            ps.setString(6, agentVersion);
            ps.setTimestamp(7, now);
            ps.setTimestamp(8, now);
            ps.setString(9, truncate(ip, 64));
            ps.setString(10, truncate(userAgent, 255));
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("无法获取新设备主键");
        }
        return key.longValue();
    }

    private IssuedToken issueToken(long deviceId) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String raw = TOKEN_PREFIX + HexFormat.of().formatHex(bytes);
        String prefix = raw.substring(0, 12);
        jdbcTemplate.update(
                "INSERT INTO agent_token (device_id, token_prefix, token_hash, status, created_at) VALUES (?, ?, ?, 'ACTIVE', CURRENT_TIMESTAMP)",
                deviceId, prefix, sha256Hex(raw));
        return new IssuedToken(raw, prefix);
    }

    private String findDeviceStatus(long deviceId) {
        List<String> rows = jdbcTemplate.query(
                "SELECT status FROM agent_device WHERE id = ?", (rs, i) -> rs.getString(1), deviceId);
        if (rows.isEmpty()) {
            throw new AgentApiException("NOT_FOUND", 404, "设备不存在");
        }
        return rows.get(0);
    }

    private Map<String, Object> requireDeviceView(long deviceId) {
        for (Map<String, Object> device : listDevices()) {
            if (((Number) device.get("id")).longValue() == deviceId) {
                return device;
            }
        }
        throw new AgentApiException("NOT_FOUND", 404, "设备不存在");
    }

    private Map<String, Object> toDeviceView(ResultSet rs) throws SQLException {
        long id = rs.getLong("id");
        String status = rs.getString("status");
        Timestamp created = rs.getTimestamp("created_at");
        Timestamp lastSeen = rs.getTimestamp("last_seen_at");
        long now = System.currentTimeMillis();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("deviceUid", rs.getString("device_uid"));
        m.put("name", rs.getString("name"));
        m.put("os", rs.getString("os"));
        m.put("arch", rs.getString("arch"));
        m.put("hostname", rs.getString("hostname"));
        m.put("agentVersion", rs.getString("agent_version"));
        m.put("status", status);
        m.put("online", "ACTIVE".equals(status) && lastSeen != null && now - lastSeen.getTime() <= ONLINE_WINDOW_MS);
        m.put("controlOnline", controlService.isOnline(id));
        m.put("playableSystems", parsePlayableSystems(rs.getString("playable_systems")));
        long runningGameId = rs.getLong("running_game_id");
        m.put("runningGameId", rs.wasNull() ? null : runningGameId);
        m.put("createdAt", iso(created));
        m.put("createdAtMillis", created != null ? created.getTime() : null);
        m.put("lastSeenAt", iso(lastSeen));
        m.put("lastSeenAtMillis", lastSeen != null ? lastSeen.getTime() : null);
        m.put("lastIp", rs.getString("last_ip"));
        return m;
    }

    /** 解析库中逗号分隔的 playable_systems：NULL 表示从未上报，空串表示上报了空数组 */
    private static List<String> parsePlayableSystems(String raw) {
        if (raw == null) {
            return null;
        }
        if (raw.isEmpty()) {
            return List.of();
        }
        List<String> list = new ArrayList<>();
        for (String part : raw.split(",")) {
            String value = part.trim();
            if (!value.isEmpty()) {
                list.add(value);
            }
        }
        return list;
    }

    private String randomPairCode() {
        StringBuilder sb = new StringBuilder(PAIR_CODE_LENGTH);
        for (int i = 0; i < PAIR_CODE_LENGTH; i++) {
            sb.append(PAIR_ALPHABET.charAt(random.nextInt(PAIR_ALPHABET.length())));
        }
        return sb.toString();
    }

    private String randomHex(int byteLength) {
        byte[] buf = new byte[byteLength];
        random.nextBytes(buf);
        return HexFormat.of().formatHex(buf);
    }

    private static String normalizePairCode(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replaceAll("[\\s-]", "").trim().toUpperCase(Locale.ROOT);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private static String iso(Timestamp ts) {
        return ts == null ? null : DateTimeFormatter.ISO_INSTANT.format(ts.toInstant());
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

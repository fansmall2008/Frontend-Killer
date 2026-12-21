package com.gamelist.auth;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.gamelist.util.PathUtil;

import jakarta.annotation.PostConstruct;

/**
 * 访问鉴权服务（自建轻量认证，零外部依赖）。
 *
 * 背景：飞牛 fnOS 应用中心审核要求「页面及全部业务接口增加访问鉴权」——应用通过
 * 独立端口（4448）提供服务，未登录即可读写业务数据存在风险。统一网关仅覆盖
 * /app 路径，独立端口必须自带鉴权，故实现本服务，四形态（jar/exe/Docker/fpk）通用。
 *
 * 设计：
 * - 访问口令存 {@code data/config/access.properties}（明文，便于用户在文件管理器查看/修改；
 *   删除该文件并重启即重置口令）。初始化优先级：文件 > 环境变量 FK_ACCESS_PASSWORD > 自动生成。
 * - 登录成功后签发随机会话 token（内存 Map + 30 天滑动过期，重启全部失效），
 *   Cookie 名为 FK_AUTH，HttpOnly + SameSite=Lax，由 AuthFilter 校验。
 */
@Component
public class AuthService {

    private static final Logger logger = LoggerFactory.getLogger(AuthService.class);

    /** 会话 token 有效期：30 天，访问时滑动续期 */
    public static final long TOKEN_TTL_MS = 30L * 24 * 60 * 60 * 1000;
    public static final String TOKEN_COOKIE = "FK_AUTH";
    private static final String ENV_PASSWORD = "FK_ACCESS_PASSWORD";
    /** 随机口令字母表：去掉 0/O、1/l/I 等易混字符 */
    private static final char[] ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789".toCharArray();

    private final Map<String, Long> tokens = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final String configFilePath;
    private volatile String password;

    /** localhost（本机回环）请求免登录，保证 jar/exe 本地使用体验无感；可配置关闭 */
    @Value("${app.auth.localhost-bypass:true}")
    private boolean localhostBypass;

    public AuthService() {
        Path dir = Paths.get(PathUtil.getDataPath(), "config");
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            logger.warn("auth: 创建配置目录失败 {}", dir, e);
        }
        this.configFilePath = dir.resolve("access.properties").toString();
    }

    @PostConstruct
    public void init() {
        Path file = Paths.get(configFilePath);
        String existing = readPassword(file);
        if (existing != null) {
            this.password = existing;
            logger.info("auth: 已加载访问口令（{}）", configFilePath);
            return;
        }
        String fromEnv = System.getenv(ENV_PASSWORD);
        if (fromEnv != null && !fromEnv.isBlank()) {
            this.password = fromEnv.trim();
            writePassword(file, this.password);
            logger.info("auth: 从环境变量 {} 初始化访问口令", ENV_PASSWORD);
        } else {
            this.password = generatePassword();
            writePassword(file, this.password);
            logger.info("auth: 已自动生成访问口令（{}）；删除该文件并重启可重置口令", configFilePath);
        }
    }

    /** 校验口令（常量时间比较，防时序侧信道） */
    public boolean verify(String input) {
        if (input == null || password == null) return false;
        return MessageDigest.isEqual(
                input.getBytes(StandardCharsets.UTF_8),
                password.getBytes(StandardCharsets.UTF_8));
    }

    /** 签发新会话 token */
    public String createToken() {
        byte[] buf = new byte[32];
        random.nextBytes(buf);
        StringBuilder sb = new StringBuilder(64);
        for (byte b : buf) {
            sb.append(String.format("%02x", b));
        }
        String token = sb.toString();
        long now = System.currentTimeMillis();
        tokens.put(token, now + TOKEN_TTL_MS);
        // 顺带清理过期 token，避免 Map 无限增长
        tokens.entrySet().removeIf(e -> e.getValue() < now);
        return token;
    }

    /** 校验会话 token（有效则滑动续期） */
    public boolean isValidToken(String token) {
        if (token == null || token.isEmpty()) return false;
        Long exp = tokens.get(token);
        if (exp == null) return false;
        long now = System.currentTimeMillis();
        if (exp < now) {
            tokens.remove(token);
            return false;
        }
        tokens.put(token, now + TOKEN_TTL_MS);
        return true;
    }

    /** 撤销会话 token */
    public void revoke(String token) {
        if (token != null) {
            tokens.remove(token);
        }
    }

    /** 修改口令（新口令至少 6 位）；修改后所有会话失效 */
    public boolean changePassword(String newPassword) {
        if (newPassword == null || newPassword.trim().length() < 6) return false;
        Path file = Paths.get(configFilePath);
        try {
            writePassword(file, newPassword.trim());
            this.password = newPassword.trim();
            tokens.clear();
            logger.info("auth: 访问口令已更新（{}）", configFilePath);
            return true;
        } catch (RuntimeException e) {
            logger.error("auth: 修改口令失败", e);
            return false;
        }
    }

    public String getConfigFilePath() {
        return configFilePath;
    }

    public boolean isLocalhostBypass() {
        return localhostBypass;
    }

    private String readPassword(Path file) {
        if (!Files.isRegularFile(file)) return null;
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String t = line.trim();
                if (t.isEmpty() || t.startsWith("#")) continue;
                int idx = t.indexOf('=');
                if (idx <= 0) continue;
                if ("password".equals(t.substring(0, idx).trim())) {
                    String v = t.substring(idx + 1).trim();
                    return v.isEmpty() ? null : v;
                }
            }
        } catch (IOException e) {
            logger.warn("auth: 读取口令文件失败 {}", file, e);
        }
        return null;
    }

    private void writePassword(Path file, String value) {
        String content = "# Frontend-Killer access password\n"
                + "# Delete this file and restart the application to reset the password.\n"
                + "password=" + value + "\n";
        try {
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(tmp, content.getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            logger.error("auth: 写入口令文件失败 {}", file, e);
            throw new RuntimeException("写入访问口令文件失败: " + file, e);
        }
    }

    private String generatePassword() {
        StringBuilder sb = new StringBuilder(12);
        for (int i = 0; i < 12; i++) {
            sb.append(ALPHABET[random.nextInt(ALPHABET.length)]);
        }
        return sb.toString();
    }
}

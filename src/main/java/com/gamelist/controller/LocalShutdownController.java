package com.gamelist.controller;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 本机守护程序专用的优雅停机端点。
 *
 * 只有当进程由守护程序启动并传入 {@code --fk.guardian.token=<随机值>} 时才启用；
 * 请求必须携带 {@code X-FK-Guardian-Token} 且与启动令牌一致（常量时间比较）。
 * 未传入令牌时端点返回 404，等同于不存在。
 */
@RestController
@RequestMapping(LocalShutdownController.PATH)
public class LocalShutdownController {

    public static final String PATH = "/api/system/local-shutdown";
    public static final String TOKEN_HEADER = "X-FK-Guardian-Token";

    private static final Logger logger = LoggerFactory.getLogger(LocalShutdownController.class);

    private final ApplicationContext applicationContext;
    private final String guardianToken;

    public LocalShutdownController(ApplicationContext applicationContext,
                                   @Value("${fk.guardian.token:}") String guardianToken) {
        this.applicationContext = applicationContext;
        this.guardianToken = guardianToken == null ? "" : guardianToken.trim();
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> shutdown(
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        if (guardianToken.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of(
                    "success", false,
                    "code", "NOT_FOUND",
                    "message", "local control disabled"));
        }
        if (token == null || !MessageDigest.isEqual(
                guardianToken.getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8))) {
            logger.warn("本机停机端点收到令牌不匹配的请求");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of(
                    "success", false,
                    "code", "UNAUTHORIZED",
                    "message", "invalid guardian token"));
        }

        logger.info("收到守护程序停机指令，正在优雅关闭应用");
        Thread shutdownThread = new Thread(() -> {
            try {
                // 先让 HTTP 响应返回，再关闭上下文
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            int exitCode = SpringApplication.exit(applicationContext, () -> 0);
            System.exit(exitCode);
        }, "guardian-shutdown");
        shutdownThread.start();

        return ResponseEntity.ok(Map.of("success", true, "message", "shutting down"));
    }
}

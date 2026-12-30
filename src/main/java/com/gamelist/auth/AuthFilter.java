package com.gamelist.auth;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 访问鉴权过滤器：所有请求默认要求登录，仅放行登录页/公开静态资源/登录 API 与
 * localhost 回环（默认关闭，见 {@code app.auth.localhost-bypass}）。Agent API（{@code /api/agent/v1/**}）
 * 交给 {@link com.gamelist.agent.AgentAuthFilter} 做 Bearer Token 鉴权，不走网页登录 Cookie。
 *
 * - 页面请求未登录 → 302 跳转 /login?redirect=原路径
 * - API 请求未登录 → 401 JSON（前端 auth-guard.js 捕获后统一跳登录页）
 *
 * 使用 Servlet Filter（而非 MVC Interceptor）的原因：必须同时覆盖静态资源
 * （媒体文件 /media、EmulatorJS 运行时 /emulatorjs、BIOS /bios、h2-console 等
 * 非 MVC 请求），Interceptors 只作用于 Spring MVC handler，拦不住它们。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class AuthFilter extends OncePerRequestFilter {

    /** 精确豁免路径（登录页、静态入口、登录/登出/状态 API） */
    private static final Set<String> PUBLIC_EXACT = new HashSet<>(Arrays.asList(
            "/login", "/login.html", "/favicon.ico", "/error",
            "/api/auth/login", "/api/auth/logout", "/api/auth/status"));

    /** 豁免前缀：登录页渲染所需的公开静态资源（不承载业务数据） */
    private static final String[] PUBLIC_PREFIXES = {
            "/css/", "/js/", "/locales/", "/images/", "/img/", "/guide-sprites/", "/fonts/"
    };

    /** 本机守护程序优雅停机端点：不走网页登录 Cookie，由 LocalShutdownController 校验守护令牌 */
    public static final String LOCAL_SHUTDOWN_PATH = "/api/system/local-shutdown";

    private final AuthService authService;

    public AuthFilter(AuthService authService) {
        this.authService = authService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
            uri = uri.substring(contextPath.length());
        }

        // Agent API 使用独立的 Bearer Token 鉴权（见 AgentAuthFilter），不走网页登录 Cookie；
        // 管理端 /api/agent-admin/** 仍走本过滤器的 Cookie 登录鉴权
        if (uri.startsWith("/api/agent/v1")) {
            chain.doFilter(request, response);
            return;
        }

        // 本机守护程序的优雅停机端点：仅当进程带 --fk.guardian.token 启动时才由控制器放行
        if (LOCAL_SHUTDOWN_PATH.equals(uri)) {
            chain.doFilter(request, response);
            return;
        }

        if (isPublic(uri) || (authService.isLocalhostBypass() && isLocalhost(request))) {
            chain.doFilter(request, response);
            return;
        }

        String token = readToken(request);
        if (token != null && authService.isValidToken(token)) {
            chain.doFilter(request, response);
            return;
        }

        if (uri.startsWith("/api/")) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"success\":false,\"code\":\"UNAUTHORIZED\",\"message\":\"unauthorized\"}");
        } else {
            // redirect 参数仅用于回跳展示，登录页会校验：必须以 / 开头且不含协议/双斜杠
            response.sendRedirect(request.getContextPath() + "/login?redirect="
                    + URLEncoder.encode(uri, StandardCharsets.UTF_8));
        }
    }

    private boolean isPublic(String uri) {
        if (PUBLIC_EXACT.contains(uri)) return true;
        for (String p : PUBLIC_PREFIXES) {
            if (uri.startsWith(p)) return true;
        }
        return false;
    }

    private boolean isLocalhost(HttpServletRequest request) {
        String addr = request.getRemoteAddr();
        return "127.0.0.1".equals(addr) || "::1".equals(addr) || "0:0:0:0:0:0:0:1".equals(addr);
    }

    private String readToken(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return null;
        for (Cookie c : cookies) {
            if (AuthService.TOKEN_COOKIE.equals(c.getName())) return c.getValue();
        }
        return null;
    }
}

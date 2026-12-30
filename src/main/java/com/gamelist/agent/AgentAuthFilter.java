package com.gamelist.agent;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Agent API（{@code /api/agent/v1/**}）专用鉴权过滤器：Bearer Token 校验，不走网页登录 Cookie，
 * 也不存在 localhost 豁免。
 * <p>
 * - {@code POST /register} 是唯一匿名入口（开关检查、限速与注册码校验由 {@code AgentApiController} 负责）
 * - 其余接口要求 {@code Authorization: Bearer fka_<64hex>}；服务开关关闭时一律 403 SERVICE_DISABLED
 * - 鉴权通过后把 {@link AgentPrincipal} 放入请求属性 {@link AgentPrincipal#REQUEST_ATTR}
 * <p>
 * 顺序在 {@code AuthFilter}（Cookie 登录鉴权）之后：AuthFilter 已放行 {@code /api/agent/v1/**}。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class AgentAuthFilter extends OncePerRequestFilter {

    private static final String API_PREFIX = "/api/agent/v1";
    private static final String REGISTER_PATH = "/api/agent/v1/register";
    private static final String BEARER = "Bearer ";

    private final AgentAuthService authService;
    private final ObjectMapper objectMapper;

    public AgentAuthFilter(AgentAuthService authService, ObjectMapper objectMapper) {
        this.authService = authService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
            uri = uri.substring(contextPath.length());
        }
        if (!uri.equals(API_PREFIX) && !uri.startsWith(API_PREFIX + "/")) {
            chain.doFilter(request, response);
            return;
        }
        if (REGISTER_PATH.equals(uri)) {
            chain.doFilter(request, response);
            return;
        }
        try {
            if (!authService.isServiceEnabled()) {
                throw new AgentApiException("SERVICE_DISABLED", 403, "FK 游戏服务未开启");
            }
            String rawToken = readBearer(request);
            if (rawToken == null) {
                throw new AgentApiException("UNAUTHORIZED", 401, "缺少 Authorization: Bearer 令牌");
            }
            AgentPrincipal principal = authService.authenticate(rawToken, request.getRemoteAddr(),
                    request.getHeader("User-Agent"));
            request.setAttribute(AgentPrincipal.REQUEST_ATTR, principal);
            chain.doFilter(request, response);
        } catch (AgentApiException e) {
            writeError(response, e);
        }
    }

    private String readBearer(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null) {
            return null;
        }
        if (header.length() <= BEARER.length() || !header.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
            return null;
        }
        String token = header.substring(BEARER.length()).trim();
        return token.isEmpty() ? null : token;
    }

    private void writeError(HttpServletResponse response, AgentApiException e) throws IOException {
        response.setStatus(e.getHttpStatus());
        response.setContentType("application/json;charset=UTF-8");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("code", e.getCode());
        body.put("message", e.getMessage());
        if (e.getDetails() != null) {
            body.putAll(e.getDetails());
        }
        objectMapper.writeValue(response.getWriter(), body);
    }
}

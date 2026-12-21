package com.gamelist.auth;

import java.util.HashMap;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 访问鉴权 API：登录 / 登出 / 会话状态。
 * 登录成功后 Set-Cookie 写入 FK_AUTH（HttpOnly + SameSite=Lax，30 天），
 * 由 AuthFilter 在后续请求中校验。
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final int COOKIE_MAX_AGE = (int) (AuthService.TOKEN_TTL_MS / 1000);

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody(required = false) Map<String, Object> body,
            HttpServletResponse response) {
        String password = body == null ? null : String.valueOf(body.get("password"));
        if (!authService.verify(password)) {
            Map<String, Object> err = new HashMap<>();
            err.put("success", false);
            err.put("code", "BAD_CREDENTIALS");
            err.put("message", "invalid password");
            return ResponseEntity.status(HttpServletResponse.SC_UNAUTHORIZED).body(err);
        }
        String token = authService.createToken();
        response.addHeader("Set-Cookie", AuthService.TOKEN_COOKIE + "=" + token
                + "; Path=/; HttpOnly; SameSite=Lax; Max-Age=" + COOKIE_MAX_AGE);
        Map<String, Object> ok = new HashMap<>();
        ok.put("success", true);
        return ResponseEntity.ok(ok);
    }

    @PostMapping("/logout")
    public ResponseEntity<Map<String, Object>> logout(HttpServletRequest request, HttpServletResponse response) {
        String token = readToken(request);
        if (token != null) {
            authService.revoke(token);
        }
        response.addHeader("Set-Cookie", AuthService.TOKEN_COOKIE + "=; Path=/; HttpOnly; SameSite=Lax; Max-Age=0");
        Map<String, Object> ok = new HashMap<>();
        ok.put("success", true);
        return ResponseEntity.ok(ok);
    }

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> status(HttpServletRequest request) {
        String token = readToken(request);
        Map<String, Object> body = new HashMap<>();
        body.put("authenticated", token != null && authService.isValidToken(token));
        body.put("localhostBypass", authService.isLocalhostBypass());
        return ResponseEntity.ok(body);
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

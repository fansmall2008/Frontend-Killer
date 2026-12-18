package com.gamelist.config;

import java.nio.file.Path;
import java.nio.file.Paths;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Value("${app.bios.path:./data/bios}")
    private String biosPath;

    @Value("${app.webplayer.cores.path:./data/webplayer/cores}")
    private String webplayerCoresPath;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 页面与静态资源禁用浏览器缓存：JAR 更新后浏览器自动加载最新版本，避免旧页面残留
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                String uri = request.getRequestURI();
                String contextPath = request.getContextPath();
                if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
                    uri = uri.substring(contextPath.length());
                }
                // 游戏播放页启用跨源隔离（COOP + COEP），浏览器才会暴露 SharedArrayBuffer；
                // PSP（ppsspp）等多线程核心依赖 SharedArrayBuffer 运行。
                if (uri.equals("/gamemode/play") || uri.startsWith("/gamemode/play/")) {
                    response.setHeader("Cross-Origin-Opener-Policy", "same-origin");
                    response.setHeader("Cross-Origin-Embedder-Policy", "require-corp");
                }
                return true;
            }

            @Override
            public void postHandle(HttpServletRequest request, HttpServletResponse response, Object handler,
                    ModelAndView modelAndView) {
                response.setHeader("Cache-Control", "no-cache, no-store, must-revalidate");
                response.setHeader("Pragma", "no-cache");
                response.setHeader("Expires", "0");
            }
        }).addPathPatterns("/**")
          .excludePathPatterns("/api/**", "/scraper/**", "/data/scraper/**", "/media/**", "/bios/**",
                  "/emulatorjs/cores/**", "/h2-console/**", "/logs/**");
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String dataPath = com.gamelist.util.PathUtil.getDataPath();
        registry.addResourceHandler("/scraper/**")
                .addResourceLocations("file:" + dataPath + "/scraper/", "classpath:/static/", "file:./", "file:./media/", "file:./data")
                .setCacheControl(CacheControl.noCache());
        
        registry.addResourceHandler("/data/scraper/**")
                .addResourceLocations("file:" + dataPath + "/scraper/")
                .setCacheControl(CacheControl.noCache());

        // 游戏模式 BIOS 文件（供 EmulatorJS 通过 EJS_biosUrl 读取）
        Path biosDir = Paths.get(biosPath).toAbsolutePath().normalize();
        String biosLocation = biosDir.toUri().toString();
        if (!biosLocation.endsWith("/")) {
            biosLocation += "/";
        }
        registry.addResourceHandler("/bios/**")
                .addResourceLocations(biosLocation)
                .setCacheControl(CacheControl.noCache());

        // 游戏模式 EmulatorJS 核心（Core）文件：外部目录 data/webplayer/cores（不随发行包提供）
        Path coresDir = Paths.get(webplayerCoresPath).toAbsolutePath().normalize();
        String coresLocation = coresDir.toUri().toString();
        if (!coresLocation.endsWith("/")) {
            coresLocation += "/";
        }
        registry.addResourceHandler("/emulatorjs/cores/**")
                .addResourceLocations(coresLocation)
                .setCacheControl(CacheControl.noCache());
    }
}
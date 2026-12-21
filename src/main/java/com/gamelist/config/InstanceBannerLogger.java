package com.gamelist.config;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.gamelist.auth.AuthService;
import com.gamelist.service.InstanceInfoService;

/**
 * 启动完成后打印运行形态，便于用户从日志确认自己跑的是 EXE / Docker / JAR。
 * 这是 M1 的"启动 banner"接入点，后续功能门控以 InstanceInfoService 为准。
 */
@Component
public class InstanceBannerLogger {

    private static final Logger logger = LoggerFactory.getLogger(InstanceBannerLogger.class);

    private final InstanceInfoService instanceInfoService;
    private final AuthService authService;

    public InstanceBannerLogger(InstanceInfoService instanceInfoService, AuthService authService) {
        this.instanceInfoService = instanceInfoService;
        this.authService = authService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void logInstanceInfo() {
        Map<String, Object> info = instanceInfoService.snapshot();
        String form = String.valueOf(info.get("form")).toUpperCase();
        String source = "manual".equals(info.get("source")) ? "手动指定" : "自动识别";

        @SuppressWarnings("unchecked")
        Map<String, Object> os = (Map<String, Object>) info.get("os");
        @SuppressWarnings("unchecked")
        Map<String, Object> java = (Map<String, Object>) info.get("java");
        @SuppressWarnings("unchecked")
        Map<String, Object> paths = (Map<String, Object>) info.get("paths");

        StringBuilder sb = new StringBuilder();
        sb.append("\n============================================================\n");
        sb.append("  Frontend Killer ").append(info.get("version")).append('\n');
        sb.append("  运行形态 : ").append(form).append("  [").append(source).append("]");
        if ("manual".equals(info.get("source"))) {
            sb.append("  (自动检测: ").append(info.get("detected"))
              .append(", 依据: ").append(info.get("evidence")).append(')');
        }
        sb.append('\n');
        sb.append("  系统环境 : ").append(os.get("name")).append(' ').append(os.get("version"))
          .append(' ').append(os.get("arch")).append(" / Java ").append(java.get("version")).append('\n');
        sb.append("  数据目录 : ").append(paths.get("data")).append('\n');
        sb.append("  访问地址 : http://localhost:").append(info.get("port")).append('\n');
        sb.append("  访问鉴权 : 已启用（口令文件 ")
          .append(authService.getConfigFilePath())
          .append("；本机 localhost 免登录")
          .append(authService.isLocalhostBypass() ? "，局域网访问需登录" : "，所有来源均需登录")
          .append("）\n");
        if (instanceInfoService.isDocker()) {
            sb.append("  Docker   : /data 为持久化目录，升级或重建容器时请保留该卷\n");
        }
        sb.append("============================================================");
        logger.info(sb.toString());
    }
}

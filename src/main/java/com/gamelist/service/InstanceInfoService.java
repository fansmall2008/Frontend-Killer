package com.gamelist.service;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import com.gamelist.util.PathUtil;

/**
 * 运行形态识别：判断当前进程是 Windows EXE（jpackage）、Docker 容器还是普通 JAR。
 *
 * <p>识别顺序（先命中先返回）：
 * <ol>
 *   <li>{@code jpackage.app-path} 系统属性 —— jpackage 启动器注入，EXE 形态最可靠；</li>
 *   <li>{@code FK_DEPLOYMENT} 环境变量 —— 发行镜像显式声明，兼容无 /.dockerenv 的容器；</li>
 *   <li>{@code /.dockerenv} 或 cgroup 标识 —— 复用 {@link PathUtil#isRunningInDocker()}；</li>
 *   <li>兜底 JAR。</li>
 * </ol>
 *
 * <p>用户在系统设置里可手动覆盖（system_settings 的 {@code instance.form.override}），
 * 因此对外同时暴露"检测值 detected"和"生效值 form"。识别结果只用于界面提示与
 * 功能门控，不改变任何数据路径。
 */
@Service
public class InstanceInfoService {

    public static final String FORM_EXE = "exe";
    public static final String FORM_DOCKER = "docker";
    public static final String FORM_JAR = "jar";

    /** 覆盖值 auto 表示跟随自动识别 */
    public static final String OVERRIDE_AUTO = "auto";
    public static final String OVERRIDE_KEY = "instance.form.override";

    private final SystemSettingsService settingsService;
    private final Environment environment;

    /** 进程启动时间（本服务随上下文初始化，足够接近真实启动点） */
    private final Instant startedAt = Instant.now();

    /** 自动检测结果与依据，构造时探测一次即可 */
    private final String detectedForm;
    private final String detectedEvidence;

    public InstanceInfoService(SystemSettingsService settingsService, Environment environment) {
        this.settingsService = settingsService;
        this.environment = environment;
        String[] detected = detect();
        this.detectedForm = detected[0];
        this.detectedEvidence = detected[1];
    }

    private static String[] detect() {
        String jpackagePath = System.getProperty("jpackage.app-path");
        if (jpackagePath != null && !jpackagePath.isBlank()) {
            return new String[]{FORM_EXE, "jpackage.app-path"};
        }

        String flag = System.getenv("FK_DEPLOYMENT");
        if (flag != null && !flag.isBlank()) {
            String v = flag.trim().toLowerCase(Locale.ROOT);
            if (FORM_EXE.equals(v) || FORM_DOCKER.equals(v) || FORM_JAR.equals(v)) {
                return new String[]{v, "env FK_DEPLOYMENT=" + v};
            }
        }

        if (PathUtil.isRunningInDocker()) {
            return new String[]{FORM_DOCKER, "/.dockerenv 或 cgroup"};
        }

        return new String[]{FORM_JAR, "默认回退"};
    }

    /** 自动检测到的形态 */
    public String detectedForm() {
        return detectedForm;
    }

    /** 自动检测依据（用于排查误判） */
    public String detectedEvidence() {
        return detectedEvidence;
    }

    /** 用户覆盖值：auto / exe / docker / jar */
    public String override() {
        String v = settingsService.get(OVERRIDE_KEY, OVERRIDE_AUTO);
        if (v == null) {
            return OVERRIDE_AUTO;
        }
        v = v.trim().toLowerCase(Locale.ROOT);
        if (FORM_EXE.equals(v) || FORM_DOCKER.equals(v) || FORM_JAR.equals(v)) {
            return v;
        }
        return OVERRIDE_AUTO;
    }

    /** 保存覆盖值；空值或 auto 表示恢复自动识别 */
    public void setOverride(String value) {
        String v = value == null ? OVERRIDE_AUTO : value.trim().toLowerCase(Locale.ROOT);
        if (!FORM_EXE.equals(v) && !FORM_DOCKER.equals(v) && !FORM_JAR.equals(v)) {
            v = OVERRIDE_AUTO;
        }
        settingsService.set(OVERRIDE_KEY, v);
    }

    /** 当前生效形态 */
    public String form() {
        String override = override();
        return OVERRIDE_AUTO.equals(override) ? detectedForm : override;
    }

    /** 是否为手动指定 */
    public boolean manual() {
        return !OVERRIDE_AUTO.equals(override());
    }

    /** 是否为 Docker 部署（供后续功能门控使用） */
    public boolean isDocker() {
        return FORM_DOCKER.equals(form());
    }

    /** 是否为桌面形态（EXE 或 JAR，可用本地能力，供后续功能门控使用） */
    public boolean isDesktop() {
        String form = form();
        return FORM_EXE.equals(form) || FORM_JAR.equals(form);
    }

    /**
     * 对外快照。只包含非敏感的运行环境信息，可直接用于关于页和诊断导出。
     */
    public Map<String, Object> snapshot() {
        String form = form();
        String override = override();
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("form", form);
        info.put("detected", detectedForm);
        info.put("override", override);
        info.put("source", manual() ? "manual" : "auto");
        info.put("evidence", detectedEvidence);
        info.put("version", version());

        Map<String, Object> os = new LinkedHashMap<>();
        os.put("name", System.getProperty("os.name", ""));
        os.put("version", System.getProperty("os.version", ""));
        os.put("arch", System.getProperty("os.arch", ""));
        info.put("os", os);

        Map<String, Object> java = new LinkedHashMap<>();
        java.put("version", System.getProperty("java.version", ""));
        java.put("vendor", System.getProperty("java.vendor", ""));
        java.put("vm", System.getProperty("java.vm.name", ""));
        info.put("java", java);

        Map<String, Object> paths = new LinkedHashMap<>();
        paths.put("data", absolute(PathUtil.getDataPath()));
        paths.put("roms", absolute(PathUtil.getRomsPath()));
        paths.put("output", absolute(PathUtil.getOutputPath()));
        info.put("paths", paths);

        info.put("startedAt", startedAt.toString());
        info.put("uptimeSeconds", Duration.between(startedAt, Instant.now()).getSeconds());
        info.put("port", port());
        info.put("contextPath", environment.getProperty("server.servlet.context-path", ""));
        return info;
    }

    /**
     * 诊断信息：在快照基础上补充 JVM 内存、字符集、时区等排障字段。
     * 不包含任何账号、密码或数据库连接串。
     */
    public Map<String, Object> diagnostics() {
        Map<String, Object> diag = new LinkedHashMap<>();
        diag.put("generatedAt", Instant.now().toString());
        diag.put("instance", snapshot());

        Runtime rt = Runtime.getRuntime();
        Map<String, Object> runtime = new LinkedHashMap<>();
        runtime.put("availableProcessors", rt.availableProcessors());
        runtime.put("maxMemoryMb", rt.maxMemory() / (1024 * 1024));
        runtime.put("totalMemoryMb", rt.totalMemory() / (1024 * 1024));
        runtime.put("freeMemoryMb", rt.freeMemory() / (1024 * 1024));
        runtime.put("defaultCharset", java.nio.charset.Charset.defaultCharset().name());
        runtime.put("fileEncoding", System.getProperty("file.encoding", ""));
        runtime.put("timezone", java.util.TimeZone.getDefault().getID());
        runtime.put("locale", Locale.getDefault().toString());
        diag.put("runtime", runtime);

        return diag;
    }

    private String version() {
        String v = InstanceInfoService.class.getPackage().getImplementationVersion();
        if (v == null || v.isBlank()) {
            return "dev";
        }
        return v;
    }

    private int port() {
        String localPort = environment.getProperty("local.server.port");
        if (localPort != null && !localPort.isBlank()) {
            return parsePort(localPort, 8080);
        }
        return parsePort(environment.getProperty("server.port", "8080"), 8080);
    }

    private static int parsePort(String value, int fallback) {
        try {
            return Integer.parseInt(value.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private static String absolute(String path) {
        try {
            Path p = Paths.get(path).toAbsolutePath().normalize();
            return p.toString();
        } catch (Exception e) {
            return path;
        }
    }
}

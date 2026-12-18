package com.gamelist.variant.tool;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 外部工具的统一定位与试跑。
 * <p>
 * 定位顺序固定为：界面设置 → 配置文件 → 环境变量 → PATH → 程序目录（tools/、data/tools、bin/）。
 * 找到文件不等于能用：定位成功后再空跑一次（5 秒超时），缺依赖库（如 cygwin1.dll）、
 * 文件损坏都会在这一步现形，而不是等真正转换时才失败。
 * <p>
 * 本类只负责“找、试、读版本”，不缓存结果——缓存与刷新语义留在各工具封装类里，
 * 这样保存设置后调用 {@code refresh()} 的行为与重构前完全一致。
 */
@Component
public class ToolLocator {

    private static final Logger logger = LoggerFactory.getLogger(ToolLocator.class);

    /** 单条流最多保留的字符数，防止异常输出撑爆内存 */
    private static final int MAX_CAPTURE = 16 * 1024;

    /** 读版本最多等 5 秒 */
    private static final long VERSION_TIMEOUT_MS = 5_000L;

    /** 空跑验证最多等 5 秒 */
    private static final long SMOKE_TIMEOUT_SECONDS = 5L;

    /**
     * 定位结果。
     * <p>
     * {@code path} 为空时，{@code source} 里写的是“为什么没定位到”（如“界面设置（找不到该文件）”），
     * 与重构前 source() 的语义保持一致，前端不需要改动。
     */
    public record Located(Path path, String source, String failureReason) {

        public boolean found() {
            return path != null;
        }

        /** 给用户看的失败原因；可用时返回空串 */
        public String reason() {
            if (path != null) {
                return "";
            }
            if (failureReason != null && !failureReason.isBlank()) {
                return failureReason;
            }
            if (source != null && !source.isBlank()) {
                return source;
            }
            return "未找到可执行文件（界面设置、配置文件、环境变量、PATH、程序目录均未命中）";
        }
    }

    private record Resolution(Path path, String source) {
    }

    /** 一次命令的原始返回 */
    public record Capture(int exit, String stdout, String stderr) {

        /** stdout 优先、stderr 兜底的第一条非空行 */
        public String firstLine() {
            for (String line : (stdout + "\n" + stderr).split("\\R")) {
                if (!line.isBlank()) {
                    return line.trim();
                }
            }
            return "";
        }

        /** 失败时给用户看的摘要：优先 stderr 末尾几行 */
        public String tail() {
            String text = stderr == null || stderr.isBlank() ? stdout : stderr;
            if (text == null || text.isBlank()) {
                return "（无输出）";
            }
            String[] lines = text.split("\\R");
            StringBuilder builder = new StringBuilder();
            int from = Math.max(0, lines.length - 4);
            for (int i = from; i < lines.length; i++) {
                if (!lines[i].isBlank()) {
                    builder.append(lines[i].trim()).append(' ');
                }
            }
            String summary = builder.toString().trim();
            return summary.length() > 300 ? summary.substring(0, 300) + "…" : summary;
        }
    }

    /**
     * 按五级顺序定位并空跑验证。
     *
     * @param configuredPath 界面里配置的路径（空串表示跟随自动探测）
     */
    public Located locate(ToolSpec spec, String configuredPath) {
        Resolution resolution;
        try {
            resolution = resolve(spec, configuredPath);
        } catch (RuntimeException e) {
            // 探测只是辅助信息，不能让一条异常路径把接口整成 500
            logger.warn("探测 {} 失败", spec.displayName(), e);
            return new Located(null, "探测失败：" + e.getMessage(), "探测异常：" + e.getMessage());
        }
        Path executable = resolution.path();
        if (executable == null) {
            return new Located(null, resolution.source(), null);
        }
        if (!smokeTest(executable, spec.smokeArgs())) {
            String reason = "主程序能找到但无法运行（" + spec.failureHint() + "）";
            return new Located(null, reason, reason);
        }
        return new Located(executable, resolution.source(), null);
    }

    /** 读取版本；读不到返回空串（版本只是展示信息，不能影响可用性判定） */
    public String version(ToolSpec spec, Path executable) {
        if (executable == null) {
            return "";
        }
        try {
            Capture capture = exec(executable, spec.versionArgs(), VERSION_TIMEOUT_MS);
            return spec.versionParser().apply(capture);
        } catch (IOException e) {
            logger.debug("读取 {} 版本失败: {}", spec.displayName(), e.getMessage());
            return "";
        }
    }

    /** 执行一条命令并收集两条流；超时会强杀进程 */
    public Capture exec(Path tool, List<String> args, long timeoutMs) throws IOException {
        List<String> command = new ArrayList<>(args.size() + 1);
        command.add(tool.toString());
        command.addAll(args);

        Process process = new ProcessBuilder(command).start();
        StringBuilder stdout = new StringBuilder();
        StringBuilder stderr = new StringBuilder();
        Thread outPump = pump(process.getInputStream(), stdout);
        Thread errPump = pump(process.getErrorStream(), stderr);
        try {
            if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                throw new IOException(tool.getFileName() + " 超时（超过 " + (timeoutMs / 1000L) + " 秒）");
            }
            outPump.join(2_000L);
            errPump.join(2_000L);
            return new Capture(process.exitValue(), stdout.toString(), stderr.toString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IOException(tool.getFileName() + " 执行被中断", e);
        } finally {
            process.destroyForcibly();
        }
    }

    private static Thread pump(InputStream stream, StringBuilder sink) {
        Thread thread = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    synchronized (sink) {
                        if (sink.length() < MAX_CAPTURE) {
                            sink.append(line).append('\n');
                        }
                    }
                }
            } catch (IOException ignored) {
                // 进程被强杀时流会提前中断，属正常路径
            }
        }, "tool-pump");
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    // ------------------------------------------------------------------ 可执行文件定位

    private Resolution resolve(ToolSpec spec, String configuredPath) {
        // 明确写了路径就只认它：填错时报不可用，而不是悄悄换成 PATH 里的另一个版本
        String fromUi = configuredPath == null ? "" : configuredPath.trim();
        if (!fromUi.isEmpty()) {
            Path path = probe(fromUi);
            return new Resolution(path, path != null ? "界面设置" : "界面设置（找不到该文件）");
        }
        if (spec.configPath() != null && !spec.configPath().isBlank()) {
            Path path = probe(spec.configPath());
            String label = "gamelist." + spec.id() + ".path";
            return new Resolution(path, path != null ? label : label + "（找不到该文件）");
        }
        Path fromEnv = probe(System.getenv(spec.envVar()));
        if (fromEnv != null) {
            return new Resolution(fromEnv, "环境变量 " + spec.envVar());
        }
        Path fromPathEnv = scanPath(spec.executableName());
        if (fromPathEnv != null) {
            return new Resolution(fromPathEnv, "PATH");
        }
        Path appDir = Path.of(System.getProperty("user.dir", "."));
        for (String sub : new String[]{"", "tools", "data" + File.separator + "tools", "bin"}) {
            Path dir = sub.isEmpty() ? appDir : appDir.resolve(sub);
            Path candidate = probe(dir.resolve(spec.executableName()).toString());
            if (candidate != null) {
                return new Resolution(candidate, dir.toAbsolutePath().toString());
            }
        }
        return new Resolution(null, "");
    }

    private static Path scanPath(String name) {
        String raw = System.getenv("PATH");
        if (raw == null || raw.isBlank()) {
            return null;
        }
        for (String dir : raw.split(File.pathSeparator)) {
            if (dir == null || dir.isBlank()) {
                continue;
            }
            // PATH 里偶尔混进用空格拼起来的多目录串，Path.of 会抛 InvalidPathException
            String candidatePath;
            try {
                candidatePath = Path.of(dir.trim(), name).toString();
            } catch (RuntimeException e) {
                continue;
            }
            Path candidate = probe(candidatePath);
            if (candidate != null) {
                return candidate;
            }
        }
        return null;
    }

    private static Path probe(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            Path path = Path.of(raw.trim());
            return Files.isRegularFile(path) && Files.isExecutable(path) ? path.toAbsolutePath() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 空跑一次主程序验证真能启动；进程拉不起来或 5 秒退不出都算不可用 */
    private static boolean smokeTest(Path tool, List<String> args) {
        try {
            List<String> command = new ArrayList<>(args.size() + 1);
            command.add(tool.toString());
            command.addAll(args);
            Process process = new ProcessBuilder(command).start();
            if (!process.waitFor(SMOKE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return false;
            }
            // 输出丢弃即可，只要进程能正常起来并退出
            process.getInputStream().close();
            process.getErrorStream().close();
            return true;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}

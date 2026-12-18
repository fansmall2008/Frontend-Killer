package com.gamelist.controller;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.gamelist.util.PathUtil;
import com.gamelist.variant.ExternalToolSettings;
import com.gamelist.variant.audio.Ffmpeg;
import com.gamelist.variant.module.Chdman;
import com.gamelist.variant.module.Wit;
import com.gamelist.variant.tool.ToolCatalog;
import com.gamelist.variant.tool.ToolLocator;
import com.gamelist.variant.tool.ToolSpec;

/**
 * 设置预检：外部工具隔离探测 + 运行目录体检。
 * <p>
 * 与 {@code /api/variants/tools} 的区别是这里不做任何写入：validate 只按请求里给的路径试跑，
 * 不碰数据库、不改变正在生效的探测缓存，适合“保存前先试一下”。
 */
@RestController
@RequestMapping("/api/system/tools")
public class SystemToolsController {

    /** 路径短于这个值时不做长度限制；超过则直接拒绝，避免异常输入 */
    private static final int MAX_PATH_LENGTH = 1024;

    /** 可用空间低于 1GB 时给出警告 */
    private static final long LOW_SPACE_BYTES = 1024L * 1024L * 1024L;

    @Autowired
    private ToolCatalog toolCatalog;

    @Autowired
    private ToolLocator toolLocator;

    @Autowired
    private ExternalToolSettings externalToolSettings;

    @Autowired
    private Chdman chdman;

    @Autowired
    private Ffmpeg ffmpeg;

    @Autowired
    private Wit wit;

    @Value("${app.import.templates.path:./data/rules/import}")
    private String importTemplatesPath;

    @Value("${app.export.rules.path:./data/rules/export}")
    private String exportRulesPath;

    @Value("${app.variants.path:./data/variants}")
    private String variantsPath;

    /**
     * 隔离探测：只验证请求里出现的工具，返回可用性、版本与原因。
     * <p>
     * 请求体：{@code {"paths":{"chdman":"C:\\tools\\chdman.exe","wit":""}}}；
     * 空串表示“按自动探测验证”，未出现的键不检查。
     */
    @PostMapping("/validate")
    public ResponseEntity<Map<String, Object>> validate(@RequestBody(required = false) Map<String, Object> body) {
        Map<String, String> paths = extractPaths(body);
        Map<String, Object> items = new LinkedHashMap<>();
        for (ToolSpec spec : specs()) {
            if (!paths.containsKey(spec.id())) {
                continue;
            }
            long started = System.currentTimeMillis();
            ToolLocator.Located located = toolLocator.locate(spec, paths.get(spec.id()));
            String version = located.found() ? toolLocator.version(spec, located.path()) : "";
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("ok", located.found());
            row.put("path", located.found() ? located.path().toString() : "");
            row.put("source", nvl(located.source()));
            row.put("version", nvl(version));
            row.put("reason", located.reason());
            row.put("elapsedMs", System.currentTimeMillis() - started);
            items.put(spec.id(), row);
        }
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("success", true);
        root.put("os", ToolSpec.isWindows() ? "windows" : "linux");
        root.put("items", items);
        return ResponseEntity.ok(root);
    }

    /** 全量体检：三个工具当前状态（走缓存）+ 运行目录（存在/可读/可写/空间） */
    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("success", true);
        root.put("os", ToolSpec.isWindows() ? "windows" : "linux");
        root.put("checkedAt", System.currentTimeMillis());

        Map<String, Object> tools = new LinkedHashMap<>();
        tools.put(ToolCatalog.CHDMAN, toolRow(chdman.locate(), chdman.version(), chdman.source(),
                externalToolSettings.get(ExternalToolSettings.CHDMAN_PATH)));
        tools.put(ToolCatalog.FFMPEG, toolRow(ffmpeg.locate(), ffmpeg.version(), ffmpeg.source(),
                externalToolSettings.get(ExternalToolSettings.FFMPEG_PATH)));
        tools.put(ToolCatalog.WIT, toolRow(wit.locate(), wit.version(), wit.source(),
                externalToolSettings.get(ExternalToolSettings.WIT_PATH)));
        root.put("tools", tools);

        List<Map<String, Object>> directories = new ArrayList<>();
        directories.add(directoryRow("data", PathUtil.getDataPath()));
        directories.add(directoryRow("rules", PathUtil.getRulesPath()));
        directories.add(directoryRow("importTemplates", importTemplatesPath));
        directories.add(directoryRow("exportRules", exportRulesPath));
        directories.add(directoryRow("roms", PathUtil.getRomsPath()));
        directories.add(directoryRow("output", PathUtil.getOutputPath()));
        directories.add(directoryRow("variants", variantsPath));
        // tools / data/tools 是外部工具的候选放置位置，任选其一即可，不存在不算异常
        directories.add(directoryRow("tools", "tools", true));
        directories.add(directoryRow("dataTools", "data" + java.io.File.separator + "tools", true));
        root.put("directories", directories);
        return ResponseEntity.ok(root);
    }

    private List<ToolSpec> specs() {
        return List.of(toolCatalog.chdman(), toolCatalog.ffmpeg(), toolCatalog.wit());
    }

    /** 只接受已知工具键；值必须为字符串且不超过长度上限 */
    private Map<String, String> extractPaths(Map<String, Object> body) {
        Map<String, String> paths = new LinkedHashMap<>();
        if (body == null) {
            return paths;
        }
        Object raw = body.get("paths");
        if (!(raw instanceof Map<?, ?> map)) {
            return paths;
        }
        for (ToolSpec spec : specs()) {
            Object value = map.get(spec.id());
            if (value instanceof String text && text.length() <= MAX_PATH_LENGTH) {
                paths.put(spec.id(), text.trim());
            }
        }
        return paths;
    }

    private static Map<String, Object> toolRow(Path executable, String version, String source, String configured) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("available", executable != null);
        row.put("path", executable == null ? "" : executable.toString());
        row.put("version", nvl(version));
        row.put("source", nvl(source));
        row.put("configured", nvl(configured));
        return row;
    }

    /**
     * 目录体检。warnings 只给机器可读的代码（not_found / not_readable / not_writable / low_space / non_ascii），
     * 由前端按当前语言翻译。
     */
    private static Map<String, Object> directoryRow(String id, String rawPath) {
        return directoryRow(id, rawPath, false);
    }

    /**
     * @param optional 可选目录（如外部工具的候选放置位置）：不存在时不算异常，由前端展示“未创建（可选）”
     */
    private static Map<String, Object> directoryRow(String id, String rawPath, boolean optional) {
        Path path = toPath(rawPath);
        Path display = path == null ? null : path.toAbsolutePath().normalize();
        String shown = display == null ? nvl(rawPath) : display.toString();

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", id);
        row.put("path", shown);
        row.put("optional", optional);
        List<String> warnings = new ArrayList<>();
        boolean exists = display != null && Files.exists(display);
        boolean readable = exists && Files.isReadable(display);
        boolean writable = exists && Files.isWritable(display);
        long usableSpaceMb = -1L;
        if (exists) {
            try {
                FileStore store = Files.getFileStore(display);
                usableSpaceMb = store.getUsableSpace() / (1024L * 1024L);
            } catch (IOException ignored) {
                // 拿不到空间信息不影响存在性判定
            }
        }
        if (display == null || !exists) {
            if (!optional) {
                warnings.add("not_found");
            }
        } else {
            if (!readable) {
                warnings.add("not_readable");
            }
            if (!writable) {
                warnings.add("not_writable");
            }
            if (usableSpaceMb >= 0 && usableSpaceMb < LOW_SPACE_BYTES / (1024L * 1024L)) {
                warnings.add("low_space");
            }
        }
        if (display != null && !isAscii(display.toString())) {
            warnings.add("non_ascii");
        }
        row.put("exists", exists);
        row.put("readable", readable);
        row.put("writable", writable);
        row.put("usableSpaceMb", usableSpaceMb);
        row.put("warnings", warnings);
        return row;
    }

    private static Path toPath(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Path.of(raw.trim());
        } catch (InvalidPathException e) {
            return null;
        }
    }

    private static boolean isAscii(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) > 0x7F) {
                return false;
            }
        }
        return true;
    }

    private static String nvl(String value) {
        return value == null ? "" : value;
    }
}

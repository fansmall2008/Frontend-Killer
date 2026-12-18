package com.gamelist.service.impl;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.gamelist.model.WebPlayerSystem;
import com.gamelist.service.WebPlayerCatalogService;
import com.gamelist.service.WebPlayerCoreService;

@Service
public class WebPlayerCoreServiceImpl implements WebPlayerCoreService {

    private static final Logger logger = LoggerFactory.getLogger(WebPlayerCoreServiceImpl.class);

    /** EmulatorJS 核心数据文件规范命名：{core}[-thread][-legacy]-wasm.data */
    private static final Pattern CORE_FILE_PATTERN = Pattern.compile("^([A-Za-z0-9_]+)(-thread)?(-legacy)?-wasm\\.data$");
    private static final Pattern CORE_NAME_PATTERN = Pattern.compile("^[A-Za-z0-9_]+$");
    private static final String PPSSPP_ASSETS = "ppsspp-assets.zip";
    private static final long MAX_ENTRY_BYTES = 512L * 1024 * 1024;
    private static final long MAX_ZIP_TOTAL_BYTES = 2L * 1024 * 1024 * 1024;
    private static final int MAX_ZIP_ENTRIES = 2000;
    private static final int BUFFER_SIZE = 64 * 1024;

    @Value("${app.webplayer.cores.path:./data/webplayer/cores}")
    private String coresPath;

    @Autowired
    private WebPlayerCatalogService catalogService;

    @Override
    public Path coresDir() {
        return Paths.get(coresPath).toAbsolutePath().normalize();
    }

    private void ensureCoresDir() {
        Path dir = coresDir();
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            logger.warn("创建核心目录失败: {} - {}", dir, e.getMessage());
        }
    }

    @Override
    public List<String> listInstalledCores() {
        Set<String> cores = new TreeSet<>();
        Path dir = coresDir();
        if (!Files.isDirectory(dir)) {
            return new ArrayList<>();
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path path : stream) {
                if (!Files.isRegularFile(path)) {
                    continue;
                }
                Matcher matcher = CORE_FILE_PATTERN.matcher(path.getFileName().toString());
                if (matcher.matches()) {
                    cores.add(matcher.group(1));
                }
            }
        } catch (IOException e) {
            logger.warn("扫描核心目录失败: {} - {}", dir, e.getMessage());
        }
        return new ArrayList<>(cores);
    }

    @Override
    public boolean isInstalled(String core) {
        if (core == null || core.isBlank() || !CORE_NAME_PATTERN.matcher(core.trim()).matches()) {
            return false;
        }
        String name = core.trim();
        Path dir = coresDir();
        if (!Files.isDirectory(dir)) {
            return false;
        }
        return Files.isRegularFile(dir.resolve(name + "-wasm.data"))
                || Files.isRegularFile(dir.resolve(name + "-legacy-wasm.data"))
                || Files.isRegularFile(dir.resolve(name + "-thread-wasm.data"))
                || Files.isRegularFile(dir.resolve(name + "-thread-legacy-wasm.data"));
    }

    @Override
    public Map<String, Object> getStatus() {
        List<String> installed = listInstalledCores();
        Set<String> known = new TreeSet<>();
        for (WebPlayerSystem system : catalogService.getSystems()) {
            if (system.getCores() != null) {
                known.addAll(system.getCores());
            }
        }
        List<String> missingKnown = new ArrayList<>(known);
        missingKnown.removeAll(installed);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("coresDir", coresDir().toString());
        result.put("count", installed.size());
        result.put("installedCores", installed);
        result.put("knownCores", new ArrayList<>(known));
        result.put("missingKnownCores", missingKnown);
        return result;
    }

    // ==================== 导入 ====================

    @Override
    public Map<String, Object> importFiles(MultipartFile[] files) {
        ensureCoresDir();
        ImportContext ctx = new ImportContext();
        if (files != null) {
            for (MultipartFile file : files) {
                if (file == null) {
                    continue;
                }
                String source = displayName(file.getOriginalFilename());
                if (file.isEmpty()) {
                    ctx.skipped.add(note(source, "空文件"));
                    continue;
                }
                if (source.equalsIgnoreCase(PPSSPP_ASSETS)) {
                    // PPSSPP 资源包本身就是 ZIP，按固定文件名原样归档，不做展开
                    importPlainFile(file, source, ctx);
                } else if (source.toLowerCase(Locale.ROOT).endsWith(".zip")) {
                    try (InputStream in = file.getInputStream()) {
                        importZip(in, source, ctx);
                    } catch (Exception e) {
                        ctx.errors.add(note(source, "读取 ZIP 失败: " + e.getMessage()));
                        logger.warn("读取核心 ZIP 失败: {} - {}", source, e.getMessage());
                    }
                } else {
                    importPlainFile(file, source, ctx);
                }
            }
        }
        Map<String, Object> report = buildReport(ctx);
        logger.info("核心导入完成: 扫描 {}，识别 {}，新写入 {}，覆盖 {}，未变化 {}，未识别 {}，错误 {}",
                ctx.scannedFiles, ctx.recognizedFiles, ctx.writtenFiles, ctx.replacedFiles,
                ctx.unchangedFiles, ctx.unrecognized.size(), ctx.errors.size());
        return report;
    }

    /** 顶层单文件：暂存到临时文件后统一处理（ppsspp-assets.zip 强制按原样归档） */
    private void importPlainFile(MultipartFile file, String source, ImportContext ctx) {
        Path temp = null;
        try {
            temp = Files.createTempFile("core-upload-", ".tmp");
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
            }
            handleStaged(source, temp, source.equalsIgnoreCase(PPSSPP_ASSETS), ctx);
        } catch (Exception e) {
            ctx.errors.add(note(source, e.getMessage() == null ? "读取文件失败" : e.getMessage()));
        } finally {
            deleteQuietly(temp);
        }
    }

    private void importZip(InputStream in, String source, ImportContext ctx) {
        int errorsBefore = ctx.errors.size();
        try (ZipInputStream zis = new ZipInputStream(in, StandardCharsets.UTF_8)) {
            ZipEntry entry;
            int entryCount = 0;
            long totalBytes = 0;
            while (true) {
                try {
                    entry = zis.getNextEntry();
                } catch (IOException e) {
                    ctx.errors.add(note(source, "解析 ZIP 条目失败: " + e.getMessage()));
                    break;
                }
                if (entry == null) {
                    break;
                }
                String entryName = entry.getName();
                if (entry.isDirectory() || isJunkEntry(entryName)) {
                    continue;
                }
                entryCount++;
                if (entryCount > MAX_ZIP_ENTRIES) {
                    ctx.errors.add(note(source, "ZIP 条目数超过上限 " + MAX_ZIP_ENTRIES + "，已停止解析"));
                    break;
                }
                Path temp = null;
                try {
                    temp = Files.createTempFile("core-upload-", ".tmp");
                    long size = 0;
                    try (OutputStream out = Files.newOutputStream(temp)) {
                        byte[] buffer = new byte[BUFFER_SIZE];
                        int read;
                        while ((read = zis.read(buffer)) != -1) {
                            size += read;
                            totalBytes += read;
                            if (size > MAX_ENTRY_BYTES) {
                                throw new IOException("条目超过单文件大小上限 512MB");
                            }
                            if (totalBytes > MAX_ZIP_TOTAL_BYTES) {
                                throw new IOException("ZIP 解压总大小超过上限 2GB");
                            }
                            out.write(buffer, 0, read);
                        }
                    }
                    if (size == 0) {
                        ctx.skipped.add(note(entryName, "空文件"));
                        continue;
                    }
                    handleStaged(entryName, temp, basename(entryName).equalsIgnoreCase(PPSSPP_ASSETS), ctx);
                } catch (Exception e) {
                    ctx.errors.add(note(entryName, e.getMessage() == null ? "处理条目失败" : e.getMessage()));
                    if (e.getMessage() != null
                            && (e.getMessage().contains("上限") || e.getMessage().contains("ZIP"))) {
                        break;
                    }
                } finally {
                    deleteQuietly(temp);
                }
            }
            if (entryCount == 0 && ctx.errors.size() == errorsBefore) {
                ctx.errors.add(note(source, "ZIP 中没有可导入的文件（可能不是有效的 ZIP 压缩包）"));
            }
        } catch (IOException e) {
            ctx.errors.add(note(source, "读取 ZIP 失败: " + e.getMessage()));
        }
    }

    private void handleStaged(String source, Path staged, boolean forceAssets, ImportContext ctx) {
        ctx.scannedFiles++;
        String baseName = basename(source);
        String targetName;
        String matchMethod;
        String core = null;

        if (forceAssets || baseName.equalsIgnoreCase(PPSSPP_ASSETS)) {
            targetName = PPSSPP_ASSETS;
            matchMethod = "assets";
        } else {
            Matcher coreMatcher = CORE_FILE_PATTERN.matcher(baseName);
            if (coreMatcher.matches()) {
                core = coreMatcher.group(1);
                targetName = baseName;
                matchMethod = "core";
            } else if (isReportEntry(source)) {
                String reportCore = reportCoreName(baseName);
                if (reportCore != null) {
                    core = reportCore;
                    targetName = "reports/" + baseName;
                    matchMethod = "report";
                } else {
                    ctx.unrecognized.add(sourceEntry(source));
                    return;
                }
            } else {
                ctx.unrecognized.add(sourceEntry(source));
                return;
            }
        }

        Path dir = coresDir();
        Path target = (targetName.startsWith("reports/")
                ? dir.resolve("reports").resolve(targetName.substring("reports/".length()))
                : dir.resolve(targetName)).normalize();
        if (!target.startsWith(dir) || target.equals(dir)) {
            ctx.unrecognized.add(sourceEntry(source));
            return;
        }
        ctx.recognizedFiles++;
        try {
            Files.createDirectories(target.getParent());
            String action;
            if (Files.exists(target)) {
                String newMd5 = md5Hex(staged);
                String oldMd5 = md5Hex(target);
                if (newMd5.equalsIgnoreCase(oldMd5)) {
                    action = "unchanged";
                    ctx.unchangedFiles++;
                } else {
                    Files.copy(staged, target, StandardCopyOption.REPLACE_EXISTING);
                    action = "replaced";
                    ctx.replacedFiles++;
                }
            } else {
                Files.copy(staged, target, StandardCopyOption.REPLACE_EXISTING);
                action = "written";
                ctx.writtenFiles++;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("source", source);
            item.put("canonicalFiles", Collections.singletonList(targetName));
            item.put("matchMethod", matchMethod);
            if (core != null) {
                item.put("core", core);
            }
            item.put("action", action);
            ctx.items.add(item);
        } catch (IOException e) {
            ctx.errors.add(note(source, "写入失败: " + e.getMessage()));
        }
    }

    /** 仅接受 reports/ 路径下的 {core}.json（如 data/cores/reports/fceumm.json） */
    private boolean isReportEntry(String entryName) {
        String normalized = entryName.replace('\\', '/');
        return normalized.toLowerCase(Locale.ROOT).contains("/reports/")
                || normalized.toLowerCase(Locale.ROOT).startsWith("reports/");
    }

    private String reportCoreName(String baseName) {
        if (!baseName.toLowerCase(Locale.ROOT).endsWith(".json")) {
            return null;
        }
        String stem = baseName.substring(0, baseName.length() - ".json".length());
        return CORE_NAME_PATTERN.matcher(stem).matches() ? stem : null;
    }

    private Map<String, Object> buildReport(ImportContext ctx) {
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("success", ctx.errors.isEmpty());
        report.put("coresDir", coresDir().toString());
        report.put("scannedFiles", ctx.scannedFiles);
        report.put("recognizedFiles", ctx.recognizedFiles);
        report.put("writtenFiles", ctx.writtenFiles);
        report.put("replacedFiles", ctx.replacedFiles);
        report.put("unchangedFiles", ctx.unchangedFiles);
        report.put("unrecognizedCount", ctx.unrecognized.size());
        report.put("skippedCount", ctx.skipped.size());
        report.put("errorCount", ctx.errors.size());
        report.put("installedCores", listInstalledCores());
        report.put("items", ctx.items);
        report.put("unrecognized", ctx.unrecognized);
        report.put("skipped", ctx.skipped);
        report.put("errors", ctx.errors);
        return report;
    }

    // ==================== 工具 ====================

    private String displayName(String original) {
        if (original == null || original.isBlank()) {
            return "(未命名)";
        }
        String name = original.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        name = slash >= 0 ? name.substring(slash + 1) : name;
        return name.isBlank() ? original : name;
    }

    private String basename(String path) {
        if (path == null) {
            return "";
        }
        String name = path.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        return slash >= 0 ? name.substring(slash + 1) : name;
    }

    private boolean isJunkEntry(String entryName) {
        if (entryName == null) {
            return true;
        }
        String normalized = entryName.replace('\\', '/');
        String base = basename(normalized);
        return normalized.startsWith("__MACOSX/") || base.isEmpty()
                || ".DS_Store".equals(base) || "Thumbs.db".equals(base);
    }

    private String md5Hex(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            return md5Hex(in);
        }
    }

    private String md5Hex(InputStream in) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("MD5");
            byte[] buffer = new byte[BUFFER_SIZE];
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException("MD5 不可用", e);
        }
    }

    private void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // 临时文件清理失败不影响导入结果
        }
    }

    private Map<String, Object> note(String source, String message) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("source", source);
        item.put("message", message);
        return item;
    }

    private Map<String, Object> sourceEntry(String source) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("source", source);
        return item;
    }

    private static final class ImportContext {
        int scannedFiles;
        int recognizedFiles;
        int writtenFiles;
        int replacedFiles;
        int unchangedFiles;
        final List<Map<String, Object>> items = new ArrayList<>();
        final List<Map<String, Object>> unrecognized = new ArrayList<>();
        final List<Map<String, Object>> skipped = new ArrayList<>();
        final List<Map<String, Object>> errors = new ArrayList<>();
    }
}

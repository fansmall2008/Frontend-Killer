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
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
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

import com.gamelist.model.WebPlayerBiosEntry;
import com.gamelist.model.WebPlayerBiosGroup;
import com.gamelist.model.WebPlayerSystem;
import com.gamelist.model.WebPlayerSystemSettings;
import com.gamelist.service.BiosService;
import com.gamelist.service.WebPlayerCatalogService;

@Service
public class BiosServiceImpl implements BiosService {

    private static final Logger logger = LoggerFactory.getLogger(BiosServiceImpl.class);

    /** 单个 BIOS 文件大小上限（DSi NAND 等官方可选文件可达数百 MB） */
    private static final long MAX_ENTRY_BYTES = 512L * 1024 * 1024;
    /** ZIP 解压后总大小上限，防止异常压缩包占用过多磁盘 */
    private static final long MAX_ZIP_TOTAL_BYTES = 2L * 1024 * 1024 * 1024;
    /** ZIP 条目数上限 */
    private static final int MAX_ZIP_ENTRIES = 2000;
    private static final int BUFFER_SIZE = 64 * 1024;
    /** 手动精确指定导入清单（机种/规范文件名 -> 文件 MD5）；命中清单的条目不进行官方 MD5 验证 */
    private static final String MANUAL_MANIFEST_FILE = ".manual-bios.properties";
    /** 归一化文件名的副本后缀（(1)、[2]、- 副本、copy 等），匹配前剥离 */
    private static final Pattern COPY_SUFFIX_PATTERN = Pattern.compile(
            "(?i)(?:[\\s_\\-]*(?:\\(\\s*(?:\\d+|copy|副本)\\s*\\)|\\[\\s*(?:\\d+|copy|副本)\\s*\\]|-\\s*副本|副本)|[\\s_\\-]+copy\\d*)$");
    /** 正则命名提取：括号内片段（如 "Sony PlayStation BIOS (SCPH-1001).bin" 中的 SCPH-1001） */
    private static final Pattern BRACKET_TOKEN_PATTERN = Pattern.compile(
            "[(\\[【]\\s*([^()\\[\\]【】]+?)\\s*[)\\]】]");

    @Value("${app.bios.path:./data/bios}")
    private String biosPath;

    @Autowired
    private WebPlayerCatalogService catalogService;

    private volatile CatalogIndex catalogIndex;

    // ==================== 状态检测 ====================

    @Override
    public Map<String, Object> getStatus() {
        Path dir = ensureBiosDir();
        ScanResult scan = scanInstalled();
        Map<String, String> manualManifest = loadManualManifest();
        CatalogIndex index = catalogIndex();

        List<Map<String, Object>> systemsStatus = new ArrayList<>();
        for (WebPlayerSystem system : catalogService.getSystems()) {
            systemsStatus.add(buildSystemStatus(system, scan, manualManifest));
        }

        List<Map<String, Object>> installedList = new ArrayList<>();
        List<String> unrecognizedFiles = new ArrayList<>();
        int verifiedCount = 0;
        int unverifiedCount = 0;
        int uncheckedCount = 0;
        int manualCount = 0;
        int misnamedCount = 0;
        int unrecognizedCount = 0;
        for (InstalledFile file : scan.files) {
            boolean canonicalName;
            List<BiosMatch> nameMatches = null;
            String manualKey = null;
            WebPlayerSystem folderSystem = file.systemKey == null ? null : catalogService.findByKey(file.systemKey);
            if (file.systemKey != null) {
                // 机种文件夹内只按该机种的 BIOS 表判断规范文件名（忽略大小写），上下文明确
                List<BiosMatch> localMatches = new ArrayList<>();
                if (folderSystem != null) {
                    for (WebPlayerBiosEntry entry : folderSystem.getBios()) {
                        if (entry.getFile() != null && entry.getFile().equalsIgnoreCase(file.file)) {
                            localMatches.add(new BiosMatch(folderSystem, entry));
                        }
                    }
                }
                canonicalName = !localMatches.isEmpty();
                if (canonicalName) {
                    nameMatches = localMatches;
                    manualKey = file.systemKey + "/" + localMatches.get(0).entry.getFile();
                }
            } else {
                // 旧版扁平根目录文件：沿用全局按规范文件名判断（忽略大小写），继续兼容识别
                nameMatches = index.byFileName.get(file.file.toLowerCase(Locale.ROOT));
                canonicalName = nameMatches != null && !nameMatches.isEmpty();
                if (canonicalName) {
                    manualKey = file.file;
                }
            }
            // 机种允许自定义 BIOS 时，机种文件夹内非规范文件名且扩展名允许的文件视为自定义候选
            boolean customFile = !canonicalName && file.systemKey != null && folderSystem != null
                    && supportsCustomBios(folderSystem) && isCustomExtensionAllowed(folderSystem, file.file);
            List<String> expectedFiles = null;
            String verification;
            if (canonicalName && manualKey != null && isManualAssigned(manualManifest, manualKey, file.md5)) {
                // 手动精确指定导入：不验证 MD5，仅入库可选
                verification = "manual";
                manualCount++;
            } else if (canonicalName) {
                boolean anyMd5 = false;
                boolean anyMatch = false;
                if (nameMatches != null) {
                    for (BiosMatch match : nameMatches) {
                        String expected = match.entry.getMd5();
                        if (!isBlank(expected)) {
                            anyMd5 = true;
                            if (expected.equalsIgnoreCase(file.md5)) {
                                anyMatch = true;
                            }
                        }
                    }
                }
                if (!anyMd5) {
                    verification = "unchecked";
                    uncheckedCount++;
                } else if (anyMatch) {
                    verification = "verified";
                    verifiedCount++;
                } else {
                    verification = "unverified";
                    unverifiedCount++;
                }
            } else if (customFile) {
                verification = customVerification(folderSystem, file.md5);
                if ("verified".equals(verification)) {
                    verifiedCount++;
                } else if ("unverified".equals(verification)) {
                    unverifiedCount++;
                } else {
                    uncheckedCount++;
                }
            } else {
                List<BiosMatch> md5Matches = index.byMd5.get(file.md5);
                if (md5Matches != null && !md5Matches.isEmpty()) {
                    verification = "misnamed";
                    misnamedCount++;
                    expectedFiles = new ArrayList<>();
                    if (file.systemKey != null) {
                        for (BiosMatch match : md5Matches) {
                            if (file.systemKey.equals(match.system.getKey())
                                    && !expectedFiles.contains(match.entry.getFile())) {
                                expectedFiles.add(match.entry.getFile());
                            }
                        }
                    }
                    if (expectedFiles.isEmpty()) {
                        for (BiosMatch match : md5Matches) {
                            if (!expectedFiles.contains(match.entry.getFile())) {
                                expectedFiles.add(match.entry.getFile());
                            }
                        }
                    }
                } else {
                    verification = "unrecognized";
                    unrecognizedCount++;
                    unrecognizedFiles.add(file.relativePath);
                }
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("file", file.file);
            if (file.systemKey != null) {
                row.put("systemKey", file.systemKey);
            }
            row.put("path", file.relativePath);
            row.put("size", file.size);
            row.put("md5", file.md5);
            row.put("canonicalName", canonicalName);
            if (customFile) {
                row.put("custom", true);
            }
            row.put("verification", verification);
            if (expectedFiles != null) {
                row.put("expectedFiles", expectedFiles);
            }
            installedList.add(row);
        }

        Map<String, Object> status = new LinkedHashMap<>();
        status.put("success", true);
        status.put("biosDir", dir.toString());
        status.put("biosLayout", "system-folders");
        status.put("installedCount", scan.files.size());
        status.put("verifiedCount", verifiedCount);
        status.put("unverifiedCount", unverifiedCount);
        status.put("uncheckedCount", uncheckedCount);
        status.put("manualCount", manualCount);
        status.put("misnamedCount", misnamedCount);
        status.put("unrecognizedCount", unrecognizedCount);
        status.put("unrecognizedFiles", unrecognizedFiles);
        status.put("installedFiles", installedList);
        status.put("systemCount", systemsStatus.size());
        status.put("systems", systemsStatus);
        return status;
    }

    @Override
    public Map<String, Object> getSystemStatus(String systemKey) {
        WebPlayerSystem system = catalogService.findByKey(systemKey);
        if (system == null) {
            return null;
        }
        ensureBiosDir();
        return buildSystemStatus(system, scanInstalled(), loadManualManifest());
    }

    @Override
    public boolean isInstalled(String systemKey, String file) {
        WebPlayerSystem system = catalogService.findByKey(systemKey);
        if (system == null || file == null || file.isBlank()) {
            return false;
        }
        String canonicalFile = null;
        for (WebPlayerBiosEntry entry : system.getBios()) {
            if (file.equals(entry.getFile())) {
                canonicalFile = entry.getFile();
                break;
            }
        }
        if (canonicalFile == null) {
            return false;
        }
        // 文件存在即视为已安装；MD5 与官方文档不一致仅作提示，不拦截使用（自定义/汉化 BIOS）
        // 优先检查机种文件夹 data/bios/{systemKey}/{file}，旧版根目录文件继续兼容
        Path folderTarget = safeTarget(system.getKey(), canonicalFile);
        if (folderTarget != null && Files.isRegularFile(folderTarget)) {
            return true;
        }
        Path legacyTarget = safeRootTarget(canonicalFile);
        return legacyTarget != null && Files.isRegularFile(legacyTarget);
    }

    private Map<String, Object> buildSystemStatus(WebPlayerSystem system, ScanResult scan,
            Map<String, String> manualManifest) {
        List<Map<String, Object>> entries = new ArrayList<>();
        List<Map<String, Object>> missingRequired = new ArrayList<>();
        Set<String> satisfiedFiles = new LinkedHashSet<>();
        List<String> unverifiedFiles = new ArrayList<>();
        int satisfiedEntries = 0;
        int verifiedEntryCount = 0;
        int unverifiedEntryCount = 0;
        int uncheckedEntryCount = 0;
        int manualEntryCount = 0;
        boolean hasConditional = false;
        boolean hasUnspecified = false;

        for (WebPlayerBiosEntry entry : system.getBios()) {
            // 优先机种文件夹 data/bios/{systemKey}/，旧版根目录文件作为兼容回退
            InstalledFile file = scan.findBySystemFile(system.getKey(), entry.getFile());
            boolean legacyFile = false;
            if (file == null) {
                file = scan.findLegacy(entry.getFile());
                legacyFile = file != null;
            }
            boolean exists = file != null;
            Boolean hashMatch = null;
            // 存在即视为已安装（不因 MD5 不一致而拦截）；MD5 仅用于标记是否已验证
            boolean satisfied = exists;
            String verification;
            if (!exists) {
                verification = "missing";
            } else if (isManualAssigned(manualManifest, system.getKey() + "/" + entry.getFile(), file.md5)
                    || (legacyFile && isManualAssigned(manualManifest, entry.getFile(), file.md5))) {
                // 手动精确指定导入：不验证 MD5，不计入未验证告警，仅入库可选
                verification = "manual";
                manualEntryCount++;
            } else if (isBlank(entry.getMd5())) {
                // 官方文档未提供 MD5（如 NDS 的 DSi 可选文件），按文件名判断存在即可
                verification = "unchecked";
                uncheckedEntryCount++;
            } else {
                hashMatch = entry.getMd5().equalsIgnoreCase(file.md5);
                if (hashMatch) {
                    verification = "verified";
                    verifiedEntryCount++;
                } else {
                    verification = "unverified";
                    unverifiedEntryCount++;
                    if (!unverifiedFiles.contains(entry.getFile())) {
                        unverifiedFiles.add(entry.getFile());
                    }
                }
            }
            if (satisfied) {
                satisfiedEntries++;
                satisfiedFiles.add(entry.getFile());
            }
            String requirement = normalizeRequirement(entry.getRequirement());
            if ("required".equals(requirement) && !satisfied) {
                missingRequired.add(briefEntry(entry));
            }
            if ("conditional".equals(requirement)) {
                hasConditional = true;
            }
            if ("unspecified".equals(requirement)) {
                hasUnspecified = true;
            }

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("file", entry.getFile());
            row.put("desc", entry.getDesc());
            row.put("md5", entry.getMd5());
            row.put("requirement", requirement);
            if (entry.getNote() != null) {
                row.put("note", entry.getNote());
            }
            if (entry.getCoreOnly() != null) {
                row.put("coreOnly", entry.getCoreOnly());
            }
            if (entry.getRegion() != null) {
                row.put("region", entry.getRegion());
            }
            if (entry.getAlias() != null) {
                row.put("alias", entry.getAlias());
            }
            row.put("installed", exists);
            if (exists) {
                row.put("path", file.relativePath);
                row.put("size", file.size);
                row.put("fileMd5", file.md5);
            }
            row.put("hashMatch", hashMatch);
            row.put("satisfied", satisfied);
            row.put("verification", verification);
            entries.add(row);
        }

        // 机种允许自定义 BIOS 时，把 data/bios/{systemKey}/ 下非规范文件名的合法扩展名文件追加为自定义候选
        if (supportsCustomBios(system)) {
            Set<String> canonicalLower = new LinkedHashSet<>();
            for (WebPlayerBiosEntry entry : system.getBios()) {
                if (entry.getFile() != null) {
                    canonicalLower.add(entry.getFile().toLowerCase(Locale.ROOT));
                }
            }
            for (InstalledFile file : scan.files) {
                if (file.systemKey == null || !file.systemKey.equalsIgnoreCase(system.getKey())) {
                    continue;
                }
                if (canonicalLower.contains(file.file.toLowerCase(Locale.ROOT))) {
                    continue;
                }
                if (!isCustomExtensionAllowed(system, file.file)) {
                    continue;
                }
                String verification = customVerification(system, file.md5);
                Boolean hashMatch = customHashMatch(system, file.md5);
                satisfiedEntries++;
                satisfiedFiles.add(file.file);
                if ("verified".equals(verification)) {
                    verifiedEntryCount++;
                } else if ("unverified".equals(verification)) {
                    unverifiedEntryCount++;
                    if (!unverifiedFiles.contains(file.file)) {
                        unverifiedFiles.add(file.file);
                    }
                } else {
                    uncheckedEntryCount++;
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("file", file.file);
                row.put("custom", true);
                row.put("desc", "自定义上传 BIOS");
                row.put("md5", file.md5);
                row.put("fileMd5", file.md5);
                row.put("requirement", "optional");
                row.put("installed", true);
                row.put("path", file.relativePath);
                row.put("size", file.size);
                row.put("hashMatch", hashMatch);
                row.put("satisfied", true);
                row.put("verification", verification);
                String injectName = customInjectionName(system, file.file);
                if (!isBlank(injectName) && !injectName.equals(file.file)) {
                    row.put("injectName", injectName);
                }
                entries.add(row);
            }
        }

        List<Map<String, Object>> warnings = new ArrayList<>();
        if (!missingRequired.isEmpty()) {
            List<String> missingNames = new ArrayList<>();
            for (Map<String, Object> missing : missingRequired) {
                missingNames.add(String.valueOf(missing.get("file")));
            }
            warnings.add(warning("MISSING_REQUIRED_BIOS",
                    "缺少必需 BIOS: " + String.join(", ", missingNames), missingNames));
        } else if (system.hasBiosTable() && satisfiedEntries == 0) {
            if (hasConditional) {
                warnings.add(warning("NO_BIOS_INSTALLED", "未检测到 BIOS；该机种部分游戏/功能需要 BIOS", null));
            } else if (hasUnspecified) {
                warnings.add(warning("NO_BIOS_INSTALLED", "未检测到该机种的任何 BIOS 文件", null));
            }
        }
        if (!unverifiedFiles.isEmpty()) {
            warnings.add(warning("BIOS_HASH_MISMATCH",
                    "以下 BIOS 文件存在但与 EmulatorJS 官方文档 MD5 不一致，可能为自定义、汉化或其它版本，不确定是否可用（不拦截使用）: "
                            + String.join(", ", unverifiedFiles), unverifiedFiles));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("key", system.getKey());
        result.put("name", system.getName());
        result.put("biosDir", biosDir().toString());
        result.put("hasBiosTable", system.hasBiosTable());
        if (system.getBiosCoreOnly() != null) {
            result.put("biosCoreOnly", system.getBiosCoreOnly());
        }
        result.put("entryCount", system.getBios().size());
        result.put("installedCount", satisfiedFiles.size());
        result.put("satisfiedEntryCount", satisfiedEntries);
        result.put("verifiedEntryCount", verifiedEntryCount);
        result.put("unverifiedEntryCount", unverifiedEntryCount);
        result.put("uncheckedEntryCount", uncheckedEntryCount);
        result.put("manualEntryCount", manualEntryCount);
        result.put("biosRequiredSatisfied", missingRequired.isEmpty());
        result.put("missingRequired", missingRequired);
        result.put("warnings", warnings);
        result.put("entries", entries);
        return result;
    }

    private Map<String, Object> briefEntry(WebPlayerBiosEntry entry) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("file", entry.getFile());
        row.put("desc", entry.getDesc());
        row.put("md5", entry.getMd5());
        if (entry.getRegion() != null) {
            row.put("region", entry.getRegion());
        }
        return row;
    }

    private Map<String, Object> warning(String code, String message, List<String> files) {
        Map<String, Object> warning = new LinkedHashMap<>();
        warning.put("code", code);
        warning.put("message", message);
        if (files != null) {
            warning.put("files", files);
        }
        return warning;
    }

    // ==================== 导入 ====================

    @Override
    public Map<String, Object> importFiles(MultipartFile[] files) {
        ensureBiosDir();
        ImportContext ctx = new ImportContext();

        if (files != null) {
            for (MultipartFile file : files) {
                if (file == null) {
                    continue;
                }
                String source = displayName(file.getOriginalFilename());
                if (file.isEmpty()) {
                    ctx.skipped.add(skip(source, "空文件"));
                    continue;
                }
                if (source.toLowerCase(Locale.ROOT).endsWith(".zip")) {
                    try (InputStream in = file.getInputStream()) {
                        importZip(in, source, ctx);
                    } catch (Exception e) {
                        ctx.errors.add(error(source, "读取 ZIP 失败: " + e.getMessage()));
                        logger.warn("读取 BIOS ZIP 失败: {} - {}", source, e.getMessage());
                    }
                } else {
                    importSingleFile(file, source, ctx);
                }
            }
        }

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("success", ctx.errors.isEmpty());
        report.put("biosDir", biosDir().toString());
        report.put("scannedFiles", ctx.scannedFiles);
        report.put("recognizedFiles", ctx.recognizedFiles);
        report.put("md5MatchedCount", ctx.md5MatchedFiles);
        report.put("filenameMatchedCount", ctx.filenameMatchedFiles);
        report.put("normalizedMatchedCount", ctx.normalizedMatchedFiles);
        report.put("regexMatchedCount", ctx.regexMatchedFiles);
        report.put("hashMismatchCount", ctx.hashMismatchFiles);
        report.put("unrecognizedCount", ctx.unrecognized.size());
        report.put("skippedCount", ctx.skipped.size());
        report.put("errorCount", ctx.errors.size());
        report.put("writtenFiles", ctx.writtenFiles);
        report.put("replacedFiles", ctx.replacedFiles);
        report.put("unchangedFiles", ctx.unchangedFiles);
        report.put("items", ctx.items);
        report.put("unrecognized", ctx.unrecognized);
        report.put("skipped", ctx.skipped);
        report.put("errors", ctx.errors);
        logger.info("BIOS 导入完成: 扫描 {}，识别 {}（MD5 {} / 命名 {} / 归一化命名 {} / 正则命名 {}，其中哈希不一致 {}），未识别 {}，新写入 {}，覆盖 {}，未变化 {}，错误 {}",
                ctx.scannedFiles, ctx.recognizedFiles, ctx.md5MatchedFiles, ctx.filenameMatchedFiles,
                ctx.normalizedMatchedFiles, ctx.regexMatchedFiles, ctx.hashMismatchFiles, ctx.unrecognized.size(),
                ctx.writtenFiles, ctx.replacedFiles, ctx.unchangedFiles, ctx.errors.size());
        return report;
    }

    @Override
    public Map<String, Object> assignBios(String systemKey, String targetFile, MultipartFile file) {
        WebPlayerSystem system = catalogService.findByKey(systemKey);
        if (system == null) {
            throw new IllegalArgumentException("未知机种: " + systemKey);
        }
        String target = targetFile == null ? null : targetFile.trim();
        if (isBlank(target)) {
            throw new IllegalArgumentException("请指定目标 BIOS 条目（targetFile）");
        }
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请选择要导入的 BIOS 文件");
        }
        if (file.getSize() > MAX_ENTRY_BYTES) {
            throw new IllegalArgumentException("BIOS 文件超过单文件大小上限 512MB");
        }
        // 精确匹配所选机种 BIOS 表中的规范文件名（忽略大小写），确保文件归属明确
        String canonical = null;
        for (WebPlayerBiosEntry entry : system.getBios()) {
            if (entry.getFile() != null && entry.getFile().equalsIgnoreCase(target)) {
                canonical = entry.getFile();
                break;
            }
        }
        if (canonical == null) {
            if (system.getBios().isEmpty()) {
                throw new IllegalArgumentException("机种 " + system.getName() + " 没有 BIOS 表，无法指定 BIOS: " + target);
            }
            throw new IllegalArgumentException("BIOS 条目不属于机种 " + system.getName() + ": " + target);
        }
        String source = displayName(file.getOriginalFilename());
        // 按平台导入不匹配 MD5/文件名，只检查扩展名：须属于该机种 BIOS 表（含别名）允许的扩展名集合
        String sourceExt = extensionOf(source);
        Set<String> allowedExts = allowedExtensions(system);
        if (sourceExt.isEmpty() || !allowedExts.contains(sourceExt)) {
            throw new IllegalArgumentException("文件扩展名不符合机种 " + system.getName() + " 的 BIOS 要求: "
                    + (sourceExt.isEmpty() ? "(无扩展名)" : sourceExt) + "；允许的扩展名: "
                    + String.join(", ", allowedExts));
        }
        Path dest = safeTarget(system.getKey(), canonical);
        if (dest == null) {
            throw new IllegalArgumentException("非法规范文件名: " + canonical);
        }
        ensureBiosDir();
        try {
            Files.createDirectories(dest.getParent());
        } catch (IOException e) {
            throw new IllegalStateException("创建机种 BIOS 目录失败: " + e.getMessage(), e);
        }
        String md5;
        try (InputStream in = file.getInputStream()) {
            md5 = md5Hex(in);
        } catch (IOException e) {
            throw new IllegalArgumentException("读取文件失败: " + e.getMessage());
        }
        String action;
        try {
            if (Files.exists(dest)) {
                String existingMd5 = md5Hex(dest);
                if (md5.equalsIgnoreCase(existingMd5)) {
                    action = "unchanged";
                } else {
                    try (InputStream in = file.getInputStream()) {
                        Files.copy(in, dest, StandardCopyOption.REPLACE_EXISTING);
                    }
                    action = "replaced";
                }
            } else {
                try (InputStream in = file.getInputStream()) {
                    Files.copy(in, dest, StandardCopyOption.REPLACE_EXISTING);
                }
                action = "written";
            }
        } catch (IOException e) {
            throw new IllegalStateException("写入 " + system.getKey() + "/" + canonical + " 失败: " + e.getMessage(), e);
        }
        String targetPath = system.getKey() + "/" + canonical;
        // 标记为手动指定（不验证）：按文件内容 MD5 记录，内容变化或被自动导入覆盖后自动失效
        updateManualManifest(targetPath, md5);
        logger.info("BIOS 手动指定导入: systemKey={}, targetFile={}, source={}, extension={}, action={}, md5={}",
                system.getKey(), targetPath, source, sourceExt, action, md5);

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("success", true);
        report.put("systemKey", system.getKey());
        report.put("systemName", system.getName());
        report.put("targetFile", canonical);
        report.put("targetPath", targetPath);
        report.put("source", source);
        report.put("sourceExtension", sourceExt);
        report.put("md5", md5);
        report.put("size", file.getSize());
        report.put("action", action);
        report.put("verification", "manual");
        report.put("validation", "extension-only");
        report.put("message", "已按指定条目入库（仅检查扩展名，不验证 MD5），可在平台设置中选用");
        return report;
    }

    @Override
    public Map<String, Object> uploadSystemBios(String systemKey, String groupId, MultipartFile file) {
        WebPlayerSystem system = catalogService.findByKey(systemKey);
        if (system == null) {
            throw new IllegalArgumentException("未知机种: " + systemKey);
        }
        WebPlayerSystemSettings settings = system.getSettings();
        if (settings == null || !settings.hasBiosGroups()) {
            throw new IllegalArgumentException("机种 " + system.getName() + " 未配置按机种 BIOS 分组，无法使用此上传方式");
        }
        WebPlayerBiosGroup group = null;
        for (WebPlayerBiosGroup candidate : settings.getBiosGroups()) {
            if (candidate != null && !isBlank(groupId) && groupId.equals(candidate.getId())) {
                group = candidate;
                break;
            }
        }
        if (group == null && isBlank(groupId) && !settings.getBiosGroups().isEmpty()) {
            group = settings.getBiosGroups().get(0);
        }
        if (group == null) {
            throw new IllegalArgumentException("未知 BIOS 分组: " + groupId);
        }
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请选择要上传的 BIOS 文件");
        }
        if (file.getSize() > MAX_ENTRY_BYTES) {
            throw new IllegalArgumentException("BIOS 文件超过单文件大小上限 512MB");
        }
        String source = displayName(file.getOriginalFilename());
        String baseName = basename(source);
        if (baseName.isEmpty() || baseName.startsWith(".")) {
            throw new IllegalArgumentException("非法文件名: " + source);
        }
        String md5;
        try (InputStream in = file.getInputStream()) {
            md5 = md5Hex(in);
        } catch (IOException e) {
            throw new IllegalArgumentException("读取文件失败: " + e.getMessage());
        }
        // 1) 文件名/别名命中该机种 BIOS 表；2) 未命中时按内容 MD5 命中（纠正文件名）
        String canonical = findCanonicalByName(system, baseName);
        if (canonical == null) {
            canonical = findCanonicalByMd5(system, md5);
        }
        String extension = extensionOf(baseName);
        String targetFile;
        boolean custom = false;
        if (canonical != null) {
            targetFile = canonical;
        } else {
            if (!group.isAllowCustom()) {
                String title = group.getTitle() != null ? group.getTitle() : group.getId();
                throw new IllegalArgumentException("BIOS 分组「" + title + "」不允许自定义文件；文件名需为规范 BIOS 文件名之一: "
                        + String.join(", ", WebPlayerBiosSchemaSupport.allGroupItems(group)));
            }
            if (!WebPlayerBiosSchemaSupport.isCustomExtensionAllowed(group, baseName)) {
                List<String> exts = WebPlayerBiosSchemaSupport.normalizedCustomExtensions(group);
                throw new IllegalArgumentException("文件扩展名不符合该机种允许的自定义 BIOS 扩展名: "
                        + (extension.isEmpty() ? "(无扩展名)" : extension) + "；允许的扩展名: " + String.join(", ", exts));
            }
            targetFile = sanitizeCustomFileName(baseName);
            custom = true;
        }
        Path dest = safeTarget(system.getKey(), targetFile);
        if (dest == null) {
            throw new IllegalArgumentException("非法目标文件名: " + targetFile);
        }
        ensureBiosDir();
        try {
            Files.createDirectories(dest.getParent());
        } catch (IOException e) {
            throw new IllegalStateException("创建机种 BIOS 目录失败: " + e.getMessage(), e);
        }
        String action;
        try {
            if (Files.exists(dest)) {
                String existingMd5 = md5Hex(dest);
                if (md5.equalsIgnoreCase(existingMd5)) {
                    action = "unchanged";
                } else {
                    try (InputStream in = file.getInputStream()) {
                        Files.copy(in, dest, StandardCopyOption.REPLACE_EXISTING);
                    }
                    action = "replaced";
                }
            } else {
                try (InputStream in = file.getInputStream()) {
                    Files.copy(in, dest, StandardCopyOption.REPLACE_EXISTING);
                }
                action = "written";
            }
        } catch (IOException e) {
            throw new IllegalStateException("写入 " + system.getKey() + "/" + targetFile + " 失败: " + e.getMessage(), e);
        }
        String targetPath = system.getKey() + "/" + targetFile;
        if (!custom) {
            // 按平台上传的规范条目照常做 MD5 校验，清理旧的手动指定（不验证）标记
            clearManualAssignment(targetPath);
        }
        String verification;
        Boolean md5Match;
        if (custom) {
            verification = customVerification(system, md5);
            md5Match = customHashMatch(system, md5);
        } else {
            String expected = findBiosEntryMd5(system, targetFile);
            if (isBlank(expected)) {
                verification = "unchecked";
                md5Match = null;
            } else {
                md5Match = expected.equalsIgnoreCase(md5);
                verification = md5Match ? "verified" : "unverified";
            }
        }
        logger.info("BIOS 平台上传: systemKey={}, groupId={}, targetFile={}, custom={}, source={}, action={}, verification={}, md5={}",
                system.getKey(), group.getId(), targetFile, custom, source, action, verification, md5);
        String md5Text = "verified".equals(verification) ? "MD5 与 EmulatorJS 要求一致"
                : ("unchecked".equals(verification) ? "该条目无官方 MD5" : "MD5 与官方不一致，仍可使用");
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("success", true);
        report.put("systemKey", system.getKey());
        report.put("systemName", system.getName());
        report.put("groupId", group.getId());
        report.put("targetFile", targetFile);
        report.put("targetPath", targetPath);
        report.put("custom", custom);
        report.put("source", source);
        report.put("md5", md5);
        report.put("size", file.getSize());
        report.put("action", action);
        report.put("verification", verification);
        report.put("hashMatch", md5Match);
        report.put("message", custom
                ? "已上传自定义 BIOS 并加入候选（" + md5Text + "）"
                : "已按规范条目 " + targetFile + " 上传（" + md5Text + "）");
        return report;
    }

    private void importSingleFile(MultipartFile file, String source, ImportContext ctx) {
        long size = file.getSize();
        if (size > MAX_ENTRY_BYTES) {
            ctx.skipped.add(skip(source, "超过单文件大小上限 512MB"));
            return;
        }
        String md5;
        try (InputStream in = file.getInputStream()) {
            md5 = md5Hex(in);
        } catch (IOException e) {
            ctx.errors.add(error(source, "读取文件失败: " + e.getMessage()));
            return;
        }
        handleCandidate(source, size, md5, target -> {
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }, ctx);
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
                    ctx.errors.add(error(source, "解析 ZIP 条目失败: " + e.getMessage()));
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
                    ctx.errors.add(error(source, "ZIP 条目数超过上限 " + MAX_ZIP_ENTRIES + "，已停止解析"));
                    break;
                }
                Path temp = null;
                try {
                    temp = Files.createTempFile("bios-upload-", ".tmp");
                    long size = 0;
                    MessageDigest digest = MessageDigest.getInstance("MD5");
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
                            digest.update(buffer, 0, read);
                            out.write(buffer, 0, read);
                        }
                    }
                    if (size == 0) {
                        ctx.skipped.add(skip(entryName, "空文件"));
                        continue;
                    }
                    String md5 = HexFormat.of().formatHex(digest.digest());
                    final Path tempFinal = temp;
                    handleCandidate(entryName, size, md5,
                            target -> Files.copy(tempFinal, target, StandardCopyOption.REPLACE_EXISTING), ctx);
                } catch (Exception e) {
                    ctx.errors.add(error(entryName, e.getMessage() == null ? "处理条目失败" : e.getMessage()));
                    if (e.getMessage() != null
                            && (e.getMessage().contains("上限") || e.getMessage().contains("ZIP"))) {
                        break;
                    }
                } finally {
                    if (temp != null) {
                        try {
                            Files.deleteIfExists(temp);
                        } catch (IOException ignored) {
                            // 临时文件清理失败不影响导入结果
                        }
                    }
                }
            }
            if (entryCount == 0 && ctx.errors.size() == errorsBefore) {
                ctx.errors.add(error(source, "ZIP 中没有可导入的文件（可能不是有效的 ZIP 压缩包）"));
            }
        } catch (IOException e) {
            ctx.errors.add(error(source, "读取 ZIP 失败: " + e.getMessage()));
        }
    }

    private void handleCandidate(String source, long size, String md5, TargetWriter writer, ImportContext ctx) {
        ctx.scannedFiles++;
        CatalogIndex index = catalogIndex();
        String baseName = basename(source);

        // 1) 内容 MD5 命中官方 BIOS 表：最高优先级，可纠正文件名
        List<BiosMatch> md5Matches = index.byMd5.get(md5);
        // 2) 文件名（不区分大小写，含官方别名）命中规范文件名：MD5 不一致也允许导入，仅标记未验证
        String lowerBase = baseName.toLowerCase(Locale.ROOT);
        List<BiosMatch> nameMatches = new ArrayList<>();
        List<BiosMatch> byFileName = index.byFileName.get(lowerBase);
        if (byFileName != null) {
            nameMatches.addAll(byFileName);
        }
        List<BiosMatch> byAlias = index.byAlias.get(lowerBase);
        if (byAlias != null) {
            nameMatches.addAll(byAlias);
        }

        String matchMethod;
        List<BiosMatch> chosen;
        Boolean hashMatch;
        if (md5Matches != null && !md5Matches.isEmpty()) {
            matchMethod = "md5";
            chosen = md5Matches;
            hashMatch = Boolean.TRUE;
        } else if (!nameMatches.isEmpty()) {
            matchMethod = "filename";
            chosen = nameMatches;
            hashMatch = anyOfficialMd5(nameMatches) ? Boolean.FALSE : null;
        } else {
            // 3) 归一化命名：小写/全角转半角/去分隔符/剥离副本后缀后匹配
            List<BiosMatch> normalizedMatches = index.byNormalizedName.get(normalizeNameKey(baseName));
            if (normalizedMatches != null && !normalizedMatches.isEmpty()) {
                matchMethod = "filename-normalized";
                chosen = normalizedMatches;
                hashMatch = anyOfficialMd5(normalizedMatches) ? Boolean.FALSE : null;
            } else {
                // 4) 正则命名提取：从杂乱名中提取括号片段/词段（如 "Sony PlayStation BIOS (SCPH-1001).bin"）
                List<BiosMatch> regexMatches = matchByRegexTokens(baseName, index);
                if (!regexMatches.isEmpty()) {
                    matchMethod = "filename-regex";
                    chosen = regexMatches;
                    hashMatch = anyOfficialMd5(regexMatches) ? Boolean.FALSE : null;
                } else {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("source", source);
                    item.put("md5", md5);
                    item.put("size", size);
                    ctx.unrecognized.add(item);
                    return;
                }
            }
        }

        // 存储规范：data/bios/{systemKey}/{规范文件名}；共享 BIOS 会写入多个机种文件夹
        Map<String, List<BiosMatch>> grouped = new LinkedHashMap<>();
        for (BiosMatch match : chosen) {
            String targetKey = match.system.getKey() + "/" + match.entry.getFile();
            grouped.computeIfAbsent(targetKey, k -> new ArrayList<>()).add(match);
        }

        List<String> written = new ArrayList<>();
        List<String> replaced = new ArrayList<>();
        List<String> unchanged = new ArrayList<>();
        List<Map<String, Object>> matchList = new ArrayList<>();

        for (Map.Entry<String, List<BiosMatch>> fileEntry : grouped.entrySet()) {
            String targetPath = fileEntry.getKey();
            int slash = targetPath.indexOf('/');
            String systemKey = slash > 0 ? targetPath.substring(0, slash) : null;
            String canonical = slash > 0 ? targetPath.substring(slash + 1) : targetPath;
            Path target = safeTarget(systemKey, canonical);
            if (target == null) {
                ctx.errors.add(error(source, "非法目标路径: " + targetPath));
                continue;
            }
            try {
                Files.createDirectories(target.getParent());
                if (Files.exists(target)) {
                    String existingMd5 = md5Hex(target);
                    if (md5.equalsIgnoreCase(existingMd5)) {
                        unchanged.add(targetPath);
                    } else {
                        writer.writeTo(target);
                        replaced.add(targetPath);
                        // 新内容来自自动识别导入，手动指定（不验证）标记失效
                        clearManualAssignment(targetPath);
                    }
                } else {
                    writer.writeTo(target);
                    written.add(targetPath);
                    clearManualAssignment(targetPath);
                }
            } catch (IOException e) {
                ctx.errors.add(error(source, "写入 " + targetPath + " 失败: " + e.getMessage()));
                continue;
            }
            for (BiosMatch match : fileEntry.getValue()) {
                Map<String, Object> matchRow = new LinkedHashMap<>();
                matchRow.put("systemKey", match.system.getKey());
                matchRow.put("systemName", match.system.getName());
                matchRow.put("file", match.entry.getFile());
                matchRow.put("targetPath", targetPath);
                matchRow.put("desc", match.entry.getDesc());
                matchRow.put("requirement", normalizeRequirement(match.entry.getRequirement()));
                matchRow.put("hashMatch", isBlank(match.entry.getMd5()) ? null
                        : Boolean.valueOf(match.entry.getMd5().equalsIgnoreCase(md5)));
                matchList.add(matchRow);
            }
        }

        Map<String, Object> item = new LinkedHashMap<>();
        item.put("source", source);
        item.put("md5", md5);
        item.put("size", size);
        item.put("matchMethod", matchMethod);
        item.put("hashMatch", hashMatch);
        item.put("canonicalFiles", new ArrayList<>(grouped.keySet()));
        item.put("written", written);
        item.put("replaced", replaced);
        item.put("unchanged", unchanged);
        item.put("matches", matchList);
        ctx.items.add(item);
        ctx.recognizedFiles++;
        if ("md5".equals(matchMethod)) {
            ctx.md5MatchedFiles++;
        } else if ("filename".equals(matchMethod)) {
            ctx.filenameMatchedFiles++;
        } else if ("filename-normalized".equals(matchMethod)) {
            ctx.normalizedMatchedFiles++;
        } else {
            ctx.regexMatchedFiles++;
        }
        if (Boolean.FALSE.equals(hashMatch)) {
            ctx.hashMismatchFiles++;
        }
        ctx.writtenFiles += written.size();
        ctx.replacedFiles += replaced.size();
        ctx.unchangedFiles += unchanged.size();
    }

    private boolean anyOfficialMd5(List<BiosMatch> matches) {
        for (BiosMatch match : matches) {
            if (!isBlank(match.entry.getMd5())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 正则命名提取：把杂乱文件名拆成括号片段与分隔符词段，用单段或相邻 2~3 段归一化后命中规范名/别名；
     * 仅当所有候选都指向同一个规范文件名时才算命中，避免歧义误配。
     */
    private List<BiosMatch> matchByRegexTokens(String base, CatalogIndex index) {
        String nfkc = Normalizer.normalize(base, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).trim();
        int dot = nfkc.lastIndexOf('.');
        if (dot <= 0 || dot == nfkc.length() - 1) {
            return new ArrayList<>();
        }
        String stem = nfkc.substring(0, dot);
        String ext = nfkc.substring(dot);
        List<String> tokens = new ArrayList<>();
        Matcher bracket = BRACKET_TOKEN_PATTERN.matcher(stem);
        while (bracket.find()) {
            String inner = bracket.group(1).trim();
            if (!inner.isEmpty() && !tokens.contains(inner)) {
                tokens.add(inner);
            }
        }
        String noBrackets = BRACKET_TOKEN_PATTERN.matcher(stem).replaceAll(" ");
        for (String piece : noBrackets.split("[\\s_\\-+]+")) {
            if (!piece.isEmpty() && !tokens.contains(piece)) {
                tokens.add(piece);
            }
        }
        Map<String, List<BiosMatch>> hits = new LinkedHashMap<>();
        Set<String> checkedKeys = new LinkedHashSet<>();
        for (int i = 0; i < tokens.size(); i++) {
            StringBuilder joined = new StringBuilder();
            for (int j = i; j < tokens.size() && j < i + 3; j++) {
                if (j > i) {
                    joined.append(' ');
                }
                joined.append(tokens.get(j));
                if (joined.toString().replaceAll("\\s+", "").length() < 3) {
                    continue;
                }
                String key = normalizeNameKey(joined.toString() + ext);
                if (!checkedKeys.add(key)) {
                    continue;
                }
                List<BiosMatch> found = index.byNormalizedName.get(key);
                if (found == null || found.isEmpty()) {
                    continue;
                }
                for (BiosMatch match : found) {
                    List<BiosMatch> list = hits.computeIfAbsent(match.entry.getFile(), k -> new ArrayList<>());
                    if (!containsMatch(list, match)) {
                        list.add(match);
                    }
                }
            }
        }
        if (hits.size() == 1) {
            return hits.values().iterator().next();
        }
        return new ArrayList<>();
    }

    private boolean containsMatch(List<BiosMatch> matches, BiosMatch candidate) {
        for (BiosMatch match : matches) {
            if (match.system.getKey().equals(candidate.system.getKey())
                    && String.valueOf(match.entry.getFile()).equals(String.valueOf(candidate.entry.getFile()))
                    && String.valueOf(match.entry.getMd5()).equals(String.valueOf(candidate.entry.getMd5()))) {
                return true;
            }
        }
        return false;
    }

    private boolean isJunkEntry(String name) {
        if (name == null) {
            return true;
        }
        String normalized = name.replace('\\', '/');
        if (normalized.startsWith("__MACOSX/") || normalized.contains("/__MACOSX/")) {
            return true;
        }
        String base = basename(normalized);
        return base.isEmpty() || ".DS_Store".equals(base) || "Thumbs.db".equalsIgnoreCase(base)
                || base.startsWith("._");
    }

    private String displayName(String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            return "unnamed";
        }
        return originalFilename.replace('\\', '/');
    }

    private String basename(String name) {
        String normalized = name.replace('\\', '/');
        int idx = normalized.lastIndexOf('/');
        return idx >= 0 ? normalized.substring(idx + 1) : normalized;
    }

    // ==================== 目录与索引 ====================

    private Path biosDir() {
        return Paths.get(biosPath).toAbsolutePath().normalize();
    }

    private Path ensureBiosDir() {
        Path dir = biosDir();
        try {
            if (!Files.isDirectory(dir)) {
                Files.createDirectories(dir);
            }
        } catch (IOException e) {
            logger.warn("创建 BIOS 目录失败: {} - {}", dir, e.getMessage());
        }
        return dir;
    }

    /** 机种文件夹内目标路径：data/bios/{systemKey}/{canonical} */
    private Path safeTarget(String systemKey, String canonical) {
        if (isBlank(systemKey) || systemKey.contains("/") || systemKey.contains("\\") || systemKey.contains("..")) {
            return null;
        }
        if (canonical == null || canonical.isBlank()
                || canonical.contains("/") || canonical.contains("\\") || canonical.contains("..")) {
            return null;
        }
        Path base = biosDir();
        Path dir = base.resolve(systemKey).normalize();
        if (!dir.startsWith(base) || dir.equals(base)) {
            return null;
        }
        Path target = dir.resolve(canonical).normalize();
        return target.startsWith(dir) ? target : null;
    }

    /** 旧版扁平根目录目标路径（仅用于兼容检测，不再作为新导入落盘位置） */
    private Path safeRootTarget(String canonical) {
        if (canonical == null || canonical.isBlank()
                || canonical.contains("/") || canonical.contains("\\") || canonical.contains("..")) {
            return null;
        }
        Path dir = biosDir();
        Path target = dir.resolve(canonical).normalize();
        return target.startsWith(dir) && !target.equals(dir) ? target : null;
    }

    private ScanResult scanInstalled() {
        ScanResult result = new ScanResult();
        Path dir = biosDir();
        if (!Files.isDirectory(dir)) {
            return result;
        }
        Set<String> knownSystems = new LinkedHashSet<>();
        for (WebPlayerSystem system : catalogService.getSystems()) {
            if (system.getKey() != null) {
                knownSystems.add(system.getKey());
            }
        }
        List<Path> rootFiles = new ArrayList<>();
        List<Path> systemDirs = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path path : stream) {
                String name = path.getFileName().toString();
                if (name.startsWith(".")) {
                    continue;
                }
                if (Files.isDirectory(path)) {
                    if (knownSystems.contains(name)) {
                        systemDirs.add(path);
                    }
                } else if (Files.isRegularFile(path)) {
                    rootFiles.add(path);
                }
            }
        } catch (IOException e) {
            logger.warn("扫描 BIOS 目录失败: {} - {}", dir, e.getMessage());
            return result;
        }
        rootFiles.sort(Comparator.comparing(path -> path.getFileName().toString().toLowerCase(Locale.ROOT)));
        systemDirs.sort(Comparator.comparing(path -> path.getFileName().toString().toLowerCase(Locale.ROOT)));
        for (Path path : rootFiles) {
            String name = path.getFileName().toString();
            try {
                InstalledFile file = new InstalledFile(null, name, name, Files.size(path), md5Hex(path));
                result.files.add(file);
                result.legacyByFile.putIfAbsent(name.toLowerCase(Locale.ROOT), file);
            } catch (IOException e) {
                logger.warn("读取 BIOS 文件失败: {} - {}", name, e.getMessage());
            }
        }
        for (Path systemDir : systemDirs) {
            String systemKey = systemDir.getFileName().toString();
            List<Path> files = new ArrayList<>();
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(systemDir)) {
                for (Path path : stream) {
                    String name = path.getFileName().toString();
                    if (Files.isRegularFile(path) && !name.startsWith(".")) {
                        files.add(path);
                    }
                }
            } catch (IOException e) {
                logger.warn("扫描 BIOS 机种目录失败: {} - {}", systemDir, e.getMessage());
                continue;
            }
            files.sort(Comparator.comparing(path -> path.getFileName().toString().toLowerCase(Locale.ROOT)));
            for (Path path : files) {
                String name = path.getFileName().toString();
                String relative = systemKey + "/" + name;
                try {
                    InstalledFile file = new InstalledFile(systemKey, name, relative, Files.size(path), md5Hex(path));
                    result.files.add(file);
                    result.bySystemFile.putIfAbsent(systemKey + "/" + name.toLowerCase(Locale.ROOT), file);
                } catch (IOException e) {
                    logger.warn("读取 BIOS 文件失败: {} - {}", relative, e.getMessage());
                }
            }
        }
        return result;
    }

    private String extensionOf(String name) {
        if (name == null) {
            return "";
        }
        String base = basename(name);
        int dot = base.lastIndexOf('.');
        if (dot <= 0 || dot == base.length() - 1) {
            return "";
        }
        return Normalizer.normalize(base.substring(dot), Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
    }

    /** 机种 BIOS 表（含别名）允许的扩展名集合；用于按平台导入的扩展名校验 */
    private Set<String> allowedExtensions(WebPlayerSystem system) {
        Set<String> exts = new LinkedHashSet<>();
        for (WebPlayerBiosEntry entry : system.getBios()) {
            addExtension(exts, entry.getFile());
            if (!isBlank(entry.getAlias())) {
                addExtension(exts, entry.getAlias().trim());
            }
        }
        return exts;
    }

    private void addExtension(Set<String> exts, String name) {
        String ext = extensionOf(name);
        if (!ext.isEmpty()) {
            exts.add(ext);
        }
    }

    // ==================== 按机种自定义 BIOS 支持 ====================

    private boolean supportsCustomBios(WebPlayerSystem system) {
        WebPlayerSystemSettings settings = system == null ? null : system.getSettings();
        if (settings == null || !settings.hasBiosGroups() || settings.getBiosGroups() == null) {
            return false;
        }
        for (WebPlayerBiosGroup group : settings.getBiosGroups()) {
            if (group != null && group.isAllowCustom()) {
                return true;
            }
        }
        return false;
    }

    private boolean isCustomExtensionAllowed(WebPlayerSystem system, String fileName) {
        WebPlayerSystemSettings settings = system == null ? null : system.getSettings();
        if (settings == null || !settings.hasBiosGroups() || settings.getBiosGroups() == null) {
            return false;
        }
        for (WebPlayerBiosGroup group : settings.getBiosGroups()) {
            if (group != null && group.isAllowCustom()
                    && WebPlayerBiosSchemaSupport.isCustomExtensionAllowed(group, fileName)) {
                return true;
            }
        }
        return false;
    }

    private String customVerification(WebPlayerSystem system, String md5) {
        Boolean match = customHashMatch(system, md5);
        if (match == null) {
            return "unchecked";
        }
        return match ? "verified" : "unverified";
    }

    private Boolean customHashMatch(WebPlayerSystem system, String md5) {
        boolean anyMd5 = false;
        if (system != null && !isBlank(md5)) {
            for (WebPlayerBiosEntry entry : system.getBios()) {
                String expected = entry.getMd5();
                if (isBlank(expected)) {
                    continue;
                }
                anyMd5 = true;
                if (expected.equalsIgnoreCase(md5)) {
                    return Boolean.TRUE;
                }
            }
        }
        return anyMd5 ? Boolean.FALSE : null;
    }

    /** 自定义文件注入模拟器时使用的核心可识别规范文件名（优先 allowCustom 分组的 defaultFile，其次 items 第一个） */
    private String customInjectionName(WebPlayerSystem system, String customFile) {
        WebPlayerSystemSettings settings = system == null ? null : system.getSettings();
        if (settings == null || !settings.hasBiosGroups() || settings.getBiosGroups() == null) {
            return null;
        }
        for (WebPlayerBiosGroup group : settings.getBiosGroups()) {
            if (group == null || !group.isAllowCustom() || "all".equalsIgnoreCase(group.getType())
                    || "multi".equalsIgnoreCase(group.getType())) {
                continue;
            }
            if (!isBlank(group.getDefaultFile()) && !group.getDefaultFile().equals(customFile)) {
                return group.getDefaultFile();
            }
            if (group.getItems() != null) {
                for (String item : group.getItems()) {
                    if (!isBlank(item) && !item.equals(customFile)) {
                        return item;
                    }
                }
            }
        }
        return null;
    }

    private String findCanonicalByName(WebPlayerSystem system, String baseName) {
        for (WebPlayerBiosEntry entry : system.getBios()) {
            if (entry.getFile() != null && entry.getFile().equalsIgnoreCase(baseName)) {
                return entry.getFile();
            }
            if (!isBlank(entry.getAlias()) && entry.getAlias().trim().equalsIgnoreCase(baseName)) {
                return entry.getFile();
            }
        }
        return null;
    }

    private String findCanonicalByMd5(WebPlayerSystem system, String md5) {
        if (isBlank(md5)) {
            return null;
        }
        for (WebPlayerBiosEntry entry : system.getBios()) {
            if (entry.getFile() != null && !isBlank(entry.getMd5()) && entry.getMd5().equalsIgnoreCase(md5)) {
                return entry.getFile();
            }
        }
        return null;
    }

    private String findBiosEntryMd5(WebPlayerSystem system, String canonicalFile) {
        for (WebPlayerBiosEntry entry : system.getBios()) {
            if (entry.getFile() != null && entry.getFile().equals(canonicalFile)) {
                return entry.getMd5();
            }
        }
        return null;
    }

    /** 清洗自定义文件名：保留字母/数字（含中文）/._-，去掉路径与非法字符，防止隐藏文件与路径穿越 */
    private String sanitizeCustomFileName(String baseName) {
        String normalized = Normalizer.normalize(baseName, Normalizer.Form.NFKC).trim();
        normalized = normalized.replace('/', '_').replace('\\', '_');
        int dot = normalized.lastIndexOf('.');
        String stem = dot > 0 ? normalized.substring(0, dot) : normalized;
        String ext = dot > 0 ? normalized.substring(dot) : "";
        stem = stem.replaceAll("[^\\p{L}\\p{N}._-]+", "_")
                .replaceAll("_+", "_")
                .replaceAll("^[._\\s]+", "")
                .replaceAll("[._\\s]+$", "");
        ext = ext.replaceAll("[^\\p{L}\\p{N}.]+", "");
        if (stem.isEmpty()) {
            throw new IllegalArgumentException("非法文件名: " + baseName);
        }
        if (stem.length() > 100) {
            stem = stem.substring(0, 100);
        }
        String result = stem + ext;
        if (result.startsWith(".") || MANUAL_MANIFEST_FILE.equalsIgnoreCase(result)) {
            throw new IllegalArgumentException("非法文件名: " + baseName);
        }
        return result;
    }

    // ==================== 手动指定清单（精确导入，不验证） ====================

    private synchronized Map<String, String> loadManualManifest() {
        Map<String, String> result = new LinkedHashMap<>();
        Path path = biosDir().resolve(MANUAL_MANIFEST_FILE);
        if (!Files.isRegularFile(path)) {
            return result;
        }
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(path)) {
            props.load(in);
        } catch (IOException e) {
            logger.warn("读取 BIOS 手动指定清单失败: {} - {}", path, e.getMessage());
            return result;
        }
        for (String name : props.stringPropertyNames()) {
            String md5 = props.getProperty(name);
            if (!isBlank(name) && !isBlank(md5)) {
                result.put(name.trim(), md5.trim().toLowerCase(Locale.ROOT));
            }
        }
        return result;
    }

    private synchronized void saveManualManifest(Map<String, String> entries) {
        Path path = biosDir().resolve(MANUAL_MANIFEST_FILE);
        try {
            if (entries == null || entries.isEmpty()) {
                Files.deleteIfExists(path);
                return;
            }
            Properties props = new Properties();
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                props.setProperty(entry.getKey(), entry.getValue());
            }
            try (OutputStream out = Files.newOutputStream(path, StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING)) {
                props.store(out, "Manual BIOS assignments (system/file=md5); these entries skip official MD5 verification");
            }
        } catch (IOException e) {
            logger.warn("写入 BIOS 手动指定清单失败: {} - {}", path, e.getMessage());
        }
    }

    private synchronized void updateManualManifest(String manifestKey, String md5) {
        Map<String, String> entries = loadManualManifest();
        if (isBlank(md5)) {
            entries.remove(manifestKey);
        } else {
            entries.put(manifestKey, md5.toLowerCase(Locale.ROOT));
        }
        saveManualManifest(entries);
    }

    private synchronized void clearManualAssignment(String manifestKey) {
        Map<String, String> entries = loadManualManifest();
        if (entries.remove(manifestKey) != null) {
            saveManualManifest(entries);
        }
    }

    private boolean isManualAssigned(Map<String, String> manifest, String manifestKey, String md5) {
        if (manifest == null || manifest.isEmpty() || isBlank(md5)) {
            return false;
        }
        String expected = manifest.get(manifestKey);
        return expected != null && expected.equalsIgnoreCase(md5);
    }

    private CatalogIndex catalogIndex() {
        CatalogIndex current = catalogIndex;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (catalogIndex == null) {
                Map<String, List<BiosMatch>> byMd5 = new LinkedHashMap<>();
                Map<String, List<BiosMatch>> byFileName = new LinkedHashMap<>();
                Map<String, List<BiosMatch>> byAlias = new LinkedHashMap<>();
                Map<String, List<BiosMatch>> byNormalizedName = new LinkedHashMap<>();
                Map<String, Set<String>> normalizedTargets = new LinkedHashMap<>();
                Set<String> canonicalFiles = new LinkedHashSet<>();
                for (WebPlayerSystem system : catalogService.getSystems()) {
                    for (WebPlayerBiosEntry entry : system.getBios()) {
                        String file = entry.getFile();
                        if (file == null) {
                            continue;
                        }
                        canonicalFiles.add(file);
                        BiosMatch match = new BiosMatch(system, entry);
                        byFileName.computeIfAbsent(file.toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(match);
                        addNormalizedMatch(byNormalizedName, normalizedTargets, normalizeNameKey(file), match, file);
                        if (!isBlank(entry.getAlias())) {
                            String alias = entry.getAlias().trim();
                            byAlias.computeIfAbsent(alias.toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(match);
                            addNormalizedMatch(byNormalizedName, normalizedTargets, normalizeNameKey(alias), match, file);
                        }
                        if (isBlank(entry.getMd5())) {
                            continue;
                        }
                        byMd5.computeIfAbsent(entry.getMd5().toLowerCase(Locale.ROOT), k -> new ArrayList<>())
                                .add(match);
                    }
                }
                // 归一化键若碰撞到不同规范文件名，禁用该键自动匹配，退回精确文件名/正则提取
                for (Map.Entry<String, Set<String>> collision : normalizedTargets.entrySet()) {
                    if (collision.getValue().size() > 1) {
                        byNormalizedName.remove(collision.getKey());
                        logger.warn("BIOS 归一化命名键冲突，已禁用该键自动匹配: {} -> {}", collision.getKey(),
                                collision.getValue());
                    }
                }
                catalogIndex = new CatalogIndex(byMd5, byFileName, byAlias, byNormalizedName, canonicalFiles);
            }
            return catalogIndex;
        }
    }

    private void addNormalizedMatch(Map<String, List<BiosMatch>> byNormalizedName,
            Map<String, Set<String>> normalizedTargets, String normalizedKey, BiosMatch match, String canonicalFile) {
        if (isBlank(normalizedKey)) {
            return;
        }
        byNormalizedName.computeIfAbsent(normalizedKey, k -> new ArrayList<>()).add(match);
        normalizedTargets.computeIfAbsent(normalizedKey, k -> new LinkedHashSet<>())
                .add(canonicalFile.toLowerCase(Locale.ROOT));
    }

    /**
     * 归一化命名键：全角转半角 + 小写，剥离尾部副本后缀（(1)、[2]、- 副本、copy），
     * 去掉词干中的分隔符（空格、_、-），保留扩展名。例：SCPH-1001 (1).BIN -> scph1001.bin
     */
    private String normalizeNameKey(String name) {
        if (name == null) {
            return "";
        }
        String n = Normalizer.normalize(name, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).trim();
        if (n.isEmpty()) {
            return "";
        }
        int dot = n.lastIndexOf('.');
        String stem = dot > 0 ? n.substring(0, dot) : n;
        String ext = dot > 0 ? n.substring(dot) : "";
        String current = stem.trim();
        while (true) {
            String next = COPY_SUFFIX_PATTERN.matcher(current).replaceFirst("").trim();
            if (next.equals(current)) {
                break;
            }
            current = next;
        }
        current = current.replaceAll("[\\s_\\-]+", "");
        return current + ext;
    }

    private String md5Hex(Path path) throws IOException {
        MessageDigest digest = newDigest();
        try (InputStream in = Files.newInputStream(path)) {
            byte[] buffer = new byte[BUFFER_SIZE];
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private String md5Hex(InputStream in) throws IOException {
        MessageDigest digest = newDigest();
        byte[] buffer = new byte[BUFFER_SIZE];
        int read;
        while ((read = in.read(buffer)) != -1) {
            digest.update(buffer, 0, read);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private MessageDigest newDigest() {
        try {
            return MessageDigest.getInstance("MD5");
        } catch (Exception e) {
            throw new IllegalStateException("MD5 算法不可用", e);
        }
    }

    private String normalizeRequirement(String requirement) {
        if (requirement == null || requirement.isBlank()) {
            return "unspecified";
        }
        return requirement.trim().toLowerCase(Locale.ROOT);
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private Map<String, Object> skip(String source, String reason) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("source", source);
        row.put("reason", reason);
        return row;
    }

    private Map<String, Object> error(String source, String message) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("source", source);
        row.put("message", message);
        return row;
    }

    @FunctionalInterface
    private interface TargetWriter {
        void writeTo(Path target) throws IOException;
    }

    private static final class BiosMatch {
        private final WebPlayerSystem system;
        private final WebPlayerBiosEntry entry;

        private BiosMatch(WebPlayerSystem system, WebPlayerBiosEntry entry) {
            this.system = system;
            this.entry = entry;
        }
    }

    private static final class CatalogIndex {
        private final Map<String, List<BiosMatch>> byMd5;
        private final Map<String, List<BiosMatch>> byFileName;
        private final Map<String, List<BiosMatch>> byAlias;
        private final Map<String, List<BiosMatch>> byNormalizedName;
        private final Set<String> canonicalFiles;

        private CatalogIndex(Map<String, List<BiosMatch>> byMd5, Map<String, List<BiosMatch>> byFileName,
                Map<String, List<BiosMatch>> byAlias, Map<String, List<BiosMatch>> byNormalizedName,
                Set<String> canonicalFiles) {
            this.byMd5 = byMd5;
            this.byFileName = byFileName;
            this.byAlias = byAlias;
            this.byNormalizedName = byNormalizedName;
            this.canonicalFiles = canonicalFiles;
        }
    }

    private static final class InstalledFile {
        private final String systemKey;
        private final String file;
        private final String relativePath;
        private final long size;
        private final String md5;

        private InstalledFile(String systemKey, String file, String relativePath, long size, String md5) {
            this.systemKey = systemKey;
            this.file = file;
            this.relativePath = relativePath;
            this.size = size;
            this.md5 = md5;
        }
    }

    private static final class ScanResult {
        private final List<InstalledFile> files = new ArrayList<>();
        private final Map<String, InstalledFile> bySystemFile = new LinkedHashMap<>();
        private final Map<String, InstalledFile> legacyByFile = new LinkedHashMap<>();

        private InstalledFile findBySystemFile(String systemKey, String file) {
            if (systemKey == null || file == null) {
                return null;
            }
            return bySystemFile.get(systemKey + "/" + file.toLowerCase(Locale.ROOT));
        }

        private InstalledFile findLegacy(String file) {
            if (file == null) {
                return null;
            }
            return legacyByFile.get(file.toLowerCase(Locale.ROOT));
        }
    }

    private static final class ImportContext {
        private int scannedFiles;
        private int recognizedFiles;
        private int md5MatchedFiles;
        private int filenameMatchedFiles;
        private int normalizedMatchedFiles;
        private int regexMatchedFiles;
        private int hashMismatchFiles;
        private int writtenFiles;
        private int replacedFiles;
        private int unchangedFiles;
        private final List<Map<String, Object>> items = new ArrayList<>();
        private final List<Map<String, Object>> unrecognized = new ArrayList<>();
        private final List<Map<String, Object>> skipped = new ArrayList<>();
        private final List<Map<String, Object>> errors = new ArrayList<>();
    }
}

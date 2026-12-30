package com.gamelist.service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Enumeration;
import java.util.zip.CRC32;

import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.gamelist.config.RomDbMatchingConfig;
import com.gamelist.mapper.GameMapper;
import com.gamelist.mapper.PlatformMapper;
import com.gamelist.model.Game;
import com.gamelist.model.Platform;

/**
 * ROM 文件 CRC32 懒算服务（R12）。
 *
 * <ul>
 *   <li><b>时机</b>：首次真正需要时（本地匹配/刮削开始/关联缓存/建 identity），不是导入时也不是每次刮削重算；</li>
 *   <li><b>缓存 + 指纹</b>：算一次写入 {@code game.crc32 + crc_file_size + crc_file_mtime}，
 *       每次用前比对 (size, mtime)：一致直接用库存值，变了视为文件被换 → 重算；</li>
 *   <li><b>按平台分级</b>：普通文件读流；非街机 zip 从 zip 头直接读 entry CRC（免解压）；
 *       街机 zip（MAME/FBA）读容器自身 CRC；黑名单系统（光盘无法可靠取标识）不做。</li>
 * </ul>
 */
@Service
public class GameCrcService {

    private static final Logger logger = LoggerFactory.getLogger(GameCrcService.class);

    /** 街机平台系统编号（MAME/FBA）：DAT 记录的是整个 zip 的 CRC */
    private static final int ARCADE_SYSTEM_ID = 75;

    @Autowired
    private GameMapper gameMapper;

    @Autowired
    private PlatformMapper platformMapper;

    @Autowired
    private RomDbMatchingConfig romDbMatchingConfig;

    /**
     * 取 CRC（缓存优先 + 指纹校验 + 需要时懒算并落库）。
     *
     * @param game 游戏行（需 id/platformId/path/absolutePath/crc32/crcFileSize/crcFileMtime）
     * @return 归一化 CRC（去前导零/大写）；文件不存在或黑名单不做时返回已有库存值（可能为 null）
     */
    public String ensureCrc32(Game game) {
        if (game == null) {
            return null;
        }
        String existing = normalizeCrc(game.getCrc32());
        Path file = resolveRomFile(game);
        if (file == null || !Files.isRegularFile(file)) {
            return existing;
        }

        long size;
        long mtime;
        try {
            BasicFileAttributes attrs = Files.readAttributes(file, BasicFileAttributes.class);
            size = attrs.size();
            mtime = attrs.lastModifiedTime().toMillis();
        } catch (IOException e) {
            logger.debug("CRC 懒算读取文件属性失败: gameId={}, err={}", game.getId(), e.getMessage());
            return existing;
        }

        // 指纹一致：库存值仍有效，直接用（不读文件内容）
        if (existing != null && game.getCrcFileSize() != null && game.getCrcFileMtime() != null
                && game.getCrcFileSize() == size && game.getCrcFileMtime() == mtime) {
            return existing;
        }

        Integer systemId = resolveSystemId(game.getPlatformId());
        // 黑名单系统（光盘无法可靠提取标识、全文件 CRC 耗时过长）：不做
        if (systemId != null && romDbMatchingConfig.isBlacklisted(systemId)) {
            return existing;
        }

        String crc = computeFileCrc(file, systemId);
        if (crc == null) {
            return existing;
        }

        // 落库 + 回填内存（同一游戏重复写同值无害，无需加锁）
        if (game.getId() != null) {
            try {
                gameMapper.updateGameCrcFingerprint(game.getId(), crc, size, mtime);
            } catch (Exception e) {
                logger.warn("CRC 指纹落库失败: gameId={}, err={}", game.getId(), e.getMessage());
            }
        }
        game.setCrc32(crc);
        game.setCrcFileSize(size);
        game.setCrcFileMtime(mtime);
        return crc;
    }

    // ==================== 计算（按平台/格式分级） ====================

    private String computeFileCrc(Path file, Integer systemId) {
        String name = file.getFileName().toString().toLowerCase();
        try {
            if (name.endsWith(".zip")) {
                boolean arcade = systemId != null && systemId == ARCADE_SYSTEM_ID;
                if (arcade) {
                    // 街机 zip：容器自身 CRC（读流）
                    return streamCrc(file);
                }
                // 非街机 zip：entry CRC 从 zip 头直接读（免解压）
                String entryCrc = readZipEntryHeaderCrc(file);
                if (entryCrc != null) {
                    return entryCrc;
                }
                // zip 解析不出 entry：退回容器自身 CRC（至少有值）
                return streamCrc(file);
            }
            return streamCrc(file);
        } catch (IOException e) {
            logger.debug("CRC 懒算失败: file={}, err={}", file.getFileName(), e.getMessage());
            return null;
        }
    }

    /**
     * 非街机 zip：选内部 entry（同名优先，否则最大文件），直接读 zip 头里的 CRC（免解压）。
     * 多编码尝试打开（cp437=ZIP 原始规范 / GBK=Windows 中文 / UTF-8）。
     */
    private String readZipEntryHeaderCrc(Path file) {
        Charset[] charsets = { Charset.forName("cp437"), Charset.forName("GBK"), StandardCharsets.UTF_8 };
        ZipFile zip = null;
        for (Charset cs : charsets) {
            try {
                zip = ZipFile.builder().setFile(file.toFile()).setCharset(cs).get();
                break;
            } catch (Exception e) {
                // 换下一种编码重试
            }
        }
        if (zip == null) {
            return null;
        }
        try (ZipFile finalZip = zip) {
            String baseName = file.getFileName().toString();
            int lastDot = baseName.lastIndexOf('.');
            if (lastDot > 0) {
                baseName = baseName.substring(0, lastDot);
            }
            ZipArchiveEntry bestMatch = null;
            long largestSize = 0;
            Enumeration<ZipArchiveEntry> entries = finalZip.getEntries();
            while (entries.hasMoreElements()) {
                ZipArchiveEntry entry = entries.nextElement();
                if (entry.isDirectory()) continue;
                String entryName = entry.getName().toLowerCase();
                if (entryName.endsWith(".txt") || entryName.endsWith(".info") || entryName.startsWith("__")) continue;
                String entryBase = entry.getName();
                int eDot = entryBase.lastIndexOf('.');
                if (eDot > 0) entryBase = entryBase.substring(0, eDot);
                int slash = Math.max(entryBase.lastIndexOf('/'), entryBase.lastIndexOf('\\'));
                if (slash >= 0) entryBase = entryBase.substring(slash + 1);
                if (entryBase.equalsIgnoreCase(baseName)) {
                    bestMatch = entry;
                    break;
                }
                if (entry.getSize() > largestSize) {
                    largestSize = entry.getSize();
                    bestMatch = entry;
                }
            }
            if (bestMatch == null) {
                return null;
            }
            long headerCrc = bestMatch.getCrc();
            if (headerCrc >= 0) {
                return String.format("%08X", headerCrc);
            }
            // header CRC 未知（流式写入的 zip）：解压读流计算
            try (InputStream is = finalZip.getInputStream(bestMatch)) {
                return streamCrc(is);
            }
        } catch (IOException e) {
            return null;
        }
    }

    private String streamCrc(Path file) throws IOException {
        try (InputStream is = Files.newInputStream(file)) {
            return streamCrc(is);
        }
    }

    private String streamCrc(InputStream is) throws IOException {
        CRC32 crc = new CRC32();
        byte[] buffer = new byte[8192];
        int len;
        while ((len = is.read(buffer)) != -1) {
            crc.update(buffer, 0, len);
        }
        return String.format("%08X", crc.getValue());
    }

    // ==================== 工具 ====================

    /**
     * 归一化 CRC：去空白 / 去 0x 前缀 / 去前导零 / 转大写。
     * 非法值（非 1-8 位十六进制）返回 null。
     */
    public static String normalizeCrc(String crc) {
        if (crc == null) {
            return null;
        }
        String s = crc.trim();
        if (s.isEmpty()) {
            return null;
        }
        if (s.length() > 2 && (s.startsWith("0x") || s.startsWith("0X"))) {
            s = s.substring(2);
        }
        s = s.toUpperCase();
        if (!s.matches("[0-9A-F]{1,8}")) {
            return null;
        }
        int i = 0;
        while (i < s.length() - 1 && s.charAt(i) == '0') {
            i++;
        }
        return s.substring(i);
    }

    /**
     * 归一化并左侧补零为 8 位十六进制 CRC（ScreenScraper API 要求完整 8 位，缺前导零会返回 400）。
     * 非法输入返回 null。
     */
    public static String formatCrc8(String crc) {
        String normalized = normalizeCrc(crc);
        if (normalized == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder(normalized);
        while (sb.length() < 8) {
            sb.insert(0, '0');
        }
        return sb.toString();
    }

    private Integer resolveSystemId(Long platformId) {
        if (platformId == null) {
            return null;
        }
        Platform platform = platformMapper.selectPlatformById(platformId);
        return platform != null ? platform.getSystemId() : null;
    }

    private Path resolveRomFile(Game game) {
        String p = game.getAbsolutePath();
        if (p == null || p.isBlank()) {
            p = game.getPath();
        }
        if (p == null || p.isBlank()) {
            return null;
        }
        try {
            return Paths.get(p);
        } catch (InvalidPathException e) {
            return null;
        }
    }
}

package com.gamelist.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.gamelist.mapper.GameVariantMapper;
import com.gamelist.model.Game;
import com.gamelist.model.GameVariant;
import com.gamelist.model.Platform;
import com.gamelist.util.ArchiveException;
import com.gamelist.util.ArchiveUtil;
import com.gamelist.variant.FormatRegistry;

/**
 * 启动版本解析（游戏模式 EmulatorJS 与 Agent 端共用）：
 * 不选版本 = 默认格式（游戏原始主文件）；指定版本 = 已生成且有效的 game_variant 文件。
 * <p>
 * 与导出 {@code VariantResolver} 不同，这里采用严格模式：版本缺失/过期/不可用直接报错，不回退主文件，
 * 避免用户明确选择的版本被悄悄替换成其它格式。
 */
@Service
public class LaunchVersionService {

    private static final Logger logger = LoggerFactory.getLogger(LaunchVersionService.class);

    /** 默认格式（原始主文件）标识，空串表示不选版本 */
    public static final String FORMAT_DEFAULT = "";

    @Value("${app.variants.path:./data/variants}")
    private String variantRoot;

    @Autowired
    private GameVariantMapper variantMapper;

    @Autowired
    private FormatRegistry formatRegistry;

    /** 解析后的启动文件 */
    public static class ResolvedVersion {
        private final Path path;
        private final String fileName;
        private final long size;
        private final String format;
        private final String label;
        private final boolean isDefault;

        public ResolvedVersion(Path path, String fileName, long size, String format, String label, boolean isDefault) {
            this.path = path;
            this.fileName = fileName;
            this.size = size;
            this.format = format;
            this.label = label;
            this.isDefault = isDefault;
        }

        public Path getPath() {
            return path;
        }

        public String getFileName() {
            return fileName;
        }

        public long getSize() {
            return size;
        }

        public String getFormat() {
            return format;
        }

        public String getLabel() {
            return label;
        }

        public boolean isDefault() {
            return isDefault;
        }
    }

    /**
     * 与 ExportOrchestrator.resolveSourcePath 相同口径：优先 absolutePath 首行，否则 platformPath/folderPath + path。
     */
    public Path resolveMainPath(Game game, Platform platform) {
        if (game == null) {
            return null;
        }
        String absolutePath = game.getAbsolutePath();
        if (absolutePath != null && !absolutePath.isBlank()) {
            String first = firstLine(absolutePath);
            if (!first.isEmpty()) {
                return Paths.get(first).normalize();
            }
        }
        String gamePath = game.getPath();
        if (gamePath == null || gamePath.isBlank()) {
            return null;
        }
        String platformPath = game.getPlatformPath();
        if (platformPath == null || platformPath.isBlank()) {
            platformPath = platform != null ? platform.getFolderPath() : null;
        }
        if (platformPath == null || platformPath.isBlank()) {
            return null;
        }
        return Paths.get(platformPath.trim()).resolve(stripFragment(firstLine(gamePath))).normalize();
    }

    /** 归一化格式参数：空 / original / default 都视为默认格式（返回空串） */
    public String normalizeFormat(String raw) {
        if (raw == null) {
            return FORMAT_DEFAULT;
        }
        String value = raw.trim().toLowerCase(Locale.ROOT);
        if (value.isEmpty() || VariantService.FORMAT_ORIGINAL.equals(value) || "default".equals(value)) {
            return FORMAT_DEFAULT;
        }
        return value;
    }

    /** 可选版本列表：首项为默认格式，其余为 READY 且文件存在且未过期的变体 */
    public List<Map<String, Object>> listVersions(Game game, Platform platform) {
        List<Map<String, Object>> versions = new ArrayList<>();
        if (game == null) {
            return versions;
        }
        Path main = resolveMainPath(game, platform);
        Map<String, Object> defaultItem = new LinkedHashMap<>();
        defaultItem.put("format", FORMAT_DEFAULT);
        defaultItem.put("label", "默认格式");
        String mainName = main != null ? main.getFileName().toString()
                : (game.getPath() != null ? stripFragment(firstLine(game.getPath())) : "");
        defaultItem.put("fileName", mainName);
        Long mainSize = null;
        boolean mainExists = false;
        if (main != null && Files.isRegularFile(main)) {
            mainExists = true;
            try {
                mainSize = Files.size(main);
            } catch (IOException e) {
                logger.debug("读取主文件大小失败: {} ({})", main, e.getMessage());
            }
        }
        defaultItem.put("sizeBytes", mainSize);
        defaultItem.put("isDefault", true);
        defaultItem.put("exists", mainExists);
        versions.add(defaultItem);

        if (game.getId() == null) {
            return versions;
        }
        List<GameVariant> rows = variantMapper.selectByGameId(game.getId());
        if (rows == null || rows.isEmpty()) {
            return versions;
        }
        List<GameVariant> ready = new ArrayList<>();
        for (GameVariant row : rows) {
            if (row == null || row.getFormat() == null || row.getFormat().isBlank()) {
                continue;
            }
            if (!VariantService.STATUS_READY.equalsIgnoreCase(row.getStatus())) {
                continue;
            }
            Path file = variantFile(row);
            if (file == null || !Files.isRegularFile(file)) {
                continue;
            }
            if (isStale(row, main)) {
                continue;
            }
            ready.add(row);
        }
        ready.sort(Comparator.comparingInt(row -> formatOrder(row.getFormat())));
        for (GameVariant row : ready) {
            String format = row.getFormat().trim().toLowerCase(Locale.ROOT);
            Path file = variantFile(row);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("format", format);
            item.put("label", labelOf(format));
            item.put("fileName", file != null ? file.getFileName().toString() : null);
            Long size = row.getSizeBytes();
            if (size == null && file != null) {
                try {
                    size = Files.size(file);
                } catch (IOException e) {
                    size = null;
                }
            }
            item.put("sizeBytes", size);
            item.put("isDefault", false);
            item.put("exists", true);
            versions.add(item);
        }
        return versions;
    }

    /** 严格解析启动版本文件；缺失/不可用时抛出 GameLaunchException（VERSION_NOT_FOUND / VERSION_UNAVAILABLE / GAME_FILE_MISSING） */
    public ResolvedVersion resolve(Game game, Platform platform, String rawFormat) {
        if (game == null) {
            throw new GameLaunchException("GAME_NOT_FOUND", 404, "游戏不存在");
        }
        String format = normalizeFormat(rawFormat);
        Path main = resolveMainPath(game, platform);
        if (format.isEmpty()) {
            if (main == null || !Files.isRegularFile(main)) {
                throw new GameLaunchException("GAME_FILE_MISSING", 404,
                        "ROM 文件不存在: " + (game.getPath() != null ? game.getPath() : game.getName()));
            }
            try {
                long size = Files.size(main);
                return new ResolvedVersion(main, main.getFileName().toString(), size, FORMAT_DEFAULT, "默认格式", true);
            } catch (IOException e) {
                throw new GameLaunchException("GAME_FILE_MISSING", 404, "读取 ROM 文件失败: " + e.getMessage());
            }
        }

        GameVariant row = findRow(game.getId(), format);
        String label = labelOf(format);
        if (row == null) {
            throw new GameLaunchException("VERSION_NOT_FOUND", 404,
                    "该游戏尚未生成 " + label + " 版本，请先在版本管理或导出时生成");
        }
        if (!VariantService.STATUS_READY.equalsIgnoreCase(row.getStatus())) {
            throw new GameLaunchException("VERSION_UNAVAILABLE", 400,
                    label + " 版本当前不可用（状态：" + row.getStatus() + "），请重新生成");
        }
        Path file = variantFile(row);
        if (file == null || !Files.isRegularFile(file)) {
            throw new GameLaunchException("VERSION_UNAVAILABLE", 400,
                    label + " 版本文件缺失，请重新生成");
        }
        if (isStale(row, main)) {
            throw new GameLaunchException("VERSION_UNAVAILABLE", 400,
                    "主文件已变化，" + label + " 版本已过期，请重新生成");
        }
        try {
            long size = Files.size(file);
            return new ResolvedVersion(file, file.getFileName().toString(), size, format, label, false);
        } catch (IOException e) {
            throw new GameLaunchException("VERSION_UNAVAILABLE", 400,
                    "读取 " + label + " 版本文件失败: " + e.getMessage());
        }
    }

    // ==================== 内部辅助 ====================

    private GameVariant findRow(Long gameId, String format) {
        if (gameId == null || format == null || format.isBlank()) {
            return null;
        }
        GameVariant row = variantMapper.selectByGameIdAndFormat(gameId, format);
        if (row != null) {
            return row;
        }
        List<GameVariant> rows = variantMapper.selectByGameId(gameId);
        if (rows != null) {
            for (GameVariant candidate : rows) {
                if (candidate != null && candidate.getFormat() != null
                        && candidate.getFormat().equalsIgnoreCase(format)) {
                    return candidate;
                }
            }
        }
        return null;
    }

    private Path variantFile(GameVariant row) {
        if (row == null || row.getRelPath() == null || row.getRelPath().isBlank()) {
            return null;
        }
        try {
            Path root = Paths.get(variantRoot).toAbsolutePath().normalize();
            return ArchiveUtil.resolveInside(root, row.getRelPath());
        } catch (ArchiveException e) {
            logger.warn("版本路径非法: gameId={}, relPath={}", row.getGameId(), row.getRelPath());
            return null;
        }
    }

    private boolean isStale(GameVariant row, Path main) {
        if (row.getSourceSize() == null && row.getSourceMtime() == null) {
            return false;
        }
        if (main == null || !Files.isRegularFile(main)) {
            return false;
        }
        try {
            long size = Files.size(main);
            long mtime = Files.getLastModifiedTime(main).toMillis();
            return (row.getSourceSize() != null && row.getSourceSize() != size)
                    || (row.getSourceMtime() != null && row.getSourceMtime() != mtime);
        } catch (IOException e) {
            logger.debug("校验版本源文件失败: {} ({})", main, e.getMessage());
            return false;
        }
    }

    private int formatOrder(String format) {
        FormatRegistry.Format meta = formatRegistry.byId(format);
        return meta != null ? meta.order() : 999;
    }

    /** 展示标签：优先格式表 label，否则大写格式名 */
    public String labelOf(String format) {
        if (format == null || format.isBlank()) {
            return "默认格式";
        }
        FormatRegistry.Format meta = formatRegistry.byId(format);
        if (meta != null && meta.label() != null && !meta.label().isBlank()) {
            return meta.label();
        }
        return format.trim().toUpperCase(Locale.ROOT);
    }

    private String firstLine(String value) {
        return value.split("\\r?\\n")[0].trim();
    }

    private String stripFragment(String value) {
        int hash = value.indexOf('#');
        return hash >= 0 ? value.substring(0, hash) : value;
    }
}

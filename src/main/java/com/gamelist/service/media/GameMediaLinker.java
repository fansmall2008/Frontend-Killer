package com.gamelist.service.media;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.gamelist.model.Game;
import com.gamelist.model.MediaType;
import com.gamelist.service.GameService;
import com.gamelist.util.PathResolver;

/**
 * 游戏媒体字段关联器（从旧 ScraperServiceImpl.updateGameMediaPath 迁出，P2）。
 *
 * <ul>
 *   <li>{@link #link}：把媒体文件（DB 格式路径）写入 game 对应媒体字段并落库；</li>
 *   <li>{@link #migrateLocalToMatchedDir}：未匹配游戏升级为已匹配后，把 local 目录媒体
 *       搬到匹配目录并同步 game 字段路径；</li>
 *   <li>静态映射：媒体类型 nomcourt ⇄ game 字段 / 规范 nomcourt（含遗留别名）。</li>
 * </ul>
 */
@Component
public class GameMediaLinker {

    private static final Logger logger = LoggerFactory.getLogger(GameMediaLinker.class);

    @Autowired
    private GameService gameService;

    /**
     * 将媒体文件入库关联到 game 的对应字段并落库。
     *
     * @param game      game 对象（修改后调用 gameService.updateGame）
     * @param mediaType 媒体类型（nomcourt 或遗留别名）
     * @param dbPath    媒体文件路径（PathResolver.normalizeForDb 格式）
     */
    public void link(Game game, String mediaType, String dbPath) {
        if (game == null || mediaType == null || dbPath == null) {
            return;
        }
        String gameField = mapMediaTypeToGameField(mediaType);
        if (gameField == null || "ignore".equals(gameField)) {
            logger.debug("媒体类型 [{}] 无法映射或被忽略，跳过关联", mediaType);
            return;
        }
        if (!applyField(game, gameField, dbPath)) {
            logger.warn("无法设置游戏媒体字段: gameId={}, mediaType={}, gameField={}", game.getId(), mediaType, gameField);
            return;
        }
        gameService.updateGame(game);
    }

    /** 仅设置内存中的 game 对象媒体字段（不落库），成功返回 true */
    public boolean applyField(Game game, String gameField, String path) {
        MediaType mt = MediaType.fromDbColumn(gameField);
        if (mt != null) {
            try {
                String setterName = mt.getSetterName();
                if ("setBox3d".equals(setterName)) {
                    setterName = "setBox3D";
                }
                Method setter = Game.class.getMethod(setterName, String.class);
                setter.invoke(game, path);
                return true;
            } catch (Exception e) {
                logger.warn("反射设置字段失败: setter={}, error={}", mt.getSetterName(), e.getMessage());
            }
        }
        switch (gameField) {
            case "image" -> { game.setImage(path); return true; }
            case "video" -> { game.setVideo(path); return true; }
            case "marquee" -> { game.setMarquee(path); return true; }
            case "thumbnail" -> { game.setThumbnail(path); return true; }
            case "wheel" -> { game.setWheel(path); return true; }
            case "logo" -> { game.setLogo(path); return true; }
            case "panel" -> { game.setPanel(path); return true; }
            case "cabinet_left" -> { game.setCabinetLeft(path); return true; }
            case "cabinet_right" -> { game.setCabinetRight(path); return true; }
            case "tile" -> { game.setTile(path); return true; }
            case "banner" -> { game.setBanner(path); return true; }
            case "steam" -> { game.setSteam(path); return true; }
            case "poster" -> { game.setPoster(path); return true; }
            case "background" -> { game.setBackground(path); return true; }
            case "music" -> { game.setMusic(path); return true; }
            case "pictoliste" -> { game.setPictoliste(path); return true; }
            case "pictomonochrome" -> { game.setPictomonochrome(path); return true; }
            case "pictomonochromesvg" -> { game.setPictomonochromesvg(path); return true; }
            case "pictocouleur" -> { game.setPictocouleur(path); return true; }
            case "wallpaper" -> { game.setWallpaper(path); return true; }
            default -> {
                logger.warn("无法映射媒体字段: gameField={}", gameField);
                return false;
            }
        }
    }

    // ==================== 媒体类型映射（static，provider/executor 共用） ====================

    /** 媒体类型 → game 表字段（dbColumn），无法映射返回 null */
    public static String mapMediaTypeToGameField(String mediaType) {
        if (mediaType == null) {
            return null;
        }
        MediaType mt = MediaType.fromNomcourt(mediaType);
        if (mt != null) {
            return mt.getDbColumn();
        }
        mt = MediaType.fromNomcourtLenient(mediaType);
        if (mt != null) {
            return mt.getDbColumn();
        }
        return switch (mediaType.toLowerCase()) {
            case "ssmap" -> "ss";
            case "boxvierge" -> "box_2d";
            case "minicon" -> "thumbnail";
            case "intro" -> "video";
            case "photo", "illustration", "controller" -> "fanart";
            default -> null;
        };
    }

    /** 媒体类型 → 规范 nomcourt（含遗留别名回退） */
    public static String mapMediaType(String mediaType) {
        if (mediaType == null) {
            return null;
        }
        MediaType mt = MediaType.fromNomcourt(mediaType);
        if (mt != null) {
            return mt.getNomcourt();
        }
        mt = MediaType.fromNomcourtLenient(mediaType);
        if (mt != null) {
            return mt.getNomcourt();
        }
        return switch (mediaType.toLowerCase()) {
            case "boxfront", "box-front" -> "box-2D";
            case "boxspine", "box-spine" -> "box-2D-side";
            case "boxback", "box-back" -> "box-2D-back";
            case "box" -> "box-2D";
            case "support3d", "support-3d" -> "box-3D";
            case "arcademarquee" -> "marquee";
            case "backgrounds" -> "background";
            case "fan-art" -> "fanart";
            case "flyer-2d" -> "flyer";
            case "titlescreens" -> "sstitle";
            default -> mediaType;
        };
    }

    // ==================== local → 匹配目录迁移 ====================

    /**
     * 未匹配游戏升级为已匹配后（写入源侧 ID），把
     * {MEDIA_BASE}/local/{systemId}/{stem}/ 下已有媒体搬到
     * {MEDIA_BASE}/ss/{systemId}/{matchedId}/，并同步 game 媒体字段路径。
     * 目标同名文件已存在则跳过（保留匹配目录版本）；空目录删除。
     */
    public void migrateLocalToMatchedDir(Game game, Integer systemId, Long matchedId) {
        if (game == null || systemId == null || matchedId == null) {
            return;
        }
        String stem = PathResolver.extractGameStem(game);
        Path localDir = Paths.get(PathResolver.MEDIA_BASE, "local", String.valueOf(systemId), stem);
        if (!Files.isDirectory(localDir)) {
            return;
        }
        try {
            Path matchedDir = Paths.get(PathResolver.MEDIA_BASE, "ss", String.valueOf(systemId), String.valueOf(matchedId));
            Files.createDirectories(matchedDir);
            String localDirDb = PathResolver.normalizeForDb(localDir);

            try (DirectoryStream<Path> stream = Files.newDirectoryStream(localDir)) {
                for (Path file : stream) {
                    if (!Files.isRegularFile(file)) {
                        continue;
                    }
                    Path target = matchedDir.resolve(file.getFileName());
                    if (Files.exists(target)) {
                        logger.info("local→匹配目录 迁移跳过（目标已存在）: {}", file.getFileName());
                        continue;
                    }
                    Files.move(file, target);
                    logger.info("local→匹配目录 媒体迁移: {} -> {}", file.getFileName(), target);
                }
            }

            boolean fieldUpdated = false;
            for (MediaType mt : MediaType.values()) {
                String value = readMediaField(game, mt);
                if (value == null) {
                    continue;
                }
                String normalized = value.replace('\\', '/');
                if (!normalized.startsWith(localDirDb)) {
                    continue;
                }
                String fileName = normalized.substring(normalized.lastIndexOf('/') + 1);
                writeMediaField(game, mt, PathResolver.normalizeForDb(matchedDir.resolve(fileName)));
                fieldUpdated = true;
            }
            if (fieldUpdated) {
                gameService.updateGame(game);
            }

            try (DirectoryStream<Path> stream = Files.newDirectoryStream(localDir)) {
                if (!stream.iterator().hasNext()) {
                    Files.deleteIfExists(localDir);
                    logger.info("local→匹配目录 迁移完成，删除空目录: {}", localDir);
                }
            }
        } catch (Exception e) {
            logger.warn("local→匹配目录 迁移失败: game={}, error={}", game.getName(), e.getMessage());
        }
    }

    /** 反射读取 game 某媒体类型的当前路径值（无字段/异常返回 null） */
    public String readMediaField(Game game, MediaType mt) {
        try {
            String getterName = mt.getGetterName();
            if ("getBox3d".equals(getterName)) {
                getterName = "getBox3D";
            }
            Method getter = Game.class.getMethod(getterName);
            Object value = getter.invoke(game);
            return value != null ? value.toString() : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** 反射写入 game 某媒体类型字段（null 即清空） */
    public void writeMediaField(Game game, MediaType mt, String path) {
        try {
            String setterName = mt.getSetterName();
            if ("setBox3d".equals(setterName)) {
                setterName = "setBox3D";
            }
            Method setter = Game.class.getMethod(setterName, String.class);
            setter.invoke(game, path);
        } catch (Exception e) {
            logger.warn("反射写入媒体字段失败: field={}, error={}", mt.getJavaField(), e.getMessage());
        }
    }
}

package com.gamelist.service;

import java.nio.file.Path;
import java.util.Map;

/**
 * 游戏模式启动服务：校验平台启用状态、运行核心（Core）、ROM 文件与必需 BIOS，
 * 组装播放页启动参数，并为 ROM 流接口解析源文件。
 */
public interface GameLaunchService {

    /**
     * 构建游戏启动信息（对应 GET /api/gamemode/games/{gameId}/launch）。
     * 失败时抛出 {@link GameLaunchException}，错误码：
     * GAME_NOT_FOUND / PLATFORM_NOT_FOUND / UNSUPPORTED_SYSTEM / PLATFORM_DISABLED /
     * CORE_MISSING / GAME_FILE_MISSING / BIOS_REQUIRED_MISSING。
     */
    Map<String, Object> buildLaunch(Long gameId);

    /**
     * 构建游戏启动信息；force=true（强制运行）时跳过本地核心已安装校验，
     * 交由 EmulatorJS 运行时自行尝试从官方 CDN 获取核心（返回 coreForced=true 与警告）。
     */
    Map<String, Object> buildLaunch(Long gameId, boolean force);

    /**
     * 构建游戏启动信息，并指定启动版本格式：
     * format 为空 / original 时为默认格式（原始主文件）；否则必须为已生成且有效的版本（如 iso、chd）。
     * 版本不可用时抛出 VERSION_NOT_FOUND / VERSION_UNAVAILABLE，并在 details 中附带可选版本列表。
     */
    Map<String, Object> buildLaunch(Long gameId, boolean force, String format);

    /**
     * 解析游戏的 ROM 源文件（用于 /api/gamemode/rom/{gameId} 的 Range 流）。
     * 失败时抛出 {@link GameLaunchException}（GAME_NOT_FOUND / GAME_FILE_MISSING）。
     */
    RomFile resolveRom(Long gameId);

    /**
     * 按版本格式解析 ROM 源文件：format 为空时为默认主文件，否则为已生成且有效的版本文件。
     */
    RomFile resolveRom(Long gameId, String format);

    /** ROM 源文件描述 */
    class RomFile {
        private final Path path;
        private final String fileName;
        private final long size;

        public RomFile(Path path, String fileName, long size) {
            this.path = path;
            this.fileName = fileName;
            this.size = size;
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
    }
}

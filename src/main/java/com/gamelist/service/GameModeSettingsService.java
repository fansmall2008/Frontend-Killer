package com.gamelist.service;

import java.util.List;
import java.util.Map;

/**
 * 游戏模式（EmulatorJS）网页运行设置服务（游戏设置 > 平台设置 > 系统设置 > 内置默认）。
 */
public interface GameModeSettingsService {
    /** 平台列表（含 EmulatorJS 机种映射、当前配置与 BIOS 状态） */
    List<Map<String, Object>> listPlatforms();

    /** 单个平台设置；平台不存在返回 null */
    Map<String, Object> getPlatformSettings(Long platformId);

    /**
     * 保存平台设置（enabled / core / biosMode / biosFiles / displayMode / options）。
     * 字段缺省保留原值，null 或空表示清除覆盖并继承上级。
     * 平台不存在返回 null；参数校验失败抛出 IllegalArgumentException。
     */
    Map<String, Object> savePlatformSettings(Long platformId, Map<String, Object> body);

    /** 重置平台设置为继承上级（保留启用状态与所属目录）；平台不存在返回 null */
    Map<String, Object> resetPlatformSettings(Long platformId);

    /** 系统列表（全部 EmulatorJS 支持的机种及当前默认设置） */
    List<Map<String, Object>> listSystems();

    /** 单个系统设置；机种不存在返回 null */
    Map<String, Object> getSystemSettings(String systemKey);

    /** 保存系统默认设置；机种不存在返回 null */
    Map<String, Object> saveSystemSettings(String systemKey, Map<String, Object> body);

    /** 重置系统设置为内置默认；机种不存在返回 null */
    Map<String, Object> resetSystemSettings(String systemKey);

    /** 单个游戏设置（含平台与系统继承信息）；游戏不存在返回 null */
    Map<String, Object> getGameSettings(Long gameId);

    /** 保存游戏设置；游戏不存在返回 null */
    Map<String, Object> saveGameSettings(Long gameId, Map<String, Object> body);

    /** 重置游戏设置为继承平台；游戏不存在返回 null */
    Map<String, Object> resetGameSettings(Long gameId);

    /** 存在游戏级覆盖的游戏 ID 列表；platformId 为空时返回全部 */
    List<Long> listGameOverrideIds(Long platformId);
}

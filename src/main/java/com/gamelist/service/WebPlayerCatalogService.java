package com.gamelist.service;

import java.util.List;
import java.util.Map;

import com.gamelist.model.WebPlayerSystem;

/**
 * EmulatorJS 机种目录（数据源：classpath:data/webplayer-systems.json，
 * 照录 EmulatorJS 官方系统文档，包含无 BIOS 表的机种）。
 */
public interface WebPlayerCatalogService {
    List<WebPlayerSystem> getSystems();

    WebPlayerSystem findByKey(String key);

    WebPlayerSystem findByFkSystemId(Integer fkSystemId);

    /**
     * 按所选核心解析实际运行的 EmulatorJS 机种：街机（arcade）的 cores 合并了 FBA/FBNeo 与 MAME 两系，
     * 选到 MAME 系核心时实际应以 EJS_core=mame 运行。
     */
    WebPlayerSystem resolveCoreSystem(WebPlayerSystem system, String core);

    Map<String, Object> getMeta();
}

package com.gamelist.service;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.springframework.web.multipart.MultipartFile;

/**
 * 游戏模式（EmulatorJS）核心（Core）管理：外部目录扫描、安装状态与核心文件导入。
 * <p>
 * 核心文件按 EmulatorJS 规范命名（{core}-wasm.data / {core}-legacy-wasm.data / {core}-thread-wasm.data 等）
 * 平铺存放于 data/webplayer/cores/，reports/{core}.json 供运行时读取构建信息；本软件不提供也不下载任何核心文件。
 */
public interface WebPlayerCoreService {
    /** 核心目录（绝对路径） */
    Path coresDir();

    /** 已安装核心名称列表（按字母序） */
    List<String> listInstalledCores();

    /** 指定核心是否已安装（任一规范变体文件存在即视为已安装） */
    boolean isInstalled(String core);

    /** 核心目录状态：coresDir、count、installedCores、knownCores、missingKnownCores */
    Map<String, Object> getStatus();

    /**
     * 导入核心文件：支持多文件 / 单个 ZIP 压缩包（展开扫描其中的 *-wasm.data、reports/*.json、ppsspp-assets.zip）。
     * 返回与 BIOS 导入结构一致的报告（scannedFiles / recognizedFiles / writtenFiles / replacedFiles / items / unrecognized / skipped / errors）。
     */
    Map<String, Object> importFiles(MultipartFile[] files);
}

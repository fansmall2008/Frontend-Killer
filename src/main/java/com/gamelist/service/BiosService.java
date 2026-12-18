package com.gamelist.service;

import java.util.Map;

import org.springframework.web.multipart.MultipartFile;

/**
 * 游戏模式 BIOS 导入与检测服务。
 * <p>
 * 只负责识别玩家自有 BIOS 文件并按 EmulatorJS 官方规范文件名归档到 data/bios/{systemKey}/，
 * 不提供也不下载任何 BIOS 内容。
 */
public interface BiosService {
    /** 扫描 BIOS 目录，返回全部机种的安装/缺失状态与已安装文件清单 */
    Map<String, Object> getStatus();

    /** 单个机种的 BIOS 状态（systemKey 为 EJS_core 值，如 psx）；机种不存在时返回 null */
    Map<String, Object> getSystemStatus(String systemKey);

    /**
     * 指定机种的某个规范 BIOS 文件是否已安装（优先检查 data/bios/{systemKey}/，旧版根目录文件兼容；
     * 文件存在即视为已安装；MD5 不一致仅提示，不拦截）
     */
    boolean isInstalled(String systemKey, String file);

    /**
     * 批量导入 BIOS：files 中每个元素可以是 ZIP（按文件名 .zip 判断）或直接的文件（文件夹上传），
     * 逐文件识别后按机种写入 data/bios/{systemKey}/{规范文件名}。
     * 识别分层：MD5 → 规范文件名/别名（忽略大小写）→ 归一化命名（全角半角/小写、去分隔符与副本后缀）
     * → 正则提取命名（括号片段/词段，唯一命中才采用）；
     * MD5 与官方文档不一致时仍按识别结果写入，并在报告中标记 hashMatch=false，不拦截使用。
     */
    Map<String, Object> importFiles(MultipartFile[] files);

    /**
     * 按平台手动精确指定导入：把一个文件按指定机种的指定 BIOS 规范条目直接写入 data/bios/{systemKey}/。
     * 不匹配 MD5/文件名，仅检查扩展名属于该机种 BIOS 表（含别名）允许的扩展名集合；
     * 只入库、不做 MD5 验证，不产生 MD5 不一致告警；入库后可在平台设置中选用。
     * 手动标记随文件内容变化或被自动导入替换而失效。
     */
    Map<String, Object> assignBios(String systemKey, String targetFile, MultipartFile file);

    /**
     * 按平台（机种差异化设置页）上传 BIOS：
     * 文件名/别名或 MD5 命中该机种 BIOS 表时，按规范文件名写入 data/bios/{systemKey}/ 并做 MD5 校验标记（verified/unverified/unchecked）；
     * 未命中且目标分组允许自定义（allowCustom）时，保留清洗后的原文件名存入 data/bios/{systemKey}/ 作为自定义候选，
     * 同样按 MD5 与机种官方 BIOS 表比对标记 verified/unverified/unchecked；不写入手动指定清单。
     * 不属于该分组且不允许自定义时报错。
     */
    Map<String, Object> uploadSystemBios(String systemKey, String groupId, MultipartFile file);
}

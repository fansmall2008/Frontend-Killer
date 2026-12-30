package com.gamelist.service;

import java.util.List;
import java.util.Map;

/**
 * 刮削服务（保留的旧接口）：
 * <ul>
 *   <li>单游戏搜索（jeuRecherche）</li>
 *   <li>应用 SS 候选（apply-ss-candidate）</li>
 *   <li>从 game_manifest 缓存回填元数据</li>
 * </ul>
 * 旧的任务启动/进度/队列接口已随刮削重写（P5）移除，统一由 /api/media-jobs 承接。
 */
public interface ScraperService {

    /**
     * 搜索游戏（使用ScreenScraper的jeuRecherche接口）
     * @param platformId 平台ID
     * @param searchTerm 搜索关键词
     * @return 游戏列表
     */
    List<Map<String, Object>> searchGame(Long platformId, String searchTerm);

    /**
     * 从 SS 候选中应用指定游戏元数据到本地游戏，并确认匹配 (matched=true).
     * @param gameId 本地游戏 ID
     * @param ssGameId SS 游戏id (字符串，避免前端精度丢失)
     * @return 操作结果 (success / message)
     */
    default Map<String, Object> applySsCandidate(Long gameId, String ssGameId) {
        return applySsCandidate(gameId, ssGameId, null);
    }

    /**
     * 从 SS 候选中应用指定游戏元数据（cache-first：manifest 已缓存时 0 请求）。
     * @param language 界面语言（仅影响简介/类型文本；名称/日期按区域选择）；可为空
     */
    Map<String, Object> applySsCandidate(Long gameId, String ssGameId, String language);

    /**
     * 从 manifest 缓存回填缺失元数据（genre/genreid/releasedate），零 SS 请求
     * @return 回填统计（updated/alreadyOk/noManifest/failed）
     */
    Map<String, Object> backfillMetadataFromManifest();

    /**
     * 按新名称规则（目标区域 → 文件名语言标记 → 界面语言 → wor → ss）
     * 用本地 game_manifest 重算旧记录游戏名，零 SS 请求。
     * 跳过手工编辑（edited=true）/无 manifest 记录；不改译名。
     * @return 统计（updated/unchanged/skippedEdited/noManifest/failed）
     */
    Map<String, Object> recomputeNamesFromManifest();

    /**
     * 本地 ROM 索引候选（B2 修订方案 A）：按游戏的 system_id + crc32/md5 查 ss_rom_index，
     * 返回全部候选（含本地冲突时多候选），用于匹配确认弹窗优先展示，零 SS 请求。
     * 候选结构与 /api/scraper/search 对齐，并带 local=true / cached 标记。
     * @param gameId   本地游戏 ID
     * @param language 界面语言（仅影响展示名称/类型/简介文本）；可为空
     */
    List<Map<String, Object>> getLocalCandidates(Long gameId, String language);

    /**
     * 手动刷新指定 SS 游戏的本地 manifest 缓存（B4）：出网拉新，成功才覆盖旧缓存并重建索引。
     * 失败时保留旧缓存。
     * @param gameId   本地游戏 ID（可为空，仅用于解析 systemId）
     * @param ssGameId SS 游戏 ID（为空时回退该游戏的 ssGameId）
     */
    Map<String, Object> refreshManifest(Long gameId, String ssGameId);
}

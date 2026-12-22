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
    Map<String, Object> applySsCandidate(Long gameId, String ssGameId);

    /**
     * 从 manifest 缓存回填缺失元数据（genre/genreid/releasedate），零 SS 请求
     * @return 回填统计（updated/alreadyOk/noManifest/failed）
     */
    Map<String, Object> backfillMetadataFromManifest();
}

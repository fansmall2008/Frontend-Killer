package com.gamelist.controller;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.gamelist.service.ScraperService;

/**
 * 刮削辅助接口。
 * 旧的任务启动/进度/队列接口已随刮削重写（P5）移除，统一由 /api/media-jobs 承接。
 * 保留：单游戏搜索、应用 SS 候选、manifest 元数据回填。
 */
@RestController
@RequestMapping("/api/scraper")
public class ScraperController {

    private static final Logger logger = LoggerFactory.getLogger(ScraperController.class);

    @Autowired
    private ScraperService scraperService;

    /**
     * 搜索游戏（使用ScreenScraper的jeuRecherche接口）
     * @param platformId 平台ID
     * @param searchTerm 搜索关键词
     */
    @GetMapping("/search")
    public ResponseEntity<?> searchGame(@RequestParam Long platformId, @RequestParam String searchTerm) {
        try {
            List<Map<String, Object>> results = scraperService.searchGame(platformId, searchTerm);
            Map<String, Object> response = new java.util.HashMap<>();
            response.put("success", true);
            response.put("data", results);
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            logger.error("搜索游戏失败", e);
            return ResponseEntity.ok(Map.of("success", false, "message", "搜索游戏失败: " + e.getMessage()));
        }
    }

    /**
     * 从 SS 候选中采用指定游戏，将元数据落库并确认匹配。
     * body: { gameId, ssGameId }
     */
    @PostMapping("/apply-ss-candidate")
    public ResponseEntity<?> applySsCandidate(@RequestBody Map<String, Object> request) {
        try {
            if (request.get("gameId") == null || request.get("ssGameId") == null) {
                return ResponseEntity.badRequest().body(Map.of(
                        "success", false, "message", "缺少 gameId 或 ssGameId"));
            }
            Long gameId = Long.parseLong(request.get("gameId").toString());
            String ssGameId = request.get("ssGameId").toString();
            Object langObj = request.get("language");
            String language = langObj == null ? null : langObj.toString();
            Map<String, Object> result = scraperService.applySsCandidate(gameId, ssGameId, language);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            logger.error("应用 SS 候选失败", e);
            return ResponseEntity.ok(Map.of("success", false, "message", "应用 SS 候选失败: " + e.getMessage()));
        }
    }

    /**
     * 本地 ROM 索引候选（B2 修订方案 A）：零 SS 请求，供确认弹窗优先展示本地冲突候选。
     * @param gameId 本地游戏 ID
     * @param language 界面语言（可选，仅影响展示文本）
     */
    @GetMapping("/local-candidates")
    public ResponseEntity<?> localCandidates(@RequestParam Long gameId,
                                             @RequestParam(required = false) String language) {
        try {
            List<Map<String, Object>> results = scraperService.getLocalCandidates(gameId, language);
            Map<String, Object> response = new java.util.HashMap<>();
            response.put("success", true);
            response.put("data", results);
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            logger.error("读取本地候选失败", e);
            return ResponseEntity.ok(Map.of("success", false, "message", "读取本地候选失败: " + e.getMessage()));
        }
    }

    /**
     * 手动刷新指定 SS 游戏的本地 manifest 缓存（B4）：出网拉新，成功才覆盖旧缓存并重建索引。
     * body: { gameId?, ssGameId }
     */
    @PostMapping("/refresh-manifest")
    public ResponseEntity<?> refreshManifest(@RequestBody Map<String, Object> request) {
        try {
            Long gameId = null;
            if (request.get("gameId") != null) {
                String g = request.get("gameId").toString().trim();
                if (!g.isEmpty()) gameId = Long.parseLong(g);
            }
            String ssGameId = request.get("ssGameId") == null ? null : request.get("ssGameId").toString();
            if ((ssGameId == null || ssGameId.trim().isEmpty()) && gameId == null) {
                return ResponseEntity.ok(Map.of("success", false, "message", "缺少 gameId 或 ssGameId"));
            }
            Map<String, Object> result = scraperService.refreshManifest(gameId, ssGameId);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            logger.error("刷新 manifest 失败", e);
            return ResponseEntity.ok(Map.of("success", false, "message", "刷新缓存失败: " + e.getMessage()));
        }
    }

    /**
     * 从 manifest 缓存回填缺失元数据（genre/genreid/releasedate），零 SS 请求
     */
    @PostMapping("/backfill-metadata")
    public ResponseEntity<?> backfillMetadata() {
        try {
            Map<String, Object> result = scraperService.backfillMetadataFromManifest();
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            logger.error("元数据回填失败: {}", e.getMessage(), e);
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 按新名称规则（目标区域 → 文件名语言标记 → 界面语言 → wor → ss）
     * 用本地 game_manifest 重算旧记录名称（零 SS 请求；跳过手工编辑记录，不改译名）
     */
    @PostMapping("/recompute-names")
    public ResponseEntity<?> recomputeNames() {
        try {
            Map<String, Object> result = scraperService.recomputeNamesFromManifest();
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            logger.error("重算名称失败: {}", e.getMessage(), e);
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }
}

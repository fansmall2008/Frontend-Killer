package com.gamelist.controller;

import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.gamelist.service.CacheCleanupService;
import com.gamelist.service.SsRomIndexService;

/**
 * 系统设置 - 缓存管理接口。
 *
 * <ul>
 *   <li>GET  /api/settings/cache/stats：当前缓存占用统计</li>
 *   <li>POST /api/settings/cache/clear：清理所有缓存；可选 body {"clearMedia": true} 同时清理已关联的媒体文件</li>
 *   <li>POST /api/settings/cache/rebuild-rom-index：从本地 game_manifest 零请求重建 ss_rom_index</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/settings/cache")
public class CacheController {

    private static final Logger logger = LoggerFactory.getLogger(CacheController.class);

    private final CacheCleanupService cacheCleanupService;
    private final SsRomIndexService ssRomIndexService;

    public CacheController(CacheCleanupService cacheCleanupService, SsRomIndexService ssRomIndexService) {
        this.cacheCleanupService = cacheCleanupService;
        this.ssRomIndexService = ssRomIndexService;
    }

    /** 当前缓存占用统计 */
    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> stats() {
        Map<String, Object> resp = new LinkedHashMap<>();
        try {
            resp.put("success", true);
            resp.put("data", cacheCleanupService.stats());
            return ResponseEntity.ok(resp);
        } catch (Exception e) {
            logger.error("查询缓存统计失败", e);
            resp.put("success", false);
            resp.put("message", "查询缓存统计失败: " + e.getMessage());
            return ResponseEntity.ok(resp);
        }
    }

    /** 从本地 game_manifest 零请求重建 ss_rom_index */
    @PostMapping("/rebuild-rom-index")
    public ResponseEntity<Map<String, Object>> rebuildRomIndex() {
        Map<String, Object> resp = new LinkedHashMap<>();
        try {
            Map<String, Object> data = ssRomIndexService.rebuildAll();
            resp.put("success", true);
            resp.put("message", "本地 ROM 索引重建完成");
            resp.put("data", data);
            return ResponseEntity.ok(resp);
        } catch (Exception e) {
            logger.error("重建本地 ROM 索引失败", e);
            resp.put("success", false);
            resp.put("message", "重建本地 ROM 索引失败: " + e.getMessage());
            return ResponseEntity.ok(resp);
        }
    }

    /** 清理所有缓存（clearMedia=true 时同时清理已关联的媒体文件） */
    @PostMapping("/clear")
    public ResponseEntity<Map<String, Object>> clear(@RequestBody(required = false) Map<String, Object> body,
                                                     @RequestParam(value = "clearMedia", required = false) Boolean clearMediaParam) {
        boolean clearMedia = Boolean.TRUE.equals(clearMediaParam);
        if (body != null && body.get("clearMedia") != null) {
            Object v = body.get("clearMedia");
            clearMedia = v instanceof Boolean ? (Boolean) v : Boolean.parseBoolean(String.valueOf(v));
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        try {
            Map<String, Object> data = cacheCleanupService.clearAll(clearMedia);
            resp.put("success", true);
            resp.put("message", clearMedia ? "所有缓存及已关联文件已清理" : "所有缓存已清理");
            resp.put("data", data);
            return ResponseEntity.ok(resp);
        } catch (IllegalStateException e) {
            resp.put("success", false);
            resp.put("message", e.getMessage());
            return ResponseEntity.ok(resp);
        } catch (Exception e) {
            logger.error("清理所有缓存失败", e);
            resp.put("success", false);
            resp.put("message", "清理缓存失败: " + e.getMessage());
            return ResponseEntity.ok(resp);
        }
    }
}

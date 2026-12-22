package com.gamelist.controller;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.gamelist.service.media.MediaCacheService;

/**
 * 媒体缓存接口（设计文档 §8/§9.1，刮削重写 P3）。
 *
 * <ul>
 *   <li>GET  /api/media-cache/sources            可用 source 列表（R3 下拉用）</li>
 *   <li>POST /api/media-cache/relink             R3 关联媒体缓存：
 *       {gameId | gameIds | platformId, source, overwrite?}</li>
 *   <li>POST /api/media-cache/libretro/import    R4 Libretro 导入：{path, platformId?}</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/media-cache")
public class MediaCacheController {

    private static final Logger logger = LoggerFactory.getLogger(MediaCacheController.class);

    private final MediaCacheService mediaCacheService;

    public MediaCacheController(MediaCacheService mediaCacheService) {
        this.mediaCacheService = mediaCacheService;
    }

    /** 可用 source 列表（R3 下拉用） */
    @GetMapping("/sources")
    public ResponseEntity<?> sources() {
        try {
            return ResponseEntity.ok(mediaCacheService.listSources());
        } catch (Exception e) {
            logger.error("查询媒体缓存源列表失败", e);
            return ResponseEntity.status(500).body(fail("查询媒体缓存源列表失败: " + e.getMessage()));
        }
    }

    /** R3 关联媒体缓存文件（单游戏 / 批量 / 整个平台，按 source 关联） */
    @PostMapping("/relink")
    public ResponseEntity<?> relink(@RequestBody(required = false) Map<String, Object> body) {
        try {
            if (body == null) {
                throw new IllegalArgumentException("请求参数为空");
            }
            String source = asString(body.get("source"));
            Long gameId = asLong(body.get("gameId"));
            List<Long> gameIds = asLongList(body.get("gameIds"));
            Long platformId = asLong(body.get("platformId"));

            // scope 兼容写法：
            //   {scope: {gameId | gameIds | platformId}, ...}
            //   {scope: "gameId"|"gameIds"|"platformId", id|value: ...}
            Object scopeObj = body.get("scope");
            if (scopeObj instanceof Map<?, ?> scopeMap) {
                if (gameId == null) {
                    gameId = asLong(scopeMap.get("gameId"));
                }
                if (gameIds == null || gameIds.isEmpty()) {
                    gameIds = asLongList(scopeMap.get("gameIds"));
                }
                if (platformId == null) {
                    platformId = asLong(scopeMap.get("platformId"));
                }
            } else if (scopeObj instanceof String scopeStr
                    && gameId == null && (gameIds == null || gameIds.isEmpty()) && platformId == null) {
                Object v = body.containsKey("id") ? body.get("id") : body.get("value");
                switch (scopeStr) {
                    case "gameId" -> gameId = asLong(v);
                    case "gameIds" -> gameIds = asLongList(v);
                    case "platformId" -> platformId = asLong(v);
                    default -> {
                        // 未知 scope：交给 service 报缺少范围
                    }
                }
            }

            boolean overwrite = asBoolean(body.get("overwrite"));
            return ResponseEntity.ok(mediaCacheService.relink(source, gameId, gameIds, platformId, overwrite));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(fail(e.getMessage()));
        } catch (Exception e) {
            logger.error("关联媒体缓存失败", e);
            return ResponseEntity.status(500).body(fail("关联媒体缓存失败: " + e.getMessage()));
        }
    }

    /** R4 Libretro Thumbnails 导入（仅入缓存，不改游戏字段） */
    @PostMapping("/libretro/import")
    public ResponseEntity<?> importLibretro(@RequestBody(required = false) Map<String, Object> body) {
        try {
            if (body == null) {
                throw new IllegalArgumentException("请求参数为空");
            }
            String path = asString(body.get("path"));
            Long platformId = asLong(body.get("platformId"));
            return ResponseEntity.ok(mediaCacheService.importLibretro(path, platformId));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(fail(e.getMessage()));
        } catch (Exception e) {
            logger.error("Libretro 缩略图导入失败", e);
            return ResponseEntity.status(500).body(fail("Libretro 缩略图导入失败: " + e.getMessage()));
        }
    }

    // ==================== 请求解析工具 ====================

    private static Long asLong(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof Number n) {
            return n.longValue();
        }
        if (v instanceof String s && !s.isBlank()) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static List<Long> asLongList(Object v) {
        if (v == null) {
            return null;
        }
        List<Long> out = new ArrayList<>();
        if (v instanceof Collection<?> c) {
            for (Object o : c) {
                Long x = asLong(o);
                if (x != null) {
                    out.add(x);
                }
            }
        } else {
            Long x = asLong(v);
            if (x != null) {
                out.add(x);
            }
        }
        return out;
    }

    private static boolean asBoolean(Object v) {
        if (v instanceof Boolean b) {
            return b;
        }
        if (v instanceof String s) {
            return Boolean.parseBoolean(s.trim());
        }
        return false;
    }

    private static String asString(Object v) {
        return v != null ? v.toString() : null;
    }

    private static Map<String, Object> fail(String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", false);
        m.put("message", message != null ? message : "操作失败");
        return m;
    }
}

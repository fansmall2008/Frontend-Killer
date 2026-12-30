package com.gamelist.controller;

import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.gamelist.config.MediaPathLayoutMigration;

/**
 * 媒体目录布局迁移告知 API（刮削重写 P7）。
 *
 * <ul>
 *   <li>GET  /api/system/media-path-migration       最近一次迁移报告 + 已读状态</li>
 *   <li>POST /api/system/media-path-migration/ack   标记已读（首页提示条点「知道了」）</li>
 * </ul>
 *
 * <p>报告来自 {@code data/backup/pre-media-path-*.json}；已读标记写入
 * {@code app_schema_migration} 的 {@code media_path_source_ns_v1_ack}。
 */
@RestController
@RequestMapping("/api/system/media-path-migration")
public class MediaPathMigrationController {

    private static final Logger logger = LoggerFactory.getLogger(MediaPathMigrationController.class);

    private final MediaPathLayoutMigration migration;

    public MediaPathMigrationController(MediaPathLayoutMigration migration) {
        this.migration = migration;
    }

    /** 最近一次迁移报告 + 已读状态：{success, acked, report} */
    @GetMapping
    public ResponseEntity<Map<String, Object>> status() {
        try {
            return ResponseEntity.ok(migration.migrationStatus());
        } catch (Exception e) {
            logger.warn("读取媒体路径迁移状态失败: {}", e.getMessage());
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("success", false);
            body.put("error", e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
        }
    }

    /** 标记迁移报告已读（首页提示条不再显示） */
    @PostMapping("/ack")
    public ResponseEntity<Map<String, Object>> ack() {
        try {
            migration.ack();
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("success", true);
            body.put("acked", true);
            return ResponseEntity.ok(body);
        } catch (Exception e) {
            logger.warn("写入媒体路径迁移已读标记失败: {}", e.getMessage());
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("success", false);
            body.put("error", e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
        }
    }
}

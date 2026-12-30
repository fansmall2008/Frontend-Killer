package com.gamelist.controller;

import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.gamelist.service.media.MediaSourceProviderRegistry;

/**
 * 刮削数据源目录（多源刮削 P2，设计文档 §4.2）。
 *
 * <p>返回所有已注册源的 SourceDescriptor（凭据字段 / 选项 schema / 并发设置 / 能力声明），
 * 系统设置页「添加刮削源」与刮削弹窗的数据源下拉共用。
 */
@RestController
@RequestMapping("/api/scrape-sources")
public class ScrapeSourceController {

    private static final Logger logger = LoggerFactory.getLogger(ScrapeSourceController.class);

    private final MediaSourceProviderRegistry registry;

    public ScrapeSourceController(MediaSourceProviderRegistry registry) {
        this.registry = registry;
    }

    /** GET /api/scrape-sources → 已注册源描述列表 */
    @GetMapping
    public ResponseEntity<Map<String, Object>> list() {
        Map<String, Object> resp = new LinkedHashMap<>();
        try {
            resp.put("success", true);
            resp.put("data", registry.allDescriptors());
            return ResponseEntity.ok(resp);
        } catch (Exception e) {
            logger.error("查询刮削数据源目录失败", e);
            resp.put("success", false);
            resp.put("message", "查询刮削数据源目录失败: " + e.getMessage());
            return ResponseEntity.status(500).body(resp);
        }
    }
}

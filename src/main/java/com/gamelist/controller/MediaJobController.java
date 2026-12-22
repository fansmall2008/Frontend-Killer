package com.gamelist.controller;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.gamelist.model.MediaJobParams;
import com.gamelist.service.media.MediaJobService;

/**
 * 统一媒体任务接口（设计文档 §9.1，刮削重写 P2）。
 *
 * <ul>
 *   <li>POST   /api/media-jobs                          提交任务</li>
 *   <li>GET    /api/media-jobs                          三区列表 + 配额面板</li>
 *   <li>GET    /api/media-jobs/{id}                     任务详情（含 items）</li>
 *   <li>POST   /api/media-jobs/{id}/stop                停止</li>
 *   <li>POST   /api/media-jobs/{id}/resume              恢复</li>
 *   <li>DELETE /api/media-jobs/{id}?deleteDownloaded=   删除</li>
 *   <li>PUT    /api/media-jobs/reorder                  拖拽整表</li>
 *   <li>POST   /api/media-jobs/pause-all                全局暂停</li>
 *   <li>POST   /api/media-jobs/resume-all               全局恢复</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/media-jobs")
public class MediaJobController {

    private static final Logger logger = LoggerFactory.getLogger(MediaJobController.class);

    private final MediaJobService mediaJobService;

    public MediaJobController(MediaJobService mediaJobService) {
        this.mediaJobService = mediaJobService;
    }

    /** 提交任务 */
    @PostMapping
    public ResponseEntity<?> submit(@RequestBody MediaJobParams params) {
        try {
            return ResponseEntity.ok(mediaJobService.submit(params));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(fail(e.getMessage()));
        } catch (Exception e) {
            logger.error("提交媒体任务失败", e);
            return ResponseEntity.status(500).body(fail("提交媒体任务失败: " + e.getMessage()));
        }
    }

    /** 三区列表 + 配额面板 */
    @GetMapping
    public ResponseEntity<?> listZones() {
        try {
            return ResponseEntity.ok(mediaJobService.listZones());
        } catch (Exception e) {
            logger.error("查询媒体任务列表失败", e);
            return ResponseEntity.status(500).body(fail("查询媒体任务列表失败: " + e.getMessage()));
        }
    }

    /** 任务详情 */
    @GetMapping("/{id}")
    public ResponseEntity<?> detail(@PathVariable Long id) {
        try {
            return ResponseEntity.ok(mediaJobService.detail(id));
        } catch (NoSuchElementException e) {
            return ResponseEntity.status(404).body(fail(e.getMessage()));
        } catch (Exception e) {
            logger.error("查询媒体任务详情失败: id={}", id, e);
            return ResponseEntity.status(500).body(fail("查询媒体任务详情失败: " + e.getMessage()));
        }
    }

    /** 停止任务 */
    @PostMapping("/{id}/stop")
    public ResponseEntity<?> stop(@PathVariable Long id) {
        try {
            mediaJobService.stop(id);
            return ResponseEntity.ok(ok("已请求停止任务 #" + id));
        } catch (NoSuchElementException e) {
            return ResponseEntity.status(404).body(fail(e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(fail(e.getMessage()));
        } catch (Exception e) {
            logger.error("停止媒体任务失败: id={}", id, e);
            return ResponseEntity.status(500).body(fail("停止媒体任务失败: " + e.getMessage()));
        }
    }

    /** 恢复任务（停止区 → 待下载区） */
    @PostMapping("/{id}/resume")
    public ResponseEntity<?> resume(@PathVariable Long id) {
        try {
            mediaJobService.resume(id);
            return ResponseEntity.ok(ok("已恢复任务 #" + id));
        } catch (NoSuchElementException e) {
            return ResponseEntity.status(404).body(fail(e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(fail(e.getMessage()));
        } catch (Exception e) {
            logger.error("恢复媒体任务失败: id={}", id, e);
            return ResponseEntity.status(500).body(fail("恢复媒体任务失败: " + e.getMessage()));
        }
    }

    /** 删除任务（deleteDownloaded=true 时同时清理已下载媒体） */
    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@PathVariable Long id,
            @RequestParam(defaultValue = "false") boolean deleteDownloaded) {
        try {
            mediaJobService.delete(id, deleteDownloaded);
            return ResponseEntity.ok(ok("任务 #" + id + " 已删除"));
        } catch (NoSuchElementException e) {
            return ResponseEntity.status(404).body(fail(e.getMessage()));
        } catch (Exception e) {
            logger.error("删除媒体任务失败: id={}", id, e);
            return ResponseEntity.status(500).body(fail("删除媒体任务失败: " + e.getMessage()));
        }
    }

    /** 拖拽整表提交（跨区/区内 + sortOrder） */
    @PutMapping("/reorder")
    public ResponseEntity<?> reorder(@RequestBody List<MediaJobService.ReorderEntry> entries) {
        try {
            mediaJobService.reorder(entries);
            return ResponseEntity.ok(ok("排序已更新"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(fail(e.getMessage()));
        } catch (Exception e) {
            logger.error("更新媒体任务排序失败", e);
            return ResponseEntity.status(500).body(fail("更新媒体任务排序失败: " + e.getMessage()));
        }
    }

    /** 全局暂停：当前 RUNNING 进停止区 */
    @PostMapping("/pause-all")
    public ResponseEntity<?> pauseAll() {
        try {
            return ResponseEntity.ok(mediaJobService.pauseAll());
        } catch (Exception e) {
            logger.error("全局暂停媒体任务失败", e);
            return ResponseEntity.status(500).body(fail("全局暂停失败: " + e.getMessage()));
        }
    }

    /** 全局恢复：停止区最近一个恢复 */
    @PostMapping("/resume-all")
    public ResponseEntity<?> resumeAll() {
        try {
            return ResponseEntity.ok(mediaJobService.resumeAll());
        } catch (Exception e) {
            logger.error("全局恢复媒体任务失败", e);
            return ResponseEntity.status(500).body(fail("全局恢复失败: " + e.getMessage()));
        }
    }

    // ==================== 响应工具 ====================

    private static Map<String, Object> ok(String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        m.put("message", message);
        return m;
    }

    private static Map<String, Object> fail(String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", false);
        m.put("message", message != null ? message : "操作失败");
        return m;
    }
}

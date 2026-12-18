package com.gamelist.controller;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gamelist.service.InstanceInfoService;

/**
 * 运行形态识别 API。
 *
 * <ul>
 *   <li>GET  /api/system/instance             当前形态、检测依据、系统与路径信息</li>
 *   <li>POST /api/system/instance/override    手动指定形态（auto/exe/docker/jar）</li>
 *   <li>GET  /api/system/instance/diagnostics 下载脱敏诊断 JSON</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/system/instance")
public class SystemInstanceController {

    private static final Logger logger = LoggerFactory.getLogger(SystemInstanceController.class);

    private final InstanceInfoService instanceInfoService;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public SystemInstanceController(InstanceInfoService instanceInfoService,
                                    JdbcTemplate jdbcTemplate,
                                    ObjectMapper objectMapper) {
        this.instanceInfoService = instanceInfoService;
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    @GetMapping
    public Map<String, Object> instance() {
        return instanceInfoService.snapshot();
    }

    @PostMapping("/override")
    public ResponseEntity<Map<String, Object>> override(@RequestBody(required = false) Map<String, String> body) {
        String raw = body == null ? null : body.get("value");
        String value = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (!InstanceInfoService.OVERRIDE_AUTO.equals(value)
                && !InstanceInfoService.FORM_EXE.equals(value)
                && !InstanceInfoService.FORM_DOCKER.equals(value)
                && !InstanceInfoService.FORM_JAR.equals(value)) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "invalid_value",
                    "message", "运行方式只能是 auto / exe / docker / jar",
                    "allowed", java.util.List.of("auto", "exe", "docker", "jar")));
        }

        instanceInfoService.setOverride(value);
        logger.info("运行形态覆盖值已更新: {} (生效: {})", value, instanceInfoService.form());
        return ResponseEntity.ok(instanceInfoService.snapshot());
    }

    @GetMapping("/diagnostics")
    public ResponseEntity<byte[]> diagnostics() {
        Map<String, Object> diag = instanceInfoService.diagnostics();
        diag.put("database", databaseCounts());

        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        String filename = "fk-diagnostics-" + stamp + ".json";
        try {
            byte[] bytes = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(diag);
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setContentDisposition(ContentDisposition.attachment().filename(filename).build());
            headers.setCacheControl("no-store");
            return new ResponseEntity<>(bytes, headers, HttpStatus.OK);
        } catch (Exception e) {
            logger.error("生成诊断信息失败", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(("生成诊断信息失败：" + e.getMessage()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    /** 只读统计，用于诊断；失败时返回 -1 而不是中断导出 */
    private Map<String, Object> databaseCounts() {
        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("platforms", count("platform"));
        counts.put("games", count("game"));
        return counts;
    }

    private int count(String table) {
        try {
            Integer n = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
            return n == null ? -1 : n;
        } catch (Exception e) {
            return -1;
        }
    }
}

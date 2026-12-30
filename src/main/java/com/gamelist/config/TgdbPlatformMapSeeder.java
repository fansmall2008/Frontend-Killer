package com.gamelist.config;

import java.io.InputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * TGDB 平台映射种子导入（多源刮削 P6，设计文档 §7.4）。
 *
 * <p>读取 {@code rules/scrape/tgdb-platforms.json}，逐条幂等写入
 * {@code media_source_platform_map}；已存在的映射（含运行期人工校准）不覆盖。
 * 失败仅告警不阻断启动。
 */
@Component
public class TgdbPlatformMapSeeder {

    private static final Logger logger = LoggerFactory.getLogger(TgdbPlatformMapSeeder.class);

    private static final String SEED_RESOURCE = "rules/scrape/tgdb-platforms.json";
    private static final String SOURCE_ID = "tgdb";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @EventListener(ApplicationReadyEvent.class)
    public void seed() {
        try {
            ClassPathResource resource = new ClassPathResource(SEED_RESOURCE);
            if (!resource.exists()) {
                logger.warn("TGDB 平台映射种子文件不存在: {}", SEED_RESOURCE);
                return;
            }
            JsonNode root;
            try (InputStream in = resource.getInputStream()) {
                root = objectMapper.readTree(in);
            }
            JsonNode platforms = root != null ? root.path("platforms") : null;
            if (platforms == null || !platforms.isArray()) {
                logger.warn("TGDB 平台映射种子格式异常: 缺少 platforms 数组");
                return;
            }

            int inserted = 0;
            int skipped = 0;
            for (JsonNode node : platforms) {
                int systemId = node.path("systemId").asInt(-1);
                String platformId = node.path("platformId").asText("").trim();
                String platformName = node.path("platformName").isTextual() ? node.path("platformName").asText() : null;
                if (systemId <= 0 || platformId.isEmpty()) {
                    continue;
                }
                Integer exists = jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM media_source_platform_map WHERE source = ? AND system_id = ?",
                        Integer.class, SOURCE_ID, systemId);
                if (exists != null && exists > 0) {
                    skipped++;
                    continue;
                }
                try {
                    jdbcTemplate.update(
                            "INSERT INTO media_source_platform_map "
                                    + "(source, system_id, source_platform_id, source_platform_name, updated_at) "
                                    + "VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP)",
                            SOURCE_ID, systemId, platformId, platformName);
                    inserted++;
                } catch (DuplicateKeyException e) {
                    skipped++;
                }
            }
            logger.info("TGDB 平台映射种子导入完成: 新增 {} 条, 已存在 {} 条", inserted, skipped);
        } catch (Exception e) {
            logger.warn("TGDB 平台映射种子导入失败（不影响启动）: {}", e.getMessage(), e);
        }
    }
}

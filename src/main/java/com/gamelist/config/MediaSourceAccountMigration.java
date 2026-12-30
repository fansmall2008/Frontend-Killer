package com.gamelist.config;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.gamelist.model.MediaSourceAccount;
import com.gamelist.service.MediaSourceAccountService;
import com.gamelist.service.ScraperSettingsService;

/**
 * 旧 ScreenScraper 账号配置迁移（多源刮削 P1，一次性 + 幂等）。
 *
 * <p>旧 {@code /data/config/scraper-settings.json} 中的用户名/密码自动迁移为
 * {@code media_source_account} 的第一条 SS 账号（label=默认账号，默认/启用）。
 * 完成后写入 {@code app_schema_migration} 标记（{@code media_source_account_v1}），重启不再重复。
 * 失败仅告警不阻断启动，下次重启重试。
 */
@Component
public class MediaSourceAccountMigration {

    private static final Logger logger = LoggerFactory.getLogger(MediaSourceAccountMigration.class);

    private static final String MARKER_ID = "media_source_account_v1";

    private static final String LEGACY_ACCOUNT_LABEL = "默认账号";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MediaSourceAccountService accountService;

    @Autowired
    private ScraperSettingsService scraperSettingsService;

    @EventListener(ApplicationReadyEvent.class)
    public void migrate() {
        try {
            Integer done = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM app_schema_migration WHERE id = ?", Integer.class, MARKER_ID);
            if (done != null && done > 0) {
                return;
            }

            List<MediaSourceAccount> existing = accountService.listBySource(MediaSourceAccountService.SOURCE_SS);
            if (!existing.isEmpty()) {
                logger.info("已存在 SS 账号记录，跳过旧配置迁移: count={}", existing.size());
            } else {
                // 此时账号表还没有 SS 账号，getSettings() 会回退读旧 scraper-settings.json（兼容明文/加密值）
                Map<String, String> settings = scraperSettingsService.getSettings();
                String username = settings.getOrDefault("username", "");
                String password = settings.getOrDefault("password", "");
                if (username != null && !username.isBlank() && password != null && !password.isBlank()) {
                    Map<String, String> credentials = new LinkedHashMap<>();
                    credentials.put("username", username);
                    credentials.put("password", password);
                    accountService.create(MediaSourceAccountService.SOURCE_SS, LEGACY_ACCOUNT_LABEL,
                            credentials, null, true, true);
                    logger.info("旧 ScreenScraper 配置已迁移为第一条 SS 账号: label={}", LEGACY_ACCOUNT_LABEL);
                } else {
                    logger.info("旧 scraper-settings.json 无 SS 凭据，无需迁移账号");
                }
            }

            jdbcTemplate.update("MERGE INTO app_schema_migration (id) KEY (id) VALUES (?)", MARKER_ID);
        } catch (Exception e) {
            logger.warn("旧 ScreenScraper 账号配置迁移失败（不影响启动，下次重启重试）: {}", e.getMessage(), e);
        }
    }
}

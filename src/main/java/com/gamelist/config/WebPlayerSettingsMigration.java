package com.gamelist.config;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.gamelist.model.WebPlayerSystem;
import com.gamelist.service.WebPlayerCatalogService;
import com.gamelist.service.impl.WebPlayerSettingsResolver;

/**
 * 三层网页游戏设置链路（游戏 > 平台 > 系统 > 内置默认）旧数据一次性归一化。
 * <p>
 * 旧版平台配置只有「单层」语义，保存时会把默认值也写成显式值；升级到三层继承后需要一次性处理：
 * <ol>
 *   <li>{@code bios_mode='auto'} 归一化为 NULL（改用上级/默认），同时清空 auto 下残留的 bios_files；</li>
 *   <li>{@code display_mode='fullscreen'} 归一化为 NULL（改用上级/默认）；</li>
 *   <li>平台 options 中与机种 {@code defaultOptions} 同值的键属于旧版展示快照，清理掉（清理后为空则置 NULL）；</li>
 *   <li>完成后写入 {@code app_schema_migration} 标记（{@code webplayer_tiers_v1}），重启不再重复执行。</li>
 * </ol>
 * 全部操作幂等，失败仅告警不阻断启动（下次启动会重试）。
 */
@Component
public class WebPlayerSettingsMigration {

    private static final Logger logger = LoggerFactory.getLogger(WebPlayerSettingsMigration.class);

    private static final String MARKER_ID = "webplayer_tiers_v1";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private WebPlayerCatalogService catalogService;

    @EventListener(ApplicationReadyEvent.class)
    public void migrate() {
        try {
            Integer done = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM app_schema_migration WHERE id = ?", Integer.class, MARKER_ID);
            if (done != null && done > 0) {
                return;
            }
            int normalizedPlatforms = jdbcTemplate.update(
                    "UPDATE platform_web_player SET bios_mode = NULL, bios_files = NULL WHERE bios_mode = 'auto'");
            normalizedPlatforms += jdbcTemplate.update(
                    "UPDATE platform_web_player SET display_mode = NULL WHERE display_mode = 'fullscreen'");
            int cleanedOptions = cleanupPlatformDefaultOptions();
            jdbcTemplate.update(
                    "MERGE INTO app_schema_migration (id) KEY (id) VALUES (?)", MARKER_ID);
            logger.info("网页游戏设置三层链路旧数据归一化完成: 归一化平台行={}, 清理选项快照的平台数={}",
                    normalizedPlatforms, cleanedOptions);
        } catch (Exception e) {
            logger.warn("网页游戏设置旧数据归一化失败（不影响启动，下次重启重试）: {}", e.getMessage());
        }
    }

    /** 清理旧版平台 options 中与机种 defaultOptions 同值的快照键 */
    private int cleanupPlatformDefaultOptions() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT w.platform_id, p.system_id, w.options FROM platform_web_player w "
                        + "INNER JOIN platform p ON p.id = w.platform_id "
                        + "WHERE w.options IS NOT NULL AND w.options <> ''");
        int cleaned = 0;
        for (Map<String, Object> row : rows) {
            Object platformIdRaw = row.get("platform_id");
            Object systemIdRaw = row.get("system_id");
            Object optionsRaw = row.get("options");
            if (platformIdRaw == null || systemIdRaw == null || optionsRaw == null) {
                continue;
            }
            Long platformId = ((Number) platformIdRaw).longValue();
            Integer systemId = ((Number) systemIdRaw).intValue();
            WebPlayerSystem system = catalogService.findByFkSystemId(systemId);
            if (system == null || system.getDefaultOptions() == null || system.getDefaultOptions().isEmpty()) {
                continue;
            }
            Map<String, Object> options = WebPlayerSettingsResolver.parseOptions(String.valueOf(optionsRaw));
            if (options.isEmpty()) {
                continue;
            }
            boolean changed = false;
            for (Map.Entry<String, Object> entry : system.getDefaultOptions().entrySet()) {
                String key = entry.getKey();
                if (key == null || !options.containsKey(key)) {
                    continue;
                }
                Object current = options.get(key);
                Object defaultValue = entry.getValue();
                if (current != null && defaultValue != null
                        && String.valueOf(current).equals(String.valueOf(defaultValue))) {
                    options.remove(key);
                    changed = true;
                }
            }
            if (!changed) {
                continue;
            }
            String newJson = options.isEmpty() ? null : WebPlayerSettingsResolver.writeJson(options);
            jdbcTemplate.update("UPDATE platform_web_player SET options = ? WHERE platform_id = ?",
                    newJson, platformId);
            cleaned++;
        }
        return cleaned;
    }
}

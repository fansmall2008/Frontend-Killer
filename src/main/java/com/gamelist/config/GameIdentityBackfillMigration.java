package com.gamelist.config;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.gamelist.mapper.PlatformMapper;
import com.gamelist.model.Game;
import com.gamelist.model.Platform;
import com.gamelist.service.GameIdentityService;

/**
 * 游戏身份层存量回填（C1，一次性 + 幂等）。
 *
 * <p>遍历现有 game 表，用库存标识（disc_serial / crc32 / stem / ss_game_id）按匹配链
 * serial → crc32 → stem 建 identity + identity_key + identity_source_id。
 * <ul>
 *   <li>不扫盘懒算 CRC——只使用库存值（CRC 懒算归 {@code GameCrcService}，首次真正用到时才触发）；</li>
 *   <li>完成后写入 {@code app_schema_migration} 标记（{@code game_identity_backfill_v1}），重启不再重复执行；</li>
 *   <li>中途失败仅告警不阻断启动，重跑幂等（已建的键会直接命中，不重复建身份）。</li>
 * </ul>
 */
@Component
public class GameIdentityBackfillMigration {

    private static final Logger logger = LoggerFactory.getLogger(GameIdentityBackfillMigration.class);

    private static final String MARKER_ID = "game_identity_backfill_v1";
    private static final int BATCH_SIZE = 500;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private GameIdentityService gameIdentityService;

    @Autowired
    private PlatformMapper platformMapper;

    @EventListener(ApplicationReadyEvent.class)
    public void backfill() {
        try {
            Integer done = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM app_schema_migration WHERE id = ?", Integer.class, MARKER_ID);
            if (done != null && done > 0) {
                return;
            }

            // 平台锚点映射：platformId → platform.system_id（避免逐行查平台）
            Map<Long, Integer> anchors = new HashMap<>();
            for (Platform p : platformMapper.selectAllPlatforms()) {
                anchors.put(p.getId(), p.getSystemId());
            }

            long lastId = 0L;
            int total = 0;
            while (true) {
                List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                        "SELECT id, `name`, `path`, crc32, disc_serial, ss_game_id, platform_id "
                                + "FROM game WHERE id > ? ORDER BY id LIMIT " + BATCH_SIZE, lastId);
                if (rows.isEmpty()) {
                    break;
                }
                for (Map<String, Object> row : rows) {
                    Long id = toLong(row.get("id"));
                    if (id == null) {
                        continue;
                    }
                    lastId = id;

                    Game game = new Game();
                    game.setId(id);
                    game.setName(toStr(row.get("name")));
                    game.setPath(toStr(row.get("path")));
                    game.setCrc32(toStr(row.get("crc32")));
                    game.setDiscSerial(toStr(row.get("disc_serial")));
                    game.setSsGameId(toLong(row.get("ss_game_id")));
                    Long platformId = toLong(row.get("platform_id"));
                    game.setPlatformId(platformId);

                    Integer anchor = platformId != null ? anchors.get(platformId) : null;
                    gameIdentityService.resolveOrCreate(game, anchor, false);
                    total++;
                }
                if (rows.size() < BATCH_SIZE) {
                    break;
                }
            }

            jdbcTemplate.update("MERGE INTO app_schema_migration (id) KEY (id) VALUES (?)", MARKER_ID);
            logger.info("游戏身份层存量回填完成: 处理游戏行={}", total);
        } catch (Exception e) {
            logger.warn("游戏身份层存量回填失败（不影响启动，下次重启重试）: {}", e.getMessage(), e);
        }
    }

    private Long toLong(Object v) {
        return v instanceof Number ? ((Number) v).longValue() : null;
    }

    private String toStr(Object v) {
        return v == null ? null : String.valueOf(v);
    }
}

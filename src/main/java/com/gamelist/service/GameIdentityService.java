package com.gamelist.service;

import java.util.List;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import com.gamelist.mapper.GameIdentityMapper;
import com.gamelist.mapper.PlatformMapper;
import com.gamelist.model.Game;
import com.gamelist.model.GameIdentity;
import com.gamelist.model.IdentityKey;
import com.gamelist.model.IdentitySourceId;
import com.gamelist.model.Platform;
import com.gamelist.util.PathResolver;

/**
 * 游戏身份服务（R11/C1）：按匹配链 <b>serial → crc32 → stem</b> 精确临查/建立 identity。
 *
 * <ul>
 *   <li>匹配必须 100% 精确：只认 identity_key 上的精确值；名称模糊不做；改版 ROM 放弃本地匹配；</li>
 *   <li>「匹配时检查」：game 行不存 identity_id，每次使用都按匹配链临查（重导入/重建平台后自动重建关联）；</li>
 *   <li>identity 1:N 挂多个 key（原版/改版 crc、serial、stem 都可挂同一身份），已被其它身份占用的键不抢；</li>
 *   <li>同时把已知源侧 ID 挂到 identity_source_id（SS：source='ss', source_game_id=ssGameId, extra=系统编号）。</li>
 * </ul>
 */
@Service
public class GameIdentityService {

    private static final Logger logger = LoggerFactory.getLogger(GameIdentityService.class);

    /** 源标识：ScreenScraper */
    public static final String SOURCE_SS = "ss";

    private static final int IDENTITY_NAME_MAX_LEN = 255;

    @Autowired
    private GameIdentityMapper gameIdentityMapper;

    @Autowired
    private PlatformMapper platformMapper;

    @Autowired
    private GameCrcService gameCrcService;

    /**
     * 运行时入口：按匹配链临查身份，未命中则建立（幂等）。
     * crc32 缺失且 serial 未命中时，首次用到懒算一次（R12）。
     */
    public synchronized GameIdentity resolveOrCreate(Game game) {
        if (game == null) {
            return null;
        }
        return resolveOrCreate(game, resolveSystemAnchor(game.getPlatformId()), true);
    }

    /**
     * 按匹配链临查/建立身份。
     *
     * @param game    游戏行（需 id/platformId/path/name/discSerial/crc32/ssGameId）
     * @param anchor  平台锚点（platform.system_id；为 null 时 stem 键回退 platform_id）
     * @param lazyCrc crc32 缺失且 serial 未命中时是否触发懒算（R12）；存量回填传 false（不扫盘）
     */
    public synchronized GameIdentity resolveOrCreate(Game game, Integer anchor, boolean lazyCrc) {
        if (game == null) {
            return null;
        }
        String serialKey = normalizeSerial(game.getDiscSerial());
        String crcKey = GameCrcService.normalizeCrc(game.getCrc32());
        String stemKey = buildStemKey(game, anchor);

        // ---- 匹配链：serial → crc32 → stem ----
        GameIdentity identity = findByKey(IdentityKey.TYPE_SERIAL, serialKey);
        if (identity == null) {
            // serial 未命中：crc32 缺失且允许懒算时，首次用到算一次（R12）
            if (crcKey == null && lazyCrc && game.getId() != null) {
                crcKey = GameCrcService.normalizeCrc(gameCrcService.ensureCrc32(game));
            }
            identity = findByKey(IdentityKey.TYPE_CRC32, crcKey);
        }
        if (identity == null) {
            identity = findByKey(IdentityKey.TYPE_STEM, stemKey);
        }

        boolean created = false;
        if (identity == null) {
            identity = new GameIdentity();
            identity.setName(displayName(game, stemKey));
            gameIdentityMapper.insertIdentity(identity);
            created = true;
        }

        // ---- 挂 key：本次可用的标识值挂到该身份（已属其它身份则跳过，不抢） ----
        attachKey(identity.getId(), IdentityKey.TYPE_SERIAL, serialKey);
        attachKey(identity.getId(), IdentityKey.TYPE_CRC32, crcKey);
        attachKey(identity.getId(), IdentityKey.TYPE_STEM, stemKey);

        // ---- 挂源侧 ID（SS） ----
        if (game.getSsGameId() != null) {
            attachSourceId(identity.getId(), SOURCE_SS, String.valueOf(game.getSsGameId()),
                    anchor != null ? String.valueOf(anchor) : null);
        }

        if (created) {
            logger.debug("新建游戏身份: identityId={}, name={}, gameId={}", identity.getId(), identity.getName(), game.getId());
        }
        return identity;
    }

    /**
     * 只查不建：按匹配链临查身份（库存标识，不触发 CRC 计算）；未命中返回 null。
     */
    public GameIdentity findIdentity(Game game) {
        if (game == null) {
            return null;
        }
        Integer anchor = resolveSystemAnchor(game.getPlatformId());
        GameIdentity identity = findByKey(IdentityKey.TYPE_SERIAL, normalizeSerial(game.getDiscSerial()));
        if (identity != null) {
            return identity;
        }
        identity = findByKey(IdentityKey.TYPE_CRC32, GameCrcService.normalizeCrc(game.getCrc32()));
        if (identity != null) {
            return identity;
        }
        return findByKey(IdentityKey.TYPE_STEM, buildStemKey(game, anchor));
    }

    /** 按原始标识键精确查身份（只查不建，如 stem 键 "{anchor}:{stemLower}"）；未命中返回 null */
    public GameIdentity findIdentityByKey(String keyType, String keyValue) {
        return findByKey(keyType, keyValue);
    }

    /** 按身份 ID 查身份；未命中返回 null */
    public GameIdentity findIdentityById(Long id) {
        if (id == null) {
            return null;
        }
        return gameIdentityMapper.selectIdentityById(id);
    }

    /**
     * 按 stem 小写后缀模糊查 stem 键（跨平台兜底：匹配 "{任意锚点}:{stemLower}"）。
     * 调用方需自行校验命中身份唯一（多条命中时放弃挂接，宁缺勿错）。
     */
    public List<IdentityKey> findStemKeysBySuffix(String stemLower) {
        if (stemLower == null || stemLower.isBlank()) {
            return List.of();
        }
        List<IdentityKey> list = gameIdentityMapper.selectStemKeysBySuffix(":" + stemLower.toLowerCase(Locale.ROOT));
        return list != null ? list : List.of();
    }

    /** 取某身份全部源侧 ID 记录（如 ss 的 ssGameId + systemId） */
    public List<IdentitySourceId> findSourceIds(Long identityId) {
        if (identityId == null) {
            return List.of();
        }
        List<IdentitySourceId> list = gameIdentityMapper.selectSourceIdsByIdentityId(identityId);
        return list != null ? list : List.of();
    }

    /** 把源侧游戏 ID 挂到指定身份（幂等；已属其它身份则跳过） */
    public void attachSourceId(Long identityId, String source, String sourceGameId, String extra) {
        if (identityId == null || source == null || sourceGameId == null || sourceGameId.isEmpty()) {
            return;
        }
        IdentitySourceId existing = gameIdentityMapper.selectSourceId(source, sourceGameId);
        if (existing != null) {
            if (!identityId.equals(existing.getIdentityId())) {
                logger.warn("源侧 ID 已属其它身份，跳过挂接: source={}, sourceGameId={}, owner={}, target={}",
                        source, sourceGameId, existing.getIdentityId(), identityId);
            }
            return;
        }
        IdentitySourceId row = new IdentitySourceId();
        row.setIdentityId(identityId);
        row.setSource(source);
        row.setSourceGameId(sourceGameId);
        row.setExtra(extra);
        try {
            gameIdentityMapper.insertSourceId(row);
        } catch (DuplicateKeyException e) {
            logger.debug("源侧 ID 并发冲突，跳过: source={}, sourceGameId={}", source, sourceGameId);
        }
    }

    // ==================== 内部工具 ====================

    private GameIdentity findByKey(String keyType, String keyValue) {
        if (keyType == null || keyValue == null) {
            return null;
        }
        IdentityKey hit = gameIdentityMapper.selectKey(keyType, keyValue);
        if (hit == null) {
            return null;
        }
        return gameIdentityMapper.selectIdentityById(hit.getIdentityId());
    }

    private void attachKey(Long identityId, String keyType, String keyValue) {
        if (keyValue == null) {
            return;
        }
        IdentityKey existing = gameIdentityMapper.selectKey(keyType, keyValue);
        if (existing != null) {
            if (!identityId.equals(existing.getIdentityId())) {
                logger.debug("身份键已属其它身份，跳过挂接: type={}, value={}, owner={}, target={}",
                        keyType, keyValue, existing.getIdentityId(), identityId);
            }
            return;
        }
        IdentityKey key = new IdentityKey();
        key.setIdentityId(identityId);
        key.setKeyType(keyType);
        key.setKeyValue(keyValue);
        try {
            gameIdentityMapper.insertKey(key);
        } catch (DuplicateKeyException e) {
            // 并发下唯一键冲突：已被其它身份占用，放弃挂接
            logger.debug("身份键并发冲突，跳过: type={}, value={}", keyType, keyValue);
        }
    }

    /**
     * 归一化 serial：去所有空白 + 转大写。空值返回 null。
     */
    public static String normalizeSerial(String serial) {
        if (serial == null) {
            return null;
        }
        String s = serial.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
        return s.isEmpty() ? null : s;
    }

    /**
     * stem 键：{平台锚点}:{stem 小写}。
     * 平台锚点取 platform.system_id（无则回退 "p"+platform_id）；path 为空或无锚点不挂 stem。
     */
    private String buildStemKey(Game game, Integer systemAnchor) {
        if (game.getPath() == null || game.getPath().isBlank()) {
            return null;
        }
        String anchor;
        if (systemAnchor != null && systemAnchor > 0) {
            anchor = String.valueOf(systemAnchor);
        } else if (game.getPlatformId() != null) {
            anchor = "p" + game.getPlatformId();
        } else {
            return null;
        }
        String stem = PathResolver.extractGameStem(game);
        if (stem == null || stem.isBlank() || "unknown".equals(stem)) {
            return null;
        }
        return anchor + ":" + stem.toLowerCase(Locale.ROOT);
    }

    private String displayName(Game game, String stemKey) {
        String name = null;
        if (game.getName() != null && !game.getName().isBlank()) {
            name = game.getName().trim();
        } else if (game.getPath() != null && !game.getPath().isBlank()) {
            name = PathResolver.extractGameStem(game);
        }
        if (name == null) {
            return null;
        }
        return name.length() > IDENTITY_NAME_MAX_LEN ? name.substring(0, IDENTITY_NAME_MAX_LEN) : name;
    }

    private Integer resolveSystemAnchor(Long platformId) {
        if (platformId == null) {
            return null;
        }
        Platform platform = platformMapper.selectPlatformById(platformId);
        return platform != null ? platform.getSystemId() : null;
    }
}

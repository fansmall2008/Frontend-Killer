package com.gamelist.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gamelist.mapper.MediaSourceAccountMapper;
import com.gamelist.model.MediaSourceAccount;
import com.gamelist.service.media.SourceAccount;
import com.gamelist.util.EncryptionUtil;

/**
 * 数据源账号服务（多源刮削 P1）。
 *
 * <ul>
 *   <li>同一源可添加多个账号，备注名（label）同源下唯一；</li>
 *   <li>凭据按字段 AES-GCM 加密后以 JSON 存库，{@link #getCredentials(Long)} 仅在服务端内部解密使用，
 *       对外展示用 {@link #maskedCredentials(MediaSourceAccount)}；</li>
 *   <li>同源至多一个默认账号（isDefault），且只要有启用账号就保证存在默认账号；</li>
 *   <li>删除 / 禁用默认账号后自动把同源第一条启用账号提升为默认。</li>
 * </ul>
 */
@Service
public class MediaSourceAccountService {

    private static final Logger logger = LoggerFactory.getLogger(MediaSourceAccountService.class);

    public static final String SOURCE_SS = "ss";

    /** 掩码时保留明文的凭据字段（非秘密） */
    private static final String PLAIN_CREDENTIAL_KEY = "username";

    private static final int LABEL_MAX_LEN = 100;

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final MediaSourceAccountMapper mapper;

    public MediaSourceAccountService(MediaSourceAccountMapper mapper) {
        this.mapper = mapper;
    }

    // ==================== 查询 ====================

    public List<MediaSourceAccount> listAll() {
        List<MediaSourceAccount> list = mapper.selectAll();
        return list != null ? list : new ArrayList<>();
    }

    public List<MediaSourceAccount> listBySource(String source) {
        if (source == null) {
            return new ArrayList<>();
        }
        List<MediaSourceAccount> list = mapper.selectBySource(source);
        return list != null ? list : new ArrayList<>();
    }

    public MediaSourceAccount getById(Long id) {
        return id == null ? null : mapper.selectById(id);
    }

    /** 按源取生效账号：优先「默认且启用」，否则第一条启用账号；都没有返回 null */
    public MediaSourceAccount getDefaultAccount(String source) {
        if (source == null) {
            return null;
        }
        MediaSourceAccount fallback = null;
        for (MediaSourceAccount a : listBySource(source)) {
            if (!Boolean.TRUE.equals(a.getEnabled())) {
                continue;
            }
            if (Boolean.TRUE.equals(a.getIsDefault())) {
                return a;
            }
            if (fallback == null) {
                fallback = a;
            }
        }
        return fallback;
    }

    public List<MediaSourceAccount> listEnabledBySource(String source) {
        List<MediaSourceAccount> result = new ArrayList<>();
        for (MediaSourceAccount a : listBySource(source)) {
            if (Boolean.TRUE.equals(a.getEnabled())) {
                result.add(a);
            }
        }
        return result;
    }

    // ==================== 增删改 ====================

    @Transactional
    public MediaSourceAccount create(String source, String label, Map<String, String> credentials,
                                     Integer concurrency, Boolean isDefault, Boolean enabled) {
        if (source == null || source.isBlank()) {
            throw new IllegalArgumentException("数据源不能为空");
        }
        source = source.trim();
        List<MediaSourceAccount> existing = listBySource(source);
        boolean first = existing.isEmpty();
        String finalLabel = resolveLabel(source, label);
        for (MediaSourceAccount a : existing) {
            if (finalLabel.equals(a.getLabel())) {
                throw new IllegalArgumentException("同一源下已存在同名账号: " + finalLabel);
            }
        }

        MediaSourceAccount account = new MediaSourceAccount();
        account.setSource(source);
        account.setLabel(finalLabel);
        account.setCredentials(encodeCredentials(credentials));
        account.setEnabled(enabled == null ? Boolean.TRUE : enabled);
        boolean makeDefault = Boolean.TRUE.equals(isDefault) || first;
        account.setIsDefault(makeDefault);
        account.setConcurrency(concurrency);
        account.setSortOrder(nextSortOrder(source));

        if (makeDefault) {
            mapper.clearDefaultsBySource(source);
        }
        mapper.insertAccount(account);
        ensureDefault(source);
        return mapper.selectById(account.getId());
    }

    /**
     * 更新账号。label / concurrency / isDefault / enabled 为 null 时保持原值；
     * credentials 为 null 或空 map 时不变，map 内非空值覆盖对应字段（留空表示不变）。
     */
    @Transactional
    public MediaSourceAccount update(Long id, String label, Map<String, String> credentials,
                                     Integer concurrency, Boolean isDefault, Boolean enabled) {
        MediaSourceAccount account = require(id);

        if (label != null) {
            String newLabel = label.trim();
            if (newLabel.isEmpty()) {
                throw new IllegalArgumentException("备注名不能为空");
            }
            if (newLabel.length() > LABEL_MAX_LEN) {
                throw new IllegalArgumentException("备注名不能超过 " + LABEL_MAX_LEN + " 个字符");
            }
            if (!newLabel.equals(account.getLabel())) {
                for (MediaSourceAccount other : listBySource(account.getSource())) {
                    if (!other.getId().equals(id) && newLabel.equals(other.getLabel())) {
                        throw new IllegalArgumentException("同一源下已存在同名账号: " + newLabel);
                    }
                }
            }
            account.setLabel(newLabel);
        }

        if (credentials != null && !credentials.isEmpty()) {
            Map<String, String> merged = decodeCredentials(account.getCredentials());
            for (Map.Entry<String, String> e : credentials.entrySet()) {
                if (e.getKey() == null || e.getKey().isBlank()) {
                    continue;
                }
                if (e.getValue() != null && !e.getValue().isEmpty()) {
                    merged.put(e.getKey().trim(), e.getValue());
                }
            }
            account.setCredentials(encodeCredentials(merged));
        }

        if (concurrency != null) {
            account.setConcurrency(concurrency);
        }
        if (enabled != null) {
            account.setEnabled(enabled);
        }
        if (Boolean.TRUE.equals(isDefault)) {
            account.setIsDefault(true);
            mapper.clearOtherDefaults(account.getSource(), id);
        } else if (Boolean.FALSE.equals(isDefault)) {
            account.setIsDefault(false);
        }

        mapper.updateAccount(account);
        ensureDefault(account.getSource());
        return mapper.selectById(id);
    }

    /** 全量替换凭据（旧 scraper-settings 适配层使用） */
    @Transactional
    public MediaSourceAccount updateCredentials(Long id, Map<String, String> credentials) {
        MediaSourceAccount account = require(id);
        account.setCredentials(encodeCredentials(credentials));
        mapper.updateAccount(account);
        return mapper.selectById(id);
    }

    @Transactional
    public void delete(Long id) {
        MediaSourceAccount account = require(id);
        mapper.deleteAccount(id);
        ensureDefault(account.getSource());
    }

    @Transactional
    public MediaSourceAccount setDefault(Long id) {
        MediaSourceAccount account = require(id);
        mapper.clearOtherDefaults(account.getSource(), id);
        mapper.updateDefaultFlag(id, true);
        ensureDefault(account.getSource());
        return mapper.selectById(id);
    }

    @Transactional
    public MediaSourceAccount setEnabled(Long id, boolean enabled) {
        MediaSourceAccount account = require(id);
        mapper.updateEnabledFlag(id, enabled);
        ensureDefault(account.getSource());
        return mapper.selectById(id);
    }

    // ==================== 凭据 ====================

    /** 服务端内部取明文凭据（key → plaintext）；账号不存在返回空 map */
    public Map<String, String> getCredentials(Long id) {
        MediaSourceAccount account = id == null ? null : mapper.selectById(id);
        if (account == null) {
            return new LinkedHashMap<>();
        }
        return decodeCredentials(account.getCredentials());
    }

    /** 构造运行期账号视图（解密凭据；仅服务端内部/ Provider 调用使用） */
    public SourceAccount toRuntimeAccount(MediaSourceAccount row) {
        if (row == null) {
            return null;
        }
        return SourceAccount.from(row, getCredentials(row.getId()));
    }

    /** 返给前端的掩码凭据：username 明文，其余字段（password / apiKey 等）打码 */
    public Map<String, String> maskedCredentials(MediaSourceAccount account) {
        Map<String, String> result = new LinkedHashMap<>();
        if (account == null) {
            return result;
        }
        Map<String, String> plain = decodeCredentials(account.getCredentials());
        for (Map.Entry<String, String> e : plain.entrySet()) {
            String key = e.getKey();
            String value = e.getValue();
            if (value == null || value.isEmpty()) {
                result.put(key, "");
            } else if (PLAIN_CREDENTIAL_KEY.equals(key)) {
                result.put(key, value);
            } else {
                result.put(key, maskSecret(value));
            }
        }
        return result;
    }

    public static String maskSecret(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        if (value.length() >= 10) {
            return value.substring(0, 4) + "…" + value.substring(value.length() - 4);
        }
        return "******";
    }

    /** 明文凭据 → 加密 JSON（空值存 ""，非空值逐字段 EncryptionUtil.encrypt） */
    public static String encodeCredentials(Map<String, String> plain) {
        Map<String, String> stored = new LinkedHashMap<>();
        if (plain != null) {
            for (Map.Entry<String, String> e : plain.entrySet()) {
                if (e.getKey() == null || e.getKey().isBlank()) {
                    continue;
                }
                String value = e.getValue() == null ? "" : e.getValue();
                stored.put(e.getKey().trim(), value.isEmpty() ? "" : EncryptionUtil.encrypt(value));
            }
        }
        try {
            return OBJECT_MAPPER.writeValueAsString(stored);
        } catch (Exception e) {
            throw new IllegalStateException("凭据序列化失败", e);
        }
    }

    /** 加密 JSON → 明文凭据（兼容未加密的旧值） */
    public static Map<String, String> decodeCredentials(String stored) {
        Map<String, String> result = new LinkedHashMap<>();
        if (stored == null || stored.isBlank()) {
            return result;
        }
        try {
            Map<String, String> raw = OBJECT_MAPPER.readValue(stored, new TypeReference<Map<String, String>>() {});
            if (raw == null) {
                return result;
            }
            for (Map.Entry<String, String> e : raw.entrySet()) {
                String value = e.getValue();
                if (value == null || value.isEmpty()) {
                    result.put(e.getKey(), "");
                } else if (EncryptionUtil.isValidEncrypted(value)) {
                    result.put(e.getKey(), EncryptionUtil.decrypt(value));
                } else {
                    result.put(e.getKey(), value);
                }
            }
        } catch (Exception e) {
            logger.warn("账号凭据解析失败: {}", e.getMessage());
        }
        return result;
    }

    // ==================== 内部工具 ====================

    private MediaSourceAccount require(Long id) {
        MediaSourceAccount account = id == null ? null : mapper.selectById(id);
        if (account == null) {
            throw new IllegalArgumentException("账号不存在: " + id);
        }
        return account;
    }

    /** 保证同源默认账号不变量：有启用账号时必须存在一个默认账号；无启用账号时不留默认标记 */
    private void ensureDefault(String source) {
        List<MediaSourceAccount> list = listBySource(source);
        boolean hasDefault = false;
        MediaSourceAccount firstEnabled = null;
        for (MediaSourceAccount a : list) {
            if (!Boolean.TRUE.equals(a.getEnabled())) {
                continue;
            }
            if (Boolean.TRUE.equals(a.getIsDefault())) {
                hasDefault = true;
                break;
            }
            if (firstEnabled == null) {
                firstEnabled = a;
            }
        }
        if (!hasDefault) {
            if (firstEnabled != null) {
                mapper.clearOtherDefaults(source, firstEnabled.getId());
                mapper.updateDefaultFlag(firstEnabled.getId(), true);
            } else {
                mapper.clearDefaultsBySource(source);
            }
        }
    }

    private String resolveLabel(String source, String label) {
        if (label != null && !label.isBlank()) {
            String trimmed = label.trim();
            if (trimmed.length() > LABEL_MAX_LEN) {
                throw new IllegalArgumentException("备注名不能超过 " + LABEL_MAX_LEN + " 个字符");
            }
            return trimmed;
        }
        List<MediaSourceAccount> existing = listBySource(source);
        if (existing.isEmpty()) {
            return "默认账号";
        }
        for (int i = existing.size() + 1; i < existing.size() + 1000; i++) {
            String candidate = "账号 " + i;
            boolean used = false;
            for (MediaSourceAccount a : existing) {
                if (candidate.equals(a.getLabel())) {
                    used = true;
                    break;
                }
            }
            if (!used) {
                return candidate;
            }
        }
        return "账号 " + System.currentTimeMillis();
    }

    private int nextSortOrder(String source) {
        Integer max = mapper.maxSortOrder(source);
        return (max == null ? 0 : max) + 1;
    }
}

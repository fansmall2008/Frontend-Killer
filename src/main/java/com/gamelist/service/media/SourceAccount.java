package com.gamelist.service.media;

import java.util.LinkedHashMap;
import java.util.Map;

import com.gamelist.model.MediaSourceAccount;

/**
 * 运行期数据源账号视图（多源刮削 P3）。
 *
 * <p>由 {@link com.gamelist.service.MediaSourceAccountService} 解密凭据后构造，
 * 明文凭据仅在服务端内部（Provider 请求构造/鉴权）流转，不序列化给前端。
 */
public class SourceAccount {

    private Long id;
    private String source;
    private String label;
    private boolean enabled = true;
    private boolean isDefault;
    private Integer concurrency;
    private Map<String, String> credentials = new LinkedHashMap<>();

    public SourceAccount() {
    }

    /** 从持久化账号行 + 解密后的明文凭据构造运行期视图 */
    public static SourceAccount from(MediaSourceAccount row, Map<String, String> plainCredentials) {
        SourceAccount a = new SourceAccount();
        if (row != null) {
            a.id = row.getId();
            a.source = row.getSource();
            a.label = row.getLabel();
            a.enabled = Boolean.TRUE.equals(row.getEnabled());
            a.isDefault = Boolean.TRUE.equals(row.getIsDefault());
            a.concurrency = row.getConcurrency();
        }
        if (plainCredentials != null) {
            a.credentials.putAll(plainCredentials);
        }
        return a;
    }

    /** 取明文字段（不存在返回 null） */
    public String credential(String key) {
        return credentials != null ? credentials.get(key) : null;
    }

    /** 取明文字段（不存在/空白返回 fallback） */
    public String credential(String key, String fallback) {
        String v = credential(key);
        return v != null && !v.trim().isEmpty() ? v : fallback;
    }

    public boolean hasCredential(String key) {
        String v = credential(key);
        return v != null && !v.trim().isEmpty();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isDefault() {
        return isDefault;
    }

    public void setDefault(boolean isDefault) {
        this.isDefault = isDefault;
    }

    public Integer getConcurrency() {
        return concurrency;
    }

    public void setConcurrency(Integer concurrency) {
        this.concurrency = concurrency;
    }

    public Map<String, String> getCredentials() {
        return credentials;
    }

    public void setCredentials(Map<String, String> credentials) {
        this.credentials = credentials != null ? credentials : new LinkedHashMap<>();
    }
}

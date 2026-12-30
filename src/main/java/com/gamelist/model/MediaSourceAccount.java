package com.gamelist.model;

import java.sql.Timestamp;

/**
 * 数据源账号（media_source_account，多源刮削 P1）。
 *
 * <p>同一源可添加多个账号；credentials 为按字段加密后的 JSON（{@code {username,password}} / {@code {apiKey}}），
 * 明文只在服务端内部按需解密，不直接返回前端。同源至多一个 isDefault=true（服务层保证）且至少有一个默认。
 * concurrency 为可调并发数（TGDB 1–10；SS 为 null → 以服务端 maxThreads 为准）。
 */
public class MediaSourceAccount {

    private Long id;
    /** 源标识：ss / tgdb */
    private String source;
    /** 备注名（同源下唯一） */
    private String label;
    /** 加密后的凭据 JSON（值经 EncryptionUtil 加密；空值存 ""） */
    private String credentials;
    private Boolean enabled;
    private Boolean isDefault;
    /** 可调并发数（null = 由源决定） */
    private Integer concurrency;
    private Integer sortOrder;
    private Timestamp createdAt;
    private Timestamp updatedAt;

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

    public String getCredentials() {
        return credentials;
    }

    public void setCredentials(String credentials) {
        this.credentials = credentials;
    }

    public Boolean getEnabled() {
        return enabled;
    }

    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }

    public Boolean getIsDefault() {
        return isDefault;
    }

    public void setIsDefault(Boolean isDefault) {
        this.isDefault = isDefault;
    }

    public Integer getConcurrency() {
        return concurrency;
    }

    public void setConcurrency(Integer concurrency) {
        this.concurrency = concurrency;
    }

    public Integer getSortOrder() {
        return sortOrder;
    }

    public void setSortOrder(Integer sortOrder) {
        this.sortOrder = sortOrder;
    }

    public Timestamp getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Timestamp createdAt) {
        this.createdAt = createdAt;
    }

    public Timestamp getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Timestamp updatedAt) {
        this.updatedAt = updatedAt;
    }
}

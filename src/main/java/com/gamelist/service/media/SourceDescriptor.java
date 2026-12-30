package com.gamelist.service.media;

import java.util.ArrayList;
import java.util.List;

/**
 * 数据源描述（多源刮削 P3，设计文档 §3.1）。
 *
 * <p>同时驱动：刮削弹窗的「数据源下拉 / 账号凭据表单 / 源专属选项区」，
 * 以及系统设置页的「添加刮削源」凭据表单。新源只需返回自己的描述，前端零改动。
 */
public class SourceDescriptor {

    private String sourceId;
    private String displayName;
    /** i18n 描述 key */
    private String descriptionKey;
    /** 凭据表单 schema */
    private List<FieldSpec> credentialFields = new ArrayList<>();
    /** 刮削选项 schema */
    private List<FieldSpec> options = new ArrayList<>();
    /** 并发是否可由用户在账号上配置（SS=false 服务端定；TGDB=true 1–10） */
    private boolean concurrencyAdjustable;
    private int minConcurrency;
    private int maxConcurrency;
    private int defaultConcurrency;
    /** 是否支持文字信息 */
    private boolean supportsText = true;
    /** 是否支持媒体下载 */
    private boolean supportsMedia = true;

    public SourceDescriptor() {
    }

    public String getSourceId() {
        return sourceId;
    }

    public void setSourceId(String sourceId) {
        this.sourceId = sourceId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public String getDescriptionKey() {
        return descriptionKey;
    }

    public void setDescriptionKey(String descriptionKey) {
        this.descriptionKey = descriptionKey;
    }

    public List<FieldSpec> getCredentialFields() {
        return credentialFields;
    }

    public void setCredentialFields(List<FieldSpec> credentialFields) {
        this.credentialFields = credentialFields != null ? credentialFields : new ArrayList<>();
    }

    public List<FieldSpec> getOptions() {
        return options;
    }

    public void setOptions(List<FieldSpec> options) {
        this.options = options != null ? options : new ArrayList<>();
    }

    public boolean isConcurrencyAdjustable() {
        return concurrencyAdjustable;
    }

    public void setConcurrencyAdjustable(boolean concurrencyAdjustable) {
        this.concurrencyAdjustable = concurrencyAdjustable;
    }

    public int getMinConcurrency() {
        return minConcurrency;
    }

    public void setMinConcurrency(int minConcurrency) {
        this.minConcurrency = minConcurrency;
    }

    public int getMaxConcurrency() {
        return maxConcurrency;
    }

    public void setMaxConcurrency(int maxConcurrency) {
        this.maxConcurrency = maxConcurrency;
    }

    public int getDefaultConcurrency() {
        return defaultConcurrency;
    }

    public void setDefaultConcurrency(int defaultConcurrency) {
        this.defaultConcurrency = defaultConcurrency;
    }

    public boolean isSupportsText() {
        return supportsText;
    }

    public void setSupportsText(boolean supportsText) {
        this.supportsText = supportsText;
    }

    public boolean isSupportsMedia() {
        return supportsMedia;
    }

    public void setSupportsMedia(boolean supportsMedia) {
        this.supportsMedia = supportsMedia;
    }
}

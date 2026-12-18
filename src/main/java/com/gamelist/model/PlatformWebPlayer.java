package com.gamelist.model;

/**
 * 平台网页游戏（EmulatorJS）配置：每个平台最多一条记录。
 */
public class PlatformWebPlayer {
    private Long platformId;
    private Boolean enabled;
    private String core;
    private String biosMode;
    private String biosFiles;
    private String displayMode;
    private String options;
    private String createdAt;
    private String updatedAt;

    public Long getPlatformId() {
        return platformId;
    }

    public void setPlatformId(Long platformId) {
        this.platformId = platformId;
    }

    public Boolean getEnabled() {
        return enabled;
    }

    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }

    public String getCore() {
        return core;
    }

    public void setCore(String core) {
        this.core = core;
    }

    public String getBiosMode() {
        return biosMode;
    }

    public void setBiosMode(String biosMode) {
        this.biosMode = biosMode;
    }

    public String getBiosFiles() {
        return biosFiles;
    }

    public void setBiosFiles(String biosFiles) {
        this.biosFiles = biosFiles;
    }

    public String getDisplayMode() {
        return displayMode;
    }

    public void setDisplayMode(String displayMode) {
        this.displayMode = displayMode;
    }

    public String getOptions() {
        return options;
    }

    public void setOptions(String options) {
        this.options = options;
    }

    public String getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(String createdAt) {
        this.createdAt = createdAt;
    }

    public String getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(String updatedAt) {
        this.updatedAt = updatedAt;
    }
}

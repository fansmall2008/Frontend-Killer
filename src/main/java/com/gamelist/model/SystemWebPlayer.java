package com.gamelist.model;

/**
 * 系统级网页游戏（EmulatorJS）默认设置：每个机种（systemKey）最多一条记录，
 * 字段为空表示使用内置默认（核心 defaultCore、全屏、自动 BIOS、机种默认选项）。
 */
public class SystemWebPlayer {
    private String systemKey;
    private String core;
    private String biosMode;
    private String biosFiles;
    private String displayMode;
    private String options;
    private String createdAt;
    private String updatedAt;

    public String getSystemKey() {
        return systemKey;
    }

    public void setSystemKey(String systemKey) {
        this.systemKey = systemKey;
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

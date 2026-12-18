package com.gamelist.model;

/**
 * 游戏级网页游戏（EmulatorJS）设置：优先级最高，每个游戏最多一条记录，
 * 字段为空表示继承平台设置（平台再继承系统设置）。
 */
public class GameWebPlayer {
    private Long gameId;
    private String core;
    private String biosMode;
    private String biosFiles;
    private String displayMode;
    private String options;
    private String createdAt;
    private String updatedAt;

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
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

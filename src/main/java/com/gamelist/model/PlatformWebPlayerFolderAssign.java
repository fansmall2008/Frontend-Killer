package com.gamelist.model;

/**
 * 游戏模式平台所属目录：每个平台至多一条记录（未归类时无记录）。
 */
public class PlatformWebPlayerFolderAssign {
    private Long platformId;
    private Long folderId;
    private String updatedAt;

    public Long getPlatformId() {
        return platformId;
    }

    public void setPlatformId(Long platformId) {
        this.platformId = platformId;
    }

    public Long getFolderId() {
        return folderId;
    }

    public void setFolderId(Long folderId) {
        this.folderId = folderId;
    }

    public String getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(String updatedAt) {
        this.updatedAt = updatedAt;
    }
}

package com.gamelist.model;

import java.sql.Timestamp;

/**
 * 媒体资产索引（media_asset，刮削重写 P3 / R5、R11、E1）。
 *
 * <p>挂 identity（稳定）而非 game 行：同一物理文件按 (source, file_path) 唯一；
 * identity_id 可空 = 未识别，仅入缓存。source 是一等字段（ss / libretro），不设优先级。
 */
public class MediaAsset {

    private Long id;
    /** 归属身份（可空=未识别，仅入缓存） */
    private Long identityId;
    /** 源标识：ss | libretro */
    private String source;
    /** 媒体类型 nomcourt（如 box-2D） */
    private String mediaType;
    /** 区域（R6 保留概念） */
    private String region;
    /** 缓存库内路径（./data/scraper/games/...） */
    private String filePath;
    private Long fileSize;
    private Timestamp createdAt;
    private Timestamp updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getIdentityId() {
        return identityId;
    }

    public void setIdentityId(Long identityId) {
        this.identityId = identityId;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public String getMediaType() {
        return mediaType;
    }

    public void setMediaType(String mediaType) {
        this.mediaType = mediaType;
    }

    public String getRegion() {
        return region;
    }

    public void setRegion(String region) {
        this.region = region;
    }

    public String getFilePath() {
        return filePath;
    }

    public void setFilePath(String filePath) {
        this.filePath = filePath;
    }

    public Long getFileSize() {
        return fileSize;
    }

    public void setFileSize(Long fileSize) {
        this.fileSize = fileSize;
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

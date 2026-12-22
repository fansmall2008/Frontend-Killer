package com.gamelist.model;

import java.sql.Timestamp;

/**
 * 媒体任务内的游戏级项（media_job_item）。
 *
 * <p>状态：PENDING（待处理）/ RUNNING（处理中）/ DONE（完成）/ PARTIAL（部分成功，失败项可重试）/
 * FAILED（失败）/ SKIPPED（跳过）/ STOPPED（被停止中断）。
 */
public class MediaJobItem {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_RUNNING = "RUNNING";
    public static final String STATUS_DONE = "DONE";
    public static final String STATUS_PARTIAL = "PARTIAL";
    public static final String STATUS_FAILED = "FAILED";
    public static final String STATUS_SKIPPED = "SKIPPED";
    public static final String STATUS_STOPPED = "STOPPED";

    private Long id;
    private Long jobId;
    private Long gameId;
    private Long platformId;
    private String status;
    /** 失败 URL 复用（B4）：JSON 数组 [{mediaType,url,region}] */
    private String failedUrls;
    private String errorMessage;
    private Integer orderIndex;
    private Timestamp createdAt;
    private Timestamp updatedAt;
    /** 联表查询附带：游戏名（非表列） */
    private String gameName;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getJobId() {
        return jobId;
    }

    public void setJobId(Long jobId) {
        this.jobId = jobId;
    }

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }

    public Long getPlatformId() {
        return platformId;
    }

    public void setPlatformId(Long platformId) {
        this.platformId = platformId;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getFailedUrls() {
        return failedUrls;
    }

    public void setFailedUrls(String failedUrls) {
        this.failedUrls = failedUrls;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public Integer getOrderIndex() {
        return orderIndex;
    }

    public void setOrderIndex(Integer orderIndex) {
        this.orderIndex = orderIndex;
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

    public String getGameName() {
        return gameName;
    }

    public void setGameName(String gameName) {
        this.gameName = gameName;
    }
}

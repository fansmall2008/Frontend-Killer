package com.gamelist.model;

import java.sql.Timestamp;

/**
 * 统一媒体任务（media_job，刮削重写 P2）—— 一次用户请求 = 一个 job。
 *
 * <p>三区状态：RUNNING（正在下载，全局唯一）/ PENDING（待下载）/ STOPPED（停止）；
 * 终态：COMPLETED / FAILED（完成后离开三区，进度与历史保留在表）。
 */
public class MediaJob {

    public static final String STATUS_RUNNING = "RUNNING";
    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_STOPPED = "STOPPED";
    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_FAILED = "FAILED";

    private Long id;
    /** 发起源（ss / libretro / future） */
    private String source;
    /** 请求快照（MediaJobParams JSON） */
    private String paramsJson;
    private String status;
    /** 区内排序（拖拽） */
    private Integer sortOrder;
    private Integer totalGames;
    private Integer doneGames;
    private Integer failedGames;
    private String errorMessage;
    private Timestamp createdAt;
    private Timestamp startedAt;
    private Timestamp finishedAt;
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

    public String getParamsJson() {
        return paramsJson;
    }

    public void setParamsJson(String paramsJson) {
        this.paramsJson = paramsJson;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Integer getSortOrder() {
        return sortOrder;
    }

    public void setSortOrder(Integer sortOrder) {
        this.sortOrder = sortOrder;
    }

    public Integer getTotalGames() {
        return totalGames;
    }

    public void setTotalGames(Integer totalGames) {
        this.totalGames = totalGames;
    }

    public Integer getDoneGames() {
        return doneGames;
    }

    public void setDoneGames(Integer doneGames) {
        this.doneGames = doneGames;
    }

    public Integer getFailedGames() {
        return failedGames;
    }

    public void setFailedGames(Integer failedGames) {
        this.failedGames = failedGames;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public Timestamp getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Timestamp createdAt) {
        this.createdAt = createdAt;
    }

    public Timestamp getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(Timestamp startedAt) {
        this.startedAt = startedAt;
    }

    public Timestamp getFinishedAt() {
        return finishedAt;
    }

    public void setFinishedAt(Timestamp finishedAt) {
        this.finishedAt = finishedAt;
    }

    public Timestamp getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Timestamp updatedAt) {
        this.updatedAt = updatedAt;
    }
}

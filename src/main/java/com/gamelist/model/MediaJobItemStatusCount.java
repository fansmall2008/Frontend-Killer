package com.gamelist.model;

/**
 * media_job_item 按 (job_id, status) 聚合计数（联表查询结果载体）。
 */
public class MediaJobItemStatusCount {

    private Long jobId;
    private String status;
    private Long cnt;

    public Long getJobId() {
        return jobId;
    }

    public void setJobId(Long jobId) {
        this.jobId = jobId;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Long getCnt() {
        return cnt;
    }

    public void setCnt(Long cnt) {
        this.cnt = cnt;
    }
}

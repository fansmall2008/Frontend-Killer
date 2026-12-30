package com.gamelist.service.media;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 账号级配额快照（多源刮削 P3/P4，设计文档 §5.1）。
 *
 * <p>每账号一份；SS 来自 ssuser 响应，TGDB 来自每次响应顶层的
 * remaining_monthly_allowance / extra_allowance / allowance_refresh_timer。
 */
public class QuotaSnapshot {

    private String source;
    private Long accountId;
    /** 上限（SS: maxRequestsPerDay；TGDB: 未知可为 null） */
    private Long limit;
    /** 已用（SS: requeststoday；TGDB: 未知可为 null） */
    private Long used;
    /** 剩余（SS: limit-used；TGDB: remaining_monthly_allowance + extra_allowance） */
    private Long remaining;
    /** 周期单位："day" / "month" */
    private String unit;
    /** 每分钟请求上限（SS: maxRequestsPerMin；TGDB: null） */
    private Long perMinuteLimit;
    /** 当前生效并发线程数 */
    private Integer concurrency;
    /** 重置时间点（epoch ms）：TGDB = now + allowance_refresh_timer 秒；SS = 次日 0 点 */
    private Long resetAtEpochMs;
    /** 扩展信息：SS userNiveau/requestsKoToday；TGDB extra_allowance/allowance_refresh_timer */
    private Map<String, Object> extras = new LinkedHashMap<>();
    private Long updatedAtEpochMs;

    public QuotaSnapshot() {
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public Long getAccountId() {
        return accountId;
    }

    public void setAccountId(Long accountId) {
        this.accountId = accountId;
    }

    public Long getLimit() {
        return limit;
    }

    public void setLimit(Long limit) {
        this.limit = limit;
    }

    public Long getUsed() {
        return used;
    }

    public void setUsed(Long used) {
        this.used = used;
    }

    public Long getRemaining() {
        return remaining;
    }

    public void setRemaining(Long remaining) {
        this.remaining = remaining;
    }

    public String getUnit() {
        return unit;
    }

    public void setUnit(String unit) {
        this.unit = unit;
    }

    public Long getPerMinuteLimit() {
        return perMinuteLimit;
    }

    public void setPerMinuteLimit(Long perMinuteLimit) {
        this.perMinuteLimit = perMinuteLimit;
    }

    public Integer getConcurrency() {
        return concurrency;
    }

    public void setConcurrency(Integer concurrency) {
        this.concurrency = concurrency;
    }

    public Long getResetAtEpochMs() {
        return resetAtEpochMs;
    }

    public void setResetAtEpochMs(Long resetAtEpochMs) {
        this.resetAtEpochMs = resetAtEpochMs;
    }

    public Map<String, Object> getExtras() {
        return extras;
    }

    public void setExtras(Map<String, Object> extras) {
        this.extras = extras != null ? extras : new LinkedHashMap<>();
    }

    public Long getUpdatedAtEpochMs() {
        return updatedAtEpochMs;
    }

    public void setUpdatedAtEpochMs(Long updatedAtEpochMs) {
        this.updatedAtEpochMs = updatedAtEpochMs;
    }
}

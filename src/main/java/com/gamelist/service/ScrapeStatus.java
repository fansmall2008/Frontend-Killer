package com.gamelist.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * ScreenScraper 配额状态管理（唯一配额数据源）
 *
 * 职责：
 * 1. 存储从 SS API 响应中提取的配额信息
 * 2. 更新 maxThreads（供统一调度器/配额面板读取）
 */
@Component
public class ScrapeStatus {

    private static final Logger logger = LoggerFactory.getLogger(ScrapeStatus.class);

    // ========== ScreenScraper 配额信息（从 API 响应动态更新） ==========
    private volatile int requestsToday = 0;           // 今日已用请求数
    private volatile int maxRequestsPerDay = 0;       // 每日请求上限
    private volatile int maxRequestsPerMin = 0;       // 每分钟请求上限
    private volatile int maxDownloadSpeed = 0;        // 最大下载速度
    private volatile int requestsKoToday = 0;         // 今日失败请求数
    private volatile String userNiveau = "";          // 用户等级
    private volatile String userContribution = "";    // 贡献等级
    private volatile int maxThreads = 4;              // SS 服务器允许的最大并发线程数

    /**
     * 从 SS API 响应（ssuser 节点）中提取并更新配额信息
     * 每次刮削/查询 API 时调用
     */
    public void updateQuotaFromSsuser(JsonNode ssuserNode) {
        if (ssuserNode == null) return;

        try {
            if (ssuserNode.has("requeststoday")) {
                requestsToday = ssuserNode.get("requeststoday").asInt(0);
            }
            if (ssuserNode.has("maxrequeststoday")) {
                maxRequestsPerDay = ssuserNode.get("maxrequeststoday").asInt(0);
            }
            if (ssuserNode.has("maxrequestpermin")) {
                maxRequestsPerMin = ssuserNode.get("maxrequestpermin").asInt(0);
            }
            if (ssuserNode.has("maxdownloadspeed")) {
                maxDownloadSpeed = ssuserNode.get("maxdownloadspeed").asInt(0);
            }
            if (ssuserNode.has("requestskotoday")) {
                requestsKoToday = ssuserNode.get("requestskotoday").asInt(0);
            }
            if (ssuserNode.has("niveau")) {
                userNiveau = ssuserNode.get("niveau").asText("");
            }
            if (ssuserNode.has("contribution")) {
                userContribution = ssuserNode.get("contribution").asText("");
            }
            if (ssuserNode.has("maxthreads")) {
                int newMaxThreads = ssuserNode.get("maxthreads").asInt(0);
                updateMaxThreads(newMaxThreads);
            }

            logger.debug("配额更新: requestsToday={}/{}, maxThreads={}",
                         requestsToday, maxRequestsPerDay, maxThreads);
        } catch (Exception e) {
            logger.warn("解析 ssuser 配额信息失败: {}", e.getMessage());
        }
    }

    /**
     * 更新 maxThreads
     * maxThreads=0 表示用户被禁止使用 API
     */
    private void updateMaxThreads(int newMaxThreads) {
        if (newMaxThreads < 0) {
            logger.warn("SS 返回负数 maxThreads={}，忽略", newMaxThreads);
            return;
        }

        if (newMaxThreads == 0) {
            logger.warn("SS 返回 maxThreads=0，当前用户状态可能被禁止使用 API");
            maxThreads = 0;
            return;
        }

        if (newMaxThreads != maxThreads) {
            int oldMaxThreads = maxThreads;
            maxThreads = newMaxThreads;
            logger.info("SS maxThreads 变更: {} → {}", oldMaxThreads, newMaxThreads);
        }
    }

    // ========== Getters ==========

    public int getMaxThreads() { return maxThreads; }
    public int getRequestsToday() { return requestsToday; }
    public int getMaxRequestsPerDay() { return maxRequestsPerDay; }
    public int getMaxRequestsPerMin() { return maxRequestsPerMin; }
    public int getMaxDownloadSpeed() { return maxDownloadSpeed; }
    public int getRequestsKoToday() { return requestsKoToday; }
    public String getUserNiveau() { return userNiveau; }
    public String getUserContribution() { return userContribution; }
}

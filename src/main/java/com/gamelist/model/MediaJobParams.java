package com.gamelist.model;

import java.util.List;
import java.util.Map;

/**
 * media_job.params_json 请求快照。
 *
 * <p>统一提交参数：source、游戏范围（platformId / gameIds / filters）、
 * mediaTypes（或 scrapeAllMedia）、overwrite、region、language、
 * fieldsToUpdate / preserveLocalData（文字字段级控制）。
 */
public class MediaJobParams {

    /** 发起源："ss" | "tgdb" | ... */
    private String source;
    /** 绑定数据源账号 ID（缺省 = 该源默认启用账号） */
    private Long accountId;
    /** 源专属选项（由 SourceDescriptor.options schema 驱动；为空时源可从旧字段回退读取） */
    private Map<String, Object> options;
    /** 请求类型：platform | batch | single（缺省按范围自动推导；影响 matched 标记语义） */
    private String type;
    private Long platformId;
    private List<Long> gameIds;
    /** 前端“应用于所有搜索结果”嵌套筛选条件 */
    private Map<String, Object> filters;
    /** 媒体类型列表（MediaType.nomcourt；scrapeAllMedia=true 时忽略） */
    private List<String> mediaTypes;
    private Boolean scrapeAllMedia;
    private Boolean overwrite;
    /** 优先区域（默认 wor） */
    private String region;
    private String language;
    /** 要更新并写入的文字字段（空/null = 全部） */
    private List<String> fieldsToUpdate;
    /** 保留本地已有数据（已有值的字段不被覆盖） */
    private Boolean preserveLocalData;
    /** 是否写文字字段（默认 true；false = 只处理媒体） */
    private Boolean scrapeInfo;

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

    public Map<String, Object> getOptions() {
        return options;
    }

    public void setOptions(Map<String, Object> options) {
        this.options = options;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public Long getPlatformId() {
        return platformId;
    }

    public void setPlatformId(Long platformId) {
        this.platformId = platformId;
    }

    public List<Long> getGameIds() {
        return gameIds;
    }

    public void setGameIds(List<Long> gameIds) {
        this.gameIds = gameIds;
    }

    public Map<String, Object> getFilters() {
        return filters;
    }

    public void setFilters(Map<String, Object> filters) {
        this.filters = filters;
    }

    public List<String> getMediaTypes() {
        return mediaTypes;
    }

    public void setMediaTypes(List<String> mediaTypes) {
        this.mediaTypes = mediaTypes;
    }

    public Boolean getScrapeAllMedia() {
        return scrapeAllMedia;
    }

    public void setScrapeAllMedia(Boolean scrapeAllMedia) {
        this.scrapeAllMedia = scrapeAllMedia;
    }

    public Boolean getOverwrite() {
        return overwrite;
    }

    public void setOverwrite(Boolean overwrite) {
        this.overwrite = overwrite;
    }

    public String getRegion() {
        return region;
    }

    public void setRegion(String region) {
        this.region = region;
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public List<String> getFieldsToUpdate() {
        return fieldsToUpdate;
    }

    public void setFieldsToUpdate(List<String> fieldsToUpdate) {
        this.fieldsToUpdate = fieldsToUpdate;
    }

    public Boolean getPreserveLocalData() {
        return preserveLocalData;
    }

    public void setPreserveLocalData(Boolean preserveLocalData) {
        this.preserveLocalData = preserveLocalData;
    }

    public Boolean getScrapeInfo() {
        return scrapeInfo;
    }

    public void setScrapeInfo(Boolean scrapeInfo) {
        this.scrapeInfo = scrapeInfo;
    }
}

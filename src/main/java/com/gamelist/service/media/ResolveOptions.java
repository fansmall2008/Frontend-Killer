package com.gamelist.service.media;

import java.util.List;

/**
 * 解析清单时的选项快照（来自 media_job.params_json）。
 */
public class ResolveOptions {

    /** 媒体类型列表（MediaType.nomcourt；scrapeAllMedia=true 时忽略） */
    private List<String> mediaTypes;

    /** 是否抓取全部媒体（跳过 mediaTypes 筛选） */
    private boolean scrapeAllMedia;

    /** 优先区域（默认 wor） */
    private String region;

    /** 优先语种（cn/en/jp/...，影响文字字段取值） */
    private String language;

    public ResolveOptions() {
    }

    public ResolveOptions(List<String> mediaTypes, boolean scrapeAllMedia, String region, String language) {
        this.mediaTypes = mediaTypes;
        this.scrapeAllMedia = scrapeAllMedia;
        this.region = region;
        this.language = language;
    }

    public List<String> getMediaTypes() {
        return mediaTypes;
    }

    public void setMediaTypes(List<String> mediaTypes) {
        this.mediaTypes = mediaTypes;
    }

    public boolean isScrapeAllMedia() {
        return scrapeAllMedia;
    }

    public void setScrapeAllMedia(boolean scrapeAllMedia) {
        this.scrapeAllMedia = scrapeAllMedia;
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
}

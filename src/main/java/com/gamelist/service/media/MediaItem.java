package com.gamelist.service.media;

/**
 * 单个待下载媒体项（resolve 产出 / fetch 输入 / failed_urls 持久化单元）。
 */
public class MediaItem {

    /** 媒体类型（MediaType.nomcourt，如 box-2D / wheel / ss） */
    private String mediaType;

    /** 来源区域（wor/us/eu/jp/...） */
    private String region;

    /** 扩展名（不含点，默认 png） */
    private String format;

    /** 下载 URL */
    private String url;

    /** 相对 MEDIA_BASE 的落盘路径（如 {sys}/{ssGameId}/{type}.{ext}） */
    private String relativePath;

    public MediaItem() {
    }

    public MediaItem(String mediaType, String region, String format, String url, String relativePath) {
        this.mediaType = mediaType;
        this.region = region;
        this.format = format;
        this.url = url;
        this.relativePath = relativePath;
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

    public String getFormat() {
        return format;
    }

    public void setFormat(String format) {
        this.format = format;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getRelativePath() {
        return relativePath;
    }

    public void setRelativePath(String relativePath) {
        this.relativePath = relativePath;
    }
}

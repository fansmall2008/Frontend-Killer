package com.gamelist.service.media;

/**
 * 失败 URL 复用（B4）：PARTIAL/FAILED 的 item 保存失败媒体项，
 * 重试时直接据此构造 MediaItem 下载，不再重新查清单。
 * 序列化为 JSON 数组存入 media_job_item.failed_urls。
 */
public class FailedUrl {

    private String mediaType;
    private String region;
    private String format;
    private String url;
    private String relativePath;

    public FailedUrl() {
    }

    public static FailedUrl from(MediaItem item) {
        FailedUrl f = new FailedUrl();
        f.mediaType = item.getMediaType();
        f.region = item.getRegion();
        f.format = item.getFormat();
        f.url = item.getUrl();
        f.relativePath = item.getRelativePath();
        return f;
    }

    public MediaItem toMediaItem() {
        return new MediaItem(mediaType, region, format, url, relativePath);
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

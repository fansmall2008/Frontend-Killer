package com.gamelist.service.media;

import java.util.Collections;
import java.util.List;

/**
 * resolve 结果：查清单（游戏信息 + 媒体项列表）的产出与状态。
 */
public class ResolveResult {

    private boolean found;
    /** 是否经模糊名兜底命中（影响 platform 模式的 matched 标记） */
    private boolean fuzzyHit;
    /** 已刮削且无源 ID 等情形：跳过（记 SKIPPED，不算失败） */
    private boolean skipped;
    /** 命中限额（429/430/431），应停止任务 */
    private boolean rateLimited;
    /** 致命错误（400/401/403/423/426 等），应停止任务 */
    private boolean fatal;
    /** 未找到（404） */
    private boolean notFound;
    private Integer statusCode;
    private String message;

    private ScrapedGameInfo info;
    private String sourceSystemId;
    private boolean manifestStored;
    private List<MediaItem> items = Collections.emptyList();

    public static ResolveResult found(ScrapedGameInfo info, List<MediaItem> items) {
        ResolveResult r = new ResolveResult();
        r.found = true;
        r.info = info;
        r.items = items != null ? items : Collections.emptyList();
        return r;
    }

    public static ResolveResult skipped(String message) {
        ResolveResult r = new ResolveResult();
        r.skipped = true;
        r.message = message;
        return r;
    }

    public static ResolveResult notFound(String message) {
        ResolveResult r = new ResolveResult();
        r.notFound = true;
        r.statusCode = 404;
        r.message = message;
        return r;
    }

    public static ResolveResult rateLimited(Integer statusCode, String message) {
        ResolveResult r = new ResolveResult();
        r.rateLimited = true;
        r.statusCode = statusCode;
        r.message = message;
        return r;
    }

    public static ResolveResult fatal(Integer statusCode, String message) {
        ResolveResult r = new ResolveResult();
        r.fatal = true;
        r.statusCode = statusCode;
        r.message = message;
        return r;
    }

    /** 普通失败（网络异常/未知错误等非限额、非致命错误）：仅本 item 记 FAILED，不停止任务 */
    public static ResolveResult failed(String message) {
        ResolveResult r = new ResolveResult();
        r.message = message;
        return r;
    }

    public boolean isFound() {
        return found;
    }

    public void setFound(boolean found) {
        this.found = found;
    }

    public boolean isFuzzyHit() {
        return fuzzyHit;
    }

    public void setFuzzyHit(boolean fuzzyHit) {
        this.fuzzyHit = fuzzyHit;
    }

    public boolean isSkipped() {
        return skipped;
    }

    public void setSkipped(boolean skipped) {
        this.skipped = skipped;
    }

    public boolean isRateLimited() {
        return rateLimited;
    }

    public void setRateLimited(boolean rateLimited) {
        this.rateLimited = rateLimited;
    }

    public boolean isFatal() {
        return fatal;
    }

    public void setFatal(boolean fatal) {
        this.fatal = fatal;
    }

    public boolean isNotFound() {
        return notFound;
    }

    public void setNotFound(boolean notFound) {
        this.notFound = notFound;
    }

    public Integer getStatusCode() {
        return statusCode;
    }

    public void setStatusCode(Integer statusCode) {
        this.statusCode = statusCode;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public ScrapedGameInfo getInfo() {
        return info;
    }

    public void setInfo(ScrapedGameInfo info) {
        this.info = info;
    }

    public String getSourceSystemId() {
        return sourceSystemId;
    }

    public void setSourceSystemId(String sourceSystemId) {
        this.sourceSystemId = sourceSystemId;
    }

    public boolean isManifestStored() {
        return manifestStored;
    }

    public void setManifestStored(boolean manifestStored) {
        this.manifestStored = manifestStored;
    }

    public List<MediaItem> getItems() {
        return items;
    }

    public void setItems(List<MediaItem> items) {
        this.items = items != null ? items : Collections.emptyList();
    }
}

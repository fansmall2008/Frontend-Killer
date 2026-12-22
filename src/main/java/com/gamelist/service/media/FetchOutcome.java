package com.gamelist.service.media;

import java.nio.file.Path;

/**
 * 单个媒体项的下载结果。
 */
public class FetchOutcome {

    private boolean success;
    /** 文件已存在未下载（R2 跳过），resolvedPath 指向已存在文件 */
    private boolean skipped;
    private boolean rateLimited;
    private boolean fatal;
    private boolean notFound;
    private Integer statusCode;
    private String message;
    /** 实际落盘/关联的文件路径 */
    private Path resolvedPath;

    public static FetchOutcome success(Path path) {
        FetchOutcome o = new FetchOutcome();
        o.success = true;
        o.resolvedPath = path;
        return o;
    }

    public static FetchOutcome skipped(Path existingPath) {
        FetchOutcome o = new FetchOutcome();
        o.skipped = true;
        o.resolvedPath = existingPath;
        o.message = "文件已存在，跳过下载";
        return o;
    }

    public static FetchOutcome rateLimited(Integer statusCode, String message) {
        FetchOutcome o = new FetchOutcome();
        o.rateLimited = true;
        o.statusCode = statusCode;
        o.message = message;
        return o;
    }

    public static FetchOutcome fatal(Integer statusCode, String message) {
        FetchOutcome o = new FetchOutcome();
        o.fatal = true;
        o.statusCode = statusCode;
        o.message = message;
        return o;
    }

    public static FetchOutcome notFound(String message) {
        FetchOutcome o = new FetchOutcome();
        o.notFound = true;
        o.statusCode = 404;
        o.message = message;
        return o;
    }

    public static FetchOutcome failed(String message) {
        FetchOutcome o = new FetchOutcome();
        o.message = message;
        return o;
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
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

    public Path getResolvedPath() {
        return resolvedPath;
    }

    public void setResolvedPath(Path resolvedPath) {
        this.resolvedPath = resolvedPath;
    }
}

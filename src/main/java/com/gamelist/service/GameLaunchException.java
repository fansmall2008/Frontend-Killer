package com.gamelist.service;

import java.util.Map;

/**
 * 游戏模式启动失败异常：带错误码（供前端本地化提示）与建议 HTTP 状态码。
 */
public class GameLaunchException extends RuntimeException {

    private final String code;
    private final int httpStatus;
    private final Map<String, Object> details;

    public GameLaunchException(String code, int httpStatus, String message) {
        this(code, httpStatus, message, null);
    }

    public GameLaunchException(String code, int httpStatus, String message, Map<String, Object> details) {
        super(message);
        this.code = code;
        this.httpStatus = httpStatus;
        this.details = details;
    }

    public String getCode() {
        return code;
    }

    public int getHttpStatus() {
        return httpStatus;
    }

    public Map<String, Object> getDetails() {
        return details;
    }
}

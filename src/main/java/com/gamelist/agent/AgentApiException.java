package com.gamelist.agent;

import java.util.Map;

/**
 * Agent API 业务异常：携带契约错误码（见 {@code docs/agent-api-v1.md} 2.3 错误码表）与 HTTP 状态码。
 * 由 {@link AgentAuthFilter}、{@code AgentApiController}、{@code AgentAdminController} 统一转为 JSON 错误信封。
 */
public class AgentApiException extends RuntimeException {

    private final String code;
    private final int httpStatus;
    private final Map<String, Object> details;

    public AgentApiException(String code, int httpStatus, String message) {
        this(code, httpStatus, message, null);
    }

    public AgentApiException(String code, int httpStatus, String message, Map<String, Object> details) {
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

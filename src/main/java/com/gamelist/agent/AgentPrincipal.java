package com.gamelist.agent;

/**
 * 通过 Bearer Token 鉴权后的调用方身份（设备 + 令牌）。
 * 由 {@link AgentAuthFilter} 解析并放入请求属性 {@link #REQUEST_ATTR}。
 */
public class AgentPrincipal {

    /** 请求属性名：鉴权通过后的 {@link AgentPrincipal} */
    public static final String REQUEST_ATTR = "agent.principal";

    private final long tokenId;
    private final String tokenPrefix;
    private final long deviceId;
    private final String deviceUid;
    private final String deviceName;

    public AgentPrincipal(long tokenId, String tokenPrefix, long deviceId, String deviceUid, String deviceName) {
        this.tokenId = tokenId;
        this.tokenPrefix = tokenPrefix;
        this.deviceId = deviceId;
        this.deviceUid = deviceUid;
        this.deviceName = deviceName;
    }

    public long getTokenId() {
        return tokenId;
    }

    public String getTokenPrefix() {
        return tokenPrefix;
    }

    public long getDeviceId() {
        return deviceId;
    }

    public String getDeviceUid() {
        return deviceUid;
    }

    public String getDeviceName() {
        return deviceName;
    }
}

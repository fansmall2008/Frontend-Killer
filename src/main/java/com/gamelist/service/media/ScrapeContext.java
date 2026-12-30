package com.gamelist.service.media;

import java.util.LinkedHashMap;
import java.util.Map;

import com.gamelist.model.MediaJobParams;

/**
 * item 级刮削上下文（多源刮削 P3，设计文档 §2.2）。
 *
 * <p>同一条固定链路中相邻动作共享本对象（一步多产）：
 * {@link MediaSourceProvider#identify} 写入 sourceGameId / sourceSystemId / payload，
 * {@link MediaSourceProvider#fetchInfo}、{@link MediaSourceProvider#listMedia}、
 * {@link MediaSourceProvider#fetch} 复用。
 *
 * <p>Provider 是单实例 Bean，禁止把 item 级状态放到实例字段，一律走本对象。
 */
public class ScrapeContext {

    /** 任务参数快照 */
    private MediaJobParams params;
    /** 本次绑定账号（含明文凭据，仅在服务端内部使用） */
    private SourceAccount account;
    /** 源专属选项（后续由前端 schema 驱动；缺省为空 map） */
    private Map<String, Object> options = new LinkedHashMap<>();

    // ---- 以下由 ① identify 写入，②③⑤ 复用 ----
    /** 源游戏 ID（SS jeuId / TGDB game id） */
    private String sourceGameId;
    /** 源平台 ID（SS systemeid / TGDB platform id） */
    private String sourceSystemId;
    /** 是否经模糊名/兜底命中（影响 platform 模式 matched 标记） */
    private boolean fuzzyHit;
    /** SS：manifest 已缓存（原 cached 标记） */
    private boolean manifestStored;
    /** 提取到的光盘序列号（SS 写入 discSerial） */
    private String discSerial;
    /** 源私有暂存（SS：jeu JSON 节点；TGDB：详情/图片 JSON） */
    private Map<String, Object> payload = new LinkedHashMap<>();

    public ScrapeContext() {
    }

    public MediaJobParams getParams() {
        return params;
    }

    public void setParams(MediaJobParams params) {
        this.params = params;
    }

    public SourceAccount getAccount() {
        return account;
    }

    public void setAccount(SourceAccount account) {
        this.account = account;
    }

    public Map<String, Object> getOptions() {
        return options;
    }

    public void setOptions(Map<String, Object> options) {
        this.options = options != null ? options : new LinkedHashMap<>();
    }

    /** 取源选项值（不存在返回 null） */
    public Object option(String key) {
        return options != null ? options.get(key) : null;
    }

    public String getSourceGameId() {
        return sourceGameId;
    }

    public void setSourceGameId(String sourceGameId) {
        this.sourceGameId = sourceGameId;
    }

    public String getSourceSystemId() {
        return sourceSystemId;
    }

    public void setSourceSystemId(String sourceSystemId) {
        this.sourceSystemId = sourceSystemId;
    }

    public boolean isFuzzyHit() {
        return fuzzyHit;
    }

    public void setFuzzyHit(boolean fuzzyHit) {
        this.fuzzyHit = fuzzyHit;
    }

    public boolean isManifestStored() {
        return manifestStored;
    }

    public void setManifestStored(boolean manifestStored) {
        this.manifestStored = manifestStored;
    }

    public String getDiscSerial() {
        return discSerial;
    }

    public void setDiscSerial(String discSerial) {
        this.discSerial = discSerial;
    }

    public Map<String, Object> getPayload() {
        return payload;
    }

    public void setPayload(Map<String, Object> payload) {
        this.payload = payload != null ? payload : new LinkedHashMap<>();
    }

    public void putPayload(String key, Object value) {
        if (payload == null) {
            payload = new LinkedHashMap<>();
        }
        payload.put(key, value);
    }

    public Object payloadValue(String key) {
        return payload != null ? payload.get(key) : null;
    }
}

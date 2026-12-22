package com.gamelist.model;

import java.sql.Timestamp;

/**
 * 身份精确键（R11）：key_type = serial | crc32 | stem。
 *
 * UNIQUE(key_type, key_value) 保证「一个标识值只指向一个身份」——
 * 本地匹配必须 100% 精确；名称模糊不做。
 */
public class IdentityKey {

    public static final String TYPE_SERIAL = "serial";
    public static final String TYPE_CRC32 = "crc32";
    public static final String TYPE_STEM = "stem";

    private Long id;
    private Long identityId;

    /** serial | crc32 | stem */
    private String keyType;

    /** 归一化后的键值（crc32 去 0x/前导零/大写；serial 去空白转大写；stem 小写 + 平台锚点前缀） */
    private String keyValue;

    private Timestamp createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getIdentityId() { return identityId; }
    public void setIdentityId(Long identityId) { this.identityId = identityId; }

    public String getKeyType() { return keyType; }
    public void setKeyType(String keyType) { this.keyType = keyType; }

    public String getKeyValue() { return keyValue; }
    public void setKeyValue(String keyValue) { this.keyValue = keyValue; }

    public Timestamp getCreatedAt() { return createdAt; }
    public void setCreatedAt(Timestamp createdAt) { this.createdAt = createdAt; }
}

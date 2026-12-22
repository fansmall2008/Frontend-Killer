package com.gamelist.model;

import java.sql.Timestamp;

/**
 * 身份 × 源侧游戏 ID 挂接（R11）。
 *
 * 例：source='ss', source_game_id='12345', extra='平台绑定的本地系统编号'；
 *     source='libretro', source_game_id='{platform}/{stem}'。
 * UNIQUE(source, source_game_id) 保证源侧 ID 只属于一个身份。
 */
public class IdentitySourceId {

    private Long id;
    private Long identityId;

    /** 源标识：ss | libretro | ... */
    private String source;

    /** 源侧游戏 ID（字符串化，便于多源兼容） */
    private String sourceGameId;

    /** 附加信息（如 ss 的 systemId） */
    private String extra;

    private Timestamp createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getIdentityId() { return identityId; }
    public void setIdentityId(Long identityId) { this.identityId = identityId; }

    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }

    public String getSourceGameId() { return sourceGameId; }
    public void setSourceGameId(String sourceGameId) { this.sourceGameId = sourceGameId; }

    public String getExtra() { return extra; }
    public void setExtra(String extra) { this.extra = extra; }

    public Timestamp getCreatedAt() { return createdAt; }
    public void setCreatedAt(Timestamp createdAt) { this.createdAt = createdAt; }
}

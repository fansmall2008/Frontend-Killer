package com.gamelist.model;

import java.sql.Timestamp;

/**
 * 概念游戏身份（R11）。
 *
 * 稳定标识：同一款游戏在不同平台/来源/重建平台之后都指向同一个 identity，
 * 通过 identity_key（serial/crc32/stem 精确键）与 identity_source_id（源侧游戏 ID）挂接。
 * game 行不存 identity_id——每次按匹配链临查。
 */
public class GameIdentity {

    private Long id;

    /** 概念游戏名（展示用） */
    private String name;

    private Timestamp createdAt;
    private Timestamp updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public Timestamp getCreatedAt() { return createdAt; }
    public void setCreatedAt(Timestamp createdAt) { this.createdAt = createdAt; }

    public Timestamp getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Timestamp updatedAt) { this.updatedAt = updatedAt; }
}

package com.gamelist.model;

import java.sql.Timestamp;

/**
 * 本地 ROM 匹配索引（ss_rom_index）一行。
 *
 * <p>由 game_manifest 中 jeu.roms[] 展开：每条 rom 记录 system_id/crc32/md5/sha1/rom_size/
 * rom_filename/regions/rom_type/rom_flags → ss_game_id，供 identify 在本地完成
 * 「system_id + 哈希 → ss_game_id」匹配（零 SS 请求）。
 */
public class SsRomIndex {

    private Long id;
    /** 所属 ScreenScraper 全局游戏ID（对应 game_manifest.ss_game_id） */
    private Long ssGameId;
    /** ScreenScraper 系统ID（jeu.systeme.id） */
    private Integer systemId;
    /** rom 条目ID（jeu.roms[].id） */
    private Long romId;
    /** 归一化 CRC32（去前导零/大写，与 GameCrcService.normalizeCrc 一致） */
    private String crc32;
    /** MD5（大写） */
    private String md5;
    /** SHA1（大写） */
    private String sha1;
    /** rom 大小（字节） */
    private Long romSize;
    /** rom 文件名（jeu.roms[].romfilename） */
    private String romFilename;
    /** 区域短名列表（逗号分隔，如 us,jp） */
    private String regions;
    /** rom 类型（jeu.roms[].romtype） */
    private String romType;
    /** rom 标记（逗号分隔，如 beta,demo,proto,trad,hack,unl,alt,best） */
    private String romFlags;
    private Timestamp createdAt;

    // ==================== Getter / Setter ====================

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getSsGameId() { return ssGameId; }
    public void setSsGameId(Long ssGameId) { this.ssGameId = ssGameId; }

    public Integer getSystemId() { return systemId; }
    public void setSystemId(Integer systemId) { this.systemId = systemId; }

    public Long getRomId() { return romId; }
    public void setRomId(Long romId) { this.romId = romId; }

    public String getCrc32() { return crc32; }
    public void setCrc32(String crc32) { this.crc32 = crc32; }

    public String getMd5() { return md5; }
    public void setMd5(String md5) { this.md5 = md5; }

    public String getSha1() { return sha1; }
    public void setSha1(String sha1) { this.sha1 = sha1; }

    public Long getRomSize() { return romSize; }
    public void setRomSize(Long romSize) { this.romSize = romSize; }

    public String getRomFilename() { return romFilename; }
    public void setRomFilename(String romFilename) { this.romFilename = romFilename; }

    public String getRegions() { return regions; }
    public void setRegions(String regions) { this.regions = regions; }

    public String getRomType() { return romType; }
    public void setRomType(String romType) { this.romType = romType; }

    public String getRomFlags() { return romFlags; }
    public void setRomFlags(String romFlags) { this.romFlags = romFlags; }

    public Timestamp getCreatedAt() { return createdAt; }
    public void setCreatedAt(Timestamp createdAt) { this.createdAt = createdAt; }
}

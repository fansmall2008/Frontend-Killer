package com.gamelist.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * EmulatorJS 官方系统文档 BIOS 表中的一个条目（照录官方文档，仅 MD5 统一小写）。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class WebPlayerBiosEntry {
    /** 核心识别的规范文件名，也是 data/bios/ 下的落盘文件名 */
    private String file;
    /** 官方文档 Description 列原文（已合并换行） */
    private String desc;
    /** 官方文档 md5sum 列（小写）；官方留空时为 null */
    private String md5;
    /** required | optional | conditional | unspecified */
    private String requirement;
    /** 条件说明（如 Required for Famicom Disk System emulation） */
    private String note;
    /** 仅特定核心支持时记录核心名（如 NES gamegenie.nes 仅 fceumm） */
    private String coreOnly;
    /** PS1 区域 BIOS 对应区域（JP / US / EU） */
    private String region;
    /** Commodore Amiga 文档中的 Amiga Forever 备选文件名（仅作参考信息） */
    private String alias;

    public String getFile() {
        return file;
    }

    public void setFile(String file) {
        this.file = file;
    }

    public String getDesc() {
        return desc;
    }

    public void setDesc(String desc) {
        this.desc = desc;
    }

    public String getMd5() {
        return md5;
    }

    public void setMd5(String md5) {
        this.md5 = md5;
    }

    public String getRequirement() {
        return requirement;
    }

    public void setRequirement(String requirement) {
        this.requirement = requirement;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public String getCoreOnly() {
        return coreOnly;
    }

    public void setCoreOnly(String coreOnly) {
        this.coreOnly = coreOnly;
    }

    public String getRegion() {
        return region;
    }

    public void setRegion(String region) {
        this.region = region;
    }

    public String getAlias() {
        return alias;
    }

    public void setAlias(String alias) {
        this.alias = alias;
    }
}

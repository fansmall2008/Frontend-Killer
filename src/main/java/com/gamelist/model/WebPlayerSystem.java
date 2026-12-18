package com.gamelist.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * EmulatorJS 支持的一个机种（来源：EmulatorJS 官方系统文档种子 webplayer-systems.json）。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class WebPlayerSystem {
    private static final String DOC_BASE =
            "https://github.com/EmulatorJS/emulatorjs.org/blob/main/content/1.docs/8.systems/";

    /** EJS_core 取值，如 psx、segaMD、3ds */
    private String key;
    /** 官方文档标题，如 PlayStation、Sega Mega Drive */
    private String name;
    /** 官方文档源文件名，如 PlayStation.md */
    private String docFile;
    /** 支持的核心列表 */
    private List<String> cores = new ArrayList<>();
    /** 默认核心 */
    private String defaultCore;
    /** 核心备注（如 picodrive 当前损坏、vice_x64 不再维护） */
    private Map<String, String> coreNotes;
    /** 默认核心的补充说明（如 N64 在 iOS 默认 parallel-n64） */
    private String defaultCoreNote;
    /** BIOS 表仅针对特定核心（如 NDS 仅 melonds） */
    private String biosCoreOnly;
    /** 官方文档正文中的补充说明（如 Atari Lynx 文档正文与 BIOS 表冲突） */
    private String docNote;
    /** BIOS 表（无 BIOS 表的机种为空数组） */
    private List<WebPlayerBiosEntry> bios = new ArrayList<>();
    /** 可关联的刮削系统 ID（scraper_system.system_id） */
    private List<Integer> fkSystemIds = new ArrayList<>();
    /** 机种差异化设置 schema（BIOS 分组等），未配置时为 null */
    private WebPlayerSystemSettings settings;
    /** 机种级默认核心选项（如 PS1 开机画面开关），启动时作为基线合并进平台附加选项，平台配置可覆盖 */
    private Map<String, Object> defaultOptions;

    public String getDocUrl() {
        return docFile == null ? null : DOC_BASE + docFile;
    }

    @JsonProperty("hasBiosTable")
    public boolean hasBiosTable() {
        return bios != null && !bios.isEmpty();
    }

    public String getKey() {
        return key;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDocFile() {
        return docFile;
    }

    public void setDocFile(String docFile) {
        this.docFile = docFile;
    }

    public List<String> getCores() {
        return cores;
    }

    public void setCores(List<String> cores) {
        this.cores = cores;
    }

    public String getDefaultCore() {
        return defaultCore;
    }

    public void setDefaultCore(String defaultCore) {
        this.defaultCore = defaultCore;
    }

    public Map<String, String> getCoreNotes() {
        return coreNotes;
    }

    public void setCoreNotes(Map<String, String> coreNotes) {
        this.coreNotes = coreNotes;
    }

    public String getDefaultCoreNote() {
        return defaultCoreNote;
    }

    public void setDefaultCoreNote(String defaultCoreNote) {
        this.defaultCoreNote = defaultCoreNote;
    }

    public String getBiosCoreOnly() {
        return biosCoreOnly;
    }

    public void setBiosCoreOnly(String biosCoreOnly) {
        this.biosCoreOnly = biosCoreOnly;
    }

    public String getDocNote() {
        return docNote;
    }

    public void setDocNote(String docNote) {
        this.docNote = docNote;
    }

    public List<WebPlayerBiosEntry> getBios() {
        return bios;
    }

    public void setBios(List<WebPlayerBiosEntry> bios) {
        this.bios = bios;
    }

    public List<Integer> getFkSystemIds() {
        return fkSystemIds;
    }

    public void setFkSystemIds(List<Integer> fkSystemIds) {
        this.fkSystemIds = fkSystemIds;
    }

    public WebPlayerSystemSettings getSettings() {
        return settings;
    }

    public void setSettings(WebPlayerSystemSettings settings) {
        this.settings = settings;
    }

    public Map<String, Object> getDefaultOptions() {
        return defaultOptions;
    }

    public void setDefaultOptions(Map<String, Object> defaultOptions) {
        this.defaultOptions = defaultOptions;
    }
}

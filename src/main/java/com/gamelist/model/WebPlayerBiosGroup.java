package com.gamelist.model;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 机种 BIOS 选择分组（webplayer-systems.json 的 settings.biosGroups 条目）。
 * type 取值：one（组内互为替代，多选一）/ all（组内全部必需）/ multi（组内可多选，至少选一个）/
 * profile（机型档案组，profiles 声明多个机型及各自的一整套 BIOS 与核心选项映射）。
 * 例：3DO 的 10 个主机型号 BIOS 互为替代，只需选择一个作为启动 BIOS；
 * Sega CD 的 US/EU/JP 三个区域 BIOS 可按需多选（核心按游戏区域加载对应文件）；
 * NDS 按机型（NDS / DSi）选择不同的 BIOS 组合与 melonDS 的 melonds_console_mode 选项。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class WebPlayerBiosGroup {
    /** 分组标识，如 main */
    private String id;
    /** 展示标题 */
    private String title;
    /** one：多选一；all：组内全部；multi：可多选（至少一个）；profile：机型档案组 */
    private String type;
    /** 是否必选：one 组至少一个可用项；all 组全部项可用；multi 组至少一个可用项 */
    private boolean required;
    /** 自动模式（未手动指定）优先采用的代表文件 */
    private String defaultFile;
    /** 补充说明 */
    private String note;
    /** 是否允许用户上传自定义文件（文件名不在 items 中）作为本组选择 */
    private boolean allowCustom;
    /** 允许的自定义文件扩展名（如 .bin）；为空时不限制扩展名 */
    private List<String> customExtensions = new ArrayList<>();
    /** 组内 BIOS 规范文件名（对应机种 bios 表） */
    private List<String> items = new ArrayList<>();
    /** profile 组的默认机型档案 id */
    private String defaultProfile;
    /** profile 组包含的机型档案 */
    private List<WebPlayerBiosProfile> profiles = new ArrayList<>();

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public boolean isRequired() {
        return required;
    }

    public void setRequired(boolean required) {
        this.required = required;
    }

    public String getDefaultFile() {
        return defaultFile;
    }

    public void setDefaultFile(String defaultFile) {
        this.defaultFile = defaultFile;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public boolean isAllowCustom() {
        return allowCustom;
    }

    public void setAllowCustom(boolean allowCustom) {
        this.allowCustom = allowCustom;
    }

    public List<String> getCustomExtensions() {
        return customExtensions;
    }

    public void setCustomExtensions(List<String> customExtensions) {
        this.customExtensions = customExtensions;
    }

    public List<String> getItems() {
        return items;
    }

    public void setItems(List<String> items) {
        this.items = items;
    }

    public String getDefaultProfile() {
        return defaultProfile;
    }

    public void setDefaultProfile(String defaultProfile) {
        this.defaultProfile = defaultProfile;
    }

    public List<WebPlayerBiosProfile> getProfiles() {
        return profiles;
    }

    public void setProfiles(List<WebPlayerBiosProfile> profiles) {
        this.profiles = profiles;
    }
}

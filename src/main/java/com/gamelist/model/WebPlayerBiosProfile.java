package com.gamelist.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 机种 BIOS 机型档案（biosGroups 中 type=profile 的 profiles 条目）。
 * 每个档案描述一种机型所需的一整套 BIOS（items 全部必需，optionalItems 已安装时一并注入）
 * 以及该机型对应的核心选项映射（options，如 melonDS 的 melonds_console_mode=DS/DSi）。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class WebPlayerBiosProfile {
    /** 机型标识，如 nds / dsi */
    private String id;
    /** 展示名称 */
    private String title;
    /** 机型说明 */
    private String note;
    /** 该机型必需的 BIOS 文件（全部需要安装并注入） */
    private List<String> items = new ArrayList<>();
    /** 该机型可选的 BIOS 文件（已安装时一并注入，不强制要求） */
    private List<String> optionalItems = new ArrayList<>();
    /** 选择该机型时写入平台 options 的核心选项映射（如 melonds_console_mode=DSi） */
    private Map<String, String> options = new LinkedHashMap<>();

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

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public List<String> getItems() {
        return items;
    }

    public void setItems(List<String> items) {
        this.items = items;
    }

    public List<String> getOptionalItems() {
        return optionalItems;
    }

    public void setOptionalItems(List<String> optionalItems) {
        this.optionalItems = optionalItems;
    }

    public Map<String, String> getOptions() {
        return options;
    }

    public void setOptions(Map<String, String> options) {
        this.options = options;
    }
}

package com.gamelist.model;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 机种核心选项声明（webplayer-systems.json 的 settings.coreOptions 条目）。
 * 设置页渲染为下拉框，选中的值写入平台 options（EmulatorJS 附加选项）并透传给核心。
 * 例：Sega Saturn 的 yabause_addon_cartridge（none / 1M_ram / 4M_ram），
 * 部分游戏必须插入对应容量的扩展 RAM 卡才能运行。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class WebPlayerCoreOption {
    /** 核心选项键（写入平台 options，如 yabause_addon_cartridge） */
    private String key;
    /** 设置页展示标题 */
    private String title;
    /** 补充说明 */
    private String note;
    /** 未保存该选项时的预选值（应与核心默认值一致；为空时取 choices 第一个） */
    private String defaultValue;
    /** 可选值列表 */
    private List<Choice> choices = new ArrayList<>();
    /** 适用核心列表（机种 cores 的子集；为空表示该机种全部核心适用） */
    private List<String> cores;
    /** 设置页分组标题（多核心机种按核心选项分组展示；为空表示不分组） */
    private String group;

    public String getKey() {
        return key;
    }

    public void setKey(String key) {
        this.key = key;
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

    public String getDefaultValue() {
        return defaultValue;
    }

    public void setDefaultValue(String defaultValue) {
        this.defaultValue = defaultValue;
    }

    public List<Choice> getChoices() {
        return choices;
    }

    public void setChoices(List<Choice> choices) {
        this.choices = choices;
    }

    public List<String> getCores() {
        return cores;
    }

    public void setCores(List<String> cores) {
        this.cores = cores;
    }

    public String getGroup() {
        return group;
    }

    public void setGroup(String group) {
        this.group = group;
    }

    /** 单个可选值：value 写入核心，label 为设置页展示文案 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Choice {
        private String value;
        private String label;

        public String getValue() {
            return value;
        }

        public void setValue(String value) {
            this.value = value;
        }

        public String getLabel() {
            return label;
        }

        public void setLabel(String label) {
            this.label = label;
        }
    }
}

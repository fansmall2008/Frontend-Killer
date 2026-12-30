package com.gamelist.service.media;

import java.util.ArrayList;
import java.util.List;

/**
 * 数据源 schema 字段（多源刮削 P3，设计文档 §3.1）。
 *
 * <p>凭据字段（credentialFields）与刮削选项（options）共用同一结构，
 * 前端通用渲染器据此生成表单（弹窗选项区 + 系统设置凭据弹窗）。
 */
public class FieldSpec {

    public static final String TYPE_TEXT = "text";
    public static final String TYPE_PASSWORD = "password";
    public static final String TYPE_SELECT = "select";
    public static final String TYPE_MULTI_SELECT = "multiSelect";
    public static final String TYPE_CHECKBOX = "checkbox";
    public static final String TYPE_NUMBER = "number";

    /** 字段键（凭据字段对应账号 credentials JSON 的 key） */
    private String key;
    /** i18n 标签 key */
    private String labelKey;
    /** text | password | select | multiSelect | checkbox | number */
    private String type;
    /** 分组标题 key（options 用，如 "文字字段" / "媒体类型" / "基础设置"） */
    private String group;
    /** 默认值 */
    private Object defaultValue;
    /** select / multiSelect 的候选项 */
    private List<Option> choices = new ArrayList<>();
    /** 是否必填 */
    private boolean required;

    public FieldSpec() {
    }

    public FieldSpec(String key, String labelKey, String type) {
        this.key = key;
        this.labelKey = labelKey;
        this.type = type;
    }

    public FieldSpec group(String group) {
        this.group = group;
        return this;
    }

    public FieldSpec defaultValue(Object defaultValue) {
        this.defaultValue = defaultValue;
        return this;
    }

    public FieldSpec required(boolean required) {
        this.required = required;
        return this;
    }

    public FieldSpec choices(List<Option> choices) {
        this.choices = choices != null ? choices : new ArrayList<>();
        return this;
    }

    public FieldSpec option(String value, String labelKey) {
        this.choices.add(new Option(value, labelKey));
        return this;
    }

    public String getKey() {
        return key;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public String getLabelKey() {
        return labelKey;
    }

    public void setLabelKey(String labelKey) {
        this.labelKey = labelKey;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getGroup() {
        return group;
    }

    public void setGroup(String group) {
        this.group = group;
    }

    public Object getDefaultValue() {
        return defaultValue;
    }

    public void setDefaultValue(Object defaultValue) {
        this.defaultValue = defaultValue;
    }

    public List<Option> getChoices() {
        return choices;
    }

    public void setChoices(List<Option> choices) {
        this.choices = choices != null ? choices : new ArrayList<>();
    }

    public boolean isRequired() {
        return required;
    }

    public void setRequired(boolean required) {
        this.required = required;
    }

    /** 候选项：value 为提交值，labelKey 为 i18n key（可为空，前端回退显示 value） */
    public static class Option {

        private String value;
        private String labelKey;

        public Option() {
        }

        public Option(String value, String labelKey) {
            this.value = value;
            this.labelKey = labelKey;
        }

        public String getValue() {
            return value;
        }

        public void setValue(String value) {
            this.value = value;
        }

        public String getLabelKey() {
            return labelKey;
        }

        public void setLabelKey(String labelKey) {
            this.labelKey = labelKey;
        }
    }
}

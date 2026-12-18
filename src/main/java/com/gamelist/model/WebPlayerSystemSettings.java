package com.gamelist.model;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 机种差异化设置 schema（webplayer-systems.json 的 settings 节点）。
 * 未配置 settings 的机种沿用通用 BIOS 设置表单；配置了 biosGroups 的机种由前端按分组渲染选择页。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class WebPlayerSystemSettings {
    /** BIOS 选择分组 */
    private List<WebPlayerBiosGroup> biosGroups = new ArrayList<>();
    /** 核心选项设置项（设置页下拉框，选中值写入平台 options） */
    private List<WebPlayerCoreOption> coreOptions = new ArrayList<>();

    public boolean hasBiosGroups() {
        return biosGroups != null && !biosGroups.isEmpty();
    }

    public boolean hasCoreOptions() {
        return coreOptions != null && !coreOptions.isEmpty();
    }

    public List<WebPlayerBiosGroup> getBiosGroups() {
        return biosGroups;
    }

    public void setBiosGroups(List<WebPlayerBiosGroup> biosGroups) {
        this.biosGroups = biosGroups;
    }

    public List<WebPlayerCoreOption> getCoreOptions() {
        return coreOptions;
    }

    public void setCoreOptions(List<WebPlayerCoreOption> coreOptions) {
        this.coreOptions = coreOptions;
    }
}

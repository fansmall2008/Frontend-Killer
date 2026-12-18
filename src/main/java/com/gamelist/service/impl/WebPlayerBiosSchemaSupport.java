package com.gamelist.service.impl;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.gamelist.model.WebPlayerBiosGroup;
import com.gamelist.model.WebPlayerBiosProfile;
import com.gamelist.model.WebPlayerSystem;
import com.gamelist.model.WebPlayerSystemSettings;

/**
 * 机种 settings.biosGroups schema 的通用解析与校验：
 *   one 组：组内互为替代，多选一（required 时至少选一个可用项）
 *   all 组：组内全部必需（required 时全部选中且可用）
 *   multi 组：组内可多选，至少选一个可用项（如 Sega CD 的多区域 BIOS，安装多个时全部注入）
 *   profile 组：机型档案组，按平台 options 匹配决定当前机型（如 NDS / DSi），
 *              每个机型含必选 items、可选 optionalItems 与核心选项映射 options；
 *              只注入当前机型的 BIOS 并透传该机型核心选项
 * 可用性同时考虑机种级 biosCoreOnly、条目级 coreOnly 与文件是否已安装（satisfied）。
 */
final class WebPlayerBiosSchemaSupport {

    private WebPlayerBiosSchemaSupport() {
    }

    /** 机种级 biosCoreOnly 是否适用于当前核心（如 NDS BIOS 仅 melonds 使用，desmume 无需 BIOS） */
    static boolean isBiosApplicableToCore(WebPlayerSystem system, String effectiveCore) {
        if (system == null) {
            return false;
        }
        String systemCoreOnly = system.getBiosCoreOnly();
        return systemCoreOnly == null || systemCoreOnly.equalsIgnoreCase(effectiveCore);
    }

    static boolean isProfileGroup(WebPlayerBiosGroup group) {
        return group != null && "profile".equalsIgnoreCase(group.getType());
    }

    /** 机型档案的全部条目（必选 + 可选） */
    static List<String> profileAllItems(WebPlayerBiosProfile profile) {
        List<String> all = new ArrayList<>();
        if (profile == null) {
            return all;
        }
        appendUnique(all, profile.getItems());
        appendUnique(all, profile.getOptionalItems());
        return all;
    }

    /** 分组涉及的任一机型档案中的全部 BIOS 文件（用于错误提示 / 上传校验） */
    static List<String> allGroupItems(WebPlayerBiosGroup group) {
        List<String> all = new ArrayList<>();
        if (group == null) {
            return all;
        }
        if (isProfileGroup(group)) {
            if (group.getProfiles() != null) {
                for (WebPlayerBiosProfile profile : group.getProfiles()) {
                    appendUnique(all, profileAllItems(profile));
                }
            }
            return all;
        }
        appendUnique(all, group.getItems());
        return all;
    }

    /** 当前生效机型档案：优先匹配平台 options 中机型声明的选项，其次 defaultProfile，最后第一个机型 */
    static WebPlayerBiosProfile resolveActiveProfile(WebPlayerBiosGroup group, Map<String, Object> options) {
        if (group == null || group.getProfiles() == null || group.getProfiles().isEmpty()) {
            return null;
        }
        if (options != null) {
            for (WebPlayerBiosProfile profile : group.getProfiles()) {
                if (profile == null || profile.getOptions() == null || profile.getOptions().isEmpty()) {
                    continue;
                }
                boolean match = true;
                for (Map.Entry<String, String> required : profile.getOptions().entrySet()) {
                    if (required.getKey() == null) {
                        continue;
                    }
                    Object actual = options.get(required.getKey());
                    if (actual == null || !String.valueOf(actual).equals(String.valueOf(required.getValue()))) {
                        match = false;
                        break;
                    }
                }
                if (match) {
                    return profile;
                }
            }
        }
        String defaultProfile = group.getDefaultProfile();
        if (defaultProfile != null) {
            for (WebPlayerBiosProfile profile : group.getProfiles()) {
                if (profile != null && defaultProfile.equals(profile.getId())) {
                    return profile;
                }
            }
        }
        for (WebPlayerBiosProfile profile : group.getProfiles()) {
            if (profile != null) {
                return profile;
            }
        }
        return null;
    }

    /** 分组当前机型的必选条目（profile 组取当前机型 items，其它组取组内 items） */
    static List<String> activeActionItems(WebPlayerBiosGroup group, Map<String, Object> options) {
        List<String> result = new ArrayList<>();
        if (group == null) {
            return result;
        }
        if (isProfileGroup(group)) {
            WebPlayerBiosProfile profile = resolveActiveProfile(group, options);
            if (profile != null && profile.getItems() != null) {
                result.addAll(profile.getItems());
            }
            return result;
        }
        if (group.getItems() != null) {
            result.addAll(group.getItems());
        }
        return result;
    }

    static Map<String, Map<String, Object>> entriesByFile(Map<String, Object> biosStatus) {
        Map<String, Map<String, Object>> map = new LinkedHashMap<>();
        if (biosStatus == null) {
            return map;
        }
        Object entries = biosStatus.get("entries");
        if (!(entries instanceof List)) {
            return map;
        }
        for (Object row : (List<?>) entries) {
            if (!(row instanceof Map)) {
                continue;
            }
            Map<?, ?> entry = (Map<?, ?>) row;
            Object file = entry.get("file");
            if (file == null) {
                continue;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> typed = (Map<String, Object>) entry;
            map.put(String.valueOf(file), typed);
        }
        return map;
    }

    static boolean isAvailable(WebPlayerSystem system, Map<String, Map<String, Object>> entries,
            String file, String effectiveCore) {
        if (system == null || file == null || entries == null) {
            return false;
        }
        if (!isBiosApplicableToCore(system, effectiveCore)) {
            return false;
        }
        Map<String, Object> entry = entries.get(file);
        if (entry == null) {
            return false;
        }
        Object coreOnly = entry.get("coreOnly");
        if (coreOnly != null && !String.valueOf(coreOnly).equalsIgnoreCase(effectiveCore)) {
            return false;
        }
        return Boolean.TRUE.equals(entry.get("satisfied"));
    }

    /**
     * 自动模式（未手动指定）时按 schema 生成实际注入模拟器的 BIOS 文件：
     * all / multi 组取全部可用项；one 组优先 defaultFile，其次按 items 顺序取第一个可用项；可选组没有可用项则不选；
     * profile 组取当前机型（按 options 匹配）的必选与可选条目中全部可用项。
     */
    static List<String> resolveAutoSelection(WebPlayerSystem system, Map<String, Map<String, Object>> entries,
            String effectiveCore, Map<String, Object> options) {
        List<String> selected = new ArrayList<>();
        WebPlayerSystemSettings settings = system == null ? null : system.getSettings();
        if (settings == null || !settings.hasBiosGroups()) {
            return selected;
        }
        for (WebPlayerBiosGroup group : settings.getBiosGroups()) {
            if (group == null) {
                continue;
            }
            if (isProfileGroup(group)) {
                WebPlayerBiosProfile profile = resolveActiveProfile(group, options);
                if (profile == null) {
                    continue;
                }
                for (String item : profileAllItems(profile)) {
                    if (isAvailable(system, entries, item, effectiveCore)) {
                        appendUnique(selected, Collections.singletonList(item));
                    }
                }
                continue;
            }
            if (group.getItems() == null || group.getItems().isEmpty()) {
                continue;
            }
            appendUnique(selected, resolveGroupAuto(group, system, entries, effectiveCore));
        }
        return selected;
    }

    static List<String> resolveGroupAuto(WebPlayerBiosGroup group, WebPlayerSystem system,
            Map<String, Map<String, Object>> entries, String effectiveCore) {
        List<String> picked = new ArrayList<>();
        if ("all".equalsIgnoreCase(group.getType()) || "multi".equalsIgnoreCase(group.getType())) {
            for (String item : group.getItems()) {
                if (isAvailable(system, entries, item, effectiveCore) && !picked.contains(item)) {
                    picked.add(item);
                }
            }
            return picked;
        }
        String defaultFile = group.getDefaultFile();
        if (defaultFile != null && group.getItems().contains(defaultFile)
                && isAvailable(system, entries, defaultFile, effectiveCore)) {
            picked.add(defaultFile);
            return picked;
        }
        for (String item : group.getItems()) {
            if (isAvailable(system, entries, item, effectiveCore)) {
                picked.add(item);
                break;
            }
        }
        if (picked.isEmpty() && group.isAllowCustom() && entries != null) {
            // 无官方条目可用时，回退到该组允许扩展名的已安装自定义文件（按文件名排序取第一个）
            List<String> customs = new ArrayList<>();
            for (Map.Entry<String, Map<String, Object>> row : entries.entrySet()) {
                Map<String, Object> entry = row.getValue();
                if (entry == null || !Boolean.TRUE.equals(entry.get("custom"))) {
                    continue;
                }
                if (!isCustomExtensionAllowed(group, row.getKey())) {
                    continue;
                }
                if (isAvailable(system, entries, row.getKey(), effectiveCore)) {
                    customs.add(row.getKey());
                }
            }
            if (!customs.isEmpty()) {
                Collections.sort(customs, String.CASE_INSENSITIVE_ORDER);
                picked.add(customs.get(0));
            }
        }
        return picked;
    }

    /**
     * 返回未满足的必选分组：one / multi 组至少有一个已安装且被选中的项；all 组所有项都被选中且已安装；
     * profile 组要求当前机型的全部必选 items 都被选中且已安装（optionalItems 不强制）。
     */
    static List<WebPlayerBiosGroup> findUnsatisfiedRequiredGroups(WebPlayerSystem system,
            Collection<String> selectedFiles, Map<String, Map<String, Object>> entries, String effectiveCore,
            Map<String, Object> options) {
        List<WebPlayerBiosGroup> missing = new ArrayList<>();
        WebPlayerSystemSettings settings = system == null ? null : system.getSettings();
        if (settings == null || !settings.hasBiosGroups()) {
            return missing;
        }
        Collection<String> selected = selectedFiles == null ? new ArrayList<>() : selectedFiles;
        for (WebPlayerBiosGroup group : settings.getBiosGroups()) {
            if (group == null || !group.isRequired()) {
                continue;
            }
            if (isProfileGroup(group)) {
                WebPlayerBiosProfile profile = resolveActiveProfile(group, options);
                if (profile == null || profile.getItems() == null || profile.getItems().isEmpty()) {
                    continue;
                }
                boolean ok = true;
                for (String item : profile.getItems()) {
                    if (!selected.contains(item) || !isAvailable(system, entries, item, effectiveCore)) {
                        ok = false;
                        break;
                    }
                }
                if (!ok) {
                    missing.add(group);
                }
                continue;
            }
            if (group.getItems() == null || group.getItems().isEmpty()) {
                continue;
            }
            if ("all".equalsIgnoreCase(group.getType())) {
                boolean ok = true;
                for (String item : group.getItems()) {
                    if (!selected.contains(item) || !isAvailable(system, entries, item, effectiveCore)) {
                        ok = false;
                        break;
                    }
                }
                if (!ok) {
                    missing.add(group);
                }
            } else {
                boolean ok = false;
                for (String item : group.getItems()) {
                    if (selected.contains(item) && isAvailable(system, entries, item, effectiveCore)) {
                        ok = true;
                        break;
                    }
                }
                if (!ok && group.isAllowCustom() && entries != null) {
                    for (String file : selected) {
                        if (group.getItems().contains(file)) {
                            continue;
                        }
                        Map<String, Object> entry = entries.get(file);
                        if (entry == null || !Boolean.TRUE.equals(entry.get("custom")))
                            continue;
                        if (!isCustomExtensionAllowed(group, file)) {
                            continue;
                        }
                        if (isAvailable(system, entries, file, effectiveCore)) {
                            ok = true;
                            break;
                        }
                    }
                }
                if (!ok) {
                    missing.add(group);
                }
            }
        }
        return missing;
    }

    /** 当前机型/分组缺失的必选文件（profile 组返回缺失的具体文件，其它组返回组内 items） */
    static List<String> missingRequiredItems(WebPlayerBiosGroup group, Collection<String> selectedFiles,
            WebPlayerSystem system, Map<String, Map<String, Object>> entries, String effectiveCore,
            Map<String, Object> options) {
        List<String> missing = new ArrayList<>();
        if (group == null) {
            return missing;
        }
        Collection<String> selected = selectedFiles == null ? Collections.emptyList() : selectedFiles;
        if (isProfileGroup(group)) {
            WebPlayerBiosProfile profile = resolveActiveProfile(group, options);
            if (profile != null && profile.getItems() != null) {
                for (String item : profile.getItems()) {
                    if (!selected.contains(item) || !isAvailable(system, entries, item, effectiveCore)) {
                        missing.add(item);
                    }
                }
            }
            return missing;
        }
        if (group.getItems() != null) {
            missing.addAll(group.getItems());
        }
        return missing;
    }

    /** 过滤出可用（已安装且满足核心限定）的文件，用于手动选择后再次校验 */
    static List<String> filterAvailable(WebPlayerSystem system, Collection<String> files,
            Map<String, Map<String, Object>> entries, String effectiveCore) {
        List<String> result = new ArrayList<>();
        if (files == null) {
            return result;
        }
        for (String file : files) {
            if (isAvailable(system, entries, file, effectiveCore) && !result.contains(file)) {
                result.add(file);
            }
        }
        return result;
    }

    private static void appendUnique(List<String> target, List<String> values) {
        for (String value : values) {
            if (value != null && !target.contains(value)) {
                target.add(value);
            }
        }
    }

    /** 规范化分组允许的自定义扩展名（小写、带前导点、去重） */
    static List<String> normalizedCustomExtensions(WebPlayerBiosGroup group) {
        List<String> result = new ArrayList<>();
        if (group == null || group.getCustomExtensions() == null) {
            return result;
        }
        for (String raw : group.getCustomExtensions()) {
            if (raw == null || raw.trim().isEmpty()) {
                continue;
            }
            String ext = Normalizer.normalize(raw.trim(), Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
            if (!ext.startsWith(".")) {
                ext = "." + ext;
            }
            if (!result.contains(ext)) {
                result.add(ext);
            }
        }
        return result;
    }

    /** 文件名扩展名是否在分组允许的自定义扩展名内；未配置扩展名时不限制 */
    static boolean isCustomExtensionAllowed(WebPlayerBiosGroup group, String fileName) {
        List<String> exts = normalizedCustomExtensions(group);
        if (exts.isEmpty()) {
            return true;
        }
        if (fileName == null) {
            return false;
        }
        String base = fileName.replace('\\', '/');
        int slash = base.lastIndexOf('/');
        if (slash >= 0) {
            base = base.substring(slash + 1);
        }
        int dot = base.lastIndexOf('.');
        if (dot <= 0 || dot == base.length() - 1) {
            return false;
        }
        String ext = Normalizer.normalize(base.substring(dot), Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        return exts.contains(ext);
    }
}

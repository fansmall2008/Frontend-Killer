package com.gamelist.service.impl;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gamelist.model.WebPlayerBiosEntry;
import com.gamelist.model.WebPlayerSystem;
import com.gamelist.service.WebPlayerCatalogService;

@Service
public class WebPlayerCatalogServiceImpl implements WebPlayerCatalogService {

    private static final Logger logger = LoggerFactory.getLogger(WebPlayerCatalogServiceImpl.class);
    private static final String SEED_PATH = "data/webplayer-systems.json";

    private final ObjectMapper objectMapper = new ObjectMapper();

    private volatile Catalog catalog;

    @Override
    public List<WebPlayerSystem> getSystems() {
        return catalog().systems;
    }

    @Override
    public WebPlayerSystem findByKey(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        return catalog().byKey.get(key.trim().toLowerCase(Locale.ROOT));
    }

    @Override
    public WebPlayerSystem findByFkSystemId(Integer fkSystemId) {
        if (fkSystemId == null) {
            return null;
        }
        return catalog().byFkSystemId.get(fkSystemId);
    }

    @Override
    public WebPlayerSystem resolveCoreSystem(WebPlayerSystem system, String core) {
        if (system == null || core == null || !"arcade".equalsIgnoreCase(system.getKey())) {
            return system;
        }
        WebPlayerSystem mame = findByKey("mame");
        if (mame != null && mame.getCores() != null && mame.getCores().contains(core)) {
            return mame;
        }
        return system;
    }

    @Override
    public Map<String, Object> getMeta() {
        return catalog().meta;
    }

    private Catalog catalog() {
        Catalog current = catalog;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (catalog == null) {
                catalog = loadCatalog();
            }
            return catalog;
        }
    }

    private Catalog loadCatalog() {
        ClassPathResource resource = new ClassPathResource(SEED_PATH);
        if (!resource.exists()) {
            logger.error("EmulatorJS 机种种子不存在: {}", SEED_PATH);
            return Catalog.empty();
        }
        try (InputStream in = resource.getInputStream()) {
            JsonNode root = objectMapper.readTree(in);
            expandCoreOptionPresets(root);
            List<WebPlayerSystem> systems = objectMapper.convertValue(
                    root.get("systems"), new TypeReference<List<WebPlayerSystem>>() { });

            Map<String, WebPlayerSystem> byKey = new LinkedHashMap<>();
            Map<Integer, WebPlayerSystem> byFkSystemId = new HashMap<>();
            List<WebPlayerSystem> normalized = new ArrayList<>();

            for (WebPlayerSystem system : systems) {
                if (system == null || system.getKey() == null || system.getKey().isBlank()) {
                    continue;
                }
                if (system.getBios() == null) {
                    system.setBios(new ArrayList<>());
                }
                for (WebPlayerBiosEntry entry : system.getBios()) {
                    if (entry != null && entry.getMd5() != null) {
                        entry.setMd5(entry.getMd5().trim().toLowerCase(Locale.ROOT));
                    }
                }
                if (system.getCores() == null) {
                    system.setCores(new ArrayList<>());
                }
                if (system.getFkSystemIds() == null) {
                    system.setFkSystemIds(new ArrayList<>());
                }
                normalized.add(system);
                byKey.put(system.getKey().toLowerCase(Locale.ROOT), system);
                for (Integer fkId : system.getFkSystemIds()) {
                    if (fkId == null) {
                        continue;
                    }
                    WebPlayerSystem exists = byFkSystemId.putIfAbsent(fkId, system);
                    if (exists != null && !exists.getKey().equalsIgnoreCase(system.getKey())) {
                        logger.warn("刮削系统 ID {} 被多个 EmulatorJS 机种映射: {}, {}（保留前者）",
                                fkId, exists.getKey(), system.getKey());
                    }
                }
            }

            Map<String, Object> meta = new LinkedHashMap<>();
            putIfPresent(meta, "source", root.get("source"));
            putIfPresent(meta, "sourceUrl", root.get("sourceUrl"));
            putIfPresent(meta, "sourceRepo", root.get("sourceRepo"));
            putIfPresent(meta, "snapshotDate", root.get("snapshotDate"));
            if (root.has("notes") && root.get("notes").isArray()) {
                List<String> notes = new ArrayList<>();
                for (JsonNode note : root.get("notes")) {
                    notes.add(note.asText());
                }
                meta.put("notes", notes);
            }

            int withBios = 0;
            for (WebPlayerSystem system : normalized) {
                if (system.hasBiosTable()) {
                    withBios++;
                }
            }
            logger.info("EmulatorJS 机种种子加载完成: 共 {} 个机种（有 BIOS 表 {}，无 BIOS 表 {}）",
                    normalized.size(), withBios, normalized.size() - withBios);
            return new Catalog(normalized, byKey, byFkSystemId, meta);
        } catch (Exception e) {
            logger.error("读取 EmulatorJS 机种种子失败: {}", e.getMessage(), e);
            return Catalog.empty();
        }
    }

    /**
     * 展开顶层 coreOptionPresets：机种 settings.coreOptions 数组中的字符串元素视为预设名，
     * 展开为该预设 options 的副本（option 未自带 cores/group 时继承预设的 cores/group），
     * 数组中的对象元素保持原样；引用不存在的预设仅告警并跳过。
     */
    private void expandCoreOptionPresets(JsonNode root) {
        JsonNode systemsNode = root.get("systems");
        if (systemsNode == null || !systemsNode.isArray()) {
            return;
        }
        JsonNode presetsNode = root.get("coreOptionPresets");
        for (JsonNode systemNode : systemsNode) {
            if (!(systemNode instanceof ObjectNode)) {
                continue;
            }
            ObjectNode systemObj = (ObjectNode) systemNode;
            JsonNode settingsNode = systemObj.get("settings");
            if (!(settingsNode instanceof ObjectNode)) {
                continue;
            }
            ObjectNode settingsObj = (ObjectNode) settingsNode;
            JsonNode optionsNode = settingsObj.get("coreOptions");
            if (!(optionsNode instanceof ArrayNode)) {
                continue;
            }
            ArrayNode expanded = objectMapper.createArrayNode();
            for (JsonNode item : optionsNode) {
                if (item == null || item.isNull()) {
                    continue;
                }
                if (item.isTextual()) {
                    String presetName = item.asText();
                    JsonNode preset = presetsNode == null ? null : presetsNode.get(presetName);
                    if (preset == null || !preset.isObject()) {
                        logger.warn("机种 {} 的 settings.coreOptions 引用了不存在的 coreOptionPresets 预设: {}",
                                systemObj.path("key").asText(), presetName);
                        continue;
                    }
                    JsonNode presetOptions = preset.get("options");
                    if (presetOptions == null || !presetOptions.isArray()) {
                        continue;
                    }
                    for (JsonNode presetOption : presetOptions) {
                        if (!(presetOption instanceof ObjectNode)) {
                            continue;
                        }
                        ObjectNode copy = ((ObjectNode) presetOption).deepCopy();
                        if (!copy.hasNonNull("cores") && preset.get("cores") != null && preset.get("cores").isArray()) {
                            copy.set("cores", preset.get("cores").deepCopy());
                        }
                        if (!copy.hasNonNull("group") && preset.hasNonNull("group")) {
                            copy.set("group", preset.get("group").deepCopy());
                        }
                        expanded.add(copy);
                    }
                } else if (item instanceof ObjectNode) {
                    expanded.add(item.deepCopy());
                }
            }
            settingsObj.set("coreOptions", expanded);
        }
    }

    private void putIfPresent(Map<String, Object> target, String key, JsonNode value) {
        if (value != null && !value.isNull()) {
            target.put(key, value.asText());
        }
    }

    private static final class Catalog {
        private final List<WebPlayerSystem> systems;
        private final Map<String, WebPlayerSystem> byKey;
        private final Map<Integer, WebPlayerSystem> byFkSystemId;
        private final Map<String, Object> meta;

        private Catalog(List<WebPlayerSystem> systems, Map<String, WebPlayerSystem> byKey,
                Map<Integer, WebPlayerSystem> byFkSystemId, Map<String, Object> meta) {
            this.systems = Collections.unmodifiableList(systems);
            this.byKey = byKey;
            this.byFkSystemId = byFkSystemId;
            this.meta = meta;
        }

        private static Catalog empty() {
            return new Catalog(new ArrayList<>(), new HashMap<>(), new HashMap<>(), new LinkedHashMap<>());
        }
    }
}

package com.gamelist.service;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gamelist.mapper.GameManifestMapper;
import com.gamelist.mapper.SsRomIndexMapper;
import com.gamelist.model.GameManifest;
import com.gamelist.model.SsRomIndex;

/**
 * 本地 ROM 匹配索引（ss_rom_index）服务：把 game_manifest 的 roms[] 展开为可查询索引，
 * 并在 identify 阶段完成「system_id + crc32/md5 → ss_game_id」本地匹配（零 SS 请求）。
 *
 * <ul>
 *   <li>写入：{@link #indexManifest}（重建某 SS 游戏的索引行）/ {@link #ensureIndexed}（无行才建）；</li>
 *   <li>回填/重建：{@link #rebuildAll} 从全部本地 manifest 零请求重建（启动回填、手动重建按钮）；</li>
 *   <li>匹配：{@link #resolveLocal} 查索引并做多候选消歧（文件大小 → 文件名 → 区域）。</li>
 * </ul>
 *
 * 注意：本类只依赖 GameManifestMapper（读原始 manifest 行），不依赖 GameManifestService，避免循环依赖。
 */
@Service
public class SsRomIndexService {

    private static final Logger logger = LoggerFactory.getLogger(SsRomIndexService.class);

    /** rom 标记字段（值为 1/true 时记入 rom_flags） */
    private static final String[] ROM_FLAG_FIELDS = {
            "beta", "demo", "proto", "trad", "hack", "unl", "alt", "best"
    };

    @Autowired
    private SsRomIndexMapper ssRomIndexMapper;

    @Autowired
    private GameManifestMapper gameManifestMapper;

    private final ObjectMapper objectMapper = new ObjectMapper();

    // ==================== 写入 / 重建 ====================

    /**
     * 确保某 SS 游戏的索引存在：已有索引行直接跳过，否则从 jeu 展开写入。
     * 任何异常只告警，不影响调用方（manifest 缓存）主流程。
     */
    public void ensureIndexed(Long ssGameId, JsonNode jeu, Integer fallbackSystemId) {
        if (ssGameId == null || jeu == null || !jeu.isObject()) {
            return;
        }
        try {
            if (ssRomIndexMapper.countBySsGameId(ssGameId) > 0) {
                return;
            }
            indexManifest(ssGameId, jeu, fallbackSystemId);
        } catch (Exception e) {
            logger.warn("SS ROM 索引写入失败(忽略): ssGameId={}, err={}", ssGameId, e.getMessage());
        }
    }

    /**
     * 重建某 SS 游戏的索引行（先删后批量插入），返回写入行数。
     * 从 jeu.systeme.id → fallbackSystemId 解析系统ID；roms 兼容数组/对象两种形态。
     */
    @Transactional
    public int indexManifest(Long ssGameId, JsonNode jeu, Integer fallbackSystemId) {
        if (ssGameId == null || jeu == null || !jeu.isObject()) {
            return 0;
        }
        ssRomIndexMapper.deleteBySsGameId(ssGameId);
        Integer defaultSystemId = resolveJeuSystemId(jeu, fallbackSystemId);
        List<JsonNode> roms = collectRomEntries(jeu.get("roms"));
        if (roms.isEmpty()) {
            return 0;
        }
        List<SsRomIndex> rows = new ArrayList<>();
        for (JsonNode rom : roms) {
            String crc = GameCrcService.normalizeCrc(text(rom, "romcrc"));
            String md5 = normalizeHash(text(rom, "rommd5"), 40);
            String sha1 = normalizeHash(text(rom, "romsha1"), 64);
            if (crc == null && md5 == null && sha1 == null) {
                continue;
            }
            Integer systemId = defaultSystemId != null ? defaultSystemId : parseIntSafe(text(rom, "systemeid"));
            if (systemId == null || systemId <= 0) {
                continue;
            }
            SsRomIndex row = new SsRomIndex();
            row.setSsGameId(ssGameId);
            row.setSystemId(systemId);
            Long romId = parseLongSafe(text(rom, "id"));
            row.setRomId(romId != null && romId > 0 ? romId : null);
            row.setCrc32(crc);
            row.setMd5(md5);
            row.setSha1(sha1);
            Long size = parseLongSafe(text(rom, "romsize"));
            row.setRomSize(size != null && size > 0 ? size : null);
            row.setRomFilename(truncate(text(rom, "romfilename"), 512));
            row.setRegions(truncate(extractRegionShortNames(rom.get("regions")), 128));
            row.setRomType(truncate(text(rom, "romtype"), 32));
            row.setRomFlags(truncate(extractRomFlags(rom), 128));
            rows.add(row);
        }
        if (rows.isEmpty()) {
            return 0;
        }
        ssRomIndexMapper.insertBatch(rows);
        return rows.size();
    }

    /**
     * 从全部本地 manifest 零请求重建索引表。
     *
     * @return {manifests, indexRows, skipped, failed}
     */
    @Transactional
    public Map<String, Object> rebuildAll() {
        int manifests = 0, indexRows = 0, skipped = 0, failed = 0;
        ssRomIndexMapper.deleteAll();
        List<GameManifest> all = gameManifestMapper.selectAll();
        manifests = all != null ? all.size() : 0;
        if (all != null) {
            for (GameManifest m : all) {
                if (m == null || m.getSsGameId() == null || isBlank(m.getManifest())) {
                    skipped++;
                    continue;
                }
                try {
                    JsonNode jeu = objectMapper.readTree(m.getManifest());
                    if (jeu == null || !jeu.isObject() || !jeu.has("id")) {
                        skipped++;
                        continue;
                    }
                    int n = indexManifest(m.getSsGameId(), jeu, null);
                    if (n > 0) {
                        indexRows += n;
                    } else {
                        skipped++;
                    }
                } catch (Exception e) {
                    failed++;
                    logger.warn("重建 ROM 索引失败: ssGameId={}, err={}", m.getSsGameId(), e.getMessage());
                }
            }
        }
        logger.info("本地 ROM 索引重建完成（零请求）: manifests={}, indexRows={}, skipped={}, failed={}",
                manifests, indexRows, skipped, failed);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("manifests", manifests);
        out.put("indexRows", indexRows);
        out.put("skipped", skipped);
        out.put("failed", failed);
        return out;
    }

    // ==================== 查询 / 统计 ====================

    public boolean isIndexEmpty() {
        return ssRomIndexMapper.countAll() == 0;
    }

    public int countAll() {
        return ssRomIndexMapper.countAll();
    }

    public int countBySsGameId(Long ssGameId) {
        return ssGameId == null ? 0 : ssRomIndexMapper.countBySsGameId(ssGameId);
    }

    public int deleteBySsGameId(Long ssGameId) {
        return ssGameId == null ? 0 : ssRomIndexMapper.deleteBySsGameId(ssGameId);
    }

    public List<SsRomIndex> findBySsGameId(Long ssGameId) {
        if (ssGameId == null) {
            return new ArrayList<>();
        }
        return ssRomIndexMapper.selectBySsGameId(ssGameId);
    }

    /** 按系统 + 原始 CRC（自动归一化）查询索引行 */
    public List<SsRomIndex> findByCrc32(Integer systemId, String rawCrc) {
        String crc = GameCrcService.normalizeCrc(rawCrc);
        if (systemId == null || crc == null) {
            return new ArrayList<>();
        }
        return ssRomIndexMapper.selectBySystemAndCrc32(systemId, crc);
    }

    /** 按系统 + 原始 MD5（自动大写）查询索引行 */
    public List<SsRomIndex> findByMd5(Integer systemId, String rawMd5) {
        String md5 = normalizeHash(rawMd5, 40);
        if (systemId == null || md5 == null) {
            return new ArrayList<>();
        }
        return ssRomIndexMapper.selectBySystemAndMd5(systemId, md5);
    }

    // ==================== 本地匹配（识别阶段用） ====================

    /**
     * 本地候选解析结果。
     */
    public static class LocalResolution {
        private final List<SsRomIndex> rows;
        private final List<Long> candidateSsGameIds;
        private final Long selectedSsGameId;
        private final boolean conflict;

        LocalResolution(List<SsRomIndex> rows, List<Long> candidateSsGameIds,
                        Long selectedSsGameId, boolean conflict) {
            this.rows = rows;
            this.candidateSsGameIds = candidateSsGameIds;
            this.selectedSsGameId = selectedSsGameId;
            this.conflict = conflict;
        }

        /** 消歧后的候选索引行（无命中时为空列表） */
        public List<SsRomIndex> getRows() { return rows; }
        /** 消歧后 distinct 的 ss_game_id 列表 */
        public List<Long> getCandidateSsGameIds() { return candidateSsGameIds; }
        /** 唯一确定时为目标 ss_game_id，否则 null */
        public Long getSelectedSsGameId() { return selectedSsGameId; }
        /** 本地冲突：命中多个 ss_game_id 且无法消歧 */
        public boolean isConflict() { return conflict; }
        /** 是否本地命中（唯一或冲突） */
        public boolean isHit() { return selectedSsGameId != null || conflict; }
    }

    /**
     * 本地优先匹配：按 system + CRC（优先）或 MD5 查索引，多候选时依次按
     * 文件大小 → 文件名 → 目标区域 消歧；仍不唯一则记为本地冲突（不联网）。
     *
     * @param systemId     ScreenScraper 系统ID
     * @param rawCrc       本地 ROM CRC32（可为原始 8 位或归一化值）
     * @param rawMd5       本地 ROM MD5（可空）
     * @param localFilePath 本地 ROM 文件路径（用于文件名消歧，可空）
     * @param localFileSize 本地 ROM 文件大小（字节，用于大小消歧，可空）
     * @param targetRegions 目标区域列表（用于区域消歧，可空）
     */
    public LocalResolution resolveLocal(Integer systemId, String rawCrc, String rawMd5,
                                        String localFilePath, Long localFileSize, List<String> targetRegions) {
        List<SsRomIndex> rows = findByCrc32(systemId, rawCrc);
        if (rows.isEmpty()) {
            rows = findByMd5(systemId, rawMd5);
        }
        if (rows.isEmpty()) {
            return new LocalResolution(new ArrayList<>(), new ArrayList<>(), null, false);
        }
        // 去重（同一行可能重复）并按 ss_game_id 聚合
        Map<Long, SsRomIndex> uniqueRows = new LinkedHashMap<>();
        for (SsRomIndex r : rows) {
            if (r == null || r.getSsGameId() == null) {
                continue;
            }
            Long key = r.getId() != null ? r.getId() : (long) uniqueRows.size();
            uniqueRows.putIfAbsent(key, r);
        }
        List<SsRomIndex> work = new ArrayList<>(uniqueRows.values());
        Set<Long> ids = distinctSsGameIds(work);
        if (ids.size() == 1) {
            return new LocalResolution(work, new ArrayList<>(ids), ids.iterator().next(), false);
        }

        // ① 文件大小消歧
        if (localFileSize != null && localFileSize > 0) {
            List<SsRomIndex> filtered = new ArrayList<>();
            for (SsRomIndex r : work) {
                if (r.getRomSize() != null && r.getRomSize().equals(localFileSize)) {
                    filtered.add(r);
                }
            }
            if (!filtered.isEmpty()) {
                work = filtered;
                ids = distinctSsGameIds(work);
                if (ids.size() == 1) {
                    return new LocalResolution(work, new ArrayList<>(ids), ids.iterator().next(), false);
                }
            }
        }

        // ② 文件名消歧（去扩展名、忽略大小写）
        String localBase = normalizeBaseName(localFilePath);
        if (!localBase.isEmpty()) {
            List<SsRomIndex> filtered = new ArrayList<>();
            for (SsRomIndex r : work) {
                String romBase = normalizeBaseName(r.getRomFilename());
                if (!romBase.isEmpty() && romBase.equals(localBase)) {
                    filtered.add(r);
                }
            }
            if (!filtered.isEmpty()) {
                work = filtered;
                ids = distinctSsGameIds(work);
                if (ids.size() == 1) {
                    return new LocalResolution(work, new ArrayList<>(ids), ids.iterator().next(), false);
                }
            }
        }

        // ③ 区域消歧（目标区域 ∩ 索引行 regions）
        if (targetRegions != null && !targetRegions.isEmpty()) {
            Set<String> want = new LinkedHashSet<>();
            for (String t : targetRegions) {
                if (t != null && !t.isBlank()) {
                    want.add(t.trim().toLowerCase(Locale.ROOT));
                }
            }
            if (!want.isEmpty()) {
                List<SsRomIndex> filtered = new ArrayList<>();
                for (SsRomIndex r : work) {
                    if (intersectsRegions(r.getRegions(), want)) {
                        filtered.add(r);
                    }
                }
                if (!filtered.isEmpty()) {
                    work = filtered;
                    ids = distinctSsGameIds(work);
                    if (ids.size() == 1) {
                        return new LocalResolution(work, new ArrayList<>(ids), ids.iterator().next(), false);
                    }
                }
            }
        }

        // 仍不唯一：本地冲突
        ids = distinctSsGameIds(work);
        return new LocalResolution(work, new ArrayList<>(ids), null, ids.size() > 1);
    }

    // ==================== 内部工具 ====================

    private static Set<Long> distinctSsGameIds(List<SsRomIndex> rows) {
        Set<Long> ids = new LinkedHashSet<>();
        for (SsRomIndex r : rows) {
            if (r != null && r.getSsGameId() != null) {
                ids.add(r.getSsGameId());
            }
        }
        return ids;
    }

    private static boolean intersectsRegions(String rowRegions, Set<String> want) {
        if (rowRegions == null || rowRegions.isBlank()) {
            return false;
        }
        for (String token : rowRegions.split(",")) {
            String t = token.trim().toLowerCase(Locale.ROOT);
            if (!t.isEmpty() && want.contains(t)) {
                return true;
            }
        }
        return false;
    }

    /** 取文件 basename、去扩展名、小写（路径分隔符 / 与 \ 均可） */
    static String normalizeBaseName(String pathOrName) {
        if (pathOrName == null) {
            return "";
        }
        String s = pathOrName.trim();
        if (s.isEmpty()) {
            return "";
        }
        int slash = Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\'));
        if (slash >= 0) {
            s = s.substring(slash + 1);
        }
        int dot = s.lastIndexOf('.');
        if (dot > 0) {
            s = s.substring(0, dot);
        }
        return s.trim().toLowerCase(Locale.ROOT);
    }

    private static String normalizeHash(String raw, int maxLen) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim().toUpperCase(Locale.ROOT);
        if (s.isEmpty() || s.length() > maxLen || !s.matches("[0-9A-F]+")) {
            return null;
        }
        return s;
    }

    private static Integer resolveJeuSystemId(JsonNode jeu, Integer fallbackSystemId) {
        try {
            JsonNode sys = jeu.get("systeme");
            if (sys != null && !sys.isNull()) {
                if (sys.isObject() && sys.has("id")) {
                    Integer v = parseIntSafe(sys.get("id").asText());
                    if (v != null && v > 0) {
                        return v;
                    }
                } else if (sys.isNumber()) {
                    int v = sys.asInt();
                    if (v > 0) {
                        return v;
                    }
                }
            }
        } catch (Exception ignored) {
            // 回退 fallbackSystemId
        }
        return fallbackSystemId != null && fallbackSystemId > 0 ? fallbackSystemId : null;
    }

    /** roms 节点可能是数组，也可能是以 rom id 为键的对象——两种都收。 */
    private static List<JsonNode> collectRomEntries(JsonNode roms) {
        List<JsonNode> list = new ArrayList<>();
        if (roms == null || roms.isNull()) {
            return list;
        }
        if (roms.isArray()) {
            for (JsonNode r : roms) {
                if (r != null && r.isObject()) list.add(r);
            }
        } else if (roms.isObject()) {
            Iterator<JsonNode> it = roms.elements();
            while (it.hasNext()) {
                JsonNode r = it.next();
                if (r != null && r.isObject()) list.add(r);
            }
        }
        return list;
    }

    /** 提取 rom.regions 中的短名列表，逗号拼接（兼容对象/数组/字符串） */
    private static String extractRegionShortNames(JsonNode regionsNode) {
        Set<String> out = new LinkedHashSet<>();
        collectRegionTokens(regionsNode, out, 0);
        return String.join(",", out);
    }

    private static void collectRegionTokens(JsonNode node, Set<String> out, int depth) {
        if (node == null || node.isNull() || depth > 3) {
            return;
        }
        if (node.isTextual()) {
            for (String part : node.asText().split("[,;/\\s]+")) {
                addRegionToken(part, out);
            }
            return;
        }
        if (node.isArray()) {
            for (JsonNode item : node) {
                collectRegionTokens(item, out, depth + 1);
            }
            return;
        }
        if (node.isObject()) {
            JsonNode shortNames = node.get("regions_shortname");
            if (shortNames != null && !shortNames.isNull()) {
                collectRegionTokens(shortNames, out, depth + 1);
                return;
            }
            if (node.has("text")) {
                collectRegionTokens(node.get("text"), out, depth + 1);
                return;
            }
            JsonNode idNode = node.get("id");
            if (idNode != null && idNode.isTextual()) {
                addRegionToken(idNode.asText(), out);
            }
        }
    }

    private static void addRegionToken(String raw, Set<String> out) {
        if (raw == null) {
            return;
        }
        String t = raw.trim().toLowerCase(Locale.ROOT);
        if (!t.isEmpty() && t.length() <= 16) {
            out.add(t);
        }
    }

    /** 提取 rom 标记（beta/demo/proto/trad/hack/unl/alt/best 中值为 1/true 的），逗号拼接 */
    private static String extractRomFlags(JsonNode rom) {
        List<String> flags = new ArrayList<>();
        for (String f : ROM_FLAG_FIELDS) {
            JsonNode v = rom.get(f);
            if (v == null || v.isNull()) {
                continue;
            }
            boolean on = false;
            if (v.isBoolean()) {
                on = v.asBoolean();
            } else if (v.isNumber()) {
                on = v.asInt() == 1;
            } else if (v.isTextual()) {
                String t = v.asText().trim();
                on = "1".equals(t) || "true".equalsIgnoreCase(t);
            }
            if (on) {
                flags.add(f);
            }
        }
        return String.join(",", flags);
    }

    private static String text(JsonNode node, String field) {
        if (node == null) {
            return "";
        }
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) {
            return "";
        }
        return v.asText("").trim();
    }

    private static Integer parseIntSafe(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Long parseLongSafe(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        if (t.isEmpty()) {
            return null;
        }
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}

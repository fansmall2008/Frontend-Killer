package com.gamelist.service;

import java.io.IOException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gamelist.config.ScreenScraperConfig;
import com.gamelist.mapper.GameManifestMapper;
import com.gamelist.model.GameManifest;
import com.gamelist.util.ScreenScraperApiException;
import com.gamelist.util.ScreenScraperStatusHandler;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * 游戏信息缓存（SS manifest）读写层。
 *
 * 职责：
 *  - cache-first：先查本地 game_manifest，命中且可解析则不走接口；
 *  - 受控取数：miss 时经 {@link ThreadResourceManager} 申请"游戏信息"线程再调 jeuInfos.php，
 *    与刮削/下载共享并发与配额；拿不到线程（超时/额度为 0）则返回未命中，交由上层降级。
 *
 * 安全：manifest 为内部不透明存储，仅供本服务与导出找齐读取，不经任何接口列举、不进导出包。
 */
@Service
public class GameManifestService {

    private static final Logger logger = LoggerFactory.getLogger(GameManifestService.class);

    @Autowired
    private GameManifestMapper gameManifestMapper;

    @Autowired
    private ThreadResourceManager threadResourceManager;

    @Autowired
    private ScrapeStatus scrapeStatus;

    @Autowired
    private ScreenScraperConfig scraperConfig;

    @Autowired
    private ScraperSettingsService scraperSettingsService;

    @Autowired
    private SsRomIndexService ssRomIndexService;

    private final OkHttpClient httpClient;

    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 同 ssGameId 并发首拉的 in-flight 槽位（key=ssGameId） */
    private final ConcurrentHashMap<Long, CompletableFuture<JsonNode>> inFlight = new ConcurrentHashMap<>();

    /** 并发等待 leader 拉取结果的最长秒数（> 取线程 60s + 单次 HTTP 超时） */
    private static final long IN_FLIGHT_WAIT_SECONDS = 120L;

    public GameManifestService(@Qualifier("sharedOkHttpClient") OkHttpClient httpClient) {
        this.httpClient = httpClient;
    }

    /**
     * 是否已缓存该 SS 游戏的 manifest（仅判断 DB 行存在，不解析）。
     */
    public boolean isCached(Long ssGameId) {
        if (ssGameId == null) {
            return false;
        }
        return gameManifestMapper.selectBySsGameId(ssGameId) != null;
    }

    /**
     * cache-first 读取：命中且能解析为合法 jeu 节点则返回，否则返回 null（不触发网络）。
     */
    public JsonNode getCachedGame(Long ssGameId) {
        if (ssGameId == null) {
            return null;
        }
        GameManifest row = gameManifestMapper.selectBySsGameId(ssGameId);
        if (row == null || row.getManifest() == null || row.getManifest().isEmpty()) {
            return null;
        }
        try {
            JsonNode jeu = objectMapper.readTree(row.getManifest());
            // 校验：必须是对象且带 id，否则视为畸形（当未命中）
            if (jeu.isObject() && jeu.has("id")) {
                return jeu;
            }
            logger.warn("manifest 校验失败（缺 id/非对象），按未命中处理: ssGameId={}", ssGameId);
            return null;
        } catch (Exception e) {
            // 畸形/被篡改：不盲信，按未命中处理
            logger.warn("manifest 解析失败，按未命中处理: ssGameId={}, err={}", ssGameId, e.getMessage());
            return null;
        }
    }

    /**
     * 取 manifest（cache-first）：命中直接返回；未命中且 allowFetch=true 时经线程管理器现拉一次并缓存。
     *
     * @param ssGameId   SS 全局游戏ID
     * @param systemId   绑定的 SS 系统ID（可为 null，仅按 gameid 取）
     * @param allowFetch 是否允许出网拉取（自动缓存开关/cache-through 由上层决定）
     * @return jeu 节点；未命中且不可/拉取失败时返回 null
     */
    public JsonNode getOrFetchGame(Long ssGameId, Integer systemId, boolean allowFetch) {
        try {
            return getOrFetchGame(ssGameId, systemId, allowFetch, null, null);
        } catch (ScreenScraperApiException e) {
            logger.error("manifest 拉取遇到 API 状态码: {} - {}", e.getStatusCode(), e.getMessage());
            return null;
        }
    }

    /**
     * 取 manifest（cache-first），可显式指定 SS 账号凭证；miss 时经线程管理器现拉并落缓存。
     * 同 ssGameId 并发首拉会合并为一次请求（in-flight 去重）；
     * API 状态码错误按 {@link ScreenScraperApiException} 抛出，供上层映射限流/未找到语义。
     */
    public JsonNode getOrFetchGame(Long ssGameId, Integer systemId, boolean allowFetch,
                                   String username, String password) throws ScreenScraperApiException {
        JsonNode cached = getCachedGame(ssGameId);
        if (cached != null) {
            return cached;
        }
        if (!allowFetch || ssGameId == null) {
            return null;
        }
        return fetchAndCache(ssGameId, systemId, username, password);
    }

    /**
     * 经线程管理器出网拉取完整 jeuInfos，成功则缓存并返回 jeu 节点；失败/拿不到线程返回 null。
     */
    public JsonNode fetchAndCache(Long ssGameId, Integer systemId) {
        try {
            return fetchAndCache(ssGameId, systemId, null, null);
        } catch (ScreenScraperApiException e) {
            logger.error("manifest 拉取遇到 API 状态码: {} - {}", e.getStatusCode(), e.getMessage());
            return null;
        }
    }

    /**
     * 带 in-flight 合并的拉取实现：同 ssGameId 并发调用只发起一次请求，其余调用等待并复用结果；
     * leader 的异常也会传递给等待方。
     */
    private JsonNode fetchAndCache(Long ssGameId, Integer systemId, String username, String password)
            throws ScreenScraperApiException {
        return fetchAndCache(ssGameId, systemId, username, password, false);
    }

    /**
     * 带 force 的拉取实现：force=true 时跳过缓存直接出网拉新，拉取成功才覆盖旧缓存（失败保留旧缓存）。
     */
    private JsonNode fetchAndCache(Long ssGameId, Integer systemId, String username, String password, boolean force)
            throws ScreenScraperApiException {
        if (ssGameId == null) {
            return null;
        }
        CompletableFuture<JsonNode> mine = new CompletableFuture<>();
        CompletableFuture<JsonNode> existing = inFlight.putIfAbsent(ssGameId, mine);
        if (existing != null) {
            try {
                return existing.get(IN_FLIGHT_WAIT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            } catch (ExecutionException e) {
                Throwable cause = e.getCause();
                if (cause instanceof ScreenScraperApiException sae) {
                    throw sae;
                }
                if (cause instanceof RuntimeException re) {
                    throw re;
                }
                logger.warn("manifest 并发拉取失败: ssGameId={}, err={}", ssGameId,
                        cause != null ? cause.getMessage() : e.getMessage());
                return null;
            } catch (TimeoutException e) {
                logger.warn("manifest 并发等待超时（按未命中处理）: ssGameId={}", ssGameId);
                return null;
            }
        }
        try {
            // 成为 leader 后再查一次缓存：上一个 leader 可能刚好写完并退出（强制刷新跳过）
            if (!force) {
                JsonNode cached = getCachedGame(ssGameId);
                if (cached != null) {
                    mine.complete(cached);
                    return cached;
                }
            }
            JsonNode result = doFetchAndCache(ssGameId, systemId, username, password, force);
            mine.complete(result);
            return result;
        } catch (Throwable t) {
            mine.completeExceptionally(t);
            throw t;
        } finally {
            inFlight.remove(ssGameId, mine);
        }
    }

    /** 实际出网拉取并落缓存（调用方已持有 in-flight 槽位；force=true 时覆盖旧缓存） */
    private JsonNode doFetchAndCache(Long ssGameId, Integer systemId, String username, String password, boolean force)
            throws ScreenScraperApiException {
        boolean acquired = false;
        try {
            acquired = threadResourceManager.acquireForGameInfo(60000);
            if (!acquired) {
                logger.warn("manifest 取数未获取到线程资源（并发满/额度为0），按未命中处理: ssGameId={}", ssGameId);
                return null;
            }

            String url = buildJeuInfosUrl(ssGameId, systemId, username, password);
            String response = executeRequest(url);
            if (response == null || response.isEmpty()) {
                logger.warn("manifest 拉取返回空响应: ssGameId={}", ssGameId);
                return null;
            }

            JsonNode root = objectMapper.readTree(response);
            JsonNode responseNode = root.has("response") ? root.get("response") : null;
            if (responseNode == null) {
                return null;
            }

            // 顺带更新配额（与其他刮削路径一致）
            if (responseNode.has("ssuser")) {
                updateQuotaFromSsuser(responseNode.get("ssuser"));
            }

            if (!responseNode.has("jeu") || responseNode.get("jeu").isNull()) {
                logger.info("manifest 拉取无 jeu 节点: ssGameId={}", ssGameId);
                return null;
            }
            JsonNode jeu = responseNode.get("jeu");

            // 缓存完整 jeu 节点（普通路径：已有合法缓存不覆盖；强制刷新：覆盖旧缓存并重建索引）
            if (force) {
                storeManifestOverwrite(ssGameId, jeu);
            } else {
                storeManifest(ssGameId, jeu);
            }
            return jeu;
        } catch (ScreenScraperApiException e) {
            throw e;
        } catch (Exception e) {
            logger.error("manifest 拉取失败: ssGameId={}, err={}", ssGameId, e.getMessage());
            return null;
        } finally {
            if (acquired) {
                threadResourceManager.releaseForGameInfo();
            }
        }
    }

    // ==================== 零额外请求落缓存 + 父 rom 投影 ====================

    /**
     * 直接把已成功抓到的完整 jeu 节点写入缓存（刮削成功时手里已有 jeu，零额外请求）。
     * 已有合法缓存时跳过覆盖（缓存永久有效，TTL 策略后续另议），直接视为成功。
     *
     * @return true=已缓存（新写入成功或已有合法缓存）；false=参数无效或写入失败（调用方据此决定 cached 标记）
     */
    public boolean storeManifest(Long ssGameId, JsonNode jeu) {
        if (ssGameId == null || jeu == null || jeu.isNull()) {
            return false;
        }
        try {
            JsonNode existing = getCachedGame(ssGameId);
            if (existing != null) {
                // 已有合法缓存：顺手确保本地 ROM 索引存在（索引缺失时零请求补建）
                ssRomIndexService.ensureIndexed(ssGameId, existing, null);
                return true;
            }
            GameManifest row = new GameManifest();
            row.setSsGameId(ssGameId);
            row.setManifest(objectMapper.writeValueAsString(jeu));
            row.setFetchedAt(new Timestamp(System.currentTimeMillis()));
            gameManifestMapper.upsert(row);
            // 新写入缓存：同步展开本地 ROM 索引（失败只告警，不影响缓存结果）
            ssRomIndexService.ensureIndexed(ssGameId, jeu, null);
            return true;
        } catch (Exception e) {
            logger.error("manifest 落库失败: ssGameId={}, err={}", ssGameId, e.getMessage());
            return false;
        }
    }

    /**
     * 强制覆盖写入 manifest 缓存（仅用于手动刷新：B4 用户主动刷新所选候选的缓存）。
     * 先拉新数据成功才调用本方法，失败时旧缓存保持不变；同步重建该 SS 游戏的本地 ROM 索引。
     */
    public boolean storeManifestOverwrite(Long ssGameId, JsonNode jeu) {
        if (ssGameId == null || jeu == null || jeu.isNull()) {
            return false;
        }
        try {
            GameManifest row = new GameManifest();
            row.setSsGameId(ssGameId);
            row.setManifest(objectMapper.writeValueAsString(jeu));
            row.setFetchedAt(new Timestamp(System.currentTimeMillis()));
            gameManifestMapper.upsert(row);
            try {
                ssRomIndexService.indexManifest(ssGameId, jeu, null);
            } catch (Exception e) {
                logger.warn("强制刷新后重建本地 ROM 索引失败(忽略): ssGameId={}, err={}", ssGameId, e.getMessage());
            }
            return true;
        } catch (Exception e) {
            logger.error("manifest 覆盖写入失败: ssGameId={}, err={}", ssGameId, e.getMessage());
            return false;
        }
    }

    /**
     * 手动刷新指定 SS 游戏的 manifest（B4）：跳过缓存出网拉新，成功才覆盖旧缓存。
     * API 状态码错误按 {@link ScreenScraperApiException} 抛出；拉取失败返回 null 且旧缓存保留。
     */
    public JsonNode refreshManifest(Long ssGameId, Integer systemId, String username, String password)
            throws ScreenScraperApiException {
        return fetchAndCache(ssGameId, systemId, username, password, true);
    }

    /** 当前 game_manifest 缓存行数（启动回填判断用） */
    public int countManifests() {
        try {
            return gameManifestMapper.countAll();
        } catch (Exception e) {
            logger.debug("统计 game_manifest 失败（按 0 处理）: {}", e.getMessage());
            return 0;
        }
    }

    /**
     * 从完整 jeu 的 {@code roms[]} 投影出本体的父 rom 文件名（仅街机 clone 有意义）。
     *
     * 数据驱动、不写死：按本体 crc 在 roms[] 命中一条 → 读其 romcloneof →
     * 若 >0 再在同 jeu 内按 id 找到父条目 → 返回其 romfilename。
     * 任一环节缺失/无 cloneof → 返回 null（不写）。
     */
    public String projectParentRom(JsonNode jeu, String crc32) {
        if (jeu == null || crc32 == null || crc32.isEmpty()) {
            return null;
        }
        List<JsonNode> roms = collectRomEntries(jeu.get("roms"));
        if (roms.isEmpty()) {
            return null;
        }
        String wantCrc = normalizeCrc(crc32);
        if (wantCrc.isEmpty()) {
            return null;
        }
        String cloneOfId = null;
        for (JsonNode rom : roms) {
            String rc = normalizeCrc(text(rom, "romcrc"));
            if (!rc.isEmpty() && rc.equals(wantCrc)) {
                String co = text(rom, "romcloneof");
                if (co != null && !co.isEmpty() && !co.equals("0")) {
                    cloneOfId = co.trim();
                }
                break;
            }
        }
        if (cloneOfId == null) {
            return null;
        }
        for (JsonNode rom : roms) {
            if (cloneOfId.equals(text(rom, "id").trim())) {
                String fn = text(rom, "romfilename");
                return (fn == null || fn.isEmpty()) ? null : fn;
            }
        }
        return null;
    }

    /** roms 节点可能是数组，也可能是以 rom id 为键的对象——两种都收。 */
    private List<JsonNode> collectRomEntries(JsonNode roms) {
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

    /** 归一化 CRC：去空白/去 0x 前缀/去前导零/转大写，便于跨来源比较。 */
    private String normalizeCrc(String crc) {
        if (crc == null) {
            return "";
        }
        String s = crc.trim();
        if (s.toLowerCase().startsWith("0x")) {
            s = s.substring(2);
        }
        s = s.toUpperCase();
        int i = 0;
        while (i < s.length() - 1 && s.charAt(i) == '0') {
            i++;
        }
        return s.substring(i);
    }

    private String text(JsonNode node, String field) {
        if (node == null) {
            return "";
        }
        JsonNode v = node.get(field);
        return (v == null || v.isNull()) ? "" : v.asText("");
    }

    // ==================== 内部工具 ====================

    private String buildJeuInfosUrl(Long ssGameId, Integer systemId, String username, String password) {
        okhttp3.HttpUrl.Builder urlBuilder = okhttp3.HttpUrl
                .parse(scraperConfig.getBaseUrl() + "/api2/jeuInfos.php").newBuilder();
        urlBuilder.addQueryParameter("devid", scraperConfig.getDevPseudo());
        urlBuilder.addQueryParameter("devpassword", scraperConfig.getDevPassword());
        urlBuilder.addQueryParameter("softname", "FrontendKiller");
        urlBuilder.addQueryParameter("output", "json");
        urlBuilder.addQueryParameter("gameid", String.valueOf(ssGameId));
        if (systemId != null && systemId > 0) {
            urlBuilder.addQueryParameter("systemeid", systemId.toString());
        }
        // 优先使用调用方传入的 SS 账号凭证（多账号隔离），缺省回退旧刮削设置
        String u = username;
        String p = password;
        if (u == null || u.isEmpty() || p == null || p.isEmpty()) {
            Map<String, String> settings = scraperSettingsService.getSettings();
            u = settings.get("username");
            p = settings.get("password");
        }
        if (u != null && !u.isEmpty() && p != null && !p.isEmpty()) {
            urlBuilder.addQueryParameter("ssid", u);
            urlBuilder.addQueryParameter("sspassword", p);
        }
        return urlBuilder.build().toString();
    }

    private void updateQuotaFromSsuser(JsonNode ssuserNode) {
        try {
            // 并发控制：更新 ThreadResourceManager 的 maxThreads
            if (ssuserNode.has("maxthreads")) {
                threadResourceManager.updateFromServerResponse(ssuserNode.get("maxthreads").asInt());
            }
            // 配额信息统一由 ScrapeStatus 管理（前端 thread-status API 的唯一数据源）
            scrapeStatus.updateQuotaFromSsuser(ssuserNode);
        } catch (Exception e) {
            logger.debug("更新配额信息失败（忽略）: {}", e.getMessage());
        }
    }

    private String executeRequest(String url) throws ScreenScraperApiException {
        try {
            Request request = new Request.Builder().url(url).get().build();
            try (Response response = httpClient.newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    int statusCode = response.code();
                    String statusDesc = ScreenScraperStatusHandler.getStatusInfo(statusCode).getDescription();
                    throw new ScreenScraperApiException(statusCode, statusDesc);
                }
                return response.body() != null ? response.body().string() : null;
            }
        } catch (ScreenScraperApiException e) {
            throw e;
        } catch (IOException e) {
            throw new ScreenScraperApiException(-1, "网络请求失败: " + e.getMessage());
        }
    }
}

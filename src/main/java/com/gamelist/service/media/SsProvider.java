package com.gamelist.service.media;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gamelist.config.RomDbMatchingConfig;
import com.gamelist.config.ScreenScraperConfig;
import com.gamelist.model.Game;
import com.gamelist.model.GameIdentity;
import com.gamelist.model.MediaType;
import com.gamelist.model.Platform;
import com.gamelist.model.RomDb;
import com.gamelist.service.GameCrcService;
import com.gamelist.service.GameManifestService;
import com.gamelist.service.PlatformService;
import com.gamelist.service.RomDbService;
import com.gamelist.service.ScrapeStatus;
import com.gamelist.service.ScraperSettingsService;
import com.gamelist.service.SystemSettingsService;
import com.gamelist.util.CartridgeHeaderReader;
import com.gamelist.util.DiscSerialExtractor;
import com.gamelist.util.PathResolver;
import com.gamelist.util.RateLimitCounter;
import com.gamelist.util.ScreenScraperApiException;
import com.gamelist.util.ScreenScraperStatusHandler;
import com.gamelist.util.SsNameNormalizer;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * ScreenScraper 数据源实现（黑盒，P2 从旧 ScraperServiceImpl 迁出）。
 *
 * <p>SS 词汇全部收在本类内部：认证参数、URL 构建、jeuInfos/jeuRecherche 解析、
 * maxthreads 读取、限额状态码（429/430/431）语义、媒体 URL 认证追加、原子落盘。
 *
 * <ul>
 *   <li>{@link #resolve}：查清单（文字信息 + 媒体项列表），优先复用 game_manifest 缓存；</li>
 *   <li>{@link #fetch}：HTTP GET 下载单媒体到目标路径（tmp + ATOMIC_MOVE），R2 覆盖语义。</li>
 * </ul>
 */
@Component
public class SsProvider implements MediaSourceProvider {

    private static final Logger logger = LoggerFactory.getLogger(SsProvider.class);

    public static final String SOURCE_ID = "ss";
    private static final String SOFT_NAME = "FrontendKiller";

    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final RateLimitCounter rateLimitCounter = new RateLimitCounter();

    @Autowired
    private ScreenScraperConfig scraperConfig;

    @Autowired
    private ScraperSettingsService scraperSettingsService;

    @Autowired
    private ScrapeStatus scrapeStatus;

    @Autowired
    private GameManifestService gameManifestService;

    @Autowired
    private GameCrcService gameCrcService;

    @Autowired
    private PlatformService platformService;

    @Autowired
    private SystemSettingsService systemSettingsService;

    @Autowired(required = false)
    private RomDbService romDbService;

    @Autowired(required = false)
    private RomDbMatchingConfig romDbMatchingConfig;

    /** 从最近一次 ssuser 响应缓存的 maxthreads（0=未知） */
    private volatile int cachedMaxThreads = 0;

    public SsProvider(@Qualifier("sharedOkHttpClient") OkHttpClient httpClient) {
        this.httpClient = httpClient;
    }

    // ==================== SPI 元信息 ====================

    @Override
    public String sourceId() {
        return SOURCE_ID;
    }

    @Override
    public String displayName() {
        return "ScreenScraper";
    }

    @Override
    public boolean isAvailable() {
        return !isBlank(scraperConfig.getBaseUrl())
                && !isBlank(scraperConfig.getDevPseudo())
                && !isBlank(scraperConfig.getDevPassword());
    }

    @Override
    public int declareConcurrency() {
        if (cachedMaxThreads > 0) {
            return cachedMaxThreads;
        }
        return fetchUserMaxThreads();
    }

    // ==================== resolve ====================

    @Override
    public ResolveResult resolve(Game game, GameIdentity identity, ResolveOptions opts) {
        if (game == null) {
            return ResolveResult.failed("游戏为空");
        }
        Integer systemId = resolveSystemId(game);
        if (systemId == null || systemId <= 0) {
            return ResolveResult.failed("平台未绑定系统编号，无法使用 ScreenScraper");
        }

        // R12：刮削开始时懒算 CRC（指纹缓存，命中不读盘）
        String crc = null;
        try {
            crc = gameCrcService.ensureCrc32(game);
        } catch (Exception e) {
            logger.debug("CRC 懒算失败(忽略): gameId={}, err={}", game.getId(), e.getMessage());
        }

        JsonNode jeu;
        boolean fuzzyHit = false;
        String extractedSerial = null;
        Long existingSsGameId = game.getSsGameId();
        boolean alreadyScraped = Boolean.TRUE.equals(game.getScraped());

        try {
            if (existingSsGameId != null) {
                // 已有源 ID：优先 manifest 缓存（0 请求），miss 再按 gameid 拉取
                jeu = gameManifestService.getCachedGame(existingSsGameId);
                if (jeu == null) {
                    jeu = fetchJeuByGameId(existingSsGameId, systemId);
                }
                if (jeu == null) {
                    return ResolveResult.failed("拉取 ScreenScraper 游戏信息失败: gameid=" + existingSsGameId);
                }
            } else if (alreadyScraped) {
                return ResolveResult.skipped("游戏已刮削且没有 ScreenScraper ID，跳过");
            } else {
                SearchOutcome so = doSearch(game, systemId, opts, crc);
                if (so.error != null) {
                    return so.error;
                }
                jeu = so.jeu;
                fuzzyHit = so.fuzzyHit;
                extractedSerial = so.extractedSerial;
                if (jeu == null) {
                    return ResolveResult.notFound("未找到游戏");
                }
            }
        } catch (ScreenScraperApiException e) {
            return mapApiException(e);
        } catch (Exception e) {
            logger.error("SS resolve 异常: gameId={}, err={}", game.getId(), e.getMessage(), e);
            return ResolveResult.failed("解析清单失败: " + e.getMessage());
        }

        // ---- 文字信息提取（已按 language 规则完成取值） ----
        ScrapedGameInfo info = buildGameInfo(jeu, opts != null ? opts.getLanguage() : null);
        if (extractedSerial != null) {
            info.setDiscSerial(extractedSerial);
        }

        // ---- manifest 缓存 + 父 rom 投影 ----
        Long ssGameIdForCache = info.sourceGameIdLong() != null ? info.sourceGameIdLong() : existingSsGameId;
        boolean manifestStored = false;
        if (ssGameIdForCache != null) {
            try {
                manifestStored = gameManifestService.storeManifest(ssGameIdForCache, jeu);
                info.setParentRom(gameManifestService.projectParentRom(jeu, crc != null ? crc : game.getCrc32()));
            } catch (Exception e) {
                logger.warn("SS manifest 缓存/父 rom 投影失败(忽略): gameId={}, err={}", game.getId(), e.getMessage());
            }
        }

        // ---- 媒体项清单（每类型一条，优先区域优先） ----
        List<MediaItem> items = buildMediaItems(jeu, game, systemId, opts, ssGameIdForCache);

        ResolveResult rr = ResolveResult.found(info, items);
        rr.setFuzzyHit(fuzzyHit);
        rr.setSourceSystemId(String.valueOf(systemId));
        rr.setManifestStored(manifestStored);
        return rr;
    }

    // ==================== fetch ====================

    @Override
    public FetchOutcome fetch(MediaItem item, Path targetPath, boolean overwrite) {
        if (item == null || isBlank(item.getUrl())) {
            return FetchOutcome.failed("媒体项缺少下载 URL");
        }
        if (targetPath == null) {
            return FetchOutcome.failed("目标路径为空");
        }

        // R2 覆盖语义：不覆盖时，目标或同类型其它扩展名文件已存在 → 跳过下载直接关联
        if (!overwrite) {
            if (Files.isRegularFile(targetPath)) {
                try {
                    if (Files.size(targetPath) > 0) {
                        return FetchOutcome.skipped(targetPath);
                    }
                } catch (IOException ignore) {
                    // 读不到大小按不存在处理
                }
            }
            Path existing = PathResolver.findExistingMedia(targetPath.getParent(), item.getMediaType());
            if (existing != null && Files.isRegularFile(existing)) {
                return FetchOutcome.skipped(existing);
            }
        }

        Path tmp = null;
        try {
            Files.createDirectories(targetPath.getParent());
            acquireClientRateLimit();
            String authenticatedUrl = addAuthenticationParams(item.getUrl());
            logger.debug("SS 下载媒体: type={}, url={}, target={}",
                    item.getMediaType(), maskSensitiveParams(authenticatedUrl), targetPath);
            Request request = new Request.Builder().url(authenticatedUrl).get().build();
            try (Response response = httpClient.newCall(request).execute()) {
                int code = response.code();
                if (!response.isSuccessful() || response.body() == null) {
                    String desc = ScreenScraperStatusHandler.getStatusInfo(code).getDescription();
                    logger.warn("SS 媒体下载失败: type={}, status={}, desc={}", item.getMediaType(), code, desc);
                    return mapFetchStatus(code, desc);
                }
                tmp = targetPath.resolveSibling(targetPath.getFileName().toString() + "." + UUID.randomUUID() + ".tmp");
                try (InputStream in = response.body().byteStream();
                     OutputStream out = Files.newOutputStream(tmp)) {
                    byte[] buffer = new byte[65536];
                    int n;
                    while ((n = in.read(buffer)) != -1) {
                        if (Thread.currentThread().isInterrupted()) {
                            throw new InterruptedException("下载被中断");
                        }
                        out.write(buffer, 0, n);
                    }
                }
                // D2 原子落盘：tmp → 目标（ATOMIC_MOVE + REPLACE_EXISTING）
                try {
                    Files.move(tmp, targetPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, targetPath, StandardCopyOption.REPLACE_EXISTING);
                }
                tmp = null;
                // 覆盖模式：清理同类型其它扩展名旧文件，保证每种媒体只留一个
                if (overwrite) {
                    cleanupOtherExtensions(targetPath, item.getMediaType());
                }
                return FetchOutcome.success(targetPath);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return FetchOutcome.failed("下载被中断");
        } catch (Exception e) {
            logger.warn("SS 媒体下载异常: type={}, target={}, err={}", item.getMediaType(), targetPath, e.getMessage());
            return FetchOutcome.failed("下载失败: " + e.getMessage());
        } finally {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignore) {
                    // 清理临时文件失败忽略
                }
            }
        }
    }

    // ==================== 并发配额（ssuserInfos） ====================

    /**
     * 查询用户并发上限（等价旧 getUserMaxThreads）：
     * 有缓存直接返回；无凭证返回 1；调用 ssuserInfos.php 解析 ssuser.maxthreads；0=拒绝。
     */
    private int fetchUserMaxThreads() {
        if (cachedMaxThreads > 0) {
            return cachedMaxThreads;
        }
        try {
            Map<String, String> settings = scraperSettingsService.getSettings();
            String username = settings.get("username");
            String password = settings.get("password");
            if (username == null || username.isEmpty() || password == null || password.isEmpty()) {
                logger.warn("未设置 ScreenScraper 用户凭证，使用默认线程数 1");
                return 1;
            }
            HttpUrl parsed = HttpUrl.parse(scraperConfig.getBaseUrl() + "/api2/ssuserInfos.php");
            if (parsed == null) {
                logger.warn("ScreenScraper baseUrl 非法，使用默认线程数 1");
                return 1;
            }
            HttpUrl.Builder urlBuilder = parsed.newBuilder();
            urlBuilder.addQueryParameter("devid", scraperConfig.getDevPseudo());
            urlBuilder.addQueryParameter("devpassword", scraperConfig.getDevPassword());
            urlBuilder.addQueryParameter("softname", SOFT_NAME);
            urlBuilder.addQueryParameter("output", "json");
            urlBuilder.addQueryParameter("ssid", username);
            urlBuilder.addQueryParameter("sspassword", password);
            String url = urlBuilder.build().toString();
            logger.info("调用 ssuserInfos.php 获取用户并发配额...");
            String response;
            try {
                response = executeRequest(url);
            } catch (ScreenScraperApiException e) {
                logger.error("获取用户信息失败: 状态码={}, 消息={}", e.getStatusCode(), e.getMessage());
                return 1;
            }
            if (response == null || response.isEmpty()) {
                logger.warn("ssuserInfos.php 返回空响应，使用默认线程数 1");
                return 1;
            }
            JsonNode root = objectMapper.readTree(response);
            JsonNode responseNode = root.path("response");
            Integer maxThreads = null;
            if (responseNode.has("ssuser")) {
                JsonNode ssuserNode = responseNode.get("ssuser");
                scrapeStatus.updateQuotaFromSsuser(ssuserNode);
                if (ssuserNode.has("maxthreads")) {
                    maxThreads = ssuserNode.get("maxthreads").asInt();
                }
            }
            if (maxThreads == null && responseNode.has("maxthreads")) {
                maxThreads = responseNode.get("maxthreads").asInt();
            }
            if (maxThreads != null) {
                cachedMaxThreads = maxThreads;
                if (maxThreads <= 0) {
                    logger.warn("ScreenScraper 返回线程配额为 0，当前用户状态不允许刮削");
                    return 0;
                }
                logger.info("获取到 ScreenScraper 用户最大线程数: {}", maxThreads);
                return maxThreads;
            }
            logger.warn("ssuserInfos.php 未返回 maxthreads，使用默认线程数 1");
            return 1;
        } catch (Exception e) {
            logger.error("调用 ssuserInfos.php 失败: {}", e.getMessage());
            return 1;
        }
    }

    // ==================== 搜索（jeuInfos + fuzzy 兜底） ====================

    private SearchOutcome doSearch(Game game, Integer systemId, ResolveOptions opts, String crc) {
        SearchOutcome out = new SearchOutcome();
        try {
            HttpUrl parsed = HttpUrl.parse(scraperConfig.getBaseUrl() + "/api2/jeuInfos.php");
            if (parsed == null) {
                out.error = ResolveResult.failed("ScreenScraper baseUrl 非法");
                return out;
            }
            HttpUrl.Builder urlBuilder = parsed.newBuilder();
            urlBuilder.addQueryParameter("devid", scraperConfig.getDevPseudo());
            urlBuilder.addQueryParameter("devpassword", scraperConfig.getDevPassword());
            urlBuilder.addQueryParameter("softname", SOFT_NAME);
            urlBuilder.addQueryParameter("output", "json");
            Map<String, String> settings = scraperSettingsService.getSettings();
            if (settings.containsKey("username") && settings.containsKey("password")) {
                urlBuilder.addQueryParameter("ssid", settings.get("username"));
                urlBuilder.addQueryParameter("sspassword", settings.get("password"));
            }
            urlBuilder.addQueryParameter("systemeid", systemId.toString());

            String filePath = game.getAbsolutePath();
            if (filePath == null || filePath.isEmpty()) {
                filePath = game.getPath();
            }

            // ========== rom_db 匹配 + CRC 管线 ==========
            String discSerialGameName = null;
            String extractedSerial = null;
            RomDb romDbMatch = null;
            if (filePath != null && !filePath.isEmpty()) {
                if (romDbService != null && romDbService.isReady()) {
                    if (crc != null && !crc.isEmpty()) {
                        romDbMatch = romDbService.matchByCrc32(crc, systemId);
                    }
                    if (romDbMatch == null && isSerialMatchSystem(systemId)) {
                        if (DiscSerialExtractor.isSupported(systemId)) {
                            romDbMatch = romDbService.matchByDiscFile(filePath, systemId);
                        }
                    }
                    if (romDbMatch == null && CartridgeHeaderReader.isSupported(systemId)) {
                        try {
                            String headerSerial = CartridgeHeaderReader.extractSerial(filePath, systemId);
                            if (headerSerial != null) {
                                romDbMatch = romDbService.matchBySerial(headerSerial, systemId);
                                if (romDbMatch == null) {
                                    List<RomDb> nameCandidates = romDbService.searchBySystemAndName(systemId, headerSerial, 1);
                                    if (!nameCandidates.isEmpty()) {
                                        romDbMatch = nameCandidates.get(0);
                                    }
                                }
                            }
                        } catch (Exception e) {
                            logger.debug("rom_db 卡带头部提取失败: systemId={}, error={}", systemId, e.getMessage());
                        }
                    }
                    if (romDbMatch != null) {
                        extractedSerial = romDbMatch.getSerial();
                        discSerialGameName = romDbMatch.getGameName();
                        logger.info("rom_db 匹配: platform={}, serial={}, crc={}, gameName={}, gameId={}",
                                romDbMatch.getPlatform(), romDbMatch.getSerial(), romDbMatch.getCrc32(),
                                discSerialGameName, game.getId());
                    }
                }
            }

            // CRC 管线：优先 rom_db 权威 CRC，其次文件 CRC
            String crcForSS = crc;
            if (romDbMatch != null && romDbMatch.getCrc32() != null && !romDbMatch.getCrc32().isEmpty()) {
                crcForSS = romDbMatch.getCrc32();
            }
            if (crcForSS != null && !crcForSS.isEmpty()) {
                urlBuilder.addQueryParameter("crc", crcForSS);
            }

            // romnom：优先 rom_db 标准名，否则 ROM 文件名（去扩展名/尾部标签）
            String romName;
            if (discSerialGameName != null) {
                romName = discSerialGameName;
            } else {
                romName = extractGameNameFromPath(filePath);
                if ((romName == null || romName.isEmpty()) && game.getName() != null) {
                    romName = game.getName();
                }
            }
            if (romName != null && !romName.isEmpty()) {
                String romnomForSS = SsNameNormalizer.stripDumpTags(romName);
                if (romnomForSS == null || romnomForSS.isEmpty()) {
                    romnomForSS = romName;
                }
                urlBuilder.addQueryParameter("romnom", romnomForSS);
            }

            long fileSize = resolveFileSize(filePath);
            if (fileSize > 0) {
                urlBuilder.addQueryParameter("romtaille", String.valueOf(fileSize));
            }
            if (opts != null && opts.getRegion() != null && !opts.getRegion().isEmpty()) {
                urlBuilder.addQueryParameter("region", opts.getRegion());
            }

            String url = urlBuilder.build().toString();
            logger.info("SS 搜索游戏: gameId={}, url={}", game.getId(), maskSensitiveParams(url));
            String response = executeRequest(url);
            if (response == null || response.isEmpty()) {
                out.error = ResolveResult.failed("搜索游戏返回空响应");
                return out;
            }
            JsonNode root = objectMapper.readTree(response);
            JsonNode responseNode = root.has("response") ? root.get("response") : null;
            if (responseNode == null) {
                out.error = ResolveResult.failed("搜索游戏响应缺少 response 节点");
                return out;
            }
            // ssuser：更新并发缓存 + 配额（ScrapeStatus 唯一配额源）
            if (responseNode.has("ssuser")) {
                JsonNode ssuserNode = responseNode.get("ssuser");
                if (ssuserNode.has("maxthreads")) {
                    cachedMaxThreads = ssuserNode.get("maxthreads").asInt();
                }
                scrapeStatus.updateQuotaFromSsuser(ssuserNode);
            }
            out.extractedSerial = extractedSerial;
            if (responseNode.has("jeu")) {
                out.jeu = responseNode.get("jeu");
                return out;
            }
            // fuzzy 名字兜底：jeuRecherche 拉候选 + 归一化精确相等才要（不做 Top1 猜）
            if (systemSettingsService.getBoolean("ss_fuzzy_name_fallback", true)
                    && romName != null && !romName.isEmpty()) {
                JsonNode fuzzyJeu = tryFuzzyFallbackBySearch(romName, systemId);
                if (fuzzyJeu != null) {
                    out.jeu = fuzzyJeu;
                    out.fuzzyHit = true;
                    logger.info("SS fuzzy 兜底命中: query='{}' → ssNom='{}' (gameid={})",
                            romName, fuzzyJeu.path("nom").asText(""), fuzzyJeu.path("id").asText(""));
                } else {
                    logger.debug("SS fuzzy 兜底未命中: query='{}' → 归一化无相等候选，保守放弃", romName);
                }
            }
            return out;
        } catch (ScreenScraperApiException e) {
            out.error = mapApiException(e);
            return out;
        } catch (Exception e) {
            logger.error("SS 搜索游戏失败: gameId={}, err={}", game.getId(), e.getMessage(), e);
            out.error = ResolveResult.failed("搜索游戏失败: " + e.getMessage());
            return out;
        }
    }

    /** 按 gameid 拉取完整 jeu 节点（无缓存的补拉路径）；非 2xx 抛 ScreenScraperApiException */
    private JsonNode fetchJeuByGameId(Long ssGameId, Integer systemId) throws ScreenScraperApiException {
        HttpUrl parsed = HttpUrl.parse(scraperConfig.getBaseUrl() + "/api2/jeuInfos.php");
        if (parsed == null) {
            return null;
        }
        HttpUrl.Builder ub = parsed.newBuilder();
        ub.addQueryParameter("devid", scraperConfig.getDevPseudo());
        ub.addQueryParameter("devpassword", scraperConfig.getDevPassword());
        ub.addQueryParameter("softname", SOFT_NAME);
        ub.addQueryParameter("output", "json");
        Map<String, String> settings = scraperSettingsService.getSettings();
        if (settings.containsKey("username") && settings.containsKey("password")) {
            String u = settings.get("username");
            String p = settings.get("password");
            if (u != null && !u.isEmpty() && p != null && !p.isEmpty()) {
                ub.addQueryParameter("ssid", u);
                ub.addQueryParameter("sspassword", p);
            }
        }
        if (systemId != null && systemId > 0) {
            ub.addQueryParameter("systemeid", systemId.toString());
        }
        ub.addQueryParameter("gameid", String.valueOf(ssGameId));
        logger.info("SS 按 gameid 拉取 jeuInfos: gameid={}, systemeid={}", ssGameId, systemId);
        String response = executeRequest(ub.build().toString());
        if (response == null || response.isEmpty()) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(response);
            JsonNode responseNode = root.path("response");
            if (responseNode.has("ssuser")) {
                JsonNode ssuserNode = responseNode.get("ssuser");
                if (ssuserNode.has("maxthreads")) {
                    cachedMaxThreads = ssuserNode.get("maxthreads").asInt();
                }
                scrapeStatus.updateQuotaFromSsuser(ssuserNode);
            }
            JsonNode jeu = responseNode.path("jeu");
            return (jeu.isMissingNode() || jeu.isNull()) ? null : jeu;
        } catch (IOException e) {
            logger.warn("SS 解析 jeuInfos 响应失败: gameid={}, err={}", ssGameId, e.getMessage());
            return null;
        }
    }

    // ==================== v1.3 fuzzy 名字兜底 ====================

    private JsonNode tryFuzzyFallbackBySearch(String queryName, Integer systemId) {
        try {
            String searchTerm = SsNameNormalizer.stripDumpTags(queryName);
            if (searchTerm == null || searchTerm.isEmpty()) {
                searchTerm = queryName;
            }
            List<Map<String, String>> candidates = callJeuRecherche(systemId, searchTerm);
            if (candidates == null || candidates.isEmpty()) {
                logger.debug("SS fuzzy: jeuRecherche 无候选 query='{}'", searchTerm);
                return null;
            }
            String normQuery = SsNameNormalizer.normalize(searchTerm);
            Map<String, String> chosen = null;
            for (Map<String, String> c : candidates) {
                String nom = c.get("nom");
                if (nom == null || nom.isEmpty()) {
                    continue;
                }
                if (SsNameNormalizer.normalize(nom).equals(normQuery)) {
                    chosen = c;
                    break;
                }
            }
            if (chosen == null) {
                logger.debug("SS fuzzy: 候选 {} 条但无归一化相等项 query='{}'", candidates.size(), searchTerm);
                return null;
            }
            String chosenId = chosen.get("id");
            if (chosenId == null || chosenId.isEmpty()) {
                return null;
            }
            logger.info("SS fuzzy 归一化命中: query='{}' 归一化='{}' 候选 nom='{}' (gameid={})",
                    searchTerm, normQuery, chosen.get("nom"), chosenId);
            return callJeuInfosByIdQuietly(chosenId, systemId);
        } catch (Exception e) {
            logger.warn("SS fuzzy 兜底异常(忽略): {}", e.getMessage());
            return null;
        }
    }

    /** 调用 jeuRecherche.php 拉同系统候选（id、nom 优先 ss/eu 区域名） */
    private List<Map<String, String>> callJeuRecherche(Integer systemId, String searchTerm) {
        List<Map<String, String>> out = new ArrayList<>();
        try {
            HttpUrl parsed = HttpUrl.parse(scraperConfig.getBaseUrl() + "/api2/jeuRecherche.php");
            if (parsed == null) {
                return out;
            }
            HttpUrl.Builder ub = parsed.newBuilder();
            ub.addQueryParameter("devid", scraperConfig.getDevPseudo());
            ub.addQueryParameter("devpassword", scraperConfig.getDevPassword());
            ub.addQueryParameter("softname", SOFT_NAME);
            ub.addQueryParameter("output", "json");
            Map<String, String> settings = scraperSettingsService.getSettings();
            if (settings.containsKey("username") && settings.get("username") != null && !settings.get("username").isEmpty()) {
                ub.addQueryParameter("ssid", settings.get("username"));
            }
            if (settings.containsKey("password") && settings.get("password") != null && !settings.get("password").isEmpty()) {
                ub.addQueryParameter("sspassword", settings.get("password"));
            }
            ub.addQueryParameter("systemeid", systemId.toString());
            ub.addQueryParameter("recherche", searchTerm);
            String response = executeRequest(ub.build().toString());
            if (response == null || response.isEmpty()) {
                return out;
            }
            JsonNode root = objectMapper.readTree(response);
            JsonNode jeuxNode = root.path("response").path("jeux");
            if (!jeuxNode.isArray()) {
                return out;
            }
            for (JsonNode jn : jeuxNode) {
                Map<String, String> m = new HashMap<>();
                if (jn.has("id")) {
                    m.put("id", jn.get("id").asText());
                }
                String nom = null;
                JsonNode nomsNode = jn.path("noms");
                if (nomsNode.isArray()) {
                    for (JsonNode nn : nomsNode) {
                        String region = nn.path("region").asText("");
                        String text = nn.path("text").asText("");
                        if (text.isEmpty()) {
                            continue;
                        }
                        if ("ss".equals(region) || "eu".equals(region)) {
                            nom = text;
                            break;
                        }
                        if (nom == null) {
                            nom = text;
                        }
                    }
                }
                if (nom == null && jn.has("nom")) {
                    nom = jn.get("nom").asText("");
                }
                m.put("nom", nom);
                out.add(m);
            }
        } catch (ScreenScraperApiException e) {
            logger.warn("SS fuzzy jeuRecherche 失败: HTTP {}", e.getStatusCode());
        } catch (Exception e) {
            logger.warn("SS fuzzy jeuRecherche 异常: {}", e.getMessage());
        }
        return out;
    }

    /** 以 gameid 拉完整 jeu 节点（fuzzy 兜底，无 crc/romnom 参与，失败静默返回 null） */
    private JsonNode callJeuInfosByIdQuietly(String gameId, Integer systemId) {
        try {
            HttpUrl parsed = HttpUrl.parse(scraperConfig.getBaseUrl() + "/api2/jeuInfos.php");
            if (parsed == null) {
                return null;
            }
            HttpUrl.Builder ub = parsed.newBuilder();
            ub.addQueryParameter("devid", scraperConfig.getDevPseudo());
            ub.addQueryParameter("devpassword", scraperConfig.getDevPassword());
            ub.addQueryParameter("softname", SOFT_NAME);
            ub.addQueryParameter("output", "json");
            Map<String, String> settings = scraperSettingsService.getSettings();
            if (settings.containsKey("username") && settings.get("username") != null && !settings.get("username").isEmpty()) {
                ub.addQueryParameter("ssid", settings.get("username"));
            }
            if (settings.containsKey("password") && settings.get("password") != null && !settings.get("password").isEmpty()) {
                ub.addQueryParameter("sspassword", settings.get("password"));
            }
            ub.addQueryParameter("systemeid", systemId.toString());
            ub.addQueryParameter("gameid", gameId);
            String response = executeRequest(ub.build().toString());
            if (response == null || response.isEmpty()) {
                return null;
            }
            JsonNode root = objectMapper.readTree(response);
            JsonNode jeu = root.path("response").path("jeu");
            return (jeu.isMissingNode() || jeu.isNull()) ? null : jeu;
        } catch (Exception e) {
            logger.warn("SS fuzzy jeuInfos-by-gameid 异常: {}", e.getMessage());
            return null;
        }
    }

    // ==================== HTTP 执行 ====================

    private String executeRequest(String url) throws ScreenScraperApiException {
        try {
            acquireClientRateLimit();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ScreenScraperApiException(-1, "请求被中断");
        }
        try {
            Request request = new Request.Builder().url(url).get().build();
            try (Response response = httpClient.newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    int statusCode = response.code();
                    String statusDesc = ScreenScraperStatusHandler.getStatusInfo(statusCode).getDescription();
                    logger.warn("SS HTTP 请求失败: status={}, desc={}", statusCode, statusDesc);
                    throw new ScreenScraperApiException(statusCode, statusDesc);
                }
                return response.body() != null ? response.body().string() : null;
            }
        } catch (ScreenScraperApiException e) {
            throw e;
        } catch (IOException e) {
            logger.warn("SS HTTP 请求异常: {}", e.getMessage());
            throw new ScreenScraperApiException(-1, "网络请求失败: " + e.getMessage());
        }
    }

    /** 客户端限流（RateLimitCounter）；被限流时小步等待并检查中断 */
    private void acquireClientRateLimit() throws InterruptedException {
        while (!rateLimitCounter.tryAcquire()) {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException();
            }
            Thread.sleep(50);
        }
    }

    // ==================== 错误语义映射 ====================

    private ResolveResult mapApiException(ScreenScraperApiException e) {
        int code = e.getStatusCode();
        if (code == 404) {
            return ResolveResult.notFound("未找到游戏 (404)");
        }
        if (ScreenScraperStatusHandler.isRateLimitError(code)) {
            return ResolveResult.rateLimited(code, ScreenScraperStatusHandler.getLimitWarningMessage(code));
        }
        if (ScreenScraperStatusHandler.shouldStopImmediately(code)) {
            return ResolveResult.fatal(code, ScreenScraperStatusHandler.getLimitWarningMessage(code));
        }
        return ResolveResult.failed("ScreenScraper API 错误 (" + code + "): " + e.getMessage());
    }

    private FetchOutcome mapFetchStatus(int code, String desc) {
        if (code == 404) {
            return FetchOutcome.notFound("媒体文件不存在 (404)");
        }
        if (ScreenScraperStatusHandler.isRateLimitError(code)) {
            return FetchOutcome.rateLimited(code, ScreenScraperStatusHandler.getLimitWarningMessage(code));
        }
        if (ScreenScraperStatusHandler.shouldStopImmediately(code)) {
            return FetchOutcome.fatal(code, ScreenScraperStatusHandler.getLimitWarningMessage(code));
        }
        return FetchOutcome.failed("媒体下载 HTTP " + code + ": " + desc);
    }

    // ==================== 文字信息提取 ====================

    private ScrapedGameInfo buildGameInfo(JsonNode jeu, String language) {
        ScrapedGameInfo info = new ScrapedGameInfo();
        if (jeu == null) {
            return info;
        }
        String preferredLang = getLanguageMapping(language);
        if (jeu.has("id")) {
            info.setSourceGameId(jeu.get("id").asText());
        }
        // 名称 + 中文翻译名
        if (jeu.has("noms") && jeu.get("noms").isArray()) {
            String gameName = extractTextFromRegionArray(jeu.get("noms"), preferredLang);
            if (gameName == null || gameName.isEmpty()) {
                gameName = extractTextFromRegionArray(jeu.get("noms"), "wor");
            }
            if (gameName != null && !gameName.isEmpty()) {
                info.setName(gameName);
            }
            if (!"zh".equals(preferredLang)) {
                String translatedName = extractTextFromRegionArray(jeu.get("noms"), "zh");
                if (translatedName != null && !translatedName.isEmpty() && !translatedName.equals(gameName)) {
                    info.setTranslatedName(translatedName);
                }
            }
        }
        if (jeu.has("editeur")) {
            info.setPublisher(getTextValue(jeu.get("editeur")));
        }
        if (jeu.has("developpeur")) {
            info.setDeveloper(getTextValue(jeu.get("developpeur")));
        }
        if (jeu.has("joueurs")) {
            info.setPlayers(getTextValue(jeu.get("joueurs")));
        }
        if (jeu.has("note")) {
            String note = getTextValue(jeu.get("note"));
            if (note != null) {
                try {
                    info.setRating(Double.parseDouble(note));
                } catch (NumberFormatException e) {
                    logger.warn("解析评分失败: {}", note);
                }
            }
        }
        // 类型：genres[] 每项 noms 按 preferredLang 取文本非空才入，拼接 ", "
        if (jeu.has("genres") && jeu.get("genres").isArray()) {
            StringBuilder genreBuilder = new StringBuilder();
            StringBuilder genreIdBuilder = new StringBuilder();
            for (JsonNode genreNode : jeu.get("genres")) {
                if (!genreNode.isObject()) {
                    continue;
                }
                String genreText = extractTextFromRegionArray(genreNode.get("noms"), preferredLang);
                if (genreText == null || genreText.isEmpty()) {
                    continue;
                }
                String genreId = genreNode.has("id") ? genreNode.get("id").asText() : "";
                if (genreBuilder.length() > 0) {
                    genreBuilder.append(", ");
                }
                if (genreIdBuilder.length() > 0) {
                    genreIdBuilder.append(", ");
                }
                genreBuilder.append(genreText);
                genreIdBuilder.append(isInvalidText(genreId) ? "" : genreId);
            }
            info.setGenre(genreBuilder.toString());
            info.setGenreid(genreIdBuilder.toString());
        }
        // 简介 + 中文翻译简介
        if (jeu.has("synopsis") && jeu.get("synopsis").isArray()) {
            String desc = extractTextFromRegionArray(jeu.get("synopsis"), preferredLang);
            if (desc == null || desc.isEmpty()) {
                desc = extractTextFromRegionArray(jeu.get("synopsis"), "wor");
            }
            if (desc != null && !desc.isEmpty()) {
                info.setDesc(desc);
            }
            if (!"zh".equals(preferredLang)) {
                String translatedDesc = extractTextFromRegionArray(jeu.get("synopsis"), "zh");
                if (translatedDesc != null && !translatedDesc.isEmpty() && !translatedDesc.equals(desc)) {
                    info.setTranslatedDesc(translatedDesc);
                }
            }
        }
        if (jeu.has("dates") && jeu.get("dates").isArray()) {
            String releaseDate = extractDateFromRegionArray(jeu.get("dates"), "wor");
            if (releaseDate != null && !releaseDate.isEmpty()) {
                info.setReleasedate(releaseDate);
            }
        }
        return info;
    }

    /** 语种代码 → ScreenScraper 区域代码（默认 wor） */
    private String getLanguageMapping(String language) {
        if (language == null || language.isEmpty()) {
            return "wor";
        }
        return switch (language.toLowerCase()) {
            case "cn", "zh" -> "zh";
            case "en" -> "en";
            case "jp", "ja" -> "ja";
            case "fr" -> "fr";
            case "de" -> "de";
            case "es" -> "es";
            case "it" -> "it";
            case "pt" -> "pt";
            case "kr", "ko" -> "ko";
            case "tw" -> "zh";
            case "ru" -> "ru";
            case "nl" -> "nl";
            case "pl" -> "pl";
            case "se", "sv" -> "sv";
            default -> "wor";
        };
    }

    private boolean isInvalidText(String text) {
        if (text == null || text.isEmpty()) {
            return true;
        }
        String trimmed = text.trim().toLowerCase();
        return trimmed.isEmpty()
                || "null".equals(trimmed)
                || "nil".equals(trimmed)
                || "n/a".equals(trimmed)
                || "none".equals(trimmed)
                || "n/a".equals(trimmed.replaceAll("[^a-z/]", ""))
                || "<null>".equals(trimmed)
                || "&lt;null&gt;".equals(trimmed)
                || "undefined".equals(trimmed)
                || "unknown".equals(trimmed);
    }

    private String getTextValue(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        String text;
        if (node.has("text")) {
            text = node.get("text").asText();
        } else if (node.isTextual()) {
            text = node.asText();
        } else {
            return null;
        }
        if (isInvalidText(text)) {
            return null;
        }
        return text.trim();
    }

    /** 从区域/语种数组提取指定区域文本（region 或 langue 键均可） */
    private String extractTextFromRegionArray(JsonNode arrayNode, String preferredRegion) {
        if (arrayNode == null || !arrayNode.isArray()) {
            return null;
        }
        String fallback = null;
        for (JsonNode item : arrayNode) {
            String region = item.has("region") ? item.get("region").asText().toLowerCase()
                    : item.has("langue") ? item.get("langue").asText().toLowerCase()
                    : "wor";
            String text = item.has("text") ? item.get("text").asText() : null;
            if (isInvalidText(text)) {
                continue;
            }
            if (region.equals(preferredRegion.toLowerCase())) {
                return text.trim();
            }
            if (fallback == null && region.equals("en")) {
                fallback = text;
            }
            if (fallback == null) {
                fallback = text;
            }
        }
        return fallback != null ? fallback.trim() : null;
    }

    /** 从日期数组提取指定区域日期（dates 用 text 键，date 键兼容旧格式） */
    private String extractDateFromRegionArray(JsonNode arrayNode, String preferredRegion) {
        if (arrayNode == null || !arrayNode.isArray()) {
            return null;
        }
        String fallback = null;
        for (JsonNode item : arrayNode) {
            String region = item.has("region") ? item.get("region").asText().toLowerCase() : "wor";
            String date = item.has("date") ? item.get("date").asText()
                    : item.has("text") ? item.get("text").asText()
                    : null;
            if (isInvalidText(date)) {
                continue;
            }
            if (region.equals(preferredRegion.toLowerCase())) {
                return date.trim();
            }
            if (fallback == null) {
                fallback = date;
            }
        }
        return fallback != null ? fallback.trim() : null;
    }

    // ==================== 媒体清单构建 ====================

    /**
     * 从 jeu.medias 构建待下载媒体项（对齐旧 enqueueMediaTasksFromGameInfo 语义）：
     * 按类型去重（优先区域优先，非优先区域仅在缺该类时补位）、每类一条、
     * 跳过不可下载/无法映射到 game 字段的类型；路径 {sys}/{ssGameId}/{type}.{ext}。
     */
    private List<MediaItem> buildMediaItems(JsonNode jeu, Game game, Integer systemId, ResolveOptions opts, Long ssGameId) {
        List<MediaItem> items = new ArrayList<>();
        if (jeu == null) {
            return items;
        }
        JsonNode medias = jeu.get("medias");
        if (medias == null || !medias.isArray() || medias.size() == 0) {
            return items;
        }
        String preferredRegion = (opts != null && opts.getRegion() != null && !opts.getRegion().isEmpty())
                ? opts.getRegion().toLowerCase() : "wor";
        boolean scrapeAll = opts != null && opts.isScrapeAllMedia();
        List<String> requestedTypes = opts != null ? opts.getMediaTypes() : null;

        Map<String, JsonNode> preferredMap = new LinkedHashMap<>();
        Map<String, JsonNode> fallbackMap = new LinkedHashMap<>();
        for (JsonNode media : medias) {
            if (!media.has("type") || !media.has("url")) {
                continue;
            }
            String type = media.get("type").asText();
            String region = media.has("region") ? media.get("region").asText().toLowerCase() : "wor";
            boolean shouldDownload = false;
            if (scrapeAll) {
                shouldDownload = true;
            } else if (requestedTypes != null) {
                String normalized = GameMediaLinker.mapMediaType(type);
                if (normalized == null) {
                    normalized = type;
                }
                shouldDownload = requestedTypes.contains(type) || requestedTypes.contains(normalized);
            }
            if (!shouldDownload) {
                continue;
            }
            if (region.equals(preferredRegion)) {
                preferredMap.put(type, media);
            } else if (!preferredMap.containsKey(type)) {
                fallbackMap.put(type, media);
            }
        }
        Map<String, JsonNode> selected = new LinkedHashMap<>(preferredMap);
        for (Map.Entry<String, JsonNode> e : fallbackMap.entrySet()) {
            if (!selected.containsKey(e.getKey())) {
                selected.put(e.getKey(), e.getValue());
            }
        }

        for (Map.Entry<String, JsonNode> e : selected.entrySet()) {
            String type = e.getKey();
            JsonNode media = e.getValue();
            MediaType mt = MediaType.fromNomcourt(type);
            if (mt != null && mt.isIgnorable()) {
                continue;
            }
            String gameField = GameMediaLinker.mapMediaTypeToGameField(type);
            if (gameField == null || "ignore".equals(gameField)) {
                continue;
            }
            String format = media.has("format") ? media.get("format").asText() : "png";
            if (isInvalidText(format)) {
                format = "png";
            }
            format = format.toLowerCase();
            String url = media.has("url") ? media.get("url").asText() : null;
            if (isInvalidText(url)) {
                continue;
            }
            String region = media.has("region") ? media.get("region").asText().toLowerCase() : "wor";
            String relativePath = buildRelativePath(game, systemId, ssGameId, type, format);
            items.add(new MediaItem(type, region, format, url, relativePath));
        }
        return items;
    }

    private String buildRelativePath(Game game, Integer systemId, Long ssGameId, String type, String ext) {
        String sys = systemId != null ? String.valueOf(systemId) : "unknown";
        if (ssGameId != null) {
            return sys + "/" + ssGameId + "/" + type + "." + ext;
        }
        return sys + "/local/" + PathResolver.extractGameStem(game) + "/" + type + "." + ext;
    }

    // ==================== 下载辅助 ====================

    /** 为下载 URL 追加/替换用户认证参数（未登录则移除 URL 内旧认证参数） */
    private String addAuthenticationParams(String urlStr) {
        try {
            Map<String, String> settings = scraperSettingsService.getSettings();
            String currentUsername = settings.get("username");
            String currentPassword = settings.get("password");
            boolean isLoggedIn = currentUsername != null && !currentUsername.isEmpty()
                    && currentPassword != null && !currentPassword.isEmpty();

            URL url = new URL(urlStr);
            String protocol = url.getProtocol();
            String host = url.getHost();
            String path = url.getPath();
            String query = url.getQuery();

            StringBuilder newQuery = new StringBuilder();
            if (query != null && !query.isEmpty()) {
                for (String param : query.split("&")) {
                    if (param.startsWith("ssid=") || param.startsWith("sspassword=")) {
                        continue;
                    }
                    if (newQuery.length() > 0) {
                        newQuery.append("&");
                    }
                    newQuery.append(param);
                }
            }
            if (isLoggedIn) {
                if (newQuery.length() > 0) {
                    newQuery.append("&");
                }
                newQuery.append("ssid=").append(currentUsername).append("&sspassword=").append(currentPassword);
            }
            String finalUrl = protocol + "://" + host + path;
            if (newQuery.length() > 0) {
                finalUrl += "?" + newQuery;
            }
            return finalUrl;
        } catch (Exception e) {
            logger.error("处理 URL 认证参数失败: {}", e.getMessage());
            return urlStr;
        }
    }

    /** 日志脱敏：隐藏 ssid / sspassword / devpassword */
    private String maskSensitiveParams(String url) {
        if (url == null || url.isEmpty()) {
            return url;
        }
        return url.replaceAll("ssid=[^&]*", "ssid=***")
                .replaceAll("sspassword=[^&]*", "sspassword=***")
                .replaceAll("devpassword=[^&]*", "devpassword=***");
    }

    /** 覆盖模式：清理同类型其它扩展名旧文件（同媒体类型只保留目标文件） */
    private void cleanupOtherExtensions(Path target, String mediaType) {
        if (mediaType == null) {
            return;
        }
        Path dir = target.getParent();
        if (dir == null || !Files.isDirectory(dir)) {
            return;
        }
        String targetName = target.getFileName().toString();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, mediaType + ".*")) {
            for (Path p : stream) {
                if (p.getFileName().toString().equals(targetName)) {
                    continue;
                }
                try {
                    Files.deleteIfExists(p);
                    logger.info("覆盖模式清理旧媒体文件: {}", p.getFileName());
                } catch (IOException e) {
                    logger.warn("清理旧媒体文件失败: {}, err={}", p.getFileName(), e.getMessage());
                }
            }
        } catch (IOException e) {
            logger.debug("扫描旧媒体文件失败: {}, err={}", dir, e.getMessage());
        }
    }

    // ==================== 通用工具 ====================

    private Integer resolveSystemId(Game game) {
        if (game == null || game.getPlatformId() == null) {
            return null;
        }
        Platform platform = platformService.getPlatformById(game.getPlatformId());
        return platform != null ? platform.getSystemId() : null;
    }

    private boolean isSerialMatchSystem(int systemId) {
        return romDbMatchingConfig != null && romDbMatchingConfig.isWhitelisted(systemId);
    }

    /** ROM 文件名 → 游戏名（去扩展名 + 去尾部 (...) / [...] 标签，对齐旧 extractGameName） */
    private String extractGameNameFromPath(String filePath) {
        if (filePath == null || filePath.isEmpty()) {
            return null;
        }
        try {
            String fileName = Paths.get(filePath).getFileName().toString();
            int lastDot = fileName.lastIndexOf('.');
            if (lastDot > 0) {
                fileName = fileName.substring(0, lastDot);
            }
            fileName = fileName.replaceAll("\\s*\\([^)]*\\)$", "");
            fileName = fileName.replaceAll("\\s*\\[[^\\]]*\\]$", "");
            return fileName;
        } catch (Exception e) {
            return null;
        }
    }

    private long resolveFileSize(String filePath) {
        if (filePath == null || filePath.isEmpty()) {
            return 0;
        }
        try {
            Path p = Paths.get(filePath);
            return Files.isRegularFile(p) ? Files.size(p) : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    /** doSearch 内部结果载体 */
    private static class SearchOutcome {
        JsonNode jeu;
        boolean fuzzyHit;
        String extractedSerial;
        ResolveResult error;
    }
}

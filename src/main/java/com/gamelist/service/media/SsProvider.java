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
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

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
import com.gamelist.model.MediaJobParams;
import com.gamelist.model.MediaType;
import com.gamelist.model.Platform;
import com.gamelist.model.RomDb;
import com.gamelist.service.GameCrcService;
import com.gamelist.service.GameManifestService;
import com.gamelist.service.GameService;
import com.gamelist.service.PlatformService;
import com.gamelist.service.RomDbService;
import com.gamelist.service.ScrapeStatus;
import com.gamelist.service.SsRomIndexService;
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
 *   <li>{@link #identify}：定位 SS 游戏（jeuInfos/缓存），一次请求多产（jeu 暂存 ctx.payload）；</li>
 *   <li>{@link #fetchInfo}：从 payload 提取文字信息 + manifest 缓存/父 rom 投影；</li>
 *   <li>{@link #listMedia}：从 payload 构建媒体清单；</li>
 *   <li>{@link #fetch}：HTTP GET 下载单媒体到目标路径（tmp + ATOMIC_MOVE），R2 覆盖语义；</li>
 *   <li>{@link #afterInfoApplied}：SS 专属字段写回（ssGameId/discSerial/manifest）与 local→匹配目录迁移。</li>
 * </ul>
 */
@Component
public class SsProvider implements MediaSourceProvider {

    private static final Logger logger = LoggerFactory.getLogger(SsProvider.class);

    public static final String SOURCE_ID = "ss";
    private static final String SOFT_NAME = "FrontendKiller";

    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();
    /** 客户端限流按账号隔离（账号级资源，不再全局单例） */
    private final Map<Long, RateLimitCounter> rateLimitCounters = new ConcurrentHashMap<>();
    /** 最近一次 ssuser 响应的 maxthreads（按账号缓存；0=已知不可用） */
    private final Map<Long, Integer> maxThreadsByAccount = new ConcurrentHashMap<>();

    @Autowired
    private ScreenScraperConfig scraperConfig;

    @Autowired
    private ScrapeStatus scrapeStatus;

    @Autowired
    private SourceQuotaRegistry quotaRegistry;

    @Autowired
    private GameManifestService gameManifestService;

    @Autowired
    private GameCrcService gameCrcService;

    @Autowired
    private PlatformService platformService;

    @Autowired
    private GameMediaLinker gameMediaLinker;

    @Autowired
    private SystemSettingsService systemSettingsService;

    @Autowired(required = false)
    private RomDbService romDbService;

    @Autowired(required = false)
    private RomDbMatchingConfig romDbMatchingConfig;

    @Autowired
    private RegionResolver regionResolver;

    @Autowired
    private SsRomIndexService ssRomIndexService;

    @Autowired
    private GameService gameService;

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
    public SourceDescriptor descriptor() {
        SourceDescriptor d = new SourceDescriptor();
        d.setSourceId(SOURCE_ID);
        d.setDisplayName("ScreenScraper");
        d.setDescriptionKey("scrape.source.ss.desc");
        d.setConcurrencyAdjustable(false);
        d.setSupportsText(true);
        d.setSupportsMedia(true);

        // 凭据字段（系统设置「添加刮削源」/ 账号弹窗通用渲染）
        d.getCredentialFields().add(new FieldSpec("username", "settings.scraper.username", FieldSpec.TYPE_TEXT).required(true));
        d.getCredentialFields().add(new FieldSpec("password", "settings.scraper.password", FieldSpec.TYPE_PASSWORD).required(true));

        // 源专属选项（刮削弹窗选项区通用渲染）
        FieldSpec language = new FieldSpec("language", "scrape.option.language", FieldSpec.TYPE_SELECT)
                .group("scrape.group.basic").defaultValue("cn");
        for (String lang : new String[] {"cn", "en", "jp", "fr", "de", "es", "it", "pt", "kr", "tw", "ru", "nl", "pl", "se"}) {
            language.option(lang, "scrape.lang." + lang);
        }
        FieldSpec region = new FieldSpec("region", "scrape.option.region", FieldSpec.TYPE_SELECT)
                .group("scrape.group.basic").defaultValue(RegionResolver.OPTION_AUTO);
        region.option(RegionResolver.OPTION_AUTO, "scrape.region.auto");
        for (String r : new String[] {"wor", "ss", "eu", "us", "jp", "fr", "de", "sp", "it", "br", "kr", "cn", "tw", "au", "uk", "se", "nl", "asi"}) {
            region.option(r, "scrape.region." + r);
        }
        FieldSpec fields = new FieldSpec("fieldsToUpdate", "scrape.option.fieldsToUpdate", FieldSpec.TYPE_MULTI_SELECT)
                .group("scrape.group.text");
        for (String f : new String[] {"name", "translatedName", "desc", "translatedDesc", "developer", "publisher",
                "genre", "players", "rating", "releasedate"}) {
            fields.option(f, "scrape.field." + f);
        }
        FieldSpec mediaTypes = new FieldSpec("mediaTypes", "scrape.option.mediaTypes", FieldSpec.TYPE_MULTI_SELECT)
                .group("scrape.group.media");
        for (MediaType mt : MediaType.getDownloadableTypes()) {
            mediaTypes.option(mt.getNomcourt(), null);
        }
        FieldSpec scrapeAll = new FieldSpec("scrapeAllMedia", "scrape.option.scrapeAllMedia", FieldSpec.TYPE_CHECKBOX)
                .group("scrape.group.media").defaultValue(Boolean.FALSE);
        d.getOptions().add(language);
        d.getOptions().add(region);
        d.getOptions().add(fields);
        d.getOptions().add(mediaTypes);
        d.getOptions().add(scrapeAll);
        return d;
    }

    @Override
    public boolean isAvailable(SourceAccount account) {
        if (isBlank(scraperConfig.getBaseUrl())
                || isBlank(scraperConfig.getDevPseudo())
                || isBlank(scraperConfig.getDevPassword())) {
            return false;
        }
        if (account == null || !account.isEnabled()) {
            return false;
        }
        return account.hasCredential("username") && account.hasCredential("password");
    }

    @Override
    public int declareConcurrency(SourceAccount account) {
        Long key = accountKey(account);
        Integer cached = maxThreadsByAccount.get(key);
        if (cached != null) {
            return cached;
        }
        return fetchUserMaxThreads(account, false);
    }

    @Override
    public QuotaSnapshot quotaSnapshot(SourceAccount account) {
        Long accountId = account != null ? account.getId() : null;
        QuotaSnapshot stored = quotaRegistry.get(accountId);
        QuotaSnapshot q = stored != null ? stored : new QuotaSnapshot();
        q.setSource(SOURCE_ID);
        q.setAccountId(accountId);
        if (q.getUnit() == null) {
            q.setUnit("day");
        }
        if (q.getResetAtEpochMs() == null) {
            q.setResetAtEpochMs(nextMidnightEpochMs());
        }
        Integer concurrency = maxThreadsByAccount.get(accountKey(account));
        if (concurrency != null) {
            q.setConcurrency(concurrency);
        }
        return q;
    }

    @Override
    public QuotaSnapshot checkQuota(SourceAccount account) {
        if (account == null) {
            throw new IllegalArgumentException("缺少数据源账号");
        }
        int maxThreads = fetchUserMaxThreads(account, true);
        // 响应未携带 ssuser 节点时也把并发写回快照
        if (account.getId() != null) {
            quotaRegistry.update(account.getId(), SOURCE_ID, s -> s.setConcurrency(maxThreads));
        }
        QuotaSnapshot q = quotaSnapshot(account);
        q.setConcurrency(maxThreads);
        if (q.getExtras() == null) {
            q.setExtras(new LinkedHashMap<>());
        }
        if (maxThreads <= 0) {
            q.getExtras().put("warning", "ScreenScraper 返回并发配额为 0，当前账号状态不允许刮削");
        }
        return q;
    }

    /** 清理运行时缓存（系统设置「清理所有缓存」调用）：下次刮削重新查询 SS 并发上限 */
    public void clearCachedMaxThreads() {
        maxThreadsByAccount.clear();
    }

    /** 账号级 Map key（无账号用 -1L 占位） */
    private static Long accountKey(SourceAccount account) {
        return account != null && account.getId() != null ? account.getId() : -1L;
    }

    private RateLimitCounter rateLimitCounter(SourceAccount account) {
        return rateLimitCounters.computeIfAbsent(accountKey(account), k -> new RateLimitCounter());
    }

    /** 从 ssuser 节点回写账号级并发缓存、配额快照与兼容门面（默认账号） */
    private void recordSsuser(SourceAccount account, JsonNode ssuserNode) {
        if (ssuserNode == null || ssuserNode.isMissingNode() || ssuserNode.isNull()) {
            return;
        }
        Integer maxThreads = ssuserNode.has("maxthreads") ? ssuserNode.get("maxthreads").asInt() : null;
        if (maxThreads != null) {
            maxThreadsByAccount.put(accountKey(account), maxThreads);
        }
        Long accountId = account != null ? account.getId() : null;
        if (accountId != null) {
            quotaRegistry.update(accountId, SOURCE_ID, q -> {
                if (ssuserNode.has("requeststoday")) {
                    q.setUsed(ssuserNode.get("requeststoday").asLong(0));
                }
                if (ssuserNode.has("maxrequeststoday")) {
                    q.setLimit(ssuserNode.get("maxrequeststoday").asLong(0));
                }
                if (q.getUsed() != null && q.getLimit() != null) {
                    q.setRemaining(Math.max(0L, q.getLimit() - q.getUsed()));
                }
                q.setUnit("day");
                if (ssuserNode.has("maxrequestpermin")) {
                    q.setPerMinuteLimit(ssuserNode.get("maxrequestpermin").asLong(0));
                }
                if (maxThreads != null) {
                    q.setConcurrency(maxThreads);
                }
                q.setResetAtEpochMs(nextMidnightEpochMs());
                Map<String, Object> extras = q.getExtras();
                if (extras == null) {
                    extras = new LinkedHashMap<>();
                    q.setExtras(extras);
                }
                if (ssuserNode.has("requestskotoday")) {
                    extras.put("requestsKoToday", ssuserNode.get("requestskotoday").asInt(0));
                }
                if (ssuserNode.has("maxdownloadspeed")) {
                    extras.put("maxDownloadSpeed", ssuserNode.get("maxdownloadspeed").asInt(0));
                }
                if (ssuserNode.has("niveau")) {
                    extras.put("userNiveau", ssuserNode.get("niveau").asText(""));
                }
                if (ssuserNode.has("contribution")) {
                    extras.put("userContribution", ssuserNode.get("contribution").asText(""));
                }
                extras.put("requestsToday", q.getUsed() != null ? q.getUsed() : 0L);
            });
        }
        // 兼容门面 ScrapeStatus：指向默认 SS 账号快照
        if (account == null || account.isDefault()) {
            scrapeStatus.updateQuotaFromSsuser(ssuserNode);
        }
    }

    /** 次日 0 点时间戳（SS 每日配额重置时间） */
    private static long nextMidnightEpochMs() {
        return LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    // ==================== 动作插槽：① identify ====================

    @Override
    public ResolveResult identify(ScrapeContext ctx, Game game, GameIdentity identity) {
        if (game == null) {
            return ResolveResult.failed("游戏为空");
        }
        if (ctx == null || ctx.getAccount() == null) {
            return ResolveResult.failed("缺少 ScreenScraper 账号");
        }
        SourceAccount account = ctx.getAccount();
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

        ResolveOptions opts = resolveOptions(ctx);
        // 自动区域：手选项（auto 除外）直接生效，否则按编号/文件头 → 文件名括号标签解析
        List<String> targetRegions = regionResolver.resolveTargetRegions(resolveGameFilePath(game), systemId, opts.getRegion());
        JsonNode jeu;
        boolean fuzzyHit = false;
        String extractedSerial = null;
        Long existingSsGameId = game.getSsGameId();
        boolean alreadyScraped = Boolean.TRUE.equals(game.getScraped());

        try {
            if (existingSsGameId != null) {
                // 已有源 ID：优先 manifest 缓存（0 请求），miss 再按 gameid 拉取并落缓存（同 ssid 并发合并）
                jeu = gameManifestService.getOrFetchGame(existingSsGameId, systemId, true,
                        account.credential("username"), account.credential("password"));
                if (jeu == null) {
                    return ResolveResult.failed("拉取 ScreenScraper 游戏信息失败: gameid=" + existingSsGameId);
                }
            } else if (alreadyScraped) {
                return ResolveResult.skipped("游戏已刮削且没有 ScreenScraper ID，跳过");
            } else {
                // B2：本地 ROM 索引优先匹配（system_id + crc32/md5 → ss_game_id），命中直接用本地 manifest（0 请求）
                boolean localConflict = false;
                JsonNode localJeu = null;
                try {
                    String filePath = resolveGameFilePath(game);
                    long fileSize = resolveFileSize(filePath);
                    SsRomIndexService.LocalResolution lr = ssRomIndexService.resolveLocal(
                            systemId, crc, game.getMd5(), filePath,
                            fileSize > 0 ? fileSize : null, targetRegions);
                    if (lr.isConflict()) {
                        localConflict = true;
                        logger.info("本地 ROM 索引冲突（多候选无法消歧，不联网）: gameId={}, systemId={}, crc={}, candidates={}",
                                game.getId(), systemId, crc, lr.getCandidateSsGameIds());
                    } else if (lr.getSelectedSsGameId() != null) {
                        localJeu = gameManifestService.getCachedGame(lr.getSelectedSsGameId());
                        if (localJeu == null) {
                            logger.warn("本地 ROM 索引命中但 manifest 缺失/畸形，回退联网搜索: gameId={}, ssGameId={}",
                                    game.getId(), lr.getSelectedSsGameId());
                        } else {
                            logger.info("本地 ROM 索引命中（零请求）: gameId={}, systemId={}, crc={} → ssGameId={}",
                                    game.getId(), systemId, crc, lr.getSelectedSsGameId());
                        }
                    }
                } catch (Exception e) {
                    logger.warn("本地 ROM 索引匹配异常(回退联网搜索): gameId={}, err={}", game.getId(), e.getMessage());
                }
                if (localConflict) {
                    // 本地冲突（B2 方案 A）：不自动落元数据、不联网，打疑似标识交给确认弹窗人工选择
                    markLocalConflict(game);
                    return ResolveResult.skipped("本地 ROM 索引命中多个候选（本地冲突），请在游戏列表点击黄色标识确认正确匹配");
                }
                if (localJeu != null) {
                    jeu = localJeu;
                } else {
                    SearchOutcome so = doSearch(account, game, systemId, opts, crc, targetRegions);
                    if (so.error != null) {
                        return so.error;
                    }
                    jeu = so.jeu;
                    fuzzyHit = so.fuzzyHit;
                    extractedSerial = so.extractedSerial;
                    if (jeu == null) {
                        return ResolveResult.notFound("未找到游戏");
                    }
                    // 搜索拿到的 jeu 顺手落缓存（零额外请求，供共享同一 SS 元数据的其它本地版本复用）
                    try {
                        if (jeu.has("id")) {
                            gameManifestService.storeManifest(Long.valueOf(jeu.get("id").asText()), jeu);
                        }
                    } catch (Exception e) {
                        logger.debug("identify 顺带缓存 manifest 失败(忽略): gameId={}, err={}", game.getId(), e.getMessage());
                    }
                }
            }
        } catch (ScreenScraperApiException e) {
            return mapApiException(e);
        } catch (Exception e) {
            logger.error("SS identify 异常: gameId={}, err={}", game.getId(), e.getMessage(), e);
            return ResolveResult.failed("解析清单失败: " + e.getMessage());
        }

        // 填充 item 级上下文（②③ 直接复用，0 额外请求）
        String sourceGameId = jeu.has("id") ? jeu.get("id").asText()
                : (existingSsGameId != null ? String.valueOf(existingSsGameId) : null);
        ctx.setSourceGameId(sourceGameId);
        ctx.setSourceSystemId(String.valueOf(systemId));
        ctx.setFuzzyHit(fuzzyHit);
        ctx.setDiscSerial(extractedSerial);
        ctx.putPayload("jeu", jeu);
        ctx.putPayload("systemId", systemId);
        ctx.putPayload("targetRegions", targetRegions);
        if (crc != null) {
            ctx.putPayload("crc", crc);
        }
        return ResolveResult.found(null, null);
    }

    // ==================== 动作插槽：② fetchInfo ====================

    @Override
    public ResolveResult fetchInfo(ScrapeContext ctx, Game game) {
        if (ctx == null) {
            return ResolveResult.failed("缺少刮削上下文");
        }
        JsonNode jeu = payloadJeu(ctx);
        if (jeu == null) {
            return ResolveResult.failed("缺少 ScreenScraper 游戏数据（identify 未完成）");
        }
        ResolveOptions opts = resolveOptions(ctx);
        Integer infoSystemId = payloadSystemId(ctx);
        if ((infoSystemId == null || infoSystemId <= 0) && game != null) {
            infoSystemId = resolveSystemId(game);
        }
        List<String> targetRegions = targetRegionsFor(ctx, game, infoSystemId, opts);
        // 文件名语言标记区域（如 (Ja) → jp）：名称取值排在目标区域之后、界面语言之前
        List<String> fileLanguageRegions = regionResolver.parseLanguageRegionsFromFileName(resolveGameFilePath(game));
        ScrapedGameInfo info = buildGameInfo(jeu, opts.getLanguage(), targetRegions, fileLanguageRegions);
        if (!isBlank(ctx.getDiscSerial())) {
            info.setDiscSerial(ctx.getDiscSerial());
        }

        // manifest 缓存 + 父 rom 投影
        Long ssGameIdForCache = info.sourceGameIdLong() != null ? info.sourceGameIdLong()
                : (game != null ? game.getSsGameId() : null);
        boolean manifestStored = false;
        if (ssGameIdForCache != null) {
            try {
                manifestStored = gameManifestService.storeManifest(ssGameIdForCache, jeu);
                Object crcPayload = ctx.payloadValue("crc");
                String crc = crcPayload != null ? crcPayload.toString() : (game != null ? game.getCrc32() : null);
                String parentRom = gameManifestService.projectParentRom(jeu, crc);
                info.setParentRom(parentRom);
                ctx.putPayload("parentRom", parentRom);
            } catch (Exception e) {
                logger.warn("SS manifest 缓存/父 rom 投影失败(忽略): gameId={}, err={}",
                        game != null ? game.getId() : null, e.getMessage());
            }
        }
        ctx.setManifestStored(manifestStored);
        ctx.putPayload("manifestStored", manifestStored);
        if (!isBlank(info.getSourceGameId())) {
            ctx.setSourceGameId(info.getSourceGameId());
        }
        return ResolveResult.found(info, null);
    }

    // ==================== 动作插槽：③ listMedia ====================

    @Override
    public ResolveResult listMedia(ScrapeContext ctx, Game game) {
        if (ctx == null) {
            return ResolveResult.failed("缺少刮削上下文");
        }
        JsonNode jeu = payloadJeu(ctx);
        if (jeu == null) {
            return ResolveResult.failed("缺少 ScreenScraper 游戏数据（identify 未完成）");
        }
        Integer systemId = payloadSystemId(ctx);
        if (systemId == null || systemId <= 0) {
            systemId = resolveSystemId(game);
        }
        ResolveOptions opts = resolveOptions(ctx);
        Long ssGameId = null;
        if (!isBlank(ctx.getSourceGameId())) {
            try {
                ssGameId = Long.valueOf(ctx.getSourceGameId().trim());
            } catch (NumberFormatException ignore) {
                // 非数字 ID 按未匹配处理
            }
        }
        if (ssGameId == null && game != null) {
            ssGameId = game.getSsGameId();
        }
        List<String> targetRegions = targetRegionsFor(ctx, game, systemId, opts);
        List<MediaItem> items = buildMediaItems(jeu, game, systemId, opts, ssGameId, targetRegions);
        ResolveResult rr = ResolveResult.found(null, items);
        rr.setFuzzyHit(ctx.isFuzzyHit());
        rr.setSourceSystemId(ctx.getSourceSystemId());
        rr.setManifestStored(ctx.isManifestStored());
        return rr;
    }

    /** 本地冲突（多候选无法消歧）：不落元数据、不联网，仅写疑似标识供确认弹窗人工选择 */
    private void markLocalConflict(Game game) {
        try {
            if (gameService == null) {
                return;
            }
            game.setMatched(false);
            game.setMatchSuspect(true);
            game.setMatchMethod("local_conflict");
            gameService.updateGame(game);
        } catch (Exception e) {
            logger.warn("写入本地冲突疑似标识失败(忽略): gameId={}, err={}", game.getId(), e.getMessage());
        }
    }

    // ==================== ④ 之后：源专属写回 ====================

    @Override
    public void afterInfoApplied(ScrapeContext ctx, Game game) {
        if (ctx == null || game == null) {
            return;
        }
        // 源侧游戏 ID（SS 专属字段：gameId + ssGameId）
        if (!isBlank(ctx.getSourceGameId())) {
            game.setGameId(ctx.getSourceGameId());
            try {
                game.setSsGameId(Long.valueOf(ctx.getSourceGameId().trim()));
            } catch (NumberFormatException ignore) {
                // 非数字不写 ssGameId
            }
        }
        // 光盘序列号
        boolean protect = ctx.getParams() != null && Boolean.TRUE.equals(ctx.getParams().getPreserveLocalData());
        if (!isBlank(ctx.getDiscSerial()) && (!protect || isBlank(game.getDiscSerial()))) {
            game.setDiscSerial(ctx.getDiscSerial());
        }
        // manifest 缓存与父 rom 投影（正常存储成功时复刻旧行为：覆盖 parentRom）
        boolean hasSsId = game.getSsGameId() != null;
        Object parentRomObj = ctx.payloadValue("parentRom");
        String parentRom = parentRomObj != null ? parentRomObj.toString() : null;
        if (hasSsId && (ctx.isManifestStored() || parentRom != null)) {
            game.setParentRom(parentRom);
            game.setCached(ctx.isManifestStored());
        }
        // 未匹配 → 已匹配：local 目录媒体迁移到匹配目录
        if (game.getSsGameId() != null) {
            Integer sysId = parseInteger(ctx.getSourceSystemId());
            if (sysId != null && sysId > 0) {
                try {
                    gameMediaLinker.migrateLocalToMatchedDir(game, sysId, game.getSsGameId());
                } catch (Exception e) {
                    logger.warn("local→匹配目录迁移失败(忽略): gameId={}, err={}", game.getId(), e.getMessage());
                }
            }
        }
    }

    /** 从 ctx.options 解析 SS 选项，options 为空时回退旧 MediaJobParams 字段（兼容旧 PENDING 任务） */
    private ResolveOptions resolveOptions(ScrapeContext ctx) {
        MediaJobParams params = ctx.getParams();
        Map<String, Object> opts = ctx.getOptions();
        List<String> mediaTypes = optStringList(opts, "mediaTypes");
        if (mediaTypes == null && params != null) {
            mediaTypes = params.getMediaTypes();
        }
        boolean scrapeAllMedia = optBoolean(opts, "scrapeAllMedia");
        if (!scrapeAllMedia && params != null) {
            scrapeAllMedia = Boolean.TRUE.equals(params.getScrapeAllMedia());
        }
        String region = optString(opts, "region");
        if (isBlank(region) && params != null) {
            region = params.getRegion();
        }
        String language = optString(opts, "language");
        if (isBlank(language) && params != null) {
            language = params.getLanguage();
        }
        return new ResolveOptions(mediaTypes, scrapeAllMedia, region, language);
    }

    private JsonNode payloadJeu(ScrapeContext ctx) {
        Object o = ctx.payloadValue("jeu");
        return o instanceof JsonNode j ? j : null;
    }

    private Integer payloadSystemId(ScrapeContext ctx) {
        Object o = ctx.payloadValue("systemId");
        if (o instanceof Number n) {
            return n.intValue();
        }
        return parseInteger(o != null ? o.toString() : null);
    }

    /** identify 阶段解析并暂存的目标区域列表；无则返回 null（fetchInfo/listMedia 单独调用时重新解析） */
    private List<String> payloadTargetRegions(ScrapeContext ctx) {
        Object o = ctx.payloadValue("targetRegions");
        if (!(o instanceof List<?> raw)) {
            return null;
        }
        List<String> out = new ArrayList<>();
        for (Object v : raw) {
            if (v != null) {
                out.add(v.toString());
            }
        }
        return out;
    }

    /** fetchInfo/listMedia 共用的目标区域解析：优先复用 identify 暂存结果，否则按 game 重新解析 */
    private List<String> targetRegionsFor(ScrapeContext ctx, Game game, Integer systemId, ResolveOptions opts) {
        List<String> cached = payloadTargetRegions(ctx);
        if (cached != null) {
            return cached;
        }
        String filePath = resolveGameFilePath(game);
        String regionOption = opts != null ? opts.getRegion() : null;
        return regionResolver.resolveTargetRegions(filePath, systemId, regionOption);
    }

    /** 游戏文件绝对路径（absolutePath 优先，回退 path） */
    private static String resolveGameFilePath(Game game) {
        if (game == null) {
            return null;
        }
        String filePath = game.getAbsolutePath();
        if (filePath == null || filePath.isEmpty()) {
            filePath = game.getPath();
        }
        return filePath;
    }

    private static String optString(Map<String, Object> opts, String key) {
        if (opts == null) {
            return null;
        }
        Object v = opts.get(key);
        if (v == null) {
            return null;
        }
        String s = v.toString().trim();
        return s.isEmpty() ? null : s;
    }

    private static boolean optBoolean(Map<String, Object> opts, String key) {
        if (opts == null) {
            return false;
        }
        Object v = opts.get(key);
        if (v instanceof Boolean b) {
            return b;
        }
        return v != null && Boolean.parseBoolean(v.toString());
    }

    private static List<String> optStringList(Map<String, Object> opts, String key) {
        if (opts == null) {
            return null;
        }
        Object v = opts.get(key);
        if (!(v instanceof List<?> raw)) {
            return null;
        }
        List<String> out = new ArrayList<>();
        for (Object o : raw) {
            if (o != null) {
                out.add(o.toString());
            }
        }
        return out;
    }

    private static Integer parseInteger(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ==================== fetch ====================

    @Override
    public FetchOutcome fetch(ScrapeContext ctx, MediaItem item, Path targetPath, boolean overwrite) {
        SourceAccount account = ctx != null ? ctx.getAccount() : null;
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
            acquireClientRateLimit(account);
            String authenticatedUrl = addAuthenticationParams(item.getUrl(), account);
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
     * 查询指定账号的并发上限（等价旧 getUserMaxThreads，按账号隔离）。
     *
     * @param strict true=用于测试/主动校验，失败抛 IllegalStateException（消息可直接展示）；
     *               false=调度/提交路径，失败按默认 1 处理
     */
    private int fetchUserMaxThreads(SourceAccount account, boolean strict) {
        String username = account != null ? account.credential("username") : null;
        String password = account != null ? account.credential("password") : null;
        if (isBlank(username) || isBlank(password)) {
            if (strict) {
                throw new IllegalStateException("未填写 ScreenScraper 用户名或密码");
            }
            logger.warn("账号未设置 ScreenScraper 用户凭证，使用默认线程数 1");
            return 1;
        }
        try {
            HttpUrl parsed = HttpUrl.parse(scraperConfig.getBaseUrl() + "/api2/ssuserInfos.php");
            if (parsed == null) {
                if (strict) {
                    throw new IllegalStateException("ScreenScraper baseUrl 配置非法");
                }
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
            logger.info("调用 ssuserInfos.php 获取用户并发配额... accountId={}", account != null ? account.getId() : null);
            String response;
            try {
                response = executeRequest(url, account);
            } catch (ScreenScraperApiException e) {
                if (strict) {
                    throw new IllegalStateException("ScreenScraper 凭证校验失败 (" + e.getStatusCode() + "): " + e.getMessage());
                }
                logger.error("获取用户信息失败: 状态码={}, 消息={}", e.getStatusCode(), e.getMessage());
                return 1;
            }
            if (response == null || response.isEmpty()) {
                if (strict) {
                    throw new IllegalStateException("ssuserInfos.php 返回空响应");
                }
                logger.warn("ssuserInfos.php 返回空响应，使用默认线程数 1");
                return 1;
            }
            JsonNode root = objectMapper.readTree(response);
            JsonNode responseNode = root.path("response");
            Integer maxThreads = null;
            if (responseNode.has("ssuser")) {
                JsonNode ssuserNode = responseNode.get("ssuser");
                recordSsuser(account, ssuserNode);
                if (ssuserNode.has("maxthreads")) {
                    maxThreads = ssuserNode.get("maxthreads").asInt();
                }
            }
            if (maxThreads == null && responseNode.has("maxthreads")) {
                maxThreads = responseNode.get("maxthreads").asInt();
            }
            if (maxThreads != null) {
                maxThreadsByAccount.put(accountKey(account), maxThreads);
                if (maxThreads <= 0) {
                    logger.warn("ScreenScraper 返回线程配额为 0，当前用户状态不允许刮削");
                    return 0;
                }
                logger.info("获取到 ScreenScraper 用户最大线程数: {}", maxThreads);
                return maxThreads;
            }
            if (strict) {
                throw new IllegalStateException("ssuserInfos.php 未返回 maxthreads");
            }
            logger.warn("ssuserInfos.php 未返回 maxthreads，使用默认线程数 1");
            return 1;
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            if (strict) {
                throw new IllegalStateException("调用 ssuserInfos.php 失败: " + e.getMessage());
            }
            logger.error("调用 ssuserInfos.php 失败: {}", e.getMessage());
            return 1;
        }
    }

    // ==================== 搜索（jeuInfos + fuzzy 兜底） ====================

    private SearchOutcome doSearch(SourceAccount account, Game game, Integer systemId, ResolveOptions opts, String crc,
                                   List<String> targetRegions) {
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
            addUserAuthParams(urlBuilder, account);
            urlBuilder.addQueryParameter("systemeid", systemId.toString());

            String filePath = resolveGameFilePath(game);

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
                // ensureCrc32 返回的是去前导零的归一化值（供身份去重），发送 SS 前必须补齐 8 位，
                // 否则 SS 会以 HTTP 400 拒绝并触发任务强制停止
                String crcParam = GameCrcService.formatCrc8(crcForSS);
                if (crcParam != null) {
                    urlBuilder.addQueryParameter("crc", crcParam);
                }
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
            // 搜索区域：自动解析的首领区域（无线索回退 wor）
            String searchRegion = (targetRegions != null && !targetRegions.isEmpty())
                    ? targetRegions.get(0) : RegionResolver.DEFAULT_REGION;
            urlBuilder.addQueryParameter("region", searchRegion);

            String url = urlBuilder.build().toString();
            logger.info("SS 搜索游戏: gameId={}, url={}", game.getId(), maskSensitiveParams(url));
            String response = executeRequest(url, account);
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
            // ssuser：更新账号级并发缓存 + 配额
            recordSsuser(account, responseNode.get("ssuser"));
            out.extractedSerial = extractedSerial;
            if (responseNode.has("jeu")) {
                out.jeu = responseNode.get("jeu");
                return out;
            }
            // fuzzy 名字兜底：jeuRecherche 拉候选 + 归一化精确相等才要（不做 Top1 猜）
            if (systemSettingsService.getBoolean("ss_fuzzy_name_fallback", true)
                    && romName != null && !romName.isEmpty()) {
                JsonNode fuzzyJeu = tryFuzzyFallbackBySearch(account, romName, systemId);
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

    // ==================== v1.3 fuzzy 名字兜底 ====================

    private JsonNode tryFuzzyFallbackBySearch(SourceAccount account, String queryName, Integer systemId) {
        try {
            String searchTerm = SsNameNormalizer.stripDumpTags(queryName);
            if (searchTerm == null || searchTerm.isEmpty()) {
                searchTerm = queryName;
            }
            List<Map<String, String>> candidates = callJeuRecherche(account, systemId, searchTerm);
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
            return callJeuInfosByIdQuietly(account, chosenId, systemId);
        } catch (Exception e) {
            logger.warn("SS fuzzy 兜底异常(忽略): {}", e.getMessage());
            return null;
        }
    }

    /** 调用 jeuRecherche.php 拉同系统候选（id、nom 优先 ss/eu 区域名） */
    private List<Map<String, String>> callJeuRecherche(SourceAccount account, Integer systemId, String searchTerm) {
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
            addUserAuthParams(ub, account);
            ub.addQueryParameter("systemeid", systemId.toString());
            ub.addQueryParameter("recherche", searchTerm);
            String response = executeRequest(ub.build().toString(), account);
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
    private JsonNode callJeuInfosByIdQuietly(SourceAccount account, String gameId, Integer systemId) {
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
            addUserAuthParams(ub, account);
            ub.addQueryParameter("systemeid", systemId.toString());
            ub.addQueryParameter("gameid", gameId);
            String response = executeRequest(ub.build().toString(), account);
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

    private String executeRequest(String url, SourceAccount account) throws ScreenScraperApiException {
        try {
            acquireClientRateLimit(account);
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

    /** 客户端限流（按账号 RateLimitCounter）；被限流时小步等待并检查中断 */
    private void acquireClientRateLimit(SourceAccount account) throws InterruptedException {
        RateLimitCounter counter = rateLimitCounter(account);
        while (!counter.tryAcquire()) {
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

    private ScrapedGameInfo buildGameInfo(JsonNode jeu, String language, List<String> targetRegions,
                                          List<String> fileLanguageRegions) {
        ScrapedGameInfo info = new ScrapedGameInfo();
        if (jeu == null) {
            return info;
        }
        // noms/dates 的 region 键用 SS 真实短名（cn/us/jp/...），genres/synopsis 的 langue 键沿用旧映射
        String preferredTextRegion = RegionResolver.languageToRegion(language);
        String preferredLang = getLanguageMapping(language);
        if (jeu.has("id")) {
            info.setSourceGameId(jeu.get("id").asText());
        }
        // 名称 + 中文翻译名
        if (jeu.has("noms") && jeu.get("noms").isArray()) {
            // 名称取值优先级：目标区域 → 文件名语言标记区域 → 界面语言区域 → wor → ss → 首个有效
            List<String> nomRegions = RegionResolver.buildNameRegionPriority(
                    targetRegions, fileLanguageRegions, preferredTextRegion);
            String gameName = extractTextFromRegions(jeu.get("noms"), nomRegions);
            if (gameName != null && !gameName.isEmpty()) {
                info.setName(gameName);
            }
            if (!"cn".equals(preferredTextRegion)) {
                String translatedName = extractExactRegionText(jeu.get("noms"), "cn");
                if (translatedName == null || translatedName.isEmpty()) {
                    translatedName = extractExactRegionText(jeu.get("noms"), "zh");
                }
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
                String translatedDesc = extractExactRegionText(jeu.get("synopsis"), "zh");
                if (translatedDesc == null || translatedDesc.isEmpty()) {
                    translatedDesc = extractExactRegionText(jeu.get("synopsis"), "cn");
                }
                if (translatedDesc != null && !translatedDesc.isEmpty() && !translatedDesc.equals(desc)) {
                    info.setTranslatedDesc(translatedDesc);
                }
            }
        }
        if (jeu.has("dates") && jeu.get("dates").isArray()) {
            // 发行日期：目标区域（按序）→ wor → ss → 首个有效日期
            List<String> dateRegions = new ArrayList<>();
            if (targetRegions != null) {
                for (String r : targetRegions) {
                    if (r != null && !dateRegions.contains(r)) {
                        dateRegions.add(r);
                    }
                }
            }
            if (!dateRegions.contains(RegionResolver.DEFAULT_REGION)) {
                dateRegions.add(RegionResolver.DEFAULT_REGION);
            }
            if (!dateRegions.contains("ss")) {
                dateRegions.add("ss");
            }
            String releaseDate = extractDateFromRegions(jeu.get("dates"), dateRegions);
            if (releaseDate != null && !releaseDate.isEmpty()) {
                info.setReleasedate(releaseDate);
            }
        }
        return info;
    }

    /** 语种代码 → synopsis/genres 的 langue 代码（默认 wor） */
    private String getLanguageMapping(String language) {
        return RegionResolver.languageToLangue(language);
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

    /**
     * 从区域/语种数组精确提取指定区域文本（region 或 langue 键均可）。
     * 未命中指定区域时返回 null，不做任何 fallback：
     * 供中文译名/译简介提取使用，避免 SS 无 zh 数据时把英/其它区域主文本误当译文。
     */
    private String extractExactRegionText(JsonNode arrayNode, String preferredRegion) {
        if (arrayNode == null || !arrayNode.isArray() || preferredRegion == null) {
            return null;
        }
        String target = preferredRegion.toLowerCase();
        for (JsonNode item : arrayNode) {
            String region = item.has("region") ? item.get("region").asText().toLowerCase()
                    : item.has("langue") ? item.get("langue").asText().toLowerCase()
                    : "wor";
            String text = item.has("text") ? item.get("text").asText() : null;
            if (isInvalidText(text)) {
                continue;
            }
            if (region.equals(target)) {
                return text.trim();
            }
        }
        return null;
    }

    /**
     * 按候选区域列表顺序提取文本（region 或 langue 键均可）：
     * 依次精确匹配 preferredRegions[0..n]，全部未命中回退首个有效文本。
     */
    private String extractTextFromRegions(JsonNode arrayNode, List<String> preferredRegions) {
        if (arrayNode == null || !arrayNode.isArray()) {
            return null;
        }
        String firstValid = null;
        for (String pref : preferredRegions) {
            if (pref == null || pref.isEmpty()) {
                continue;
            }
            String target = pref.toLowerCase(Locale.ROOT);
            for (JsonNode item : arrayNode) {
                String region = item.has("region") ? item.get("region").asText().toLowerCase(Locale.ROOT)
                        : item.has("langue") ? item.get("langue").asText().toLowerCase(Locale.ROOT)
                        : "wor";
                String text = item.has("text") ? item.get("text").asText() : null;
                if (isInvalidText(text)) {
                    continue;
                }
                if (firstValid == null) {
                    firstValid = text.trim();
                }
                if (region.equals(target)) {
                    return text.trim();
                }
            }
        }
        return firstValid;
    }

    /**
     * 按候选区域列表顺序提取发行日期（dates 用 text 键，date 键兼容旧格式）：
     * 依次精确匹配 preferredRegions[0..n]，全部未命中回退首个有效日期。
     */
    private String extractDateFromRegions(JsonNode arrayNode, List<String> preferredRegions) {
        if (arrayNode == null || !arrayNode.isArray()) {
            return null;
        }
        String firstValid = null;
        for (String pref : preferredRegions) {
            if (pref == null || pref.isEmpty()) {
                continue;
            }
            String target = pref.toLowerCase(Locale.ROOT);
            for (JsonNode item : arrayNode) {
                String region = item.has("region") ? item.get("region").asText().toLowerCase(Locale.ROOT) : "wor";
                String date = item.has("date") ? item.get("date").asText()
                        : item.has("text") ? item.get("text").asText()
                        : null;
                if (isInvalidText(date)) {
                    continue;
                }
                if (firstValid == null) {
                    firstValid = date.trim();
                }
                if (region.equals(target)) {
                    return date.trim();
                }
            }
        }
        return firstValid;
    }

    // ==================== 媒体清单构建 ====================

    /**
     * 从 jeu.medias 构建待下载媒体项（自动区域优先级语义）：
     * 候选区域 = 目标区域（按序）→ wor → ss，每类型按候选顺序取首个命中，
     * 同 (type,region) 保留首次出现；全部未命中回退原序首个可用媒体；
     * 跳过不可下载/无法映射到 game 字段的类型；路径 {sys}/{ssGameId}/{type}.{ext}。
     */
    private List<MediaItem> buildMediaItems(JsonNode jeu, Game game, Integer systemId, ResolveOptions opts, Long ssGameId,
                                            List<String> targetRegions) {
        List<MediaItem> items = new ArrayList<>();
        if (jeu == null) {
            return items;
        }
        JsonNode medias = jeu.get("medias");
        if (medias == null || !medias.isArray() || medias.size() == 0) {
            return items;
        }
        List<String> priorityRegions = new ArrayList<>();
        if (targetRegions != null) {
            for (String r : targetRegions) {
                if (r != null && !r.isEmpty()) {
                    String lower = r.toLowerCase(Locale.ROOT);
                    if (!priorityRegions.contains(lower)) {
                        priorityRegions.add(lower);
                    }
                }
            }
        }
        if (!priorityRegions.contains(RegionResolver.DEFAULT_REGION)) {
            priorityRegions.add(RegionResolver.DEFAULT_REGION);
        }
        if (!priorityRegions.contains("ss")) {
            priorityRegions.add("ss");
        }
        boolean scrapeAll = opts != null && opts.isScrapeAllMedia();
        List<String> requestedTypes = opts != null ? opts.getMediaTypes() : null;

        List<String> typeOrder = new ArrayList<>();
        Map<String, Map<String, JsonNode>> byTypeRegion = new LinkedHashMap<>();
        Map<String, JsonNode> fallbackByType = new LinkedHashMap<>();
        for (JsonNode media : medias) {
            if (!media.has("type") || !media.has("url")) {
                continue;
            }
            String type = media.get("type").asText();
            String region = media.has("region") ? media.get("region").asText().toLowerCase(Locale.ROOT) : "wor";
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
            if (!typeOrder.contains(type)) {
                typeOrder.add(type);
            }
            if (priorityRegions.contains(region)) {
                byTypeRegion.computeIfAbsent(type, k -> new LinkedHashMap<>()).putIfAbsent(region, media);
            } else {
                fallbackByType.putIfAbsent(type, media);
            }
        }

        for (String type : typeOrder) {
            JsonNode media = null;
            Map<String, JsonNode> regionMap = byTypeRegion.get(type);
            if (regionMap != null) {
                for (String region : priorityRegions) {
                    JsonNode candidate = regionMap.get(region);
                    if (candidate != null) {
                        media = candidate;
                        break;
                    }
                }
            }
            if (media == null) {
                media = fallbackByType.get(type);
            }
            if (media == null) {
                continue;
            }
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
            String region = media.has("region") ? media.get("region").asText().toLowerCase(Locale.ROOT) : "wor";
            String relativePath = buildRelativePath(game, systemId, ssGameId, type, format);
            items.add(new MediaItem(type, region, format, url, relativePath));
        }
        return items;
    }

    private String buildRelativePath(Game game, Integer systemId, Long ssGameId, String type, String ext) {
        String sys = systemId != null ? String.valueOf(systemId) : "unknown";
        if (ssGameId != null) {
            return "ss/" + sys + "/" + ssGameId + "/" + type + "." + ext;
        }
        return "local/" + sys + "/" + PathResolver.extractGameStem(game) + "/" + type + "." + ext;
    }

    // ==================== 下载辅助 ====================

    /** 为 API URL 追加当前账号认证参数（ssid/sspassword） */
    private void addUserAuthParams(HttpUrl.Builder ub, SourceAccount account) {
        String username = account != null ? account.credential("username") : null;
        String password = account != null ? account.credential("password") : null;
        if (!isBlank(username)) {
            ub.addQueryParameter("ssid", username);
        }
        if (!isBlank(password)) {
            ub.addQueryParameter("sspassword", password);
        }
    }

    /** 为下载 URL 追加/替换当前账号的用户认证参数（未登录则移除 URL 内旧认证参数） */
    private String addAuthenticationParams(String urlStr, SourceAccount account) {
        try {
            String currentUsername = account != null ? account.credential("username") : null;
            String currentPassword = account != null ? account.credential("password") : null;
            boolean isLoggedIn = !isBlank(currentUsername) && !isBlank(currentPassword);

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

package com.gamelist.service.media;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gamelist.model.Game;
import com.gamelist.model.GameIdentity;
import com.gamelist.model.IdentitySourceId;
import com.gamelist.model.Platform;
import com.gamelist.service.GameCrcService;
import com.gamelist.service.GameIdentityService;
import com.gamelist.service.PlatformService;
import com.gamelist.util.PathResolver;
import com.gamelist.util.SsNameNormalizer;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * TheGamesDB 数据源实现（多源刮削 P6，设计文档 §7）。
 *
 * <ul>
 *   <li>{@link #identify}：身份源 ID → serial → 名称 → CRC/MD5（兜底）四条识别路径；</li>
 *   <li>{@link #fetchInfo}：从 payload 详情节点提取文字信息，字典缓存解析多值名称；</li>
 *   <li>{@link #listMedia}：Images / Videos 映射到标准 nomcourt，路径 tgdb/{sys}/{tgdbId}/...；</li>
 *   <li>{@link #fetch}：CDN 直下（不扣 API 额度、无需 apikey），原子落盘 + R2 覆盖语义；</li>
 *   <li>配额：每次响应顶层 allowance 字段回写 {@link SourceQuotaRegistry}。</li>
 * </ul>
 */
@Component
public class TgdbProvider implements MediaSourceProvider {

    private static final Logger logger = LoggerFactory.getLogger(TgdbProvider.class);

    public static final String SOURCE_ID = "tgdb";
    private static final String DISPLAY_NAME = "TheGamesDB";
    private static final String API_BASE = "https://api.thegamesdb.net";
    private static final int MIN_CONCURRENCY = 1;
    private static final int MAX_CONCURRENCY = 10;
    private static final int DEFAULT_CONCURRENCY = 5;
    private static final String GAME_FIELDS =
            "players,publishers,genres,developers,overview,last_updated,platform,alternates";
    private static final String IMAGE_TYPE_FILTER = "boxart,screenshot,titlescreen,fanart,clearlogo,banner";
    private static final String CDN_BASE_FALLBACK = "https://cdn.thegamesdb.net/";
    private static final Path DICT_CACHE_DIR = Paths.get("./data/scraper/tgdb-cache");
    private static final long DICT_TTL_MS = 30L * 24L * 3600L * 1000L;
    private static final Set<String> IMAGE_MEDIA_TYPES = Set.of(
            "box-2D", "box-2D-back", "wheel", "ss", "sstitle", "fanart", "marquee");
    /** 宽松名称匹配时忽略的系列副标题（SS 标题常带、TGDB 标题常省略） */
    private static final Pattern SERIES_SUBTITLE = Pattern.compile(
            "(?i)\\s*[-:\\u2013\\u2014]\\s*(pocket sports series|pocket fighting series|real casino series)\\s*$");
    /** 系列前缀与具体标题之间的分隔符（如 "Pachi-slot Aruze Oukoku Pocket - Delsol 2"） */
    private static final Pattern SERIES_PREFIX_SEPARATOR = Pattern.compile("\\s+[-:\\u2013\\u2014]\\s+");
    /** 宽松名称匹配时忽略的英文虚词 */
    private static final Set<String> LOOSE_STOP_WORDS = Set.of("the", "and", "version");

    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();
    /** 字典缓存（进程内）：genres / developers / publishers → id→name */
    private final Map<String, DictState> dictStates = new ConcurrentHashMap<>();

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SourceQuotaRegistry quotaRegistry;

    @Autowired
    private GameCrcService gameCrcService;

    @Autowired
    private GameIdentityService gameIdentityService;

    @Autowired
    private PlatformService platformService;

    public TgdbProvider(@Qualifier("sharedOkHttpClient") OkHttpClient httpClient) {
        this.httpClient = httpClient;
    }

    // ==================== SPI 元信息 ====================

    @Override
    public String sourceId() {
        return SOURCE_ID;
    }

    @Override
    public String displayName() {
        return DISPLAY_NAME;
    }

    @Override
    public SourceDescriptor descriptor() {
        SourceDescriptor d = new SourceDescriptor();
        d.setSourceId(SOURCE_ID);
        d.setDisplayName(DISPLAY_NAME);
        d.setDescriptionKey("scrape.source.tgdb.desc");
        d.setConcurrencyAdjustable(true);
        d.setMinConcurrency(MIN_CONCURRENCY);
        d.setMaxConcurrency(MAX_CONCURRENCY);
        d.setDefaultConcurrency(DEFAULT_CONCURRENCY);
        d.setSupportsText(true);
        d.setSupportsMedia(true);

        d.getCredentialFields().add(
                new FieldSpec("apiKey", "settings.tgdb.apiKey", FieldSpec.TYPE_PASSWORD).required(true));

        FieldSpec fields = new FieldSpec("fieldsToUpdate", "scrape.option.fieldsToUpdate", FieldSpec.TYPE_MULTI_SELECT)
                .group("scrape.group.text");
        for (String f : new String[] {"name", "desc", "developer", "publisher", "genre", "players", "releasedate"}) {
            fields.option(f, "scrape.field." + f);
        }
        FieldSpec mediaTypes = new FieldSpec("mediaTypes", "scrape.option.mediaTypes", FieldSpec.TYPE_MULTI_SELECT)
                .group("scrape.group.media");
        for (String t : new String[] {"box-2D", "box-2D-back", "wheel", "ss", "sstitle", "fanart", "marquee", "video"}) {
            mediaTypes.option(t, null);
        }
        FieldSpec scrapeAll = new FieldSpec("scrapeAllMedia", "scrape.option.scrapeAllMedia", FieldSpec.TYPE_CHECKBOX)
                .group("scrape.group.media").defaultValue(Boolean.FALSE);
        d.getOptions().add(fields);
        d.getOptions().add(mediaTypes);
        d.getOptions().add(scrapeAll);
        return d;
    }

    @Override
    public boolean isAvailable(SourceAccount account) {
        return account != null && account.isEnabled() && account.hasCredential("apiKey");
    }

    @Override
    public int declareConcurrency(SourceAccount account) {
        if (!isAvailable(account)) {
            return 0;
        }
        return configuredConcurrency(account);
    }

    /** 账号配置并发（null 取默认 5，clamp 到 1–10） */
    private int configuredConcurrency(SourceAccount account) {
        int c = DEFAULT_CONCURRENCY;
        if (account != null && account.getConcurrency() != null) {
            c = account.getConcurrency();
        }
        return Math.max(MIN_CONCURRENCY, Math.min(MAX_CONCURRENCY, c));
    }

    // ==================== 配额 ====================

    @Override
    public QuotaSnapshot quotaSnapshot(SourceAccount account) {
        Long accountId = account != null ? account.getId() : null;
        QuotaSnapshot stored = quotaRegistry.get(accountId);
        QuotaSnapshot q = stored != null ? stored : new QuotaSnapshot();
        q.setSource(SOURCE_ID);
        q.setAccountId(accountId);
        if (q.getUnit() == null) {
            q.setUnit("month");
        }
        if (account != null) {
            q.setConcurrency(configuredConcurrency(account));
        }
        return q;
    }

    @Override
    public QuotaSnapshot checkQuota(SourceAccount account) {
        if (account == null) {
            throw new IllegalArgumentException("缺少数据源账号");
        }
        String apiKey = account.credential("apiKey");
        if (isBlank(apiKey)) {
            throw new IllegalStateException("未填写 TheGamesDB API Key");
        }
        try {
            apiGet("/v1/API/Limit", Map.of(), account);
            return quotaSnapshot(account);
        } catch (TgdbApiException e) {
            throw new IllegalStateException(e.getMessage());
        } catch (Exception e) {
            throw new IllegalStateException("TheGamesDB 请求失败: " + e.getMessage());
        }
    }

    /** 每次成功响应：顶层 allowance 字段回写账号级配额快照 */
    private void recordAllowance(SourceAccount account, JsonNode root) {
        if (root == null || account == null || account.getId() == null) {
            return;
        }
        JsonNode remNode = root.get("remaining_monthly_allowance");
        JsonNode extraNode = root.get("extra_allowance");
        JsonNode timerNode = root.get("allowance_refresh_timer");
        boolean hasRemaining = remNode != null && !remNode.isNull();
        boolean hasExtra = extraNode != null && !extraNode.isNull();
        boolean hasTimer = timerNode != null && !timerNode.isNull();
        if (!hasRemaining && !hasExtra && !hasTimer) {
            return;
        }
        final Long remaining = hasRemaining ? Long.valueOf(remNode.asLong()) : null;
        final Long extra = hasExtra ? Long.valueOf(extraNode.asLong()) : null;
        final Long timer = hasTimer ? Long.valueOf(timerNode.asLong()) : null;
        final Integer concurrency = Integer.valueOf(configuredConcurrency(account));
        quotaRegistry.update(account.getId(), SOURCE_ID, q -> {
            if (remaining != null || extra != null) {
                long base = remaining != null ? remaining : 0L;
                long extraVal = extra != null ? extra : 0L;
                q.setRemaining(Math.max(0L, base + extraVal));
                q.setLimit(null);
                q.setUsed(null);
            }
            q.setPerMinuteLimit(null);
            q.setUnit("month");
            q.setConcurrency(concurrency);
            if (timer != null && timer > 0) {
                q.setResetAtEpochMs(System.currentTimeMillis() + timer * 1000L);
            }
            Map<String, Object> extras = q.getExtras();
            if (extras == null) {
                extras = new LinkedHashMap<>();
                q.setExtras(extras);
            }
            if (extra != null) {
                extras.put("extra_allowance", extra);
            }
            if (timer != null) {
                extras.put("allowance_refresh_timer", timer);
            }
        });
    }

    // ==================== 动作插槽：① identify ====================

    @Override
    public ResolveResult identify(ScrapeContext ctx, Game game, GameIdentity identity) {
        if (game == null) {
            return ResolveResult.failed("游戏为空");
        }
        if (ctx == null || ctx.getAccount() == null) {
            return ResolveResult.failed("缺少 TheGamesDB 账号");
        }
        SourceAccount account = ctx.getAccount();
        if (!isAvailable(account)) {
            return ResolveResult.failed("TheGamesDB 账号不可用（未启用或缺少 API Key）");
        }
        Integer systemId = resolveSystemId(game);
        if (systemId == null || systemId <= 0) {
            return ResolveResult.failed("平台未绑定系统编号，无法使用 TheGamesDB");
        }
        String platformId = resolveTgdbPlatformId(systemId);
        if (isBlank(platformId)) {
            return ResolveResult.skipped("TGDB 无对应平台映射: systemId=" + systemId);
        }

        List<String> queryTitles = resolveQueryTitles(game, identity);
        String primaryTitle = queryTitles.isEmpty() ? null : queryTitles.get(0);
        try {
            JsonNode gameNode = null;
            boolean fuzzyHit = false;

            // ① 身份已有 source='tgdb' 的源 ID → ByGameID（源 ID 多对多，同一身份可能有多个 TGDB ID，逐个尝试）
            for (String existingId : findExistingTgdbIds(identity)) {
                gameNode = fetchGameById(existingId.trim(), account);
                if (gameNode != null) {
                    break;
                }
                logger.info("TGDB 已有源 ID 未查到游戏，继续其它识别路径: tgdbId={}, gameId={}", existingId, game.getId());
            }

            // ② serial（discSerial）→ ByGameUniqueID
            if (gameNode == null) {
                String serial = !isBlank(game.getDiscSerial()) ? game.getDiscSerial().trim()
                        : (!isBlank(ctx.getDiscSerial()) ? ctx.getDiscSerial().trim() : null);
                if (serial != null) {
                    gameNode = searchByUniqueId(serial, platformId, primaryTitle, account);
                }
            }

            // ③ 名称搜索（v1.1 ByGameName，filter[platform]）
            //    TGDB 只有英文标题：中文名先回退身份的英文规范名；纯中文标题直接跳过，避免白耗额度。
            //    普通名称搜索（PLAIN）召回更精准；无命中时再用 natural 兜底（natural 对部分标题会返回泛化列表或无结果）
            for (String queryTitle : queryTitles) {
                List<JsonNode> plain = searchByName(queryTitle, platformId, account, false);
                NamePick pick = plain.isEmpty() ? new NamePick() : pickByName(plain, queryTitle);
                if (pick.node == null) {
                    List<JsonNode> natural = searchByName(queryTitle, platformId, account, true);
                    if (!natural.isEmpty()) {
                        NamePick naturalPick = pickByName(natural, queryTitle);
                        if (naturalPick.node != null) {
                            pick = naturalPick;
                        }
                    }
                }
                if (pick.node != null) {
                    gameNode = pick.node;
                    fuzzyHit = pick.fuzzyHit;
                    break;
                }
            }

            // ④ CRC32（8 位小写 hex）/ MD5 → ByGameHash（兜底；实测 TGDB hash 数据极少，放最后省额度）
            if (gameNode == null) {
                String crc = null;
                try {
                    crc = gameCrcService.ensureCrc32(game);
                } catch (Exception e) {
                    logger.debug("TGDB CRC 懒算失败(忽略): gameId={}, err={}", game.getId(), e.getMessage());
                }
                String crc8 = GameCrcService.formatCrc8(crc);
                if (crc8 != null) {
                    gameNode = searchByHash(crc8.toLowerCase(Locale.ROOT), "crc", platformId, primaryTitle, account);
                }
                if (gameNode == null) {
                    String md5 = normalizeMd5(game.getMd5());
                    if (md5 != null) {
                        gameNode = searchByHash(md5, "md5", platformId, primaryTitle, account);
                    }
                }
            }

            if (gameNode == null) {
                return ResolveResult.notFound("未找到游戏");
            }

            String sourceGameId = gameNode.path("id").asText("").trim();
            if (sourceGameId.isEmpty()) {
                return ResolveResult.notFound("未找到游戏");
            }
            ctx.setSourceGameId(sourceGameId);
            ctx.setSourceSystemId(platformId);
            ctx.setFuzzyHit(fuzzyHit);
            ctx.putPayload("game", gameNode);
            ctx.putPayload("systemId", systemId);
            ctx.putPayload("platformId", platformId);
            return ResolveResult.found(null, null);
        } catch (TgdbApiException e) {
            return mapApiException(e);
        } catch (Exception e) {
            logger.error("TGDB identify 异常: gameId={}, err={}", game.getId(), e.getMessage(), e);
            return ResolveResult.failed("TheGamesDB 识别失败: " + e.getMessage());
        }
    }

    private List<String> findExistingTgdbIds(GameIdentity identity) {
        List<String> out = new ArrayList<>();
        if (identity == null || identity.getId() == null) {
            return out;
        }
        try {
            List<IdentitySourceId> ids = gameIdentityService.findSourceIds(identity.getId());
            for (IdentitySourceId sid : ids) {
                if (sid != null && SOURCE_ID.equals(sid.getSource()) && !isBlank(sid.getSourceGameId())) {
                    String id = sid.getSourceGameId().trim();
                    if (!out.contains(id)) {
                        out.add(id);
                    }
                }
            }
        } catch (Exception e) {
            logger.debug("查询身份 TGDB 源 ID 失败(忽略): identityId={}, err={}", identity.getId(), e.getMessage());
        }
        return out;
    }

    private JsonNode fetchGameById(String id, SourceAccount account) throws TgdbApiException {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("id", id);
        params.put("fields", GAME_FIELDS);
        params.put("include", "platform");
        JsonNode root;
        try {
            root = apiGet("/v1/Games/ByGameID", params, account);
        } catch (TgdbApiException e) {
            if (e.kind == Kind.NOT_FOUND) {
                return null;
            }
            throw e;
        }
        List<JsonNode> games = extractGames(root);
        for (JsonNode g : games) {
            if (id.equals(g.path("id").asText(""))) {
                return g;
            }
        }
        return games.isEmpty() ? null : games.get(0);
    }

    private JsonNode searchByHash(String hash, String type, String platformId, String queryTitle,
                                  SourceAccount account) throws TgdbApiException {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("hash", hash);
        params.put("filter[type]", type);
        params.put("filter[platform]", platformId);
        params.put("fields", GAME_FIELDS);
        params.put("include", "platform");
        JsonNode root;
        try {
            root = apiGet("/v1/Games/ByGameHash", params, account);
        } catch (TgdbApiException e) {
            if (e.kind == Kind.NOT_FOUND) {
                return null;
            }
            throw e;
        }
        List<JsonNode> games = filterByPlatform(extractGames(root), platformId);
        if (games.isEmpty()) {
            return null;
        }
        if (games.size() == 1) {
            return games.get(0);
        }
        return pickUniqueTitleMatch(games, queryTitle);
    }

    private JsonNode searchByUniqueId(String uid, String platformId, String queryTitle,
                                      SourceAccount account) throws TgdbApiException {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("uid", uid);
        params.put("filter[platform]", platformId);
        params.put("fields", GAME_FIELDS);
        params.put("include", "platform");
        JsonNode root;
        try {
            root = apiGet("/v1/Games/ByGameUniqueID", params, account);
        } catch (TgdbApiException e) {
            if (e.kind == Kind.NOT_FOUND) {
                return null;
            }
            throw e;
        }
        List<JsonNode> games = filterByPlatform(extractGames(root), platformId);
        if (games.isEmpty()) {
            return null;
        }
        if (games.size() == 1) {
            return games.get(0);
        }
        return pickUniqueTitleMatch(games, queryTitle);
    }

    private List<JsonNode> searchByName(String name, String platformId, SourceAccount account, boolean natural)
            throws TgdbApiException {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("name", name);
        if (natural) {
            params.put("mode", "natural");
        }
        params.put("fields", GAME_FIELDS);
        params.put("filter[platform]", platformId);
        params.put("include", "platform");
        JsonNode root;
        try {
            root = apiGet("/v1.1/Games/ByGameName", params, account);
        } catch (TgdbApiException e) {
            if (e.kind == Kind.NOT_FOUND) {
                return List.of();
            }
            throw e;
        }
        return filterByPlatform(extractGames(root), platformId);
    }

    private NamePick pickByName(List<JsonNode> candidates, String queryTitle) {
        NamePick pick = new NamePick();
        JsonNode exact = null;
        int exactCount = 0;
        for (JsonNode g : candidates) {
            if (titleMatches(g, queryTitle)) {
                if (exact == null) {
                    exact = g;
                }
                exactCount++;
            }
        }
        if (exactCount >= 1) {
            pick.node = exact;
            pick.fuzzyHit = false;
            return pick;
        }
        // 宽松匹配：容忍大小写/标点/空格/词序、冠词与 and、常见复数、系列副标题及 1 个字符的拼写差异；
        // 数字记号必须完全一致（防止 R-1 误配 R-2、1 代误配 2 代）。
        // 只有在命中候选全部对应同一标题时才采纳，避免歧义误配。
        List<JsonNode> loose = new ArrayList<>();
        Set<String> looseKeys = new HashSet<>();
        for (JsonNode g : candidates) {
            if (titleMatchesLoose(g, queryTitle)) {
                loose.add(g);
                looseKeys.add(looseTitleKey(g.path("game_title").asText(null)));
            }
        }
        if (!loose.isEmpty() && looseKeys.size() == 1) {
            pick.node = loose.get(0);
            pick.fuzzyHit = true;
            return pick;
        }
        // 词尾匹配：查询词恰为候选标题的词尾（省略系列前缀，如 "E cup" → "Pachi-Slot Aruze Oukoku: e-CUP"）；
        // 要求至少 2 个词、数字记号一致、且命中候选对应同一标题，避免误配
        List<String> qTokens = looseTokens(queryTitle);
        if (qTokens.size() >= 2) {
            List<String> qDigits = digitTokens(queryTitle);
            List<JsonNode> suffix = new ArrayList<>();
            Set<String> suffixKeys = new HashSet<>();
            for (JsonNode g : candidates) {
                String title = g.path("game_title").asText(null);
                if (tokensAreSuffix(qTokens, looseTokens(title)) && qDigits.equals(digitTokens(title))) {
                    suffix.add(g);
                    suffixKeys.add(looseTitleKey(title));
                }
            }
            if (!suffix.isEmpty() && suffixKeys.size() == 1) {
                pick.node = suffix.get(0);
                pick.fuzzyHit = true;
                return pick;
            }
        }
        if (candidates.size() == 1) {
            pick.node = candidates.get(0);
            pick.fuzzyHit = true;
        }
        return pick;
    }

    private JsonNode pickUniqueTitleMatch(List<JsonNode> games, String queryTitle) {
        if (isBlank(queryTitle)) {
            return null;
        }
        JsonNode matched = null;
        int count = 0;
        for (JsonNode g : games) {
            if (titleMatches(g, queryTitle)) {
                matched = g;
                count++;
            }
        }
        return count == 1 ? matched : null;
    }

    private boolean titleMatches(JsonNode game, String queryTitle) {
        if (game == null || isBlank(queryTitle)) {
            return false;
        }
        if (SsNameNormalizer.normalizedEquals(queryTitle, game.path("game_title").asText(null))) {
            return true;
        }
        JsonNode alts = game.get("alternates");
        if (alts != null && alts.isArray()) {
            for (JsonNode alt : alts) {
                if (SsNameNormalizer.normalizedEquals(queryTitle, alt.asText(null))) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean titleMatchesLoose(JsonNode game, String queryTitle) {
        if (game == null || isBlank(queryTitle)) {
            return false;
        }
        if (looseTitleMatches(queryTitle, game.path("game_title").asText(null))) {
            return true;
        }
        JsonNode alts = game.get("alternates");
        if (alts != null && alts.isArray()) {
            for (JsonNode alt : alts) {
                if (looseTitleMatches(queryTitle, alt.asText(null))) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean looseTitleMatches(String a, String b) {
        if (isBlank(a) || isBlank(b)) {
            return false;
        }
        String sortedA = looseTitleKey(a);
        String sortedB = looseTitleKey(b);
        if (sortedA.isEmpty() || sortedB.isEmpty()) {
            return false;
        }
        // 两种归一：忽略词序（sorted）与忽略空格/连字符断词（compact），任一相等即命中
        if (sortedA.equals(sortedB) || looseCompactKey(a).equals(looseCompactKey(b))) {
            return true;
        }
        if (looseTokenCount(a) != looseTokenCount(b)) {
            return false;
        }
        if (!digitTokens(a).equals(digitTokens(b))) {
            return false;
        }
        return withinOneEdit(looseCompactKey(a), looseCompactKey(b));
    }

    /** 按词序无关的键（词排序后拼接），用于忽略词序差异与候选去重。 */
    private String looseTitleKey(String title) {
        List<String> tokens = looseTokens(title);
        tokens.sort(String::compareTo);
        StringBuilder sb = new StringBuilder();
        for (String t : tokens) {
            sb.append(t);
        }
        return sb.toString();
    }

    /** 保留词序、去掉分隔符的键，用于忽略断词差异（如 Nige-ron-pa / Nigeronpa）。 */
    private String looseCompactKey(String title) {
        StringBuilder sb = new StringBuilder();
        for (String t : looseTokens(title)) {
            sb.append(t);
        }
        return sb.toString();
    }

    private int looseTokenCount(String title) {
        return looseTokens(title).size();
    }

    private List<String> looseTokens(String title) {
        List<String> tokens = new ArrayList<>();
        if (isBlank(title)) {
            return tokens;
        }
        String s = SsNameNormalizer.stripDumpTags(title);
        s = SERIES_SUBTITLE.matcher(s).replaceAll(" ");
        s = s.toLowerCase(Locale.ROOT);
        for (String raw : s.split("[^\\p{IsAlphabetic}\\p{IsDigit}]+")) {
            if (raw.isEmpty() || LOOSE_STOP_WORDS.contains(raw)) {
                continue;
            }
            // 简单去复数：仅长度 > 3 且非 ss 结尾（两侧同规则，不会造成单复数互串之外的影响）
            if (raw.length() > 3 && raw.endsWith("s") && !raw.endsWith("ss")) {
                raw = raw.substring(0, raw.length() - 1);
            }
            tokens.add(raw);
        }
        return tokens;
    }

    private List<String> digitTokens(String title) {
        List<String> digits = new ArrayList<>();
        if (isBlank(title)) {
            return digits;
        }
        String s = SsNameNormalizer.stripDumpTags(title);
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (Character.isDigit(ch)) {
                cur.append(ch);
            } else if (cur.length() > 0) {
                digits.add(cur.toString());
                cur.setLength(0);
            }
        }
        if (cur.length() > 0) {
            digits.add(cur.toString());
        }
        digits.sort(String::compareTo);
        return digits;
    }

    /** 查询词列表是否恰好是候选词列表的词尾（逐词相等，忽略系列前缀） */
    private static boolean tokensAreSuffix(List<String> query, List<String> candidate) {
        if (query.isEmpty() || candidate.size() < query.size()) {
            return false;
        }
        int offset = candidate.size() - query.size();
        for (int i = 0; i < query.size(); i++) {
            if (!query.get(i).equals(candidate.get(offset + i))) {
                return false;
            }
        }
        return true;
    }

    /** 两个字符串是否至多相差一次编辑（增/删/改 1 个字符）。 */
    private static boolean withinOneEdit(String a, String b) {
        int la = a.length();
        int lb = b.length();
        if (Math.abs(la - lb) > 1) {
            return false;
        }
        int i = 0;
        int j = 0;
        int diff = 0;
        while (i < la && j < lb) {
            if (a.charAt(i) == b.charAt(j)) {
                i++;
                j++;
                continue;
            }
            if (++diff > 1) {
                return false;
            }
            if (la > lb) {
                i++;
            } else if (lb > la) {
                j++;
            } else {
                i++;
                j++;
            }
        }
        if (i < la || j < lb) {
            diff++;
        }
        return diff <= 1;
    }

    private List<JsonNode> filterByPlatform(List<JsonNode> games, String platformId) {
        List<JsonNode> matched = new ArrayList<>();
        List<JsonNode> unknown = new ArrayList<>();
        for (JsonNode g : games) {
            JsonNode p = g.get("platform");
            if (p == null || p.isNull() || p.asText("").isBlank()) {
                unknown.add(g);
                continue;
            }
            if (platformId.equals(p.asText())) {
                matched.add(g);
            }
        }
        return !matched.isEmpty() ? matched : unknown;
    }

    private List<JsonNode> extractGames(JsonNode root) {
        List<JsonNode> out = new ArrayList<>();
        if (root == null) {
            return out;
        }
        JsonNode data = root.path("data");
        JsonNode games = data.path("games");
        if (games.isArray()) {
            for (JsonNode g : games) {
                if (g.isObject()) {
                    out.add(g);
                }
            }
            return out;
        }
        JsonNode game = data.path("game");
        if (game.isObject()) {
            out.add(game);
            return out;
        }
        JsonNode incGames = root.path("include").path("games").path("data");
        if (incGames.isArray()) {
            for (JsonNode g : incGames) {
                if (g.isObject()) {
                    out.add(g);
                }
            }
        }
        return out;
    }

    /**
     * 名称搜索的候选标题（按优先级去重，只保留非 CJK 标题）。
     *
     * <p>TGDB 只收录英文标题，中文标题查询必为空（白耗额度）：游戏名为中文时回退用身份上的规范名
     * （{@code identity.name}，来自同 CRC/同文件的已刮削游戏，通常为英文）；游戏名为英文时优先游戏名，
     * 身份规范名作为第二候选仅在首个标题无命中时使用。</p>
     */
    private List<String> resolveQueryTitles(Game game, GameIdentity identity) {
        List<String> titles = new ArrayList<>();
        String gameTitle = resolveQueryTitle(game);
        String identityTitle = resolveIdentityTitle(identity);
        boolean gameCjk = containsCjk(gameTitle);
        boolean identityCjk = containsCjk(identityTitle);
        if (!isBlank(gameTitle) && !gameCjk) {
            addTitleAndVariants(titles, gameTitle);
        }
        if (!isBlank(identityTitle) && !identityCjk
                && (titles.isEmpty() || !identityTitle.equalsIgnoreCase(titles.get(0)))) {
            if (gameCjk && game != null) {
                logger.debug("TGDB 中文标题回退身份规范名: gameId={}, gameName={}, identityName={}",
                        game.getId(), gameTitle, identityTitle);
            }
            addTitleAndVariants(titles, identityTitle);
        }
        // 中英混合标题（如 "口袋帕青嫂王国 Delsol 2"）：提取拉丁片段作为后续候选（仅在英文规范名也查不到时使用）
        if (gameCjk) {
            String fragment = extractLatinFragment(gameTitle);
            if (isMeaningfulLatin(fragment)) {
                addTitleAndVariants(titles, fragment);
            }
        }
        return titles;
    }

    /** 加入标题本身及变体：去掉系列副标题、去系列前缀（分隔符后的具体标题）；混合标题提取拉丁片段。 */
    private void addTitleAndVariants(List<String> titles, String title) {
        if (isBlank(title)) {
            return;
        }
        String trimmed = title.trim();
        if (containsCjk(trimmed)) {
            String fragment = extractLatinFragment(trimmed);
            if (isMeaningfulLatin(fragment)) {
                addTitleAndVariants(titles, fragment);
            }
            return;
        }
        addTitleIfAbsent(titles, trimmed);
        Matcher m = SERIES_SUBTITLE.matcher(trimmed);
        if (m.find()) {
            String base = SsNameNormalizer.stripDumpTags(trimmed.substring(0, m.start()).trim());
            if (!isBlank(base) && !containsCjk(base)) {
                addTitleIfAbsent(titles, base);
            }
        }
        Matcher sep = SERIES_PREFIX_SEPARATOR.matcher(trimmed);
        if (sep.find()) {
            String tail = SsNameNormalizer.stripDumpTags(trimmed.substring(sep.end()).trim());
            if (isMeaningfulLatin(tail) && !containsCjk(tail)) {
                addTitleIfAbsent(titles, tail);
            }
        }
    }

    /** 提取标题中的拉丁片段（去掉 CJK 字符与标点后保留字母/数字/连字符/空格），无片段返回空串。 */
    private String extractLatinFragment(String s) {
        if (isBlank(s)) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            Character.UnicodeScript sc = Character.UnicodeScript.of(cp);
            if (sc == Character.UnicodeScript.HAN || sc == Character.UnicodeScript.HIRAGANA
                    || sc == Character.UnicodeScript.KATAKANA || sc == Character.UnicodeScript.HANGUL) {
                sb.append(' ');
            } else if (cp < 128 && (Character.isLetterOrDigit(cp) || cp == '\'' || cp == '-' || cp == '&')) {
                sb.appendCodePoint(cp);
            } else {
                sb.append(' ');
            }
        }
        return sb.toString().replaceAll("\\s+", " ").trim();
    }

    /** 是否含足够辨识度的拉丁字母（至少 4 个字母，避免 "Neo" / "R2" 之类过短片段误查） */
    private static boolean isMeaningfulLatin(String s) {
        if (isBlank(s) || containsCjk(s)) {
            return false;
        }
        int letters = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch < 128 && Character.isLetter(ch)) {
                letters++;
            }
        }
        return letters >= 4;
    }

    private void addTitleIfAbsent(List<String> titles, String title) {
        for (String existing : titles) {
            if (existing.equalsIgnoreCase(title)) {
                return;
            }
        }
        titles.add(title);
    }

    private String resolveIdentityTitle(GameIdentity identity) {
        if (identity == null || isBlank(identity.getName())) {
            return null;
        }
        String stripped = SsNameNormalizer.stripDumpTags(identity.getName());
        return isBlank(stripped) ? identity.getName().trim() : stripped;
    }

    /** 是否包含 CJK 字符（汉字/假名/谚文）。 */
    private static boolean containsCjk(String s) {
        if (s == null) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            Character.UnicodeScript sc = Character.UnicodeScript.of(s.charAt(i));
            if (sc == Character.UnicodeScript.HAN || sc == Character.UnicodeScript.HIRAGANA
                    || sc == Character.UnicodeScript.KATAKANA || sc == Character.UnicodeScript.HANGUL) {
                return true;
            }
        }
        return false;
    }

    private String resolveQueryTitle(Game game) {
        if (game == null) {
            return null;
        }
        if (!isBlank(game.getName())) {
            String stripped = SsNameNormalizer.stripDumpTags(game.getName());
            if (!isBlank(stripped)) {
                return stripped;
            }
            return game.getName().trim();
        }
        String filePath = game.getAbsolutePath();
        if (isBlank(filePath)) {
            filePath = game.getPath();
        }
        if (isBlank(filePath)) {
            return null;
        }
        String normalized = filePath.replace('\\', '/');
        int idx = normalized.lastIndexOf('/');
        String fileName = idx >= 0 ? normalized.substring(idx + 1) : normalized;
        String core = SsNameNormalizer.fileNameToCoreName(fileName);
        return isBlank(core) ? null : core;
    }

    private static String normalizeMd5(String md5) {
        if (isBlank(md5)) {
            return null;
        }
        String s = md5.trim().toLowerCase(Locale.ROOT);
        return s.matches("[0-9a-f]{32}") ? s : null;
    }

    // ==================== 动作插槽：② fetchInfo ====================

    @Override
    public ResolveResult fetchInfo(ScrapeContext ctx, Game game) {
        if (ctx == null) {
            return ResolveResult.failed("缺少刮削上下文");
        }
        JsonNode gameNode = payloadGame(ctx);
        if (gameNode == null) {
            return ResolveResult.failed("缺少 TheGamesDB 游戏数据（identify 未完成）");
        }
        SourceAccount account = ctx.getAccount();
        ScrapedGameInfo info = new ScrapedGameInfo();
        String id = gameNode.path("id").asText("").trim();
        if (!id.isEmpty()) {
            info.setSourceGameId(id);
        }
        String title = textOrNull(gameNode.get("game_title"));
        if (title != null) {
            info.setName(title);
        }
        String overview = textOrNull(gameNode.get("overview"));
        if (overview != null) {
            info.setDesc(overview);
        }
        String releaseDate = textOrNull(gameNode.get("release_date"));
        if (releaseDate != null) {
            info.setReleasedate(releaseDate);
        }
        JsonNode playersNode = gameNode.get("players");
        if (playersNode != null && !playersNode.isNull()) {
            String players = playersNode.asText("").trim();
            if (!players.isEmpty() && !"0".equals(players)) {
                info.setPlayers(players);
            }
        }
        try {
            String developer = resolveNames("developers", gameNode.get("developers"), account);
            if (developer != null) {
                info.setDeveloper(developer);
            }
        } catch (TgdbApiException e) {
            if (e.isStop()) {
                return mapApiException(e);
            }
            logger.warn("TGDB 开发商字典解析失败(忽略): err={}", e.getMessage());
        }
        try {
            String publisher = resolveNames("publishers", gameNode.get("publishers"), account);
            if (publisher != null) {
                info.setPublisher(publisher);
            }
        } catch (TgdbApiException e) {
            if (e.isStop()) {
                return mapApiException(e);
            }
            logger.warn("TGDB 发行商字典解析失败(忽略): err={}", e.getMessage());
        }
        try {
            String genre = resolveNames("genres", gameNode.get("genres"), account);
            if (genre != null) {
                info.setGenre(genre);
            }
        } catch (TgdbApiException e) {
            if (e.isStop()) {
                return mapApiException(e);
            }
            logger.warn("TGDB 类型字典解析失败(忽略): err={}", e.getMessage());
        }
        if (info.getSourceGameId() != null) {
            ctx.setSourceGameId(info.getSourceGameId());
        }
        return ResolveResult.found(info, null);
    }

    // ==================== 字典缓存（genres / developers / publishers） ====================

    private String resolveNames(String kind, JsonNode idsNode, SourceAccount account) throws TgdbApiException {
        if (idsNode == null || !idsNode.isArray() || idsNode.size() == 0) {
            return null;
        }
        List<String> ids = new ArrayList<>();
        for (JsonNode n : idsNode) {
            if (n == null || n.isNull()) {
                continue;
            }
            String id = n.asText("").trim();
            if (!id.isEmpty()) {
                ids.add(id);
            }
        }
        if (ids.isEmpty()) {
            return null;
        }
        ensureDictionaryLoaded(kind, account);
        DictState state = dictStates.get(kind);
        if (state == null) {
            return null;
        }
        List<String> missing = new ArrayList<>();
        for (String id : ids) {
            if (!state.names.containsKey(id)) {
                missing.add(id);
            }
        }
        if (!missing.isEmpty()) {
            synchronized (state) {
                List<String> stillMissing = new ArrayList<>();
                for (String id : missing) {
                    if (!state.names.containsKey(id)) {
                        stillMissing.add(id);
                    }
                }
                if (!stillMissing.isEmpty()) {
                    if (!state.complete) {
                        fetchFullDictionary(kind, state, account);
                    } else {
                        fetchDictionaryByIds(kind, state, stillMissing, account);
                    }
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        for (String id : ids) {
            String name = state.names.get(id);
            if (name == null || name.isBlank()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(name);
        }
        return sb.length() > 0 ? sb.toString() : null;
    }

    private void ensureDictionaryLoaded(String kind, SourceAccount account) throws TgdbApiException {
        DictState state = dictStates.computeIfAbsent(kind, k -> new DictState());
        if (state.loaded) {
            return;
        }
        synchronized (state) {
            if (state.loaded) {
                return;
            }
            if (loadDictFromDisk(state, kind)) {
                state.loaded = true;
                return;
            }
            fetchFullDictionary(kind, state, account);
            state.loaded = true;
        }
    }

    private void fetchFullDictionary(String kind, DictState state, SourceAccount account) throws TgdbApiException {
        String endpoint = "/v1/" + capitalize(kind);
        JsonNode root = apiGet(endpoint, Map.of(), account);
        Map<String, String> entries = extractDictionaryEntries(root, kind);
        if (!entries.isEmpty()) {
            state.names.putAll(entries);
        }
        state.complete = true;
        saveDictToDisk(kind, state);
        logger.info("TGDB 字典加载完成: kind={}, count={}", kind, entries.size());
    }

    private void fetchDictionaryByIds(String kind, DictState state, List<String> ids,
                                      SourceAccount account) throws TgdbApiException {
        String singular = kind.endsWith("s") ? kind.substring(0, kind.length() - 1) : kind;
        String endpoint = "/v1/" + capitalize(kind) + "/By" + capitalize(singular) + "ID";
        Map<String, String> params = new LinkedHashMap<>();
        params.put("id", String.join(",", ids));
        JsonNode root = apiGet(endpoint, params, account);
        Map<String, String> entries = extractDictionaryEntries(root, kind);
        if (!entries.isEmpty()) {
            state.names.putAll(entries);
            saveDictToDisk(kind, state);
        }
        logger.debug("TGDB 字典按 ID 补查完成: kind={}, requested={}, resolved={}", kind, ids.size(), entries.size());
    }

    private Map<String, String> extractDictionaryEntries(JsonNode root, String kind) {
        Map<String, String> out = new LinkedHashMap<>();
        if (root == null) {
            return out;
        }
        JsonNode data = root.path("data");
        JsonNode container = data.path(kind);
        if (!container.isObject() && data.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> it = data.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                JsonNode v = e.getValue();
                if (!v.isObject() || v.size() == 0) {
                    continue;
                }
                JsonNode first = v.elements().next();
                if (first.isObject() && (first.has("name") || first.has("id"))) {
                    container = v;
                    break;
                }
            }
        }
        if (!container.isObject()) {
            return out;
        }
        Iterator<Map.Entry<String, JsonNode>> it = container.fields();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> e = it.next();
            String id = e.getKey() != null ? e.getKey().trim() : "";
            JsonNode v = e.getValue();
            String name = null;
            if (v != null && v.isObject()) {
                name = v.path("name").asText(null);
            } else if (v != null && v.isTextual()) {
                name = v.asText();
            }
            if (!id.isEmpty() && name != null && !name.isBlank()) {
                out.put(id, name.trim());
            }
        }
        return out;
    }

    private boolean loadDictFromDisk(DictState state, String kind) {
        Path file = DICT_CACHE_DIR.resolve(kind + ".json");
        if (!Files.isRegularFile(file)) {
            return false;
        }
        try {
            JsonNode root = objectMapper.readTree(Files.readAllBytes(file));
            long updatedAt = root.path("updatedAt").asLong(0);
            if (updatedAt <= 0 || System.currentTimeMillis() - updatedAt > DICT_TTL_MS) {
                return false;
            }
            JsonNode names = root.path("names");
            if (!names.isObject()) {
                return false;
            }
            Iterator<Map.Entry<String, JsonNode>> it = names.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                if (e.getValue().isTextual()) {
                    state.names.put(e.getKey(), e.getValue().asText());
                }
            }
            state.complete = root.path("complete").asBoolean(false);
            logger.info("TGDB 字典缓存已从磁盘加载: kind={}, count={}, complete={}",
                    kind, state.names.size(), state.complete);
            return true;
        } catch (Exception e) {
            logger.debug("TGDB 字典缓存读取失败(忽略): kind={}, err={}", kind, e.getMessage());
            return false;
        }
    }

    private void saveDictToDisk(String kind, DictState state) {
        Path tmp = null;
        try {
            Files.createDirectories(DICT_CACHE_DIR);
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("updatedAt", System.currentTimeMillis());
            payload.put("complete", state.complete);
            payload.put("names", new LinkedHashMap<>(state.names));
            Path file = DICT_CACHE_DIR.resolve(kind + ".json");
            tmp = file.resolveSibling(file.getFileName().toString() + "." + UUID.randomUUID() + ".tmp");
            objectMapper.writeValue(tmp.toFile(), payload);
            try {
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            tmp = null;
        } catch (Exception e) {
            logger.debug("TGDB 字典缓存写入失败(忽略): kind={}, err={}", kind, e.getMessage());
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

    // ==================== 动作插槽：③ listMedia ====================

    @Override
    public ResolveResult listMedia(ScrapeContext ctx, Game game) {
        if (ctx == null) {
            return ResolveResult.failed("缺少刮削上下文");
        }
        JsonNode gameNode = payloadGame(ctx);
        String tgdbId = !isBlank(ctx.getSourceGameId()) ? ctx.getSourceGameId().trim()
                : (gameNode != null ? gameNode.path("id").asText("").trim() : "");
        if (isBlank(tgdbId)) {
            return ResolveResult.failed("缺少 TheGamesDB 游戏 ID（identify 未完成）");
        }
        SourceAccount account = ctx.getAccount();
        if (account == null) {
            return ResolveResult.failed("缺少 TheGamesDB 账号");
        }
        Integer systemId = payloadSystemId(ctx);
        if (systemId == null || systemId <= 0) {
            systemId = resolveSystemId(game);
        }
        String sys = systemId != null && systemId > 0 ? String.valueOf(systemId) : "unknown";

        List<String> mediaTypes = optStringList(ctx.getOptions(), "mediaTypes");
        if (mediaTypes == null && ctx.getParams() != null) {
            mediaTypes = ctx.getParams().getMediaTypes();
        }
        boolean scrapeAll = optBoolean(ctx.getOptions(), "scrapeAllMedia");
        if (!scrapeAll && ctx.getParams() != null) {
            scrapeAll = Boolean.TRUE.equals(ctx.getParams().getScrapeAllMedia());
        }
        Set<String> requested = new HashSet<>();
        if (mediaTypes != null) {
            for (String t : mediaTypes) {
                if (isBlank(t)) {
                    continue;
                }
                String norm = GameMediaLinker.mapMediaType(t.trim());
                requested.add(norm != null ? norm : t.trim());
            }
        }
        boolean needVideo = scrapeAll || requested.contains("video");
        boolean needImages = scrapeAll;
        if (!needImages) {
            for (String t : requested) {
                if (IMAGE_MEDIA_TYPES.contains(t)) {
                    needImages = true;
                    break;
                }
            }
        }
        if (!needImages && !needVideo) {
            ResolveResult rr = ResolveResult.found(null, new ArrayList<>());
            rr.setFuzzyHit(ctx.isFuzzyHit());
            rr.setSourceSystemId(ctx.getSourceSystemId());
            return rr;
        }

        List<MediaItem> items = new ArrayList<>();
        try {
            if (needImages) {
                Map<String, String> params = new LinkedHashMap<>();
                params.put("games_id", tgdbId);
                params.put("filter[type]", IMAGE_TYPE_FILTER);
                JsonNode imagesRoot = apiGet("/v1/Games/Images", params, account);
                items.addAll(buildImageItems(imagesRoot, tgdbId, sys, requested, scrapeAll));
            }
            if (needVideo) {
                try {
                    Map<String, String> params = new LinkedHashMap<>();
                    params.put("games_id", tgdbId);
                    JsonNode videosRoot = apiGet("/v1/Games/Videos", params, account);
                    MediaItem videoItem = buildVideoItem(videosRoot, tgdbId, sys);
                    if (videoItem != null) {
                        items.add(videoItem);
                    }
                } catch (TgdbApiException e) {
                    if (e.isStop()) {
                        return mapApiException(e);
                    }
                    logger.warn("TGDB 获取视频清单失败(忽略): gameId={}, err={}", tgdbId, e.getMessage());
                }
            }
        } catch (TgdbApiException e) {
            return mapApiException(e);
        } catch (Exception e) {
            logger.error("TGDB 获取媒体清单失败: gameId={}, err={}", tgdbId, e.getMessage(), e);
            return ResolveResult.failed("获取 TheGamesDB 媒体清单失败: " + e.getMessage());
        }
        ResolveResult rr = ResolveResult.found(null, items);
        rr.setFuzzyHit(ctx.isFuzzyHit());
        rr.setSourceSystemId(ctx.getSourceSystemId());
        return rr;
    }

    private List<MediaItem> buildImageItems(JsonNode root, String tgdbId, String sys,
                                            Set<String> requested, boolean scrapeAll) {
        List<MediaItem> items = new ArrayList<>();
        if (root == null) {
            return items;
        }
        String baseUrl = resolveImagesBaseUrl(root);
        if (isBlank(baseUrl)) {
            logger.warn("TGDB 图片响应缺少 base_url，跳过图片: gameId={}", tgdbId);
            return items;
        }
        JsonNode arr = findGameEntryArray(root.path("data").path("images"), tgdbId);
        if (arr == null || !arr.isArray()) {
            return items;
        }
        Set<String> used = new HashSet<>();
        for (JsonNode img : arr) {
            if (!img.isObject()) {
                continue;
            }
            String rawType = img.path("type").asText("");
            String side = (img.has("side") && !img.get("side").isNull()) ? img.get("side").asText("") : null;
            String nomcourt = mapImageType(rawType, side);
            if (nomcourt == null) {
                continue;
            }
            if (!scrapeAll && !requested.contains(nomcourt)) {
                continue;
            }
            if (used.contains(nomcourt)) {
                continue;
            }
            String filename = img.path("filename").asText("");
            if (isBlank(filename)) {
                continue;
            }
            String ext = extractExt(filename, "png");
            String relativePath = "tgdb/" + sys + "/" + tgdbId + "/" + nomcourt + "." + ext;
            items.add(new MediaItem(nomcourt, null, ext, joinUrl(baseUrl, filename), relativePath));
            used.add(nomcourt);
        }
        return items;
    }

    private MediaItem buildVideoItem(JsonNode root, String tgdbId, String sys) {
        if (root == null) {
            return null;
        }
        JsonNode data = root.path("data");
        JsonNode arr = findGameEntryArray(data.path("videos"), tgdbId);
        if (arr == null || !arr.isArray() || arr.size() == 0) {
            return null;
        }
        JsonNode baseNode = data.path("base_url");
        String baseUrl = null;
        if (baseNode.isTextual()) {
            baseUrl = baseNode.asText(null);
        } else if (baseNode.isObject()) {
            baseUrl = baseNode.path("original").asText(null);
        }
        if (isBlank(baseUrl)) {
            baseUrl = CDN_BASE_FALLBACK;
        }
        for (JsonNode v : arr) {
            String filename = v.path("filename").asText("");
            if (isBlank(filename)) {
                continue;
            }
            String ext = extractExt(filename, "mp4");
            String relativePath = "tgdb/" + sys + "/" + tgdbId + "/video." + ext;
            return new MediaItem("video", null, ext, joinUrl(baseUrl, filename), relativePath);
        }
        return null;
    }

    private String resolveImagesBaseUrl(JsonNode root) {
        String base = null;
        JsonNode dataBase = root.path("data").path("base_url");
        if (dataBase.isTextual()) {
            base = dataBase.asText(null);
        } else if (dataBase.isObject()) {
            base = dataBase.path("original").asText(null);
        }
        if (isBlank(base)) {
            base = root.path("include").path("boxart").path("base_url").path("original").asText(null);
        }
        if (isBlank(base)) {
            JsonNode inc = root.path("include");
            if (inc.isObject()) {
                Iterator<Map.Entry<String, JsonNode>> it = inc.fields();
                while (it.hasNext()) {
                    Map.Entry<String, JsonNode> e = it.next();
                    String b = e.getValue().path("base_url").path("original").asText(null);
                    if (!isBlank(b)) {
                        base = b;
                        break;
                    }
                }
            }
        }
        return base;
    }

    private JsonNode findGameEntryArray(JsonNode keyedNode, String gameId) {
        if (keyedNode == null || !keyedNode.isObject()) {
            return null;
        }
        JsonNode direct = keyedNode.path(gameId);
        if (direct.isArray()) {
            return direct;
        }
        Iterator<Map.Entry<String, JsonNode>> it = keyedNode.fields();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> e = it.next();
            if (e.getValue().isArray()) {
                return e.getValue();
            }
        }
        return null;
    }

    /** TGDB 图片 type/side → 标准 nomcourt（无对应物的类型返回 null 丢弃） */
    private static String mapImageType(String type, String side) {
        if (type == null) {
            return null;
        }
        switch (type.trim().toLowerCase(Locale.ROOT)) {
            case "boxart":
                return "back".equalsIgnoreCase(side != null ? side.trim() : null) ? "box-2D-back" : "box-2D";
            case "screenshot":
                return "ss";
            case "titlescreen":
                return "sstitle";
            case "fanart":
                return "fanart";
            case "clearlogo":
                return "wheel";
            case "banner":
                return "marquee";
            default:
                return null;
        }
    }

    // ==================== fetch（CDN 直下） ====================

    @Override
    public FetchOutcome fetch(ScrapeContext ctx, MediaItem item, Path targetPath, boolean overwrite) {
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
            logger.debug("TGDB 下载媒体: type={}, url={}, target={}", item.getMediaType(), item.getUrl(), targetPath);
            Request request = new Request.Builder().url(item.getUrl()).get().build();
            try (Response response = httpClient.newCall(request).execute()) {
                int code = response.code();
                if (!response.isSuccessful() || response.body() == null) {
                    String desc = "";
                    try {
                        if (response.body() != null) {
                            desc = response.body().string();
                        }
                    } catch (IOException ignore) {
                        // 读取错误响应体失败忽略
                    }
                    logger.warn("TGDB 媒体下载失败: type={}, status={}, desc={}",
                            item.getMediaType(), code, abbreviate(desc, 200));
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
                try {
                    Files.move(tmp, targetPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, targetPath, StandardCopyOption.REPLACE_EXISTING);
                }
                tmp = null;
                if (overwrite) {
                    cleanupOtherExtensions(targetPath, item.getMediaType());
                }
                return FetchOutcome.success(targetPath);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return FetchOutcome.failed("下载被中断");
        } catch (Exception e) {
            logger.warn("TGDB 媒体下载异常: type={}, target={}, err={}",
                    item.getMediaType(), targetPath, e.getMessage());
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

    // ==================== HTTP 执行与错误映射 ====================

    private JsonNode apiGet(String path, Map<String, String> params, SourceAccount account) throws TgdbApiException {
        if (account == null) {
            throw new TgdbApiException(401, Kind.FATAL, "缺少 TheGamesDB 账号");
        }
        String apiKey = account.credential("apiKey");
        if (isBlank(apiKey)) {
            throw new TgdbApiException(401, Kind.FATAL, "未填写 TheGamesDB API Key");
        }
        HttpUrl parsed = HttpUrl.parse(API_BASE + path);
        if (parsed == null) {
            throw new TgdbApiException(0, Kind.OTHER, "TheGamesDB API 地址非法: " + path);
        }
        HttpUrl.Builder ub = parsed.newBuilder();
        if (params != null) {
            for (Map.Entry<String, String> e : params.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    ub.addQueryParameter(e.getKey(), e.getValue());
                }
            }
        }
        ub.addQueryParameter("apikey", apiKey.trim());
        String url = ub.build().toString();
        logger.debug("TGDB GET {}", maskApiKey(url));

        int code;
        String body;
        try {
            Request request = new Request.Builder().url(url).get().build();
            try (Response response = httpClient.newCall(request).execute()) {
                code = response.code();
                body = response.body() != null ? response.body().string() : "";
            }
        } catch (IOException e) {
            throw new TgdbApiException(-1, Kind.OTHER, "TheGamesDB 网络请求失败: " + e.getMessage());
        }
        if (code < 200 || code >= 300) {
            logger.warn("TGDB API 请求失败: path={}, status={}, body={}", path, code, abbreviate(body, 200));
            throw classifyHttpError(code, body);
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(body);
        } catch (Exception e) {
            throw new TgdbApiException(code, Kind.OTHER, "TheGamesDB 响应解析失败: " + e.getMessage());
        }
        if (root == null) {
            throw new TgdbApiException(code, Kind.OTHER, "TheGamesDB 返回空响应");
        }
        if (root.has("code") && !root.get("code").isNull()) {
            int bizCode = root.get("code").asInt(0);
            if (bizCode >= 400) {
                throw classifyHttpError(bizCode, body);
            }
        }
        recordAllowance(account, root);
        return root;
    }

    private static TgdbApiException classifyHttpError(int code, String body) {
        String snippet = abbreviate(body, 200);
        String lower = snippet.toLowerCase(Locale.ROOT);
        if (code == 404) {
            return new TgdbApiException(code, Kind.NOT_FOUND, "TheGamesDB 资源不存在 (404)");
        }
        if (code == 401 || (code == 403 && lower.contains("invalid api key"))) {
            return new TgdbApiException(code, Kind.FATAL,
                    "TheGamesDB API Key 无效 (" + code + ")" + (snippet.isEmpty() ? "" : ": " + snippet));
        }
        if (code == 403 || code == 429) {
            return new TgdbApiException(code, Kind.RATE_LIMITED,
                    "TheGamesDB 月度额度已用尽 (" + code + ")" + (snippet.isEmpty() ? "" : ": " + snippet));
        }
        if (code == 406) {
            return new TgdbApiException(code, Kind.OTHER,
                    "TheGamesDB 请求参数错误 (406)" + (snippet.isEmpty() ? "" : ": " + snippet));
        }
        return new TgdbApiException(code, Kind.OTHER,
                "TheGamesDB API 错误 (" + code + ")" + (snippet.isEmpty() ? "" : ": " + snippet));
    }

    private ResolveResult mapApiException(TgdbApiException e) {
        if (e.kind == Kind.RATE_LIMITED) {
            return ResolveResult.rateLimited(e.statusCode > 0 ? e.statusCode : null, e.getMessage());
        }
        if (e.kind == Kind.FATAL) {
            return ResolveResult.fatal(e.statusCode > 0 ? e.statusCode : null, e.getMessage());
        }
        if (e.kind == Kind.NOT_FOUND) {
            return ResolveResult.notFound(e.getMessage());
        }
        return ResolveResult.failed(e.getMessage());
    }

    private FetchOutcome mapFetchStatus(int code, String body) {
        String snippet = abbreviate(body, 200);
        if (code == 404) {
            return FetchOutcome.notFound("媒体文件不存在 (404)");
        }
        if (code == 401 || (code == 403 && snippet.toLowerCase(Locale.ROOT).contains("invalid api key"))) {
            return FetchOutcome.fatal(code, "TheGamesDB API Key 无效 (" + code + ")");
        }
        if (code == 403 || code == 429) {
            return FetchOutcome.rateLimited(code, "TheGamesDB 月度额度已用尽 (" + code + ")");
        }
        return FetchOutcome.failed("媒体下载 HTTP " + code + (snippet.isEmpty() ? "" : ": " + snippet));
    }

    private static String maskApiKey(String url) {
        if (url == null) {
            return null;
        }
        return url.replaceAll("apikey=[^&]*", "apikey=***");
    }

    private static String abbreviate(String body, int max) {
        if (body == null) {
            return "";
        }
        String s = body.replaceAll("\\s+", " ").trim();
        if (s.length() <= max) {
            return s;
        }
        return s.substring(0, max) + "…";
    }

    // ==================== 平台映射 / 通用工具 ====================

    private String resolveTgdbPlatformId(Integer systemId) {
        if (systemId == null || systemId <= 0) {
            return null;
        }
        try {
            List<String> ids = jdbcTemplate.query(
                    "SELECT source_platform_id FROM media_source_platform_map WHERE source = ? AND system_id = ?",
                    (rs, rowNum) -> rs.getString(1), SOURCE_ID, systemId);
            if (ids != null && !ids.isEmpty() && !isBlank(ids.get(0))) {
                return ids.get(0).trim();
            }
        } catch (Exception e) {
            logger.warn("查询 TGDB 平台映射失败: systemId={}, err={}", systemId, e.getMessage());
        }
        return null;
    }

    private Integer resolveSystemId(Game game) {
        if (game == null || game.getPlatformId() == null) {
            return null;
        }
        Platform platform = platformService.getPlatformById(game.getPlatformId());
        return platform != null ? platform.getSystemId() : null;
    }

    private JsonNode payloadGame(ScrapeContext ctx) {
        Object o = ctx.payloadValue("game");
        return o instanceof JsonNode j ? j : null;
    }

    private Integer payloadSystemId(ScrapeContext ctx) {
        Object o = ctx.payloadValue("systemId");
        if (o instanceof Number n) {
            return n.intValue();
        }
        return parseInteger(o != null ? o.toString() : null);
    }

    private static String textOrNull(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        String s = node.asText("").trim();
        return s.isEmpty() ? null : s;
    }

    private static String extractExt(String filename, String fallback) {
        if (filename != null) {
            int q = filename.indexOf('?');
            String clean = q >= 0 ? filename.substring(0, q) : filename;
            int dot = clean.lastIndexOf('.');
            if (dot > 0 && dot < clean.length() - 1) {
                String ext = clean.substring(dot + 1).toLowerCase(Locale.ROOT);
                if (ext.matches("[a-z0-9]{1,5}")) {
                    return ext;
                }
            }
        }
        return fallback;
    }

    private static String joinUrl(String base, String filename) {
        String b = base.trim();
        String f = filename.trim();
        while (f.startsWith("/")) {
            f = f.substring(1);
        }
        return b.endsWith("/") ? b + f : b + "/" + f;
    }

    private static String capitalize(String s) {
        if (s == null || s.isEmpty()) {
            return s;
        }
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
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

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    // ==================== 内部类型 ====================

    private enum Kind {
        RATE_LIMITED, FATAL, NOT_FOUND, OTHER
    }

    private static class TgdbApiException extends Exception {
        private final int statusCode;
        private final Kind kind;

        TgdbApiException(int statusCode, Kind kind, String message) {
            super(message);
            this.statusCode = statusCode;
            this.kind = kind;
        }

        boolean isStop() {
            return kind == Kind.RATE_LIMITED || kind == Kind.FATAL;
        }
    }

    private static class DictState {
        private final Map<String, String> names = new ConcurrentHashMap<>();
        private volatile boolean loaded;
        private volatile boolean complete;
    }

    private static class NamePick {
        private JsonNode node;
        private boolean fuzzyHit;
    }
}

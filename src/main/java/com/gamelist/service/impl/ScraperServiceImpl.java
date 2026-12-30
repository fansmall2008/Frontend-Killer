package com.gamelist.service.impl;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gamelist.config.ScreenScraperConfig;
import com.gamelist.mapper.FieldTranslationMapper;
import com.gamelist.model.FieldTranslation;
import com.gamelist.model.Game;
import com.gamelist.model.Platform;
import com.gamelist.model.ScraperRequest;
import com.gamelist.model.SsRomIndex;
import com.gamelist.service.GameCrcService;
import com.gamelist.service.GameManifestService;
import com.gamelist.service.GameService;
import com.gamelist.service.PlatformService;
import com.gamelist.service.ScraperService;
import com.gamelist.service.ScraperSettingsService;
import com.gamelist.service.SsRomIndexService;
import com.gamelist.service.media.RegionResolver;
import com.gamelist.util.ScreenScraperApiException;
import com.gamelist.util.ScreenScraperStatusHandler;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * 刮削服务实现（P5 清理后仅保留）：
 * 单游戏搜索（jeuRecherche）、应用 SS 候选、manifest 元数据回填。
 * 旧的任务启动/队列/进度/媒体下载逻辑已移除，统一由 /api/media-jobs（MediaJobService）承接。
 */
@Service
public class ScraperServiceImpl implements ScraperService {

    private static final Logger logger = LoggerFactory.getLogger(ScraperServiceImpl.class);

    @Autowired
    private PlatformService platformService;

    @Autowired
    private GameService gameService;

    @Autowired
    private ScreenScraperConfig scraperConfig;

    @Autowired
    private ScraperSettingsService scraperSettingsService;

    @Autowired
    private FieldTranslationMapper fieldTranslationMapper;

    @Autowired
    private GameManifestService gameManifestService;

    @Autowired
    private RegionResolver regionResolver;

    @Autowired
    private GameCrcService gameCrcService;

    @Autowired
    private SsRomIndexService ssRomIndexService;

    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper;

    public ScraperServiceImpl(@Qualifier("sharedOkHttpClient") OkHttpClient httpClient) {
        this.httpClient = httpClient;
        this.objectMapper = new ObjectMapper();
    }

    /** 所有可被用户选择更新的信息字段集合 */
    private static final Set<String> ALL_INFO_FIELDS = Set.of(
        "name", "desc", "translatedName", "translatedDesc",
        "developer", "publisher", "genre", "players", "rating", "releasedate"
    );

    /** 根据用户请求解析出本次刮削需要更新的字段集合；空/null 表示全部更新 */
    private Set<String> resolveFieldsToUpdate(ScraperRequest request) {
        List<String> fields = request.getFieldsToUpdate();
        if (fields == null || fields.isEmpty()) {
            return ALL_INFO_FIELDS;
        }
        return new HashSet<>(fields);
    }

    private boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private String executeRequest(String url) throws ScreenScraperApiException {
        try {
            Request request = new Request.Builder()
                    .url(url)
                    .get()
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    int statusCode = response.code();
                    String statusDesc = ScreenScraperStatusHandler.getStatusInfo(statusCode).getDescription();
                    logger.error("HTTP请求失败，状态码: {} - {}", statusCode, statusDesc);

                    if (ScreenScraperStatusHandler.shouldStopImmediately(statusCode)) {
                        logger.error("遇到需要停止刮削的状态码: {} - {}", statusCode, statusDesc);
                        if (ScreenScraperStatusHandler.isSoftwareLimitError(statusCode)) {
                            logger.error("⚠️ 软件级限额触发: {}", ScreenScraperStatusHandler.getLimitWarningMessage(statusCode));
                        } else if (ScreenScraperStatusHandler.isUserLimitError(statusCode)) {
                            logger.error("⚠️ 用户级限额触发: {}", ScreenScraperStatusHandler.getLimitWarningMessage(statusCode));
                        }
                    }

                    throw new ScreenScraperApiException(statusCode, statusDesc);
                }

                return response.body() != null ? response.body().string() : null;
            }
        } catch (ScreenScraperApiException e) {
            throw e;
        } catch (IOException e) {
            logger.error("执行HTTP请求失败: {}", e.getMessage());
            throw new ScreenScraperApiException(-1, "网络请求失败: " + e.getMessage());
        }
    }

    @Override
    public List<Map<String, Object>> searchGame(Long platformId, String searchTerm) {
        List<Map<String, Object>> results = new java.util.ArrayList<>();
        
        try {
            // 获取平台信息，使用system_id作为systemeid参数
            Platform platform = platformService.getPlatformById(platformId);
            if (platform == null) {
                logger.error("平台不存在: {}", platformId);
                return results;
            }
            
            Integer systemId = platform.getSystemId();
            if (systemId == null) {
                logger.error("平台未配置system_id: {}", platformId);
                return results;
            }
            
            String baseUrl = scraperConfig.getBaseUrl();
            
            okhttp3.HttpUrl.Builder urlBuilder = okhttp3.HttpUrl.parse(baseUrl + "/api2/jeuRecherche.php").newBuilder();
            
            // 添加基础参数
            urlBuilder.addQueryParameter("devid", scraperConfig.getDevPseudo());
            urlBuilder.addQueryParameter("devpassword", scraperConfig.getDevPassword());
            urlBuilder.addQueryParameter("softname", "FrontendKiller");
            urlBuilder.addQueryParameter("output", "json");
            
            // 添加用户凭证（可选）
            Map<String, String> settings = scraperSettingsService.getSettings();
            if (settings.containsKey("username") && !settings.get("username").isEmpty()) {
                urlBuilder.addQueryParameter("ssid", settings.get("username"));
            }
            if (settings.containsKey("password") && !settings.get("password").isEmpty()) {
                urlBuilder.addQueryParameter("sspassword", settings.get("password"));
            }
            
            // 添加平台的system_id和搜索关键词
            urlBuilder.addQueryParameter("systemeid", systemId.toString());
            urlBuilder.addQueryParameter("recherche", searchTerm);
            
            String url = urlBuilder.build().toString();
            logger.info("搜索游戏URL: {}", url);
            
            String response = executeRequest(url);
            
            if (response != null && !response.isEmpty()) {
                try {
                    JsonNode rootNode = objectMapper.readTree(response);
                    JsonNode responseNode = rootNode.get("response");
                    
                    if (responseNode != null) {
                        JsonNode jeuxNode = responseNode.get("jeux");
                        if (jeuxNode != null && jeuxNode.isArray()) {
                            for (JsonNode jeuNode : jeuxNode) {
                                Map<String, Object> gameMap = new java.util.HashMap<>();
                                
                                // 游戏ID
                                if (jeuNode.has("id")) {
                                    gameMap.put("id", jeuNode.get("id").asText());
                                }
                                
                                // 解析游戏名称（noms数组）
                                String gameName = null;
                                JsonNode nomsNode = jeuNode.get("noms");
                                if (nomsNode != null && nomsNode.isArray()) {
                                    Map<String, String> nomsMap = new java.util.HashMap<>();
                                    for (JsonNode nomNode : nomsNode) {
                                        if (nomNode.has("region") && nomNode.has("text")) {
                                            String region = nomNode.get("region").asText();
                                            String text = nomNode.get("text").asText();
                                            nomsMap.put(region, text);
                                            
                                            // 优先使用ss（ScreenScraper默认）或eu（欧洲）名称
                                            if (gameName == null && ("ss".equals(region) || "eu".equals(region))) {
                                                gameName = text;
                                            }
                                        }
                                    }
                                    if (gameName == null && !nomsMap.isEmpty()) {
                                        gameName = nomsMap.values().iterator().next();
                                    }
                                    if (!nomsMap.isEmpty()) {
                                        gameMap.put("noms", nomsMap);
                                    }
                                }
                                if (gameName != null) {
                                    gameMap.put("nom", gameName);
                                }
                                
                                // 解析发行商（editeur对象）
                                JsonNode editeurNode = jeuNode.get("editeur");
                                if (editeurNode != null && editeurNode.has("text")) {
                                    gameMap.put("editeur", editeurNode.get("text").asText());
                                }
                                
                                // 解析开发商（developpeur对象）
                                JsonNode developpeurNode = jeuNode.get("developpeur");
                                if (developpeurNode != null && developpeurNode.has("text")) {
                                    gameMap.put("developpeur", developpeurNode.get("text").asText());
                                }
                                
                                // 解析玩家数量（joueurs对象）
                                JsonNode joueursNode = jeuNode.get("joueurs");
                                if (joueursNode != null && joueursNode.has("text")) {
                                    gameMap.put("joueurs", joueursNode.get("text").asText());
                                }
                                
                                // 解析评分（note对象）
                                JsonNode noteNode = jeuNode.get("note");
                                if (noteNode != null && noteNode.has("text")) {
                                    gameMap.put("note", noteNode.get("text").asText());
                                }
                                
                                // 解析发布日期（dates数组）
                                JsonNode datesNode = jeuNode.get("dates");
                                if (datesNode != null && datesNode.isArray()) {
                                    for (JsonNode dateNode : datesNode) {
                                        if (dateNode.has("text")) {
                                            String dateText = dateNode.get("text").asText();
                                            // 提取年份（格式：1992-07-28）
                                            if (dateText.length() >= 4) {
                                                gameMap.put("annee", dateText.substring(0, 4));
                                                break;
                                            }
                                        }
                                    }
                                }
                                
                                // 解析游戏类型（genres数组）
                                JsonNode genresNode = jeuNode.get("genres");
                                if (genresNode != null && genresNode.isArray()) {
                                    for (JsonNode genreNode : genresNode) {
                                        JsonNode genreNomsNode = genreNode.get("noms");
                                        if (genreNomsNode != null && genreNomsNode.isArray()) {
                                            for (JsonNode genreNomNode : genreNomsNode) {
                                                if (genreNomNode.has("langue") && genreNomNode.has("text")) {
                                                    String langue = genreNomNode.get("langue").asText();
                                                    String text = genreNomNode.get("text").asText();
                                                    // 优先使用英文类型
                                                    if ("en".equals(langue)) {
                                                        gameMap.put("genre", text);
                                                        break;
                                                    }
                                                }
                                            }
                                        }
                                        if (!gameMap.containsKey("genre") && genreNomsNode != null && genreNomsNode.isArray() && genreNomsNode.size() > 0) {
                                            // 如果没有找到英文，使用第一个
                                            JsonNode firstGenreNom = genreNomsNode.get(0);
                                            if (firstGenreNom.has("text")) {
                                                gameMap.put("genre", firstGenreNom.get("text").asText());
                                            }
                                        }
                                    }
                                }
                                
                                // 解析游戏简介（synopsis数组）
                                JsonNode synopsisNode = jeuNode.get("synopsis");
                                if (synopsisNode != null && synopsisNode.isArray()) {
                                    for (JsonNode synNode : synopsisNode) {
                                        if (synNode.has("langue") && synNode.has("text")) {
                                            String langue = synNode.get("langue").asText();
                                            String text = synNode.get("text").asText();
                                            // 优先使用英文简介
                                            if ("en".equals(langue)) {
                                                gameMap.put("description", text);
                                                break;
                                            }
                                        }
                                    }
                                    if (!gameMap.containsKey("description") && synopsisNode.size() > 0) {
                                        // 如果没有找到英文，使用第一个
                                        JsonNode firstSyn = synopsisNode.get(0);
                                        if (firstSyn.has("text")) {
                                            gameMap.put("description", firstSyn.get("text").asText());
                                        }
                                    }
                                }
                                
                                // 解析媒体文件（medias数组）
                                JsonNode mediasNode = jeuNode.get("medias");
                                if (mediasNode != null && mediasNode.isArray()) {
                                    Map<String, List<Map<String, String>>> mediasMap = new java.util.HashMap<>();
                                    
                                    for (JsonNode mediaNode : mediasNode) {
                                        // 只处理parent为jeu的媒体（排除发行商、类型等图标）
                                        if (mediaNode.has("parent") && "jeu".equals(mediaNode.get("parent").asText())) {
                                            String mediaType = mediaNode.has("type") ? mediaNode.get("type").asText() : "unknown";
                                            
                                            Map<String, String> mediaInfo = new java.util.HashMap<>();
                                            if (mediaNode.has("url")) mediaInfo.put("url", mediaNode.get("url").asText());
                                            if (mediaNode.has("region")) mediaInfo.put("region", mediaNode.get("region").asText());
                                            if (mediaNode.has("format")) mediaInfo.put("format", mediaNode.get("format").asText());
                                            if (mediaNode.has("size")) mediaInfo.put("size", mediaNode.get("size").asText());
                                            
                                            if (!mediaInfo.isEmpty()) {
                                                mediasMap.computeIfAbsent(mediaType, k -> new java.util.ArrayList<>()).add(mediaInfo);
                                            }
                                        }
                                    }
                                    
                                    if (!mediasMap.isEmpty()) {
                                        gameMap.put("medias", mediasMap);
                                    }
                                }
                                
                                results.add(gameMap);
                            }
                        }
                    }
                } catch (JsonProcessingException e) {
                    logger.error("解析搜索游戏响应失败: {}", e.getMessage());
                }
            }
        } catch (Exception e) {
            logger.error("搜索游戏失败: {}", e.getMessage());
        }
        
        return results;
    }

    /**
     * 将 SS 候选中的指定游戏元数据落库，并强制 matched=true。
     * cache-first：manifest 已缓存时 0 请求；否则经 GameManifestService 受控拉取并落缓存。
     * 任何环节失败都返回 success=false，不会修改本地数据。
     */
    @Override
    public Map<String, Object> applySsCandidate(Long gameId, String ssGameId, String language) {
        Map<String, Object> out = new HashMap<>();
        try {
            if (gameId == null || ssGameId == null || ssGameId.isEmpty()) {
                out.put("success", false);
                out.put("message", "gameId / ssGameId 不能为空");
                return out;
            }
            Long ssId;
            try {
                ssId = Long.valueOf(ssGameId.trim());
            } catch (NumberFormatException nfe) {
                out.put("success", false);
                out.put("message", "ssGameId 非法: " + ssGameId);
                return out;
            }
            Game game = gameService.getGameById(gameId);
            if (game == null) {
                out.put("success", false);
                out.put("message", "游戏不存在: " + gameId);
                return out;
            }
            Long platformId = game.getPlatformId();
            if (platformId == null) {
                out.put("success", false);
                out.put("message", "游戏未归属任何平台，无法定位 SS 系统 ID");
                return out;
            }
            Platform platform = platformService.getPlatformById(platformId);
            if (platform == null || platform.getSystemId() == null || platform.getSystemId() == 0) {
                out.put("success", false);
                out.put("message", "平台未绑定 SS 系统，请先在平台管理页配置");
                return out;
            }
            Integer systemId = platform.getSystemId();
            boolean cachedBefore = gameManifestService.getCachedGame(ssId) != null;
            JsonNode jeu;
            try {
                Map<String, String> settings = scraperSettingsService.getSettings();
                jeu = gameManifestService.getOrFetchGame(ssId, systemId, true,
                        settings.get("username"), settings.get("password"));
            } catch (ScreenScraperApiException apiEx) {
                out.put("success", false);
                out.put("message", "jeuInfos.php 返回错误 (" + apiEx.getStatusCode() + "): " + apiEx.getMessage());
                return out;
            }
            if (jeu == null) {
                out.put("success", false);
                out.put("message", "jeuInfos.php 未返回该游戏元数据 (gameid=" + ssGameId + ")");
                return out;
            }

            // 构造一个最小 ScraperRequest（单条手动刮削）
            ScraperRequest req = new ScraperRequest();
            req.setType("single");
            req.setPlatformId(platformId);
            req.setGameIds(java.util.Collections.singletonList(gameId));
            // 语言仅影响简介/类型文本；名称/日期按区域选择（不写死回退 en）
            req.setLanguage(isBlank(language) ? null : language.trim());
            // 区域默认自动：手动指定 > 编号/文件头 > 文件名括号标签 > 回退 wor
            req.setRegion(RegionResolver.OPTION_AUTO);
            req.setPreserveLocalData(false);

            Map<String, Object> searchResult = new HashMap<>();
            searchResult.put("found", true);
            searchResult.put("game", jeu);
            // 不置 fuzzyHit，下面会手动写 matched=true
            updateGameRecord(game, searchResult, req);
            // 强制确认匹配：清疑似标记，命中来源记为人工确认
            game.setMatched(true);
            game.setMatchSuspect(false);
            game.setMatchMethod("manual");
            gameService.updateGame(game);

            out.put("success", true);
            out.put("message", (cachedBefore ? "已应用本地缓存候选 gameid=" : "已应用 SS 候选 gameid=") + ssGameId);
            out.put("ssGameId", game.getSsGameId());
            out.put("name", game.getName());
            out.put("fromCache", cachedBefore);
            return out;
        } catch (Exception e) {
            logger.error("applySsCandidate 异常 gameId={}, ssGameId={}", gameId, ssGameId, e);
            out.put("success", false);
            out.put("message", e.getMessage() == null ? "未知错误" : e.getMessage());
            return out;
        }
    }

    /**
     * 从 manifest 缓存回填缺失元数据（genre/genreid/releasedate），零 SS 请求
     * 只补空字段不覆盖已有值；只处理 cached=true 且已绑 ssGameId 的游戏。
     */
    @Override
    public Map<String, Object> backfillMetadataFromManifest() {
        int updated = 0, alreadyOk = 0, noManifest = 0, failed = 0;
        try {
            List<Game> games = gameService.getAllGames();
            for (Game game : games) {
                if (!Boolean.TRUE.equals(game.getCached())) continue;
                Long ssGameId = game.getSsGameId();
                if (ssGameId == null) continue;
                try {
                    JsonNode jeu = gameManifestService.getCachedGame(ssGameId);
                    if (jeu == null || jeu.isNull()) { noManifest++; continue; }
                    boolean changed = false;

                    // genre / genreid：只补空
                    if ((game.getGenre() == null || game.getGenre().isEmpty())
                            && jeu.has("genres") && jeu.get("genres").isArray()) {
                        StringBuilder genreBuilder = new StringBuilder();
                        StringBuilder genreIdBuilder = new StringBuilder();
                        for (JsonNode genreNode : jeu.get("genres")) {
                            if (!genreNode.isObject()) continue;
                            String genreText = extractTextFromRegionArray(genreNode.get("noms"), "en");
                            if (genreText == null || genreText.isEmpty()) continue;
                            String genreId = genreNode.has("id") ? genreNode.get("id").asText() : "";
                            if (genreBuilder.length() > 0) genreBuilder.append(", ");
                            if (genreIdBuilder.length() > 0) genreIdBuilder.append(", ");
                            genreBuilder.append(genreText);
                            genreIdBuilder.append(isInvalidText(genreId) ? "" : genreId);
                        }
                        if (genreBuilder.length() > 0) {
                            game.setGenre(genreBuilder.toString());
                            game.setGenreid(genreIdBuilder.toString());
                            changed = true;
                        }
                    }

                    // releasedate：只补空（自动区域：编号/文件头 → 文件名标签 → wor → ss）
                    if ((game.getReleasedate() == null || game.getReleasedate().isEmpty())
                            && jeu.has("dates") && jeu.get("dates").isArray()) {
                        List<String> dateRegions = new ArrayList<>(resolveTargetRegionsFor(game, null));
                        if (!dateRegions.contains(RegionResolver.DEFAULT_REGION)) {
                            dateRegions.add(RegionResolver.DEFAULT_REGION);
                        }
                        if (!dateRegions.contains("ss")) {
                            dateRegions.add("ss");
                        }
                        String releaseDate = extractDateFromRegions(jeu.get("dates"), dateRegions);
                        if (releaseDate != null && !releaseDate.isEmpty()) {
                            game.setReleasedate(releaseDate);
                            changed = true;
                        }
                    }

                    if (changed) {
                        gameService.updateGame(game);
                        updated++;
                    } else {
                        alreadyOk++;
                    }
                } catch (Exception e) {
                    logger.warn("回填元数据失败: game={}, ssGameId={}, err={}", game.getName(), ssGameId, e.getMessage());
                    failed++;
                }
            }
            logger.info("元数据回填完成: updated={}, alreadyOk={}, noManifest={}, failed={}", updated, alreadyOk, noManifest, failed);
            return Map.of("updated", updated, "alreadyOk", alreadyOk, "noManifest", noManifest, "failed", failed);
        } catch (Exception e) {
            logger.error("元数据回填异常: {}", e.getMessage(), e);
            return Map.of("updated", updated, "alreadyOk", alreadyOk, "noManifest", noManifest, "failed", failed, "error", String.valueOf(e.getMessage()));
        }
    }

    /** 名称重算时回退的界面语言区域（与刮削弹窗语言默认值 cn 一致） */
    private static final String RECOMPUTE_DEFAULT_LANGUAGE = "cn";

    /**
     * 按新名称规则用本地 game_manifest 重算旧记录名称（A4）：零 SS 请求。
     * 仅处理已绑 ssGameId 且本地有 manifest、未手工编辑（edited≠true）的记录；只改 name，不动译名。
     */
    @Override
    public Map<String, Object> recomputeNamesFromManifest() {
        int updated = 0, unchanged = 0, skippedEdited = 0, noManifest = 0, failed = 0;
        try {
            List<Game> games = gameService.getAllGames();
            String fallbackTextRegion = RegionResolver.languageToRegion(RECOMPUTE_DEFAULT_LANGUAGE);
            for (Game game : games) {
                Long ssGameId = game.getSsGameId();
                if (ssGameId == null) continue;
                if (Boolean.TRUE.equals(game.getEdited())) {
                    skippedEdited++;
                    continue;
                }
                try {
                    JsonNode jeu = gameManifestService.getCachedGame(ssGameId);
                    if (jeu == null || jeu.isNull() || !jeu.has("noms") || !jeu.get("noms").isArray()) {
                        noManifest++;
                        continue;
                    }
                    List<String> targetRegions = resolveTargetRegionsFor(game, null);
                    List<String> fileLanguageRegions = resolveFileLanguageRegionsFor(game);
                    List<String> nomRegions = RegionResolver.buildNameRegionPriority(
                            targetRegions, fileLanguageRegions, fallbackTextRegion);
                    String newName = extractTextFromRegions(jeu.get("noms"), nomRegions);
                    if (isBlank(newName)) {
                        noManifest++;
                        continue;
                    }
                    if (newName.equals(game.getName())) {
                        unchanged++;
                        continue;
                    }
                    logger.info("按 manifest 重算名称: gameId={}, ssGameId={}, {} -> {}",
                            game.getId(), ssGameId, game.getName(), newName);
                    game.setName(newName);
                    gameService.updateGame(game);
                    updated++;
                } catch (Exception e) {
                    logger.warn("重算名称失败: game={}, ssGameId={}, err={}", game.getName(), ssGameId, e.getMessage());
                    failed++;
                }
            }
            logger.info("按 manifest 重算名称完成: updated={}, unchanged={}, skippedEdited={}, noManifest={}, failed={}",
                    updated, unchanged, skippedEdited, noManifest, failed);
            return Map.of("updated", updated, "unchanged", unchanged, "skippedEdited", skippedEdited,
                    "noManifest", noManifest, "failed", failed);
        } catch (Exception e) {
            logger.error("按 manifest 重算名称异常: {}", e.getMessage(), e);
            return Map.of("updated", updated, "unchanged", unchanged, "skippedEdited", skippedEdited,
                    "noManifest", noManifest, "failed", failed, "error", String.valueOf(e.getMessage()));
        }
    }

    @Override
    public List<Map<String, Object>> getLocalCandidates(Long gameId, String language) {
        List<Map<String, Object>> results = new ArrayList<>();
        try {
            if (gameId == null) {
                return results;
            }
            Game game = gameService.getGameById(gameId);
            if (game == null) {
                return results;
            }
            Integer systemId = resolveSystemIdForGame(game);
            if (systemId == null || systemId <= 0) {
                return results;
            }
            String crc = null;
            try {
                if (gameCrcService != null) {
                    crc = gameCrcService.ensureCrc32(game);
                }
            } catch (Exception e) {
                logger.debug("本地候选：CRC 懒算失败(忽略): gameId={}, err={}", gameId, e.getMessage());
            }
            if (isBlank(crc)) {
                crc = game.getCrc32();
            }
            String filePath = resolveFilePathForGame(game);
            Long localSize = null;
            if (!isBlank(filePath)) {
                try {
                    Path p = Paths.get(filePath);
                    if (Files.isRegularFile(p)) {
                        localSize = Files.size(p);
                    }
                } catch (Exception ignore) {
                    // 文件信息不可用时不参与大小消歧
                }
            }
            List<String> targetRegions = resolveTargetRegionsFor(game, null);
            SsRomIndexService.LocalResolution lr = ssRomIndexService.resolveLocal(
                    systemId, crc, game.getMd5(), filePath, localSize, targetRegions);
            if (lr == null || lr.getCandidateSsGameIds() == null || lr.getCandidateSsGameIds().isEmpty()) {
                return results;
            }
            List<String> fileLanguageRegions = resolveFileLanguageRegionsFor(game);
            String lang = isBlank(language) ? "cn" : language.trim();
            String preferredTextRegion = RegionResolver.languageToRegion(lang);
            String preferredLang = getLanguageMapping(lang);
            List<String> nomRegions = RegionResolver.buildNameRegionPriority(
                    targetRegions, fileLanguageRegions, preferredTextRegion);
            for (Long ssGameId : lr.getCandidateSsGameIds()) {
                if (ssGameId == null) continue;
                Map<String, Object> cand = new LinkedHashMap<>();
                cand.put("id", String.valueOf(ssGameId));
                cand.put("local", true);
                // 合并该 ssGameId 对应的本地 ROM 索引行（区域/文件名/大小）
                List<String> regions = new ArrayList<>();
                List<String> romFiles = new ArrayList<>();
                if (lr.getRows() != null) {
                    for (SsRomIndex row : lr.getRows()) {
                        if (row == null || row.getSsGameId() == null || !row.getSsGameId().equals(ssGameId)) continue;
                        if (!isBlank(row.getRegions())) {
                            for (String token : row.getRegions().split(",")) {
                                String t = token.trim().toLowerCase(Locale.ROOT);
                                if (!t.isEmpty() && !regions.contains(t)) regions.add(t);
                            }
                        }
                        if (!isBlank(row.getRomFilename()) && !romFiles.contains(row.getRomFilename())) {
                            romFiles.add(row.getRomFilename());
                        }
                        if (!cand.containsKey("romSize") && row.getRomSize() != null) {
                            cand.put("romSize", row.getRomSize());
                        }
                    }
                }
                if (!regions.isEmpty()) cand.put("localRegions", regions);
                if (!romFiles.isEmpty()) cand.put("localRomFiles", romFiles);
                // 从本地 manifest 提取展示文本（零 SS 请求）
                JsonNode jeu = gameManifestService.getCachedGame(ssGameId);
                if (jeu != null) {
                    cand.put("cached", true);
                    if (jeu.has("noms") && jeu.get("noms").isArray()) {
                        Map<String, String> nomsMap = new LinkedHashMap<>();
                        for (JsonNode nomNode : jeu.get("noms")) {
                            if (nomNode.has("region") && nomNode.has("text")) {
                                nomsMap.put(nomNode.get("region").asText(), nomNode.get("text").asText());
                            }
                        }
                        if (!nomsMap.isEmpty()) cand.put("noms", nomsMap);
                        String nm = extractTextFromRegions(jeu.get("noms"), nomRegions);
                        if (!isBlank(nm)) cand.put("nom", nm);
                    }
                    if (!cand.containsKey("nom")) cand.put("nom", "SS #" + ssGameId);
                    String ed = getTextValue(jeu.get("editeur"));
                    if (!isBlank(ed)) cand.put("editeur", ed);
                    String dev = getTextValue(jeu.get("developpeur"));
                    if (!isBlank(dev)) cand.put("developpeur", dev);
                    String joueurs = getTextValue(jeu.get("joueurs"));
                    if (!isBlank(joueurs)) cand.put("joueurs", joueurs);
                    String note = getTextValue(jeu.get("note"));
                    if (!isBlank(note)) cand.put("note", note);
                    if (jeu.has("dates") && jeu.get("dates").isArray()) {
                        for (JsonNode dateNode : jeu.get("dates")) {
                            if (dateNode.has("text")) {
                                String dateText = dateNode.get("text").asText();
                                if (dateText.length() >= 4) {
                                    cand.put("annee", dateText.substring(0, 4));
                                    break;
                                }
                            }
                        }
                    }
                    if (jeu.has("genres") && jeu.get("genres").isArray()) {
                        for (JsonNode genreNode : jeu.get("genres")) {
                            if (!genreNode.isObject()) continue;
                            String gt = extractTextFromRegionArray(genreNode.get("noms"), preferredLang);
                            if (isBlank(gt)) gt = extractTextFromRegionArray(genreNode.get("noms"), "en");
                            if (!isBlank(gt)) {
                                cand.put("genre", gt);
                                break;
                            }
                        }
                    }
                    if (jeu.has("synopsis") && jeu.get("synopsis").isArray()) {
                        String desc = extractTextFromRegionArray(jeu.get("synopsis"), preferredLang);
                        if (isBlank(desc)) desc = extractTextFromRegionArray(jeu.get("synopsis"), "wor");
                        if (!isBlank(desc)) cand.put("description", desc);
                    }
                } else {
                    cand.put("cached", false);
                    cand.put("nom", "SS #" + ssGameId);
                }
                results.add(cand);
            }
        } catch (Exception e) {
            logger.warn("读取本地候选失败: gameId={}, err={}", gameId, e.getMessage());
        }
        return results;
    }

    /**
     * 手动刷新指定 SS 游戏的 manifest 缓存（B4）：出网拉新，成功才覆盖旧缓存并重建索引；
     * 失败时保留旧缓存并返回 success=false。
     */
    @Override
    public Map<String, Object> refreshManifest(Long gameId, String ssGameId) {
        Map<String, Object> out = new HashMap<>();
        try {
            Game game = gameId != null ? gameService.getGameById(gameId) : null;
            String idText = ssGameId;
            if (isBlank(idText) && game != null && game.getSsGameId() != null) {
                idText = String.valueOf(game.getSsGameId());
            }
            if (isBlank(idText)) {
                out.put("success", false);
                out.put("message", "缺少 ssGameId");
                return out;
            }
            Long ssId;
            try {
                ssId = Long.valueOf(idText.trim());
            } catch (NumberFormatException nfe) {
                out.put("success", false);
                out.put("message", "ssGameId 非法: " + ssGameId);
                return out;
            }
            Integer systemId = game != null ? resolveSystemIdForGame(game) : null;
            JsonNode jeu;
            try {
                Map<String, String> settings = scraperSettingsService.getSettings();
                jeu = gameManifestService.refreshManifest(ssId, systemId,
                        settings.get("username"), settings.get("password"));
            } catch (ScreenScraperApiException apiEx) {
                out.put("success", false);
                out.put("message", "jeuInfos.php 返回错误 (" + apiEx.getStatusCode() + "): " + apiEx.getMessage());
                return out;
            }
            if (jeu == null) {
                out.put("success", false);
                out.put("message", "未获取到游戏元数据 (gameid=" + ssId + ")，已保留原缓存");
                return out;
            }
            out.put("success", true);
            out.put("message", "已刷新本地缓存 gameid=" + ssId);
            out.put("ssGameId", ssId);
            return out;
        } catch (Exception e) {
            logger.error("刷新 manifest 失败 gameId={}, ssGameId={}", gameId, ssGameId, e);
            out.put("success", false);
            out.put("message", e.getMessage() == null ? "未知错误" : e.getMessage());
            return out;
        }
    }

    /** 解析游戏所属平台的 SS 系统 ID（无平台/未绑定返回 null） */
    private Integer resolveSystemIdForGame(Game game) {
        if (game == null || game.getPlatformId() == null) {
            return null;
        }
        Platform platform = platformService.getPlatformById(game.getPlatformId());
        return platform != null ? platform.getSystemId() : null;
    }

    /** 取游戏本地文件路径（absolutePath 优先，回退 path） */
    private String resolveFilePathForGame(Game game) {
        if (game == null) {
            return null;
        }
        String filePath = game.getAbsolutePath();
        if (isBlank(filePath)) {
            filePath = game.getPath();
        }
        return filePath;
    }

    private void updateGameRecord(Game game, Map<String, Object> searchResult, ScraperRequest request) {
        try {
            logger.info("========== updateGameRecord 被调用 ==========");
            logger.info("游戏: {}, searchResult keys: {}", game.getName(), searchResult.keySet());
            
            JsonNode jeu = (JsonNode) searchResult.get("game");
            logger.info("jeu == null: {}", jeu == null);
            
            if (jeu == null) {
                logger.info("updateGameRecord: jeu为null，直接返回");
                return;
            }
            
            // 获取用户选择的语种：noms/dates 的 region 用 SS 真实短名，genres/synopsis 的 langue 沿用旧映射
            String preferredTextRegion = RegionResolver.languageToRegion(request.getLanguage());
            String preferredLang = getLanguageMapping(request.getLanguage());
            // 目标区域（手动指定 > 自动：编号/文件头 → 文件名括号标签 → 回退 wor）
            List<String> targetRegions = resolveTargetRegionsFor(game, request.getRegion());
            // 文件名语言标记区域（如 (Ja) → jp）：名称取值排在目标区域之后、界面语言之前
            List<String> fileLanguageRegions = resolveFileLanguageRegionsFor(game);
            logger.info("preferredLang: {}, preferredTextRegion: {}, targetRegions: {}, fileLanguageRegions: {}",
                    preferredLang, preferredTextRegion, targetRegions, fileLanguageRegions);

            // 解析用户选择的更新字段和保护模式
            Set<String> fields = resolveFieldsToUpdate(request);
            boolean protect = Boolean.TRUE.equals(request.getPreserveLocalData());
            logger.info("fieldsToUpdate: {}, preserveLocalData: {}", fields, protect);
            
            // 游戏ID
            if (jeu.has("id")) {
                game.setGameId(jeu.get("id").asText());
                // ScreenScraper 全局游戏ID：媒体目录稳定键（跨平台复用）
                try {
                    game.setSsGameId(jeu.get("id").asLong());
                } catch (NumberFormatException ex) {
                    logger.warn("SS游戏ID非数字: {}", jeu.get("id").asText());
                }
            }
            
            // 游戏名称 - 从 noms 数组中提取：目标区域 → 文件名语言标记区域 → 界面语言区域 → wor → ss → 首个有效文本
            boolean translatedNameWritten = false;
            if (fields.contains("name") && jeu.has("noms") && jeu.get("noms").isArray()) {
                List<String> nomRegions = RegionResolver.buildNameRegionPriority(
                        targetRegions, fileLanguageRegions, preferredTextRegion);
                String gameName = extractTextFromRegions(jeu.get("noms"), nomRegions);
                if (gameName != null && !gameName.isEmpty()) {
                    if (!protect || isBlank(game.getName())) {
                        game.setName(gameName);
                    }
                }
                
                // 中文翻译名称：精确匹配 cn（SS noms 真实短名），兼容旧 zh，避免把其它区域主名误当译文
                if (fields.contains("translatedName") && !"cn".equals(preferredTextRegion)) {
                    String translatedName = extractExactRegionText(jeu.get("noms"), "cn");
                    if (translatedName == null || translatedName.isEmpty()) {
                        translatedName = extractExactRegionText(jeu.get("noms"), "zh");
                    }
                    if (translatedName != null && !translatedName.isEmpty() && !translatedName.equals(gameName)) {
                        if (!protect || isBlank(game.getTranslatedName())) {
                            game.setTranslatedName(translatedName);
                        }
                        translatedNameWritten = true;
                    }
                }
            }
            
            // 发行商
            if (fields.contains("publisher") && jeu.has("editeur")) {
                String ssPublisher = getTextValue(jeu.get("editeur"));
                if (!protect || isBlank(game.getPublisher())) {
                    game.setPublisher(ssPublisher);
                }
            }
            
            // 开发商
            if (fields.contains("developer") && jeu.has("developpeur")) {
                String ssDeveloper = getTextValue(jeu.get("developpeur"));
                if (!protect || isBlank(game.getDeveloper())) {
                    game.setDeveloper(ssDeveloper);
                }
            }
            
            // 玩家数量
            if (fields.contains("players") && jeu.has("joueurs")) {
                if (!protect || isBlank(game.getPlayers())) {
                    game.setPlayers(getTextValue(jeu.get("joueurs")));
                }
            }
            
            // 评分
            if (fields.contains("rating") && jeu.has("note")) {
                String note = getTextValue(jeu.get("note"));
                try {
                    if (!protect || game.getRating() == null) {
                        game.setRating(Double.parseDouble(note));
                    }
                } catch (NumberFormatException e) {
                    logger.warn("解析评分失败: {}", note);
                }
            }
            
            // 类型 - 从 genres 数组中提取（SS 结构: [{id, noms:[{langue,text}]}]）
            if (fields.contains("genre") && jeu.has("genres") && jeu.get("genres").isArray()) {
                StringBuilder genreBuilder = new StringBuilder();
                StringBuilder genreIdBuilder = new StringBuilder();
                for (JsonNode genreNode : jeu.get("genres")) {
                    if (!genreNode.isObject()) continue;
                    // genre 是对象：文本在 noms 数组里（按 langue 区分），id 是数字串
                    String genreText = extractTextFromRegionArray(genreNode.get("noms"), preferredLang);
                    if (genreText == null || genreText.isEmpty()) continue;
                    String genreId = genreNode.has("id") ? genreNode.get("id").asText() : "";
                                
                    if (genreBuilder.length() > 0) genreBuilder.append(", ");
                    if (genreIdBuilder.length() > 0) genreIdBuilder.append(", ");
                    genreBuilder.append(genreText);
                    genreIdBuilder.append(isInvalidText(genreId) ? "" : genreId);
                }
                if (!protect || isBlank(game.getGenre())) {
                    game.setGenre(genreBuilder.toString());
                    game.setGenreid(genreIdBuilder.toString());
                }
            }
            
            // 简介 - 从 synopsis 数组中提取，优先使用用户选择的语种
            boolean translatedDescWritten = false;
            if (fields.contains("desc") && jeu.has("synopsis") && jeu.get("synopsis").isArray()) {
                // 优先使用用户选择的语种
                String desc = extractTextFromRegionArray(jeu.get("synopsis"), preferredLang);
                // 如果用户选择的语种没有，使用WOR
                if (desc == null || desc.isEmpty()) {
                    desc = extractTextFromRegionArray(jeu.get("synopsis"), "wor");
                }
                if (desc != null && !desc.isEmpty()) {
                    if (!protect || isBlank(game.getDesc())) {
                        game.setDesc(desc);
                    }
                }
                
                // 中文翻译简介作为备用（精确匹配 zh，兼容 cn，避免把其它区域主简介误当译文）
                if (fields.contains("translatedDesc") && !"zh".equals(preferredLang)) {
                    String translatedDesc = extractExactRegionText(jeu.get("synopsis"), "zh");
                    if (translatedDesc == null || translatedDesc.isEmpty()) {
                        translatedDesc = extractExactRegionText(jeu.get("synopsis"), "cn");
                    }
                    if (translatedDesc != null && !translatedDesc.isEmpty() && !translatedDesc.equals(desc)) {
                        if (!protect || isBlank(game.getTranslatedDesc())) {
                            game.setTranslatedDesc(translatedDesc);
                        }
                        translatedDescWritten = true;
                    }
                }
            }
            
            // 发行日期 - 从 dates 数组中提取（目标区域按序 → wor → ss → 首个有效日期）
            if (fields.contains("releasedate") && jeu.has("dates") && jeu.get("dates").isArray()) {
                List<String> dateRegions = new ArrayList<>(targetRegions);
                if (!dateRegions.contains(RegionResolver.DEFAULT_REGION)) {
                    dateRegions.add(RegionResolver.DEFAULT_REGION);
                }
                if (!dateRegions.contains("ss")) {
                    dateRegions.add("ss");
                }
                String releaseDate = extractDateFromRegions(jeu.get("dates"), dateRegions);
                if (releaseDate != null && !releaseDate.isEmpty()) {
                    // 保留本地数据时：只有当本地只有年份（≤4字符）时才允许 SS 覆盖为完整日期
                    if (!protect || isBlank(game.getReleasedate())
                            || game.getReleasedate().length() <= 4) {
                        game.setReleasedate(releaseDate);
                    }
                }
            }
            
            // 标记为已刮削
            game.setScraped(true);
            // 设置数据来源
            game.setSource("ScreenScraper");
            // 平台全量刮削 = 权威数据源自动匹配，标记 matched=true
            // batch/single = 用户手动触发，不自动标记，需用户在编辑页确认
            // v1.3 fuzzy 兜底命中时保持 matched=false（"疑似"），需用户从候选弹窗确认后手动置 true
            boolean fuzzyHit = Boolean.TRUE.equals(searchResult.get("fuzzyHit"));
            if ("platform".equals(request.getType()) && !fuzzyHit) {
                game.setMatched(true);
                game.setMatchSuspect(false);
            }

            // 所有刮削成功的游戏无条件缓存 manifest（只要有 ssGameId 就缓存）
            // 用手里已有的完整 jeu 落 manifest（零额外请求）+ 从 roms[] 投影 parent_rom
            // + 按真实落库结果置 cached。任何异常都不得影响刮削。
            try {
                Long ssGameIdForCache = game.getSsGameId();
                if (ssGameIdForCache != null) {
                    boolean stored = gameManifestService.storeManifest(ssGameIdForCache, jeu);
                    game.setParentRom(gameManifestService.projectParentRom(jeu, game.getCrc32()));
                    game.setCached(stored);
                    logger.info("缓存 manifest {}: game={}, ssGameId={}, parentRom={}",
                            stored ? "成功" : "失败", game.getName(), ssGameIdForCache, game.getParentRom());
                }
            } catch (Exception e) {
                logger.warn("缓存 manifest/投影父rom失败(忽略，不影响刮削): {}", e.getMessage());
            }

            gameService.updateGame(game);
            // 刮削免费得到的中文名称/简介写入通用译文表（lang=zh），接管旧 translated_name/desc 列
            if (game.getId() != null) {
                if (translatedNameWritten && game.getTranslatedName() != null && !game.getTranslatedName().isBlank()) {
                    fieldTranslationMapper.upsert(new FieldTranslation("game", game.getId(), "name", "zh", game.getTranslatedName()));
                }
                if (translatedDescWritten && game.getTranslatedDesc() != null && !game.getTranslatedDesc().isBlank()) {
                    fieldTranslationMapper.upsert(new FieldTranslation("game", game.getId(), "desc", "zh", game.getTranslatedDesc()));
                }
            }
            logger.info("更新游戏记录: {} (语种: {})", game.getName(), preferredLang);
            
        } catch (Exception e) {
            logger.error("更新游戏记录失败: {}", e.getMessage(), e);
        }
    }

    /**
     * 解析目标区域候选列表：手动有效选项优先，否则按编号/文件头 → 文件名括号标签自动解析；
     * 无任何线索返回空列表（调用方回退 wor）。
     */
    private List<String> resolveTargetRegionsFor(Game game, String regionOption) {
        if (regionResolver == null) {
            String manual = RegionResolver.normalizeRegionOption(regionOption);
            return manual != null ? List.of(manual) : List.of();
        }
        Integer systemId = null;
        if (game != null && game.getPlatformId() != null) {
            Platform platform = platformService.getPlatformById(game.getPlatformId());
            if (platform != null) {
                systemId = platform.getSystemId();
            }
        }
        String filePath = null;
        if (game != null) {
            filePath = game.getAbsolutePath();
            if (filePath == null || filePath.isEmpty()) {
                filePath = game.getPath();
            }
        }
        return regionResolver.resolveTargetRegions(filePath, systemId, regionOption);
    }

    /** 解析文件名语言标记对应的区域列表（如 (Ja) → jp）；无 regionResolver 时返回空列表 */
    private List<String> resolveFileLanguageRegionsFor(Game game) {
        if (regionResolver == null || game == null) {
            return List.of();
        }
        String filePath = game.getAbsolutePath();
        if (filePath == null || filePath.isEmpty()) {
            filePath = game.getPath();
        }
        return regionResolver.parseLanguageRegionsFromFileName(filePath);
    }

    /**
     * 将语种代码映射到 synopsis/genres 使用的 langue 代码（默认 wor）
     */
    private String getLanguageMapping(String language) {
        return RegionResolver.languageToLangue(language);
    }
    
    /**
     * 检查文本是否为无效值
     * 包括：null、纯空白、"null"、"nil"、"N/A"、"n/a"、"none" 等
     */
    private boolean isInvalidText(String text) {
        if (text == null || text.isEmpty()) return true;
        String trimmed = text.trim().toLowerCase();
        return trimmed.isEmpty() ||
               "null".equals(trimmed) ||
               "nil".equals(trimmed) ||
               "n/a".equals(trimmed) ||
               "none".equals(trimmed) ||
               "n/a".equals(trimmed.replaceAll("[^a-z/]", "")) ||
               "<null>".equals(trimmed) ||
               "&lt;null&gt;".equals(trimmed) ||
               "undefined".equals(trimmed) ||
               "unknown".equals(trimmed);
    }
    
    /**
     * 从对象中提取 text 字段值
     */
    private String getTextValue(JsonNode node) {
        if (node == null || node.isNull()) return null;
        String text = null;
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
    
    /**
     * 从区域数组中提取指定区域的文本
     */
    private String extractTextFromRegionArray(JsonNode arrayNode, String preferredRegion) {
        if (arrayNode == null || !arrayNode.isArray()) return null;
        
        String fallback = null;
        
        for (JsonNode item : arrayNode) {
            // SS 的 noms 用 region 键（noms/dates），synopsis/genres 的 noms 用 langue 键，两者都兼容
            String region = item.has("region") ? item.get("region").asText().toLowerCase()
                    : item.has("langue") ? item.get("langue").asText().toLowerCase()
                    : "wor";
            String text = item.has("text") ? item.get("text").asText() : null;
            
            if (isInvalidText(text)) continue;
            
            if (region.equals(preferredRegion.toLowerCase())) {
                return text.trim();
            }
            
            // 优先使用英文作为备用
            if (fallback == null && region.equals("en")) {
                fallback = text;
            }
            
            // 如果还没有备用，使用第一个非空值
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
        if (arrayNode == null || !arrayNode.isArray() || preferredRegion == null) return null;
        
        String target = preferredRegion.toLowerCase();
        for (JsonNode item : arrayNode) {
            String region = item.has("region") ? item.get("region").asText().toLowerCase()
                    : item.has("langue") ? item.get("langue").asText().toLowerCase()
                    : "wor";
            String text = item.has("text") ? item.get("text").asText() : null;
            
            if (isInvalidText(text)) continue;
            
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
        if (arrayNode == null || !arrayNode.isArray()) return null;

        String firstValid = null;
        for (String pref : preferredRegions) {
            if (pref == null || pref.isEmpty()) continue;
            String target = pref.toLowerCase(Locale.ROOT);
            for (JsonNode item : arrayNode) {
                String region = item.has("region") ? item.get("region").asText().toLowerCase(Locale.ROOT)
                        : item.has("langue") ? item.get("langue").asText().toLowerCase(Locale.ROOT)
                        : "wor";
                String text = item.has("text") ? item.get("text").asText() : null;
                if (isInvalidText(text)) continue;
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
        if (arrayNode == null || !arrayNode.isArray()) return null;

        String firstValid = null;
        for (String pref : preferredRegions) {
            if (pref == null || pref.isEmpty()) continue;
            String target = pref.toLowerCase(Locale.ROOT);
            for (JsonNode item : arrayNode) {
                String region = item.has("region") ? item.get("region").asText().toLowerCase(Locale.ROOT) : "wor";
                String date = item.has("date") ? item.get("date").asText()
                        : item.has("text") ? item.get("text").asText()
                        : null;
                if (isInvalidText(date)) continue;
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
}

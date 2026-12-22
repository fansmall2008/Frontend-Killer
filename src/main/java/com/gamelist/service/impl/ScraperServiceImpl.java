package com.gamelist.service.impl;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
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
import com.gamelist.service.GameManifestService;
import com.gamelist.service.GameService;
import com.gamelist.service.PlatformService;
import com.gamelist.service.ScraperService;
import com.gamelist.service.ScraperSettingsService;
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

    /**
     * 以 gameid 主键拉完整 jeu 节点（同系统，无 crc/romnom 参与），供 fuzzy 兜底回提元数据使用。
     */
    private JsonNode callJeuInfosById(String gameId, Integer systemId) {
        String baseUrl = scraperConfig.getBaseUrl();
        okhttp3.HttpUrl.Builder ub = okhttp3.HttpUrl.parse(baseUrl + "/api2/jeuInfos.php").newBuilder();
        ub.addQueryParameter("devid", scraperConfig.getDevPseudo());
        ub.addQueryParameter("devpassword", scraperConfig.getDevPassword());
        ub.addQueryParameter("softname", "FrontendKiller");
        ub.addQueryParameter("output", "json");
        Map<String, String> settings = scraperSettingsService.getSettings();
        if (settings.containsKey("username") && !settings.get("username").isEmpty()) {
            ub.addQueryParameter("ssid", settings.get("username"));
        }
        if (settings.containsKey("password") && !settings.get("password").isEmpty()) {
            ub.addQueryParameter("sspassword", settings.get("password"));
        }
        ub.addQueryParameter("systemeid", systemId.toString());
        ub.addQueryParameter("gameid", gameId);
        String url = ub.build().toString();
        logger.debug("SS fuzzy jeuInfos-by-gameid URL: {}", url);
        try {
            String response = executeRequest(url);
            if (response == null || response.isEmpty()) return null;
            JsonNode root = objectMapper.readTree(response);
            JsonNode jeu = root.path("response").path("jeu");
            return jeu.isMissingNode() || jeu.isNull() ? null : jeu;
        } catch (Exception e) {
            logger.warn("SS fuzzy jeuInfos-by-gameid 异常: {}", e.getMessage());
            return null;
        }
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
     * 任何环节失败都返回 success=false，不会修改本地数据。
     */
    @Override
    public Map<String, Object> applySsCandidate(Long gameId, String ssGameId) {
        Map<String, Object> out = new HashMap<>();
        try {
            if (gameId == null || ssGameId == null || ssGameId.isEmpty()) {
                out.put("success", false);
                out.put("message", "gameId / ssGameId 不能为空");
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
            JsonNode jeu = callJeuInfosById(ssGameId, systemId);
            if (jeu == null) {
                out.put("success", false);
                out.put("message", "jeuInfos.php 未返回该游戏元数据 (gameid=" + ssGameId + ")");
                return out;
            }

            // 构造一个最小 ScraperRequest（单条手动刮削），保留区域/语种使用默认
            ScraperRequest req = new ScraperRequest();
            req.setType("single");
            req.setPlatformId(platformId);
            req.setGameIds(java.util.Collections.singletonList(gameId));
            String lang = "en";
            try {
                Map<String, String> settings = scraperSettingsService.getSettings();
                if (settings.containsKey("language") && !settings.get("language").isEmpty()) {
                    lang = settings.get("language");
                }
            } catch (Exception ignore) {}
            req.setLanguage(lang);
            req.setRegion("wor");
            req.setPreserveLocalData(false);

            Map<String, Object> searchResult = new HashMap<>();
            searchResult.put("found", true);
            searchResult.put("game", jeu);
            // 不置 fuzzyHit，下面会手动写 matched=true
            updateGameRecord(game, searchResult, req);
            // 强制确认匹配
            game.setMatched(true);
            gameService.updateGame(game);

            out.put("success", true);
            out.put("message", "已应用 SS 候选 gameid=" + ssGameId);
            out.put("ssGameId", game.getSsGameId());
            out.put("name", game.getName());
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

                    // releasedate：只补空
                    if ((game.getReleasedate() == null || game.getReleasedate().isEmpty())
                            && jeu.has("dates") && jeu.get("dates").isArray()) {
                        String releaseDate = extractDateFromRegionArray(jeu.get("dates"), "wor");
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
            
            // 获取用户选择的语种，默认为WOR
            String preferredLang = getLanguageMapping(request.getLanguage());
            logger.info("preferredLang: {}", preferredLang);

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
            
            // 游戏名称 - 从 noms 数组中提取，优先使用用户选择的语种
            boolean translatedNameWritten = false;
            if (fields.contains("name") && jeu.has("noms") && jeu.get("noms").isArray()) {
                // 优先使用用户选择的语种
                String gameName = extractTextFromRegionArray(jeu.get("noms"), preferredLang);
                // 如果用户选择的语种没有，使用WOR
                if (gameName == null || gameName.isEmpty()) {
                    gameName = extractTextFromRegionArray(jeu.get("noms"), "wor");
                }
                if (gameName != null && !gameName.isEmpty()) {
                    if (!protect || isBlank(game.getName())) {
                        game.setName(gameName);
                    }
                }
                
                // 尝试获取中文翻译名称作为备用
                if (fields.contains("translatedName") && !"zh".equals(preferredLang)) {
                    String translatedName = extractTextFromRegionArray(jeu.get("noms"), "zh");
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
                
                // 尝试获取中文翻译简介作为备用
                if (fields.contains("translatedDesc") && !"zh".equals(preferredLang)) {
                    String translatedDesc = extractTextFromRegionArray(jeu.get("synopsis"), "zh");
                    if (translatedDesc != null && !translatedDesc.isEmpty() && !translatedDesc.equals(desc)) {
                        if (!protect || isBlank(game.getTranslatedDesc())) {
                            game.setTranslatedDesc(translatedDesc);
                        }
                        translatedDescWritten = true;
                    }
                }
            }
            
            // 发行日期 - 从 dates 数组中提取（使用WOR区域）
            if (fields.contains("releasedate") && jeu.has("dates") && jeu.get("dates").isArray()) {
                String releaseDate = extractDateFromRegionArray(jeu.get("dates"), "wor");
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
     * 将语种代码映射到ScreenScraper使用的区域代码
     */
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
            case "tw" -> "zh"; // 繁体中文使用zh区域
            case "ru" -> "ru";
            case "nl" -> "nl";
            case "pl" -> "pl";
            case "se", "sv" -> "sv";
            default -> "wor";
        };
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
     * 从日期数组中提取指定区域的日期
     */
    private String extractDateFromRegionArray(JsonNode arrayNode, String preferredRegion) {
        if (arrayNode == null || !arrayNode.isArray()) return null;
        
        String fallback = null;
        
        for (JsonNode item : arrayNode) {
            String region = item.has("region") ? item.get("region").asText().toLowerCase() : "wor";
            // SS 的 dates 用 text 键存日期（如 {"region":"wor","text":"1992"}），date 键兼容旧格式
            String date = item.has("date") ? item.get("date").asText()
                    : item.has("text") ? item.get("text").asText()
                    : null;
            
            if (isInvalidText(date)) continue;
            
            if (region.equals(preferredRegion.toLowerCase())) {
                return date.trim();
            }
            
            if (fallback == null) {
                fallback = date;
            }
        }
        
        return fallback != null ? fallback.trim() : null;
    }
}

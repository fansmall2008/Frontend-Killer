package com.gamelist.service.media;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gamelist.mapper.FieldTranslationMapper;
import com.gamelist.mapper.MediaJobItemMapper;
import com.gamelist.mapper.MediaJobMapper;
import com.gamelist.model.FieldTranslation;
import com.gamelist.model.Game;
import com.gamelist.model.GameIdentity;
import com.gamelist.model.MediaJobItem;
import com.gamelist.model.MediaJobParams;
import com.gamelist.service.GameIdentityService;
import com.gamelist.service.GameService;
import com.gamelist.util.PathResolver;

/**
 * 媒体任务项执行器：处理单个 media_job_item（一个游戏）。
 *
 * <p>流程：resolve 清单 → 写文字信息（applyGameInfo，复刻旧 updateGameRecord 语义）→
 * 媒体项串行下载（B1）→ 原子落盘由 Provider 负责 → GameMediaLinker 关联字段。
 *
 * <ul>
 *   <li>B4 重试：item.failedUrls 非空时直接复用失败 URL 列表，不重新查清单；</li>
 *   <li>B3 停止：在每个媒体项边界检查 {@link JobControl#isStopRequested()}，未做的入 failed_urls；</li>
 *   <li>限额/致命/404 过多：{@link JobControl#requestForcedStop} 通知调度器停止任务；</li>
 *   <li>R2 覆盖语义：由 Provider.fetch 实现（不覆盖时已存在直接关联）。</li>
 * </ul>
 */
@Component
public class MediaJobExecutor {

    private static final Logger logger = LoggerFactory.getLogger(MediaJobExecutor.class);

    /** 所有可被用户选择更新的信息字段集合（与旧 ScraperServiceImpl.ALL_INFO_FIELDS 一致） */
    private static final Set<String> ALL_INFO_FIELDS = Set.of(
            "name", "desc", "translatedName", "translatedDesc",
            "developer", "publisher", "genre", "players", "rating", "releasedate");

    private final MediaJobItemMapper itemMapper;
    private final MediaJobMapper jobMapper;
    private final GameService gameService;
    private final GameIdentityService gameIdentityService;
    private final GameMediaLinker gameMediaLinker;
    private final MediaSourceProviderRegistry registry;
    private final FieldTranslationMapper fieldTranslationMapper;
    private final MediaAssetService mediaAssetService;
    private final ObjectMapper objectMapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public MediaJobExecutor(MediaJobItemMapper itemMapper,
                            MediaJobMapper jobMapper,
                            GameService gameService,
                            GameIdentityService gameIdentityService,
                            GameMediaLinker gameMediaLinker,
                            MediaSourceProviderRegistry registry,
                            FieldTranslationMapper fieldTranslationMapper,
                            MediaAssetService mediaAssetService) {
        this.itemMapper = itemMapper;
        this.jobMapper = jobMapper;
        this.gameService = gameService;
        this.gameIdentityService = gameIdentityService;
        this.gameMediaLinker = gameMediaLinker;
        this.registry = registry;
        this.fieldTranslationMapper = fieldTranslationMapper;
        this.mediaAssetService = mediaAssetService;
    }

    // ==================== 入口 ====================

    /** 执行一个已认领（RUNNING）的 item，结束时必定写回终态 */
    public void executeItem(JobControl control, MediaJobItem item) {
        Long jobId = item.getJobId();
        MediaJobParams params = control.getParams();
        if (params == null) {
            finishAndCount(jobId, item, MediaJobItem.STATUS_FAILED, null, "任务参数缺失");
            return;
        }
        MediaSourceProvider provider = registry.get(params.getSource());
        if (provider == null) {
            finishAndCount(jobId, item, MediaJobItem.STATUS_FAILED, null, "未知数据源: " + params.getSource());
            return;
        }
        Game game = gameService.getGameById(item.getGameId());
        if (game == null) {
            finishAndCount(jobId, item, MediaJobItem.STATUS_FAILED, null, "游戏不存在: id=" + item.getGameId());
            return;
        }

        boolean overwrite = Boolean.TRUE.equals(params.getOverwrite());
        List<MediaItem> mediaItems = null;
        GameIdentity identity = null;

        // ---- B4 重试：failed_urls 复用，不重新查清单 ----
        if (!isBlank(item.getFailedUrls())) {
            mediaItems = parseFailedUrls(item.getFailedUrls());
            if (mediaItems != null) {
                logger.info("媒体项重试（复用失败 URL）: jobId={}, gameId={}, count={}",
                        jobId, game.getId(), mediaItems.size());
            }
        }

        if (mediaItems == null) {
            // ---- 正常路径：resolve 清单 ----
            if (control.isAborted() || control.isStopRequested()) {
                finishAndCount(jobId, item, MediaJobItem.STATUS_STOPPED, null, null);
                return;
            }
            try {
                identity = gameIdentityService.resolveOrCreate(game);
            } catch (Exception e) {
                logger.warn("解析游戏身份失败(忽略): gameId={}, err={}", game.getId(), e.getMessage());
            }
            ResolveOptions opts = new ResolveOptions(
                    params.getMediaTypes(),
                    Boolean.TRUE.equals(params.getScrapeAllMedia()),
                    params.getRegion(),
                    params.getLanguage());
            ResolveResult rr;
            try {
                rr = provider.resolve(game, identity, opts);
            } catch (Exception e) {
                logger.error("resolve 异常: jobId={}, gameId={}, err={}", jobId, game.getId(), e.getMessage(), e);
                finishAndCount(jobId, item, MediaJobItem.STATUS_FAILED, null, truncate("解析清单异常: " + e.getMessage(), 500));
                return;
            }
            if (rr == null) {
                finishAndCount(jobId, item, MediaJobItem.STATUS_FAILED, null, "解析清单返回空");
                return;
            }
            if (rr.isRateLimited() || rr.isFatal()) {
                String msg = rr.getMessage() != null ? rr.getMessage() : "数据源受限";
                control.requestForcedStop(msg, rr.getStatusCode());
                finishAndCount(jobId, item, MediaJobItem.STATUS_STOPPED, null, truncate(msg, 500));
                return;
            }
            if (rr.isNotFound()) {
                String msg = rr.getMessage() != null ? rr.getMessage() : "未找到游戏";
                finishAndCount(jobId, item, MediaJobItem.STATUS_FAILED, null, truncate(msg, 500));
                control.noteNotFoundAndShouldStop();
                return;
            }
            if (rr.isSkipped()) {
                finishAndCount(jobId, item, MediaJobItem.STATUS_SKIPPED, null, truncate(rr.getMessage(), 500));
                return;
            }
            if (!rr.isFound()) {
                String msg = rr.getMessage() != null ? rr.getMessage() : "解析清单失败";
                finishAndCount(jobId, item, MediaJobItem.STATUS_FAILED, null, truncate(msg, 500));
                return;
            }

            // ---- 写文字信息（scrapeInfo 默认 true） ----
            boolean scrapeInfo = params.getScrapeInfo() == null || Boolean.TRUE.equals(params.getScrapeInfo());
            if (scrapeInfo) {
                try {
                    applyGameInfo(game, rr, params, provider);
                } catch (Exception e) {
                    logger.error("写入游戏信息失败: jobId={}, gameId={}, err={}", jobId, game.getId(), e.getMessage(), e);
                }
            }

            // ---- 挂源侧 ID 到游戏身份 ----
            if (identity != null && identity.getId() != null && rr.getInfo() != null
                    && !isBlank(rr.getInfo().getSourceGameId())) {
                try {
                    gameIdentityService.attachSourceId(identity.getId(), provider.sourceId(),
                            rr.getInfo().getSourceGameId(), rr.getSourceSystemId());
                } catch (Exception e) {
                    logger.debug("挂接源侧 ID 失败(忽略): gameId={}, err={}", game.getId(), e.getMessage());
                }
            }

            mediaItems = rr.getItems();
            if (mediaItems == null || mediaItems.isEmpty()) {
                finishAndCount(jobId, item, MediaJobItem.STATUS_DONE, null, null);
                return;
            }
        }

        // ---- 媒体项串行下载（B1） ----
        // 重试路径（failed_urls 复用）未解析过身份：补查一次，用于 media_asset 登记
        if (identity == null) {
            try {
                identity = gameIdentityService.resolveOrCreate(game);
            } catch (Exception e) {
                logger.warn("解析游戏身份失败(忽略): gameId={}, err={}", game.getId(), e.getMessage());
            }
        }
        int okCount = 0;
        int failedCount = 0;
        List<FailedUrl> failedList = new ArrayList<>();
        for (int i = 0; i < mediaItems.size(); i++) {
            MediaItem mi = mediaItems.get(i);
            // 停止/强制停止：等当前文件完成后在文件边界退出（B3）
            if (control.isAborted() || control.isStopRequested()) {
                for (int j = i; j < mediaItems.size(); j++) {
                    failedList.add(FailedUrl.from(mediaItems.get(j)));
                }
                String stopMsg = control.isAborted() ? null : "任务已停止";
                finishAndCount(jobId, item, MediaJobItem.STATUS_STOPPED, toJson(failedList), stopMsg);
                return;
            }

            Path target = Paths.get(PathResolver.MEDIA_BASE).resolve(mi.getRelativePath());
            FetchOutcome fo;
            try {
                fo = provider.fetch(mi, target, overwrite);
            } catch (Exception e) {
                logger.warn("媒体下载异常: jobId={}, gameId={}, type={}, err={}",
                        jobId, game.getId(), mi.getMediaType(), e.getMessage());
                fo = FetchOutcome.failed("下载异常: " + e.getMessage());
            }
            if (fo == null) {
                fo = FetchOutcome.failed("下载返回空");
            }

            if (fo.isRateLimited() || fo.isFatal()) {
                String msg = fo.getMessage() != null ? fo.getMessage() : "数据源受限";
                control.requestForcedStop(msg, fo.getStatusCode());
                for (int j = i; j < mediaItems.size(); j++) {
                    failedList.add(FailedUrl.from(mediaItems.get(j)));
                }
                finishAndCount(jobId, item, MediaJobItem.STATUS_STOPPED, toJson(failedList), truncate(msg, 500));
                return;
            }

            if (fo.isSuccess() || fo.isSkipped()) {
                Path resolved = fo.getResolvedPath() != null ? fo.getResolvedPath() : target;
                String dbPath = PathResolver.normalizeForDb(resolved);
                try {
                    gameMediaLinker.link(game, mi.getMediaType(), dbPath);
                } catch (Exception e) {
                    logger.warn("媒体字段关联失败: jobId={}, gameId={}, type={}, err={}",
                            jobId, game.getId(), mi.getMediaType(), e.getMessage());
                }
                try {
                    mediaAssetService.indexFile(provider.sourceId(),
                            identity != null ? identity.getId() : null,
                            mi.getMediaType(), mi.getRegion(), dbPath);
                } catch (Exception e) {
                    logger.warn("媒体资产登记失败: jobId={}, gameId={}, type={}, err={}",
                            jobId, game.getId(), mi.getMediaType(), e.getMessage());
                }
                okCount++;
                continue;
            }

            // 普通失败 / 404
            failedCount++;
            failedList.add(FailedUrl.from(mi));
            if (fo.isNotFound() && control.noteNotFoundAndShouldStop()) {
                for (int j = i + 1; j < mediaItems.size(); j++) {
                    failedList.add(FailedUrl.from(mediaItems.get(j)));
                }
                finishAndCount(jobId, item, MediaJobItem.STATUS_STOPPED, toJson(failedList),
                        truncate("10秒内出现100次404错误，已停止任务", 500));
                return;
            }
        }

        // ---- 收尾：DONE / PARTIAL / FAILED ----
        String failedJson = failedList.isEmpty() ? null : toJson(failedList);
        if (failedCount == 0) {
            finishAndCount(jobId, item, MediaJobItem.STATUS_DONE, null, null);
        } else if (okCount > 0) {
            finishAndCount(jobId, item, MediaJobItem.STATUS_PARTIAL, failedJson,
                    truncate(failedCount + " 个媒体下载失败", 500));
        } else {
            finishAndCount(jobId, item, MediaJobItem.STATUS_FAILED, failedJson,
                    truncate("全部媒体下载失败（" + failedCount + " 个）", 500));
        }
    }

    // ==================== 文字信息写入（复刻旧 updateGameRecord 语义） ====================

    private void applyGameInfo(Game game, ResolveResult rr, MediaJobParams params, MediaSourceProvider provider) {
        ScrapedGameInfo info = rr.getInfo();
        if (info == null) {
            return;
        }
        List<String> fieldList = params.getFieldsToUpdate();
        Set<String> fields = (fieldList == null || fieldList.isEmpty()) ? ALL_INFO_FIELDS : new HashSet<>(fieldList);
        boolean protect = Boolean.TRUE.equals(params.getPreserveLocalData());
        String preferredLang = getLanguageMapping(params.getLanguage());

        // 源侧游戏 ID / 序列号
        if (!isBlank(info.getSourceGameId())) {
            game.setGameId(info.getSourceGameId());
            Long longId = info.sourceGameIdLong();
            if (longId != null) {
                game.setSsGameId(longId);
            }
        }
        if (!isBlank(info.getDiscSerial()) && (!protect || isBlank(game.getDiscSerial()))) {
            game.setDiscSerial(info.getDiscSerial());
        }

        // 名称（译名嵌套在 name 字段块内，与旧逻辑一致）
        boolean translatedNameWritten = false;
        if (fields.contains("name") && !isBlank(info.getName())) {
            if (!protect || isBlank(game.getName())) {
                game.setName(info.getName());
            }
            if (fields.contains("translatedName") && !"zh".equals(preferredLang)
                    && !isBlank(info.getTranslatedName()) && !info.getTranslatedName().equals(info.getName())) {
                if (!protect || isBlank(game.getTranslatedName())) {
                    game.setTranslatedName(info.getTranslatedName());
                }
                translatedNameWritten = true;
            }
        }

        // 发行商 / 开发商 / 玩家数
        if (fields.contains("publisher") && info.getPublisher() != null && (!protect || isBlank(game.getPublisher()))) {
            game.setPublisher(info.getPublisher());
        }
        if (fields.contains("developer") && info.getDeveloper() != null && (!protect || isBlank(game.getDeveloper()))) {
            game.setDeveloper(info.getDeveloper());
        }
        if (fields.contains("players") && info.getPlayers() != null && (!protect || isBlank(game.getPlayers()))) {
            game.setPlayers(info.getPlayers());
        }

        // 评分
        if (fields.contains("rating") && info.getRating() != null && (!protect || game.getRating() == null)) {
            game.setRating(info.getRating());
        }

        // 类型
        if (fields.contains("genre") && info.getGenre() != null && (!protect || isBlank(game.getGenre()))) {
            game.setGenre(info.getGenre());
            game.setGenreid(info.getGenreid() != null ? info.getGenreid() : "");
        }

        // 简介（译简介嵌套在 desc 字段块内）
        boolean translatedDescWritten = false;
        if (fields.contains("desc") && !isBlank(info.getDesc())) {
            if (!protect || isBlank(game.getDesc())) {
                game.setDesc(info.getDesc());
            }
            if (fields.contains("translatedDesc") && !"zh".equals(preferredLang)
                    && !isBlank(info.getTranslatedDesc()) && !info.getTranslatedDesc().equals(info.getDesc())) {
                if (!protect || isBlank(game.getTranslatedDesc())) {
                    game.setTranslatedDesc(info.getTranslatedDesc());
                }
                translatedDescWritten = true;
            }
        }

        // 发行日期（保留本地数据时：本地只有年份 ≤4 字符才允许覆盖为完整日期）
        if (fields.contains("releasedate") && !isBlank(info.getReleasedate())) {
            if (!protect || isBlank(game.getReleasedate()) || game.getReleasedate().length() <= 4) {
                game.setReleasedate(info.getReleasedate());
            }
        }

        // 标记已刮削 / 数据来源 / 平台全量权威匹配
        game.setScraped(true);
        game.setSource(provider.displayName());
        if ("platform".equals(params.getType()) && !rr.isFuzzyHit()) {
            game.setMatched(true);
        }

        // manifest 缓存与父 rom 投影结果（正常存储成功时复刻旧行为：覆盖 parentRom）
        boolean hasSsId = info.sourceGameIdLong() != null || game.getSsGameId() != null;
        if (hasSsId && (rr.isManifestStored() || info.getParentRom() != null)) {
            game.setParentRom(info.getParentRom());
            game.setCached(rr.isManifestStored());
        }

        gameService.updateGame(game);

        // 刮削免费得到的中文名称/简介写入通用译文表（lang=zh）
        if (game.getId() != null) {
            try {
                if (translatedNameWritten && !isBlank(game.getTranslatedName())) {
                    fieldTranslationMapper.upsert(new FieldTranslation(
                            "game", game.getId(), "name", "zh", game.getTranslatedName()));
                }
                if (translatedDescWritten && !isBlank(game.getTranslatedDesc())) {
                    fieldTranslationMapper.upsert(new FieldTranslation(
                            "game", game.getId(), "desc", "zh", game.getTranslatedDesc()));
                }
            } catch (Exception e) {
                logger.warn("写入译文表失败(忽略): gameId={}, err={}", game.getId(), e.getMessage());
            }
        }

        // 未匹配 → 已匹配：local 目录媒体迁移到 {sys}/{ssGameId}/
        if (game.getSsGameId() != null) {
            Integer sysId = parseInteger(rr.getSourceSystemId());
            if (sysId != null && sysId > 0) {
                try {
                    gameMediaLinker.migrateLocalToMatchedDir(game, sysId, game.getSsGameId());
                } catch (Exception e) {
                    logger.warn("local→匹配目录迁移失败(忽略): gameId={}, err={}", game.getId(), e.getMessage());
                }
            }
        }
    }

    /** 语种代码 → ScreenScraper 区域代码（与旧 getLanguageMapping 一致） */
    private static String getLanguageMapping(String language) {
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

    // ==================== 内部工具 ====================

    private void finishAndCount(Long jobId, MediaJobItem item, String status, String failedUrls, String errorMessage) {
        try {
            itemMapper.finishItem(item.getId(), status, failedUrls, errorMessage);
            if (MediaJobItem.STATUS_DONE.equals(status) || MediaJobItem.STATUS_SKIPPED.equals(status)) {
                jobMapper.incrementDone(jobId);
            } else if (MediaJobItem.STATUS_PARTIAL.equals(status) || MediaJobItem.STATUS_FAILED.equals(status)) {
                jobMapper.incrementFailed(jobId);
            }
        } catch (Exception e) {
            logger.error("写回任务项终态失败: itemId={}, status={}, err={}", item.getId(), status, e.getMessage());
        }
    }

    private List<MediaItem> parseFailedUrls(String json) {
        try {
            FailedUrl[] arr = objectMapper.readValue(json, FailedUrl[].class);
            if (arr == null || arr.length == 0) {
                return null;
            }
            List<MediaItem> list = new ArrayList<>(arr.length);
            for (FailedUrl f : arr) {
                if (f == null || isBlank(f.getUrl()) || isBlank(f.getRelativePath())) {
                    return null;
                }
                list.add(f.toMediaItem());
            }
            return list;
        } catch (Exception e) {
            logger.warn("failed_urls 解析失败，回退正常查询: {}", e.getMessage());
            return null;
        }
    }

    private String toJson(List<FailedUrl> list) {
        if (list == null || list.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(list);
        } catch (Exception e) {
            logger.warn("failed_urls 序列化失败: {}", e.getMessage());
            return null;
        }
    }

    private static String truncate(String s, int maxLen) {
        if (s == null) {
            return null;
        }
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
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
}

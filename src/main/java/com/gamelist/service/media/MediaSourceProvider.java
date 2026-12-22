package com.gamelist.service.media;

import java.nio.file.Path;

import com.gamelist.model.Game;
import com.gamelist.model.GameIdentity;

/**
 * 媒体数据源 SPI（设计文档 §4）。
 *
 * <p>平台/渲染/认证/并发/限额码语义全部收在实现内部（黑盒），调度器只依赖本接口：
 * <ul>
 *   <li>{@link #resolve}：查清单（游戏信息 + 媒体 URL 列表），不下载；</li>
 *   <li>{@link #fetch}：下载单个媒体到目标路径（原子落盘，R2 覆盖语义）。</li>
 * </ul>
 * 无该源时仅返回不可用，不阻塞其它源。
 */
public interface MediaSourceProvider {

    /** 源唯一标识，如 "ss" / "libretro" */
    String sourceId();

    /** 展示名（写入 game.source） */
    default String displayName() {
        return sourceId();
    }

    /** 当前是否可用（凭证/配置是否齐备） */
    boolean isAvailable();

    /**
     * 声明当前并发上限（如 SS = 最近 ssuser 响应的 maxthreads）。
     * 返回 <= 0 表示当前不可开始（调度器拒绝启动任务，提交入口据此 400 拒绝）。
     */
    int declareConcurrency();

    /**
     * 解析一个游戏的清单（游戏信息 + 待下载媒体项列表）。
     * 不下载文件；已缓存的清单/manifest 应优先复用。
     */
    ResolveResult resolve(Game game, GameIdentity identity, ResolveOptions opts);

    /**
     * 下载单个媒体到目标路径。
     *
     * @param item        resolve 返回的媒体项（重试时为 failed_urls 中恢复的项）
     * @param targetPath  目标文件路径（如 ./data/scraper/games/{sys}/{id}/{type}.{ext}）
     * @param overwrite   true=覆盖重下（并清理同类型旧扩展名文件）；false=已存在直接跳过（R2）
     */
    FetchOutcome fetch(MediaItem item, Path targetPath, boolean overwrite);
}

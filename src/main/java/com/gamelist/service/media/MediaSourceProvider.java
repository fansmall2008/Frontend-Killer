package com.gamelist.service.media;

import java.nio.file.Path;

import com.gamelist.model.Game;
import com.gamelist.model.GameIdentity;

/**
 * 媒体数据源 SPI v2（多源刮削 P3，设计文档 §3）。
 *
 * <p>固定一条刮削链路（执行器通用、不含任何源词汇），每个数据源只提供自己那几块积木：
 * <ul>
 *   <li>{@link #descriptor()}：源描述（凭据字段 / 选项 schema / 并发设置 / 能力声明）；</li>
 *   <li>配额：{@link #isAvailable} / {@link #declareConcurrency} / {@link #quotaSnapshot} / {@link #checkQuota}；</li>
 *   <li>动作插槽：{@link #identify} → {@link #fetchInfo} → {@link #listMedia} → {@link #fetch}；</li>
 *   <li>钩子：{@link #afterInfoApplied}（默认空，源专属写回）。</li>
 * </ul>
 *
 * <p>Provider 为单实例 Bean，禁止持有 item 级状态，一律走 {@link ScrapeContext}。
 */
public interface MediaSourceProvider {

    /** 源唯一标识，如 "ss" / "tgdb" */
    String sourceId();

    /** 展示名（写入 game.source） */
    default String displayName() {
        return sourceId();
    }

    /** 源描述：同时驱动弹窗选项/凭据表单渲染与能力声明 */
    SourceDescriptor descriptor();

    /** 该账号是否可用（凭据齐全且启用） */
    boolean isAvailable(SourceAccount account);

    /**
     * 声明该账号的并发上限（SS = 服务端 maxThreads；TGDB = 账号配置 1–10）。
     * 返回 <= 0 表示当前不可开始（调度器拒绝启动任务，提交入口据此 400 拒绝）。
     */
    int declareConcurrency(SourceAccount account);

    /** 读当前缓存快照（不发起网络请求） */
    QuotaSnapshot quotaSnapshot(SourceAccount account);

    /**
     * 主动刷新配额/校验凭据（不扣业务额度的轻量调用，如 SS ssuserInfos / TGDB API/Limit）。
     * 校验失败抛 {@link IllegalStateException}（消息可直接展示给用户）。
     */
    QuotaSnapshot checkQuota(SourceAccount account);

    // ==================== 动作插槽 ① ② ③ ⑤ ====================

    /**
     * ① 识别：定位源游戏并填充 ctx.sourceGameId / ctx.sourceSystemId / ctx.payload。
     * 不返回文字信息与媒体清单；失败语义见 {@link ResolveResult}。
     */
    ResolveResult identify(ScrapeContext ctx, Game game, GameIdentity identity);

    /** ② 取文字信息：返回 found(info) 由执行器通用写回；允许从 ctx.payload 本地提取（0 额外请求） */
    ResolveResult fetchInfo(ScrapeContext ctx, Game game);

    /** ③ 取媒体清单：返回 found(items)，relativePath 由源生成（源优先目录） */
    ResolveResult listMedia(ScrapeContext ctx, Game game);

    /**
     * ⑤ 下载单个媒体到目标路径（原子落盘；R2 覆盖语义由源实现）。
     *
     * @param ctx          item 级上下文（含账号与源选项）
     * @param item         清单返回的媒体项（重试时为 failed_urls 恢复的项）
     * @param targetPath   目标文件路径
     * @param overwrite    true=覆盖重下（并清理同类型旧扩展名）；false=已存在直接跳过（R2）
     */
    FetchOutcome fetch(ScrapeContext ctx, MediaItem item, Path targetPath, boolean overwrite);

    /** ④ 之后源专属钩子（默认空；如 SS 写回 ssGameId/discSerial/manifest、local→匹配目录迁移） */
    default void afterInfoApplied(ScrapeContext ctx, Game game) {
    }
}

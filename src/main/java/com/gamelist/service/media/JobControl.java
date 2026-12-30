package com.gamelist.service.media;

import com.gamelist.model.MediaJobParams;

/**
 * 任务级控制接口：调度器暴露给 Executor 的停止/强制停止/404 节流检查点。
 *
 * <p>语义（设计文档 §5.2）：
 * <ul>
 *   <li>{@link #isStopRequested()}：用户停止/暂停（等当前文件完成，文件边界检查）；</li>
 *   <li>{@link #isAborted()}：强制停止（限额/404 过多/删除），同样在文件边界检查；</li>
 *   <li>{@link #requestForcedStop}：命中限额码或 404 过多时，由 Executor 上报调度器停止整个任务；</li>
 *   <li>{@link #noteNotFoundAndShouldStop}：404 计数（10 秒内 100 次 → 强制停止）。</li>
 * </ul>
 */
public interface JobControl {

    /** 是否已请求停止（等当前文件完成后在边界退出） */
    boolean isStopRequested();

    /** 是否已强制停止（限额/致命错误/404 过多/删除） */
    boolean isAborted();

    /** 上报强制停止（原因 + 状态码），调度器据此把任务置 STOPPED 并记录原因 */
    void requestForcedStop(String reason, Integer statusCode);

    /** 记录一次 404；达到阈值（10 秒 100 次）时触发强制停止并返回 true */
    boolean noteNotFoundAndShouldStop();

    /** 当前任务参数快照 */
    MediaJobParams getParams();

    /** 本次任务绑定的数据源账号（含明文凭据，仅服务端内部使用） */
    SourceAccount getAccount();
}

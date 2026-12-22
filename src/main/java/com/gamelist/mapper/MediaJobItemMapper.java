package com.gamelist.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.gamelist.model.MediaJobItem;
import com.gamelist.model.MediaJobItemStatusCount;

/**
 * 媒体任务内的游戏级项 media_job_item 持久层（刮削重写 P2）。
 */
@Mapper
public interface MediaJobItemMapper {

    int insertItem(MediaJobItem item);

    int insertItemsBatch(@Param("items") List<MediaJobItem> items);

    MediaJobItem selectItemById(@Param("id") Long id);

    /** 任务详情用：按 order_index 排序，联表带出 gameName */
    List<MediaJobItem> selectItemsByJobId(@Param("jobId") Long jobId);

    /** 取下一个待处理 item（分配前用） */
    MediaJobItem selectNextPendingItem(@Param("jobId") Long jobId);

    /** 乐观锁认领：PENDING → RUNNING（返回 0 表示已被其它线程认领） */
    int claimItem(@Param("id") Long id);

    /** item 终结：写终态 + 失败 URL（B4）+ 错误信息 */
    int finishItem(@Param("id") Long id, @Param("status") String status,
            @Param("failedUrls") String failedUrls, @Param("errorMessage") String errorMessage);

    /** 按 (jobId, status) 聚合计数 */
    List<MediaJobItemStatusCount> selectStatusCountsByJobId(@Param("jobId") Long jobId);

    List<MediaJobItemStatusCount> selectStatusCountsByJobIds(@Param("jobIds") List<Long> jobIds);

    /** 恢复（从停止区拖回/恢复）：未终结项重置 PENDING */
    int resetItemsForResume(@Param("jobId") Long jobId);

    /** 重启恢复（B2）：残留 RUNNING item 置 STOPPED */
    int recoverRunningToStopped();

    /** 去重（A3）：给定游戏中已有 PENDING/RUNNING 任务项的游戏 ID 列表 */
    List<Long> selectActiveGameIds(@Param("gameIds") List<Long> gameIds);

    int deleteByJobId(@Param("jobId") Long jobId);
}

package com.gamelist.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.gamelist.model.MediaJob;

/**
 * 统一媒体任务 media_job 持久层（刮削重写 P2）。
 */
@Mapper
public interface MediaJobMapper {

    int insertJob(MediaJob job);

    MediaJob selectJobById(@Param("id") Long id);

    /** 按区内排序取某状态的全部任务 */
    List<MediaJob> selectByStatus(@Param("status") String status);

    /** 按区内排序取某状态的第一条（待下载区队首） */
    MediaJob selectFirstByStatus(@Param("status") String status);

    /** 最近更新的处于 STOPPED 的任务（全局恢复 resume-all 用） */
    MediaJob selectLatestStopped();

    int countByStatus(@Param("status") String status);

    /** 状态迁移（fromStatus 不匹配则影响 0 行） */
    int updateStatusFrom(@Param("id") Long id, @Param("fromStatus") String fromStatus,
            @Param("toStatus") String toStatus, @Param("errorMessage") String errorMessage);

    /** 启动任务：置 RUNNING 并记录 started_at（清空 finished_at / error_message） */
    int markStarted(@Param("id") Long id);

    /** 结束任务：置终态并记录 finished_at */
    int markFinished(@Param("id") Long id, @Param("status") String status,
            @Param("errorMessage") String errorMessage);

    int incrementDone(@Param("id") Long id);

    int incrementFailed(@Param("id") Long id);

    /** job 结束时按 item 终态汇总 done_games / failed_games */
    int refreshProgressFromItems(@Param("id") Long id);

    int updateSortOrder(@Param("id") Long id, @Param("sortOrder") Integer sortOrder);

    /** 拖拽：同时改状态与区内排序 */
    int updateStatusAndSortOrder(@Param("id") Long id, @Param("status") String status,
            @Param("sortOrder") Integer sortOrder);

    Integer selectMaxSortOrder(@Param("status") String status);

    Integer selectMinSortOrder(@Param("status") String status);

    /** 重启恢复（B2）：残留 RUNNING 全部置 STOPPED */
    int recoverRunningToStopped(@Param("errorMessage") String errorMessage);

    int deleteJob(@Param("id") Long id);
}

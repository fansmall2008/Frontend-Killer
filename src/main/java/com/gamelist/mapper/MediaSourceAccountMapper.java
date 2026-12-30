package com.gamelist.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.gamelist.model.MediaSourceAccount;

/**
 * 数据源账号 media_source_account 持久层（多源刮削 P1）。
 */
@Mapper
public interface MediaSourceAccountMapper {

    int insertAccount(MediaSourceAccount account);

    int updateAccount(MediaSourceAccount account);

    int updateDefaultFlag(@Param("id") Long id, @Param("isDefault") boolean isDefault);

    int updateEnabledFlag(@Param("id") Long id, @Param("enabled") boolean enabled);

    /** 清掉某源全部默认标记 */
    int clearDefaultsBySource(@Param("source") String source);

    /** 清掉某源除指定账号外的默认标记 */
    int clearOtherDefaults(@Param("source") String source, @Param("excludeId") Long excludeId);

    int deleteAccount(@Param("id") Long id);

    MediaSourceAccount selectById(@Param("id") Long id);

    List<MediaSourceAccount> selectAll();

    List<MediaSourceAccount> selectBySource(@Param("source") String source);

    Integer maxSortOrder(@Param("source") String source);
}

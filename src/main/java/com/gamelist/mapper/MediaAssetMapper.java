package com.gamelist.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.gamelist.model.MediaAsset;

/**
 * 媒体资产索引 media_asset 持久层（刮削重写 P3）。
 */
@Mapper
public interface MediaAssetMapper {

    int insertAsset(MediaAsset asset);

    int updateAsset(MediaAsset asset);

    MediaAsset selectBySourceAndPath(@Param("source") String source, @Param("filePath") String filePath);

    List<MediaAsset> selectByIdentityAndSource(@Param("identityId") Long identityId, @Param("source") String source);

    int countBySource(@Param("source") String source);
}

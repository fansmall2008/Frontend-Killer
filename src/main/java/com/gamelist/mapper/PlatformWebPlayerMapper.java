package com.gamelist.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.gamelist.model.PlatformWebPlayer;

@Mapper
public interface PlatformWebPlayerMapper {
    PlatformWebPlayer selectByPlatformId(@Param("platformId") Long platformId);
    List<PlatformWebPlayer> selectAll();
    int upsert(PlatformWebPlayer config);
    int deleteByPlatformId(@Param("platformId") Long platformId);
}

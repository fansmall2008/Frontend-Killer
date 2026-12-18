package com.gamelist.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.gamelist.model.GameWebPlayer;

@Mapper
public interface GameWebPlayerMapper {
    GameWebPlayer selectByGameId(@Param("gameId") Long gameId);
    List<GameWebPlayer> selectAll();
    List<Long> selectGameIdsByPlatformId(@Param("platformId") Long platformId);
    int upsert(GameWebPlayer config);
    int deleteByGameId(@Param("gameId") Long gameId);
}

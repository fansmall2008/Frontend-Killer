package com.gamelist.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.gamelist.model.Game;

/**
 * Agent API 专用只读查询：分页游戏列表与库版本指纹统计。
 * 映射见 {@code resources/mappers/AgentMapper.xml}（复用 GameMapper.GameResultMap）。
 */
@Mapper
public interface AgentMapper {

    /** 分页查询游戏（platformId / search 可为空；按 LOWER(name), id 排序） */
    List<Game> selectGamesPage(@Param("platformId") Long platformId, @Param("search") String search,
            @Param("limit") int limit, @Param("offset") int offset);

    /** 计数（与 selectGamesPage 同条件） */
    long countGames(@Param("platformId") Long platformId, @Param("search") String search);

    long countAllPlatforms();

    long countAllGames();

    Long maxGameId();

    long countAllVariants();

    Long maxVariantId();
}

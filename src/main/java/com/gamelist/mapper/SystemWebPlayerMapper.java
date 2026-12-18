package com.gamelist.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.gamelist.model.SystemWebPlayer;

@Mapper
public interface SystemWebPlayerMapper {
    SystemWebPlayer selectBySystemKey(@Param("systemKey") String systemKey);
    List<SystemWebPlayer> selectAll();
    int upsert(SystemWebPlayer config);
    int deleteBySystemKey(@Param("systemKey") String systemKey);
}

package com.gamelist.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.gamelist.model.SsRomIndex;

/**
 * 本地 ROM 匹配索引（ss_rom_index）Mapper
 */
@Mapper
public interface SsRomIndexMapper {

    /** 批量写入（调用方负责先删后插） */
    int insertBatch(@Param("list") List<SsRomIndex> list);

    /** 按 SS 全局游戏ID 删除索引行 */
    int deleteBySsGameId(@Param("ssGameId") Long ssGameId);

    /** 清空整张索引表 */
    int deleteAll();

    /** 索引总行数 */
    int countAll();

    /** 某 SS 游戏的索引行数 */
    int countBySsGameId(@Param("ssGameId") Long ssGameId);

    /** 按系统 + 归一化 CRC32 查询 */
    List<SsRomIndex> selectBySystemAndCrc32(@Param("systemId") Integer systemId, @Param("crc32") String crc32);

    /** 按系统 + MD5（大写）查询 */
    List<SsRomIndex> selectBySystemAndMd5(@Param("systemId") Integer systemId, @Param("md5") String md5);

    /** 按系统 + SHA1（大写）查询 */
    List<SsRomIndex> selectBySystemAndSha1(@Param("systemId") Integer systemId, @Param("sha1") String sha1);

    /** 按 SS 游戏ID 查询（确认弹窗本地候选展示用） */
    List<SsRomIndex> selectBySsGameId(@Param("ssGameId") Long ssGameId);
}

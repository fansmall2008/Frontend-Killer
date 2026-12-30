package com.gamelist.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.gamelist.model.GameIdentity;
import com.gamelist.model.IdentityKey;
import com.gamelist.model.IdentitySourceId;

/**
 * 游戏身份层三表（game_identity / identity_key / identity_source_id）持久层。
 */
@Mapper
public interface GameIdentityMapper {

    // ==================== game_identity ====================

    int insertIdentity(GameIdentity identity);

    GameIdentity selectIdentityById(@Param("id") Long id);

    // ==================== identity_key ====================

    IdentityKey selectKey(@Param("keyType") String keyType, @Param("keyValue") String keyValue);

    List<IdentityKey> selectKeysByIdentityId(@Param("identityId") Long identityId);

    /** 按 key_value 后缀（如 ":stem"）查 stem 键（跨平台兜底匹配用） */
    List<IdentityKey> selectStemKeysBySuffix(@Param("suffix") String suffix);

    int insertKey(IdentityKey key);

    // ==================== identity_source_id ====================

    IdentitySourceId selectSourceIdByIdentityAndSource(@Param("identityId") Long identityId,
            @Param("source") String source, @Param("sourceGameId") String sourceGameId);

    List<IdentitySourceId> selectSourceIdsByIdentityId(@Param("identityId") Long identityId);

    int insertSourceId(IdentitySourceId sourceId);
}

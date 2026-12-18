package com.gamelist.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.gamelist.model.PlatformWebPlayerFolder;
import com.gamelist.model.PlatformWebPlayerFolderAssign;

@Mapper
public interface PlatformWebPlayerFolderMapper {
    List<PlatformWebPlayerFolder> selectAllFolders();

    PlatformWebPlayerFolder selectFolderById(@Param("id") Long id);

    int insertFolder(PlatformWebPlayerFolder folder);

    int updateFolder(PlatformWebPlayerFolder folder);

    int deleteFolder(@Param("id") Long id);

    /** 删除目录时把其子目录挂到新的上级目录（toParentId 可为空表示变为顶层） */
    int moveChildFolders(@Param("fromParentId") Long fromParentId, @Param("toParentId") Long toParentId);

    /** 删除目录时把归属该目录的平台迁移到新的目录 */
    int moveAssignments(@Param("fromFolderId") Long fromFolderId, @Param("toFolderId") Long toFolderId);

    int deleteAssignmentsByFolderId(@Param("folderId") Long folderId);

    List<PlatformWebPlayerFolderAssign> selectAllAssignments();

    int upsertAssignment(PlatformWebPlayerFolderAssign assignment);

    int deleteAssignmentByPlatformId(@Param("platformId") Long platformId);
}

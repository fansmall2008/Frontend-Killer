package com.gamelist.service;

import java.util.List;
import java.util.Map;

/**
 * 游戏模式平台目录服务：自定义多级目录（文件夹）的增删改查与平台归类。
 */
public interface GameModeFolderService {
    /** 全部目录（按 sortOrder, id 排序），每项含 id / name / parentId / sortOrder / platformCount */
    List<Map<String, Object>> listFolders();

    /** 新建目录（body: name, parentId 可为空, sortOrder 可选）；校验失败抛出 IllegalArgumentException */
    Map<String, Object> createFolder(Map<String, Object> body);

    /** 编辑目录（body: name / parentId / sortOrder 可选）；目录不存在返回 null */
    Map<String, Object> updateFolder(Long id, Map<String, Object> body);

    /** 删除目录：子目录与平台归属迁移到上一级目录（顶层目录则平台变为未归类）；目录不存在返回 false */
    boolean deleteFolder(Long id);

    /** 全部平台 → 目录归属（platformId -> folderId），只包含指向有效目录的记录 */
    Map<Long, Long> platformFolderMap();

    /** 查询单个平台所属目录 ID，未归类返回 null */
    Long folderIdOf(Long platformId);

    /**
     * 设置平台所属目录（body: folderId，null 表示未归类/移出目录）。
     * 平台不存在返回 null；参数校验失败抛出 IllegalArgumentException。
     */
    Map<String, Object> assignPlatformFolder(Long platformId, Map<String, Object> body);
}

package com.gamelist.service.impl;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.gamelist.mapper.PlatformMapper;
import com.gamelist.mapper.PlatformWebPlayerFolderMapper;
import com.gamelist.model.Platform;
import com.gamelist.model.PlatformWebPlayerFolder;
import com.gamelist.model.PlatformWebPlayerFolderAssign;
import com.gamelist.model.WebPlayerSystem;
import com.gamelist.service.GameModeFolderService;
import com.gamelist.service.WebPlayerCatalogService;

@Service
public class GameModeFolderServiceImpl implements GameModeFolderService {

    private static final Logger logger = LoggerFactory.getLogger(GameModeFolderServiceImpl.class);

    private static final int MAX_NAME_LENGTH = 100;

    @Autowired
    private PlatformMapper platformMapper;

    @Autowired
    private PlatformWebPlayerFolderMapper folderMapper;

    @Autowired
    private WebPlayerCatalogService catalogService;

    @Override
    public List<Map<String, Object>> listFolders() {
        List<PlatformWebPlayerFolder> folders = folderMapper.selectAllFolders();
        Map<Long, Integer> counts = new HashMap<>();
        Set<Long> knownIds = new HashSet<>();
        if (folders != null) {
            for (PlatformWebPlayerFolder folder : folders) {
                if (folder.getId() != null) {
                    knownIds.add(folder.getId());
                }
            }
        }
        if (!knownIds.isEmpty()) {
            List<PlatformWebPlayerFolderAssign> assigns = folderMapper.selectAllAssignments();
            if (assigns != null) {
                for (PlatformWebPlayerFolderAssign assign : assigns) {
                    if (assign.getFolderId() != null && knownIds.contains(assign.getFolderId())) {
                        Integer cur = counts.get(assign.getFolderId());
                        counts.put(assign.getFolderId(), cur == null ? 1 : cur + 1);
                    }
                }
            }
        }
        List<Map<String, Object>> result = new ArrayList<>();
        if (folders != null) {
            for (PlatformWebPlayerFolder folder : folders) {
                Map<String, Object> item = folderToMap(folder);
                Integer count = counts.get(folder.getId());
                item.put("platformCount", count == null ? 0 : count);
                result.add(item);
            }
        }
        return result;
    }

    @Override
    @Transactional
    public Map<String, Object> createFolder(Map<String, Object> body) {
        Map<String, Object> request = body == null ? Collections.emptyMap() : body;
        String name = validateName(request.get("name"));
        Long parentId = parseNullableLong(request.get("parentId"), "parentId");
        if (parentId != null && folderMapper.selectFolderById(parentId) == null) {
            throw new IllegalArgumentException("上级目录不存在: " + parentId);
        }
        ensureUniqueName(name, parentId, null);
        Integer sortOrder = parseNullableInt(request.get("sortOrder"));
        if (sortOrder == null) {
            sortOrder = nextSortOrder(parentId);
        }
        PlatformWebPlayerFolder folder = new PlatformWebPlayerFolder();
        folder.setName(name);
        folder.setParentId(parentId);
        folder.setSortOrder(sortOrder);
        folderMapper.insertFolder(folder);
        logger.info("游戏模式平台目录已创建: id={}, name={}, parentId={}", folder.getId(), name, parentId);
        return folderToMap(folderMapper.selectFolderById(folder.getId()));
    }

    @Override
    @Transactional
    public Map<String, Object> updateFolder(Long id, Map<String, Object> body) {
        if (id == null) {
            return null;
        }
        PlatformWebPlayerFolder existing = folderMapper.selectFolderById(id);
        if (existing == null) {
            return null;
        }
        Map<String, Object> request = body == null ? Collections.emptyMap() : body;
        String name = request.containsKey("name") ? validateName(request.get("name")) : existing.getName();
        Long parentId = existing.getParentId();
        if (request.containsKey("parentId")) {
            parentId = parseNullableLong(request.get("parentId"), "parentId");
        }
        if (parentId != null) {
            if (parentId.equals(id)) {
                throw new IllegalArgumentException("不能把目录移动到自身下面");
            }
            if (folderMapper.selectFolderById(parentId) == null) {
                throw new IllegalArgumentException("上级目录不存在: " + parentId);
            }
            if (isSelfOrDescendant(id, parentId)) {
                throw new IllegalArgumentException("不能把目录移动到其子目录下面");
            }
        }
        ensureUniqueName(name, parentId, id);
        Integer sortOrder = existing.getSortOrder() == null ? 0 : existing.getSortOrder();
        if (request.containsKey("sortOrder")) {
            Integer parsed = parseNullableInt(request.get("sortOrder"));
            if (parsed != null) {
                sortOrder = parsed;
            }
        }
        PlatformWebPlayerFolder folder = new PlatformWebPlayerFolder();
        folder.setId(id);
        folder.setName(name);
        folder.setParentId(parentId);
        folder.setSortOrder(sortOrder);
        folderMapper.updateFolder(folder);
        logger.info("游戏模式平台目录已更新: id={}, name={}, parentId={}", id, name, parentId);
        return folderToMap(folderMapper.selectFolderById(id));
    }

    @Override
    @Transactional
    public boolean deleteFolder(Long id) {
        if (id == null) {
            return false;
        }
        PlatformWebPlayerFolder existing = folderMapper.selectFolderById(id);
        if (existing == null) {
            return false;
        }
        Long parentId = existing.getParentId();
        // 子目录挂到上一级；目录内平台迁移到上一级目录，顶层目录则变为未归类
        folderMapper.moveChildFolders(id, parentId);
        if (parentId != null) {
            folderMapper.moveAssignments(id, parentId);
        } else {
            folderMapper.deleteAssignmentsByFolderId(id);
        }
        folderMapper.deleteFolder(id);
        logger.info("游戏模式平台目录已删除: id={}, name={}, parentId={}", id, existing.getName(), parentId);
        return true;
    }

    @Override
    public Map<Long, Long> platformFolderMap() {
        Map<Long, Long> result = new HashMap<>();
        List<PlatformWebPlayerFolder> folders = folderMapper.selectAllFolders();
        Set<Long> knownIds = new HashSet<>();
        if (folders != null) {
            for (PlatformWebPlayerFolder folder : folders) {
                if (folder.getId() != null) {
                    knownIds.add(folder.getId());
                }
            }
        }
        if (knownIds.isEmpty()) {
            return result;
        }
        List<PlatformWebPlayerFolderAssign> assigns = folderMapper.selectAllAssignments();
        if (assigns != null) {
            for (PlatformWebPlayerFolderAssign assign : assigns) {
                if (assign.getPlatformId() != null && assign.getFolderId() != null
                        && knownIds.contains(assign.getFolderId())) {
                    result.put(assign.getPlatformId(), assign.getFolderId());
                }
            }
        }
        return result;
    }

    @Override
    public Long folderIdOf(Long platformId) {
        if (platformId == null) {
            return null;
        }
        List<PlatformWebPlayerFolderAssign> assigns = folderMapper.selectAllAssignments();
        if (assigns == null) {
            return null;
        }
        for (PlatformWebPlayerFolderAssign assign : assigns) {
            if (platformId.equals(assign.getPlatformId())) {
                Long folderId = assign.getFolderId();
                if (folderId != null && folderMapper.selectFolderById(folderId) != null) {
                    return folderId;
                }
                return null;
            }
        }
        return null;
    }

    @Override
    @Transactional
    public Map<String, Object> assignPlatformFolder(Long platformId, Map<String, Object> body) {
        if (platformId == null) {
            return null;
        }
        Platform platform = platformMapper.selectPlatformById(platformId);
        if (platform == null) {
            return null;
        }
        WebPlayerSystem system = catalogService.findByFkSystemId(platform.getSystemId());
        if (system == null) {
            throw new IllegalArgumentException("该平台未匹配到 EmulatorJS 支持的机种，无法归入目录");
        }
        Map<String, Object> request = body == null ? Collections.emptyMap() : body;
        Long folderId = parseNullableLong(request.get("folderId"), "folderId");
        if (folderId != null && folderMapper.selectFolderById(folderId) == null) {
            throw new IllegalArgumentException("目录不存在: " + folderId);
        }
        if (folderId == null) {
            folderMapper.deleteAssignmentByPlatformId(platformId);
        } else {
            PlatformWebPlayerFolderAssign assign = new PlatformWebPlayerFolderAssign();
            assign.setPlatformId(platformId);
            assign.setFolderId(folderId);
            folderMapper.upsertAssignment(assign);
        }
        logger.info("平台目录归属已更新: platformId={}, folderId={}", platformId, folderId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("platformId", platformId);
        result.put("folderId", folderId);
        return result;
    }

    // ==================== 内部工具 ====================

    private Map<String, Object> folderToMap(PlatformWebPlayerFolder folder) {
        Map<String, Object> item = new LinkedHashMap<>();
        if (folder == null) {
            return item;
        }
        item.put("id", folder.getId());
        item.put("name", folder.getName());
        item.put("parentId", folder.getParentId());
        item.put("sortOrder", folder.getSortOrder());
        return item;
    }

    private String validateName(Object raw) {
        String name = raw == null ? "" : String.valueOf(raw).trim();
        if (name.isEmpty()) {
            throw new IllegalArgumentException("目录名称不能为空");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("目录名称不能超过 " + MAX_NAME_LENGTH + " 个字符");
        }
        return name;
    }

    private Long parseNullableLong(Object raw, String field) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof Number) {
            long value = ((Number) raw).longValue();
            return value <= 0 ? null : value;
        }
        String text = String.valueOf(raw).trim();
        if (text.isEmpty() || "null".equalsIgnoreCase(text)) {
            return null;
        }
        try {
            long value = Long.parseLong(text);
            return value <= 0 ? null : value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(field + " 必须是数字");
        }
    }

    private Integer parseNullableInt(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof Number) {
            return ((Number) raw).intValue();
        }
        String text = String.valueOf(raw).trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("sortOrder 必须是数字");
        }
    }

    private int nextSortOrder(Long parentId) {
        int max = -1;
        List<PlatformWebPlayerFolder> folders = folderMapper.selectAllFolders();
        if (folders != null) {
            for (PlatformWebPlayerFolder folder : folders) {
                if (sameParent(folder.getParentId(), parentId)) {
                    int order = folder.getSortOrder() == null ? 0 : folder.getSortOrder();
                    if (order > max) {
                        max = order;
                    }
                }
            }
        }
        return max + 1;
    }

    private void ensureUniqueName(String name, Long parentId, Long excludeId) {
        List<PlatformWebPlayerFolder> folders = folderMapper.selectAllFolders();
        if (folders == null) {
            return;
        }
        for (PlatformWebPlayerFolder folder : folders) {
            if (excludeId != null && excludeId.equals(folder.getId())) {
                continue;
            }
            if (sameParent(folder.getParentId(), parentId)
                    && name.equalsIgnoreCase(folder.getName() == null ? "" : folder.getName().trim())) {
                throw new IllegalArgumentException("同级目录下已存在同名目录: " + name);
            }
        }
    }

    private boolean sameParent(Long a, Long b) {
        return a == null ? b == null : a.equals(b);
    }

    /** candidateParentId 是否为 folderId 的后代（或自身），用于防止把目录移动到自己的子树下 */
    private boolean isSelfOrDescendant(Long folderId, Long candidateParentId) {
        Long cursor = candidateParentId;
        Set<Long> visited = new HashSet<>();
        while (cursor != null && visited.add(cursor)) {
            if (cursor.equals(folderId)) {
                return true;
            }
            PlatformWebPlayerFolder folder = folderMapper.selectFolderById(cursor);
            if (folder == null) {
                break;
            }
            cursor = folder.getParentId();
        }
        return false;
    }
}


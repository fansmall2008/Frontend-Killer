package com.gamelist.service.media;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import com.gamelist.mapper.MediaAssetMapper;
import com.gamelist.model.MediaAsset;

/**
 * 媒体资产索引服务（media_asset，刮削重写 P3 / R5、R11）。
 *
 * <p>缓存文件落盘后登记索引（幂等）：以 (source, file_path) 唯一键定位，
 * 已存在时仅补全/更新 identity_id、media_type、region（非空才覆盖）与 file_size。
 */
@Service
public class MediaAssetService {

    private final MediaAssetMapper mediaAssetMapper;

    public MediaAssetService(MediaAssetMapper mediaAssetMapper) {
        this.mediaAssetMapper = mediaAssetMapper;
    }

    /**
     * 登记一个媒体缓存文件（幂等）。
     *
     * @param source     源标识（ss / libretro）
     * @param identityId 归属身份（可空=未识别，仅入缓存）
     * @param mediaType  媒体类型（nomcourt 或遗留别名，内部归一化）
     * @param region     区域（可空；已有值且本次为空时保留）
     * @param dbFilePath 缓存库内路径（PathResolver.normalizeForDb 格式）
     * @return 已入库的资产；参数非法返回 null
     */
    public MediaAsset indexFile(String source, Long identityId, String mediaType, String region, String dbFilePath) {
        if (isBlank(source) || isBlank(mediaType) || isBlank(dbFilePath)) {
            return null;
        }
        String normalizedType = GameMediaLinker.mapMediaType(mediaType);
        if (normalizedType == null) {
            normalizedType = mediaType;
        }
        long fileSize = resolveFileSize(dbFilePath);

        MediaAsset existing = mediaAssetMapper.selectBySourceAndPath(source, dbFilePath);
        if (existing != null) {
            boolean changed = false;
            if (identityId != null && !identityId.equals(existing.getIdentityId())) {
                existing.setIdentityId(identityId);
                changed = true;
            }
            if (!normalizedType.equals(existing.getMediaType())) {
                existing.setMediaType(normalizedType);
                changed = true;
            }
            if (!isBlank(region) && !region.equals(existing.getRegion())) {
                existing.setRegion(region);
                changed = true;
            }
            if (existing.getFileSize() == null || existing.getFileSize() != fileSize) {
                existing.setFileSize(fileSize);
                changed = true;
            }
            if (changed) {
                mediaAssetMapper.updateAsset(existing);
            }
            return existing;
        }

        MediaAsset asset = new MediaAsset();
        asset.setIdentityId(identityId);
        asset.setSource(source);
        asset.setMediaType(normalizedType);
        asset.setRegion(isBlank(region) ? null : region);
        asset.setFilePath(dbFilePath);
        asset.setFileSize(fileSize);
        try {
            mediaAssetMapper.insertAsset(asset);
        } catch (DuplicateKeyException e) {
            // 并发登记：返回已有行
            MediaAsset row = mediaAssetMapper.selectBySourceAndPath(source, dbFilePath);
            return row != null ? row : asset;
        }
        return asset;
    }

    /** 查某身份在某源名下的全部缓存资产 */
    public List<MediaAsset> listByIdentityAndSource(Long identityId, String source) {
        if (identityId == null || isBlank(source)) {
            return List.of();
        }
        List<MediaAsset> list = mediaAssetMapper.selectByIdentityAndSource(identityId, source);
        return list != null ? list : List.of();
    }

    /** 统计某源已登记的资产数（sources 下拉面板用） */
    public int countBySource(String source) {
        if (isBlank(source)) {
            return 0;
        }
        return mediaAssetMapper.countBySource(source);
    }

    // ==================== 内部工具 ====================

    private static long resolveFileSize(String dbFilePath) {
        try {
            Path p = Paths.get(dbFilePath);
            return Files.isRegularFile(p) ? Files.size(p) : 0L;
        } catch (Exception e) {
            return 0L;
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}

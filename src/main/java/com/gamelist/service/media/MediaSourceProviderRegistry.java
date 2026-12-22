package com.gamelist.service.media;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

/**
 * 媒体数据源注册表：注入全部 {@link MediaSourceProvider} 实现，按 sourceId 索引。
 */
@Component
public class MediaSourceProviderRegistry {

    private final Map<String, MediaSourceProvider> providers;

    public MediaSourceProviderRegistry(List<MediaSourceProvider> list) {
        Map<String, MediaSourceProvider> map = new LinkedHashMap<>();
        if (list != null) {
            for (MediaSourceProvider p : list) {
                map.put(p.sourceId(), p);
            }
        }
        this.providers = Collections.unmodifiableMap(map);
    }

    /** 按 sourceId 取实现；未注册返回 null */
    public MediaSourceProvider get(String sourceId) {
        if (sourceId == null) {
            return null;
        }
        return providers.get(sourceId);
    }

    public List<MediaSourceProvider> all() {
        return new ArrayList<>(providers.values());
    }

    public boolean contains(String sourceId) {
        return sourceId != null && providers.containsKey(sourceId);
    }
}

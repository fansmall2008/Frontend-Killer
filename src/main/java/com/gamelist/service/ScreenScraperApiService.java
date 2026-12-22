package com.gamelist.service;

import java.util.List;
import java.util.Map;

import com.gamelist.model.ScraperSystem;

public interface ScreenScraperApiService {
    
    boolean testConnection(String username, String password);
    
    Map<String, Object> fetchSystemMedia(Integer systemId, String region, List<String> mediaTypes, String username, String password);
    
    /**
     * 从内置基础数据 JSON 文件加载系统列表（不访问 API）
     */
    List<ScraperSystem> loadBaselineSystems();
}
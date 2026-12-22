package com.gamelist.service.impl;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gamelist.config.ScreenScraperConfig;
import com.gamelist.model.ScraperSystem;
import com.gamelist.service.ScreenScraperApiService;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

@Service
public class ScreenScraperApiServiceImpl implements ScreenScraperApiService {
    
    private static final Logger logger = LoggerFactory.getLogger(ScreenScraperApiServiceImpl.class);
    
    private final ScreenScraperConfig scraperConfig;
    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper;
    
    public ScreenScraperApiServiceImpl(ScreenScraperConfig scraperConfig, 
                                       @Qualifier("sharedOkHttpClient") OkHttpClient httpClient) {
        this.scraperConfig = scraperConfig;
        this.httpClient = httpClient;
        this.objectMapper = new ObjectMapper();
    }
    
    @Override
    public boolean testConnection(String username, String password) {
        try {
            String url = buildTestUrl(username, password);
            Request request = new Request.Builder()
                    .url(url)
                    .header("User-Agent", "FrontendKiller/1.0")
                    .header("Accept", "application/json")
                    .get()
                    .build();
            
            try (Response response = httpClient.newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    return false;
                }
                
                String responseBody = response.body().string();
                String contentType = response.header("Content-Type", "");
                return contentType.contains("json") && !responseBody.startsWith("<");
            }
        } catch (Exception e) {
            logger.error("Test connection failed: {}", e.getMessage());
            return false;
        }
    }
    
    private String buildTestUrl(String username, String password) {
        okhttp3.HttpUrl.Builder urlBuilder = okhttp3.HttpUrl.parse(scraperConfig.getBaseUrl() + "/api2/jeuInfos.php").newBuilder();
        
        urlBuilder.addQueryParameter("devid", scraperConfig.getDevPseudo());
        urlBuilder.addQueryParameter("devpassword", scraperConfig.getDevPassword());
        urlBuilder.addQueryParameter("softname", "FrontendKiller");
        urlBuilder.addQueryParameter("output", "json");
        urlBuilder.addQueryParameter("gameid", "1");
        
        if (username != null && !username.isEmpty() && password != null && !password.isEmpty()) {
            urlBuilder.addQueryParameter("ssid", username);
            urlBuilder.addQueryParameter("sspassword", password);
        }
        
        return urlBuilder.build().toString();
    }
    
    private ScraperSystem parseSystem(JsonNode systemNode) {
        try {
            ScraperSystem system = new ScraperSystem();
            
            if (systemNode.has("id")) {
                system.setSystemId(systemNode.get("id").asInt());
            }
            
            // 处理noms对象（ScreenScraper实际返回的格式）
            if (systemNode.has("noms")) {
                JsonNode nomsNode = systemNode.get("noms");
                if (nomsNode.isObject()) {
                    // noms是一个对象，包含多个字段如 nom_eu, nom_launchbox, nom_hyperspin, noms_commun 等
                    // 先存储所有noms字段
                    if (nomsNode.has("nom_eu")) {
                        system.setNomEu(nomsNode.get("nom_eu").asText());
                    }
                    if (nomsNode.has("nom_launchbox")) {
                        system.setNomLaunchbox(nomsNode.get("nom_launchbox").asText());
                    }
                    if (nomsNode.has("nom_hyperspin")) {
                        system.setNomHyperspin(nomsNode.get("nom_hyperspin").asText());
                    }
                    if (nomsNode.has("nom_recalbox")) {
                        system.setNomRecalbox(nomsNode.get("nom_recalbox").asText());
                    }
                    if (nomsNode.has("nom_retropie")) {
                        system.setNomRetropie(nomsNode.get("nom_retropie").asText());
                    }
                    if (nomsNode.has("noms_commun")) {
                        system.setNomsCommun(nomsNode.get("noms_commun").asText());
                    }
                    
                    // 然后确定主名称
                    String name = null;
                    if (system.getNomLaunchbox() != null && !system.getNomLaunchbox().isEmpty()) {
                        name = system.getNomLaunchbox();
                    } else if (system.getNomHyperspin() != null && !system.getNomHyperspin().isEmpty()) {
                        name = system.getNomHyperspin();
                    } else if (system.getNomEu() != null && !system.getNomEu().isEmpty()) {
                        name = system.getNomEu();
                    } else if (system.getNomsCommun() != null && !system.getNomsCommun().isEmpty()) {
                        String[] parts = system.getNomsCommun().split(",");
                        if (parts.length > 0 && !parts[0].isEmpty()) {
                            name = parts[0].trim();
                        }
                    }
                    if (name != null) {
                        system.setName(name);
                    }
                } else if (nomsNode.isArray()) {
                    // 旧格式：数组形式
                    for (JsonNode nomNode : nomsNode) {
                        if (nomNode.isObject()) {
                            String lang = nomNode.has("langue") ? nomNode.get("langue").asText() : "";
                            String text = nomNode.has("text") ? nomNode.get("text").asText() : "";
                            
                            if (!text.isEmpty()) {
                                if (system.getName() == null || system.getName().isEmpty()) {
                                    system.setName(text);
                                }
                                
                                if ("en".equalsIgnoreCase(lang)) {
                                    system.setNameEn(text);
                                } else if ("fr".equalsIgnoreCase(lang)) {
                                    system.setNameFr(text);
                                } else if ("jp".equalsIgnoreCase(lang) || "ja".equalsIgnoreCase(lang)) {
                                    system.setNameJp(text);
                                } else if ("cn".equalsIgnoreCase(lang) || "zh".equalsIgnoreCase(lang)) {
                                    system.setNameCn(text);
                                }
                            }
                        } else {
                            String text = nomNode.asText();
                            if (!text.isEmpty() && (system.getName() == null || system.getName().isEmpty())) {
                                system.setName(text);
                            }
                        }
                    }
                } else if (!nomsNode.isNull()) {
                    String text = nomsNode.asText();
                    if (!text.isEmpty() && (system.getName() == null || system.getName().isEmpty())) {
                        system.setName(text);
                    }
                }
            }
            
            // 单独的nom字段
            if (systemNode.has("nom") && (system.getName() == null || system.getName().isEmpty())) {
                system.setName(systemNode.get("nom").asText());
            }
            
            // 多语言名称字段
            if (systemNode.has("nom_en") || systemNode.has("name_en")) {
                system.setNameEn(systemNode.has("nom_en") ? systemNode.get("nom_en").asText() : systemNode.get("name_en").asText());
            }
            if (systemNode.has("nom_fr") || systemNode.has("name_fr")) {
                system.setNameFr(systemNode.has("nom_fr") ? systemNode.get("nom_fr").asText() : systemNode.get("name_fr").asText());
            }
            if (systemNode.has("nom_jp") || systemNode.has("name_jp")) {
                system.setNameJp(systemNode.has("nom_jp") ? systemNode.get("nom_jp").asText() : systemNode.get("name_jp").asText());
            }
            if (systemNode.has("nom_cn") || systemNode.has("name_cn")) {
                system.setNameCn(systemNode.has("nom_cn") ? systemNode.get("nom_cn").asText() : systemNode.get("name_cn").asText());
            }
            
            // 公司字段 - 使用compagnie而非constructeur
            if (systemNode.has("compagnie")) {
                system.setCompany(systemNode.get("compagnie").asText());
            } else if (systemNode.has("constructeur")) {
                system.setCompany(systemNode.get("constructeur").asText());
            } else if (systemNode.has("company")) {
                system.setCompany(systemNode.get("company").asText());
            }
            
            if (systemNode.has("type")) {
                system.setType(systemNode.get("type").asText());
            }
            
            if (systemNode.has("datedebut")) {
                try {
                    String dateStr = systemNode.get("datedebut").asText();
                    if (dateStr != null && !dateStr.isEmpty() && dateStr.length() >= 4) {
                        system.setReleaseYear(Integer.parseInt(dateStr.substring(0, 4)));
                    }
                } catch (Exception e) {
                }
            } else if (systemNode.has("releaseyear")) {
                try {
                    system.setReleaseYear(systemNode.get("releaseyear").asInt());
                } catch (Exception e) {
                }
            }
            
            // 结束年份
            if (systemNode.has("datefin")) {
                try {
                    String dateStr = systemNode.get("datefin").asText();
                    if (dateStr != null && !dateStr.isEmpty() && !"?".equals(dateStr) && dateStr.length() >= 4) {
                        system.setEndYear(Integer.parseInt(dateStr.substring(0, 4)));
                    }
                } catch (Exception e) {
                }
            }
            
            // 父系统ID
            if (systemNode.has("parentid")) {
                try {
                    system.setParentId(systemNode.get("parentid").asInt());
                } catch (Exception e) {
                }
            }
            
            // ROM类型
            if (systemNode.has("romtype")) {
                system.setRomType(systemNode.get("romtype").asText());
            }
            
            // 支持类型
            if (systemNode.has("supporttype")) {
                system.setSupportType(systemNode.get("supporttype").asText());
            }
            
            // 扩展名
            if (systemNode.has("extensions")) {
                system.setExtensions(systemNode.get("extensions").asText());
            }
            
            if (system.getName() == null || system.getName().isEmpty()) {
                logger.warn("System has no name, systemId: {}", system.getSystemId());
                logger.warn("Raw node: {}", systemNode.toString().length() > 500 ? systemNode.toString().substring(0, 500) : systemNode.toString());
            }
            
            return system;
        } catch (Exception e) {
            logger.error("Failed to parse system: {}", e.getMessage());
            return null;
        }
    }
    
    @Override
    public Map<String, Object> fetchSystemMedia(Integer systemId, String region, List<String> mediaTypes, String username, String password) {
        Map<String, Object> result = new java.util.HashMap<>();
        java.util.List<Map<String, String>> mediaUrls = new java.util.ArrayList<>();

        try {
            logger.info("Building system media URLs: systemId={}, region={}, mediaTypes={}", systemId, region, mediaTypes);

            for (String mediaType : mediaTypes) {
                String mediaUrl = buildMediaSystemeUrl(systemId, region, mediaType, username, password);

                Map<String, String> mediaInfo = new java.util.HashMap<>();
                mediaInfo.put("type", mediaType);
                mediaInfo.put("region", region);
                mediaInfo.put("url", mediaUrl);
                mediaUrls.add(mediaInfo);

                logger.info("Built media URL: type={}, region={}, url={}", mediaType, region, mediaUrl);
            }

            result.put("success", true);
            result.put("mediaUrls", mediaUrls);
            result.put("count", mediaUrls.size());
            logger.info("Built {} media URLs", mediaUrls.size());
        } catch (Exception e) {
            logger.error("Failed to build system media URLs: {}", e.getMessage(), e);
            result.put("success", false);
            result.put("message", "Failed to build system media URLs: " + e.getMessage());
        }

        return result;
    }

    private String buildMediaSystemeUrl(Integer systemId, String region, String mediaType, String username, String password) {
        okhttp3.HttpUrl.Builder urlBuilder = okhttp3.HttpUrl.parse(scraperConfig.getBaseUrl() + "/api2/mediaSysteme.php").newBuilder();

        urlBuilder.addQueryParameter("devid", scraperConfig.getDevPseudo());
        urlBuilder.addQueryParameter("devpassword", scraperConfig.getDevPassword());
        urlBuilder.addQueryParameter("softname", "FrontendKiller");
        urlBuilder.addQueryParameter("systemeid", String.valueOf(systemId));
        urlBuilder.addQueryParameter("media", mediaType + "(" + region + ")");

        if (username != null && !username.isEmpty() && password != null && !password.isEmpty()) {
            urlBuilder.addQueryParameter("ssid", username);
            urlBuilder.addQueryParameter("sspassword", password);
        }

        return urlBuilder.build().toString();
    }
    
    @Override
    public List<ScraperSystem> loadBaselineSystems() {
        List<ScraperSystem> systems = new ArrayList<>();
        
        try (InputStream is = getClass().getResourceAsStream("/data/system-baseline.json")) {
            if (is == null) {
                logger.warn("Baseline system file not found: /data/system-baseline.json");
                return systems;
            }
            
            JsonNode rootNode = objectMapper.readTree(is);
            JsonNode responseNode = rootNode.path("response");
            JsonNode systemsNode = responseNode.path("systemes");
            
            if (systemsNode.isMissingNode() || !systemsNode.isArray()) {
                systemsNode = responseNode.path("systems");
            }
            
            if (systemsNode.isArray()) {
                for (JsonNode systemNode : systemsNode) {
                    ScraperSystem system = parseSystem(systemNode);
                    if (system != null) {
                        systems.add(system);
                    }
                }
            }
            
            logger.info("Loaded {} systems from baseline JSON", systems.size());
        } catch (Exception e) {
            logger.error("Failed to load baseline systems: {}", e.getMessage(), e);
        }
        
        return systems;
    }
}

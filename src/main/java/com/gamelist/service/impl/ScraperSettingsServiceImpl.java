package com.gamelist.service.impl;

import com.gamelist.model.MediaSourceAccount;
import com.gamelist.service.MediaSourceAccountService;
import com.gamelist.service.ScraperSettingsService;
import com.gamelist.util.EncryptionUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;

/**
 * ScreenScraper 设置兼容适配层（多源刮削 P1）。
 *
 * <p>真实存储在 media_source_account：本类读写指向 SS 的默认账号，旧调用方
 * （ScraperServiceImpl / SsProvider / /api/settings/scraper / /api/screenscraper/status）无需改动。
 * 账号表尚无 SS 账号时（旧配置迁移前后），回退读写旧的 /data/config/scraper-settings.json。
 */
@Service
public class ScraperSettingsServiceImpl implements ScraperSettingsService {

    private static final Logger logger = LoggerFactory.getLogger(ScraperSettingsServiceImpl.class);

    private static final String SETTINGS_FILE = "/data/config/scraper-settings.json";
    private static final ObjectMapper objectMapper = new ObjectMapper();

    private final MediaSourceAccountService accountService;

    public ScraperSettingsServiceImpl(MediaSourceAccountService accountService) {
        this.accountService = accountService;
    }

    @PostConstruct
    public void init() {
        try {
            Path configDir = Paths.get("/data/config");
            if (!Files.exists(configDir)) {
                Files.createDirectories(configDir);
            }
            File settingsFile = new File(SETTINGS_FILE);
            if (!settingsFile.exists()) {
                settingsFile.createNewFile();
                ObjectNode defaultSettings = objectMapper.createObjectNode();
                defaultSettings.put("username", "");
                defaultSettings.put("password", "");
                objectMapper.writeValue(settingsFile, defaultSettings);
            }
        } catch (IOException e) {
            logger.warn("初始化 scraper-settings.json 失败: {}", e.getMessage());
        }
    }
    
    @Override
    public Map<String, String> getSettings() {
        try {
            MediaSourceAccount account = accountService.getDefaultAccount(MediaSourceAccountService.SOURCE_SS);
            if (account != null) {
                Map<String, String> creds = accountService.getCredentials(account.getId());
                Map<String, String> settings = new HashMap<>();
                settings.put("username", creds.getOrDefault("username", ""));
                settings.put("password", creds.getOrDefault("password", ""));
                return settings;
            }
        } catch (Exception e) {
            logger.warn("读取 SS 账号失败，回退旧配置文件: {}", e.getMessage());
        }
        return readLegacyFile();
    }

    private Map<String, String> readLegacyFile() {
        Map<String, String> settings = new HashMap<>();
        try {
            File settingsFile = new File(SETTINGS_FILE);
            if (settingsFile.exists()) {
                ObjectNode node = objectMapper.readValue(settingsFile, ObjectNode.class);
                String storedUsername = node.has("username") ? node.get("username").asText() : "";
                String storedPassword = node.has("password") ? node.get("password").asText() : "";
                
                // 尝试解密，如果解密失败则直接使用原值
                try {
                    if (EncryptionUtil.isValidEncrypted(storedUsername)) {
                        settings.put("username", EncryptionUtil.decrypt(storedUsername));
                    } else {
                        settings.put("username", storedUsername);
                    }
                } catch (Exception e) {
                    settings.put("username", storedUsername);
                }
                
                try {
                    if (EncryptionUtil.isValidEncrypted(storedPassword)) {
                        settings.put("password", EncryptionUtil.decrypt(storedPassword));
                    } else {
                        settings.put("password", storedPassword);
                    }
                } catch (Exception e) {
                    settings.put("password", storedPassword);
                }
            }
        } catch (IOException e) {
            logger.warn("读取 scraper-settings.json 失败: {}", e.getMessage());
        }
        return settings;
    }
    
    @Override
    public void saveSettings(String username, String password) {
        String u = username == null ? "" : username;
        String p = password == null ? "" : password;
        try {
            MediaSourceAccount account = accountService.getDefaultAccount(MediaSourceAccountService.SOURCE_SS);
            if (account != null) {
                Map<String, String> creds = new HashMap<>();
                creds.put("username", u);
                creds.put("password", p);
                accountService.updateCredentials(account.getId(), creds);
                return;
            }
            if (!u.isEmpty() && !p.isEmpty()) {
                Map<String, String> creds = new HashMap<>();
                creds.put("username", u);
                creds.put("password", p);
                accountService.create(MediaSourceAccountService.SOURCE_SS, "默认账号", creds, null, true, true);
                return;
            }
        } catch (Exception e) {
            logger.warn("保存 SS 账号失败，回退旧配置文件: {}", e.getMessage());
        }
        writeLegacyFile(u, p);
    }
    
    @Override
    public void clearSettings() {
        try {
            MediaSourceAccount account = accountService.getDefaultAccount(MediaSourceAccountService.SOURCE_SS);
            if (account != null) {
                accountService.delete(account.getId());
            }
        } catch (Exception e) {
            logger.warn("清除 SS 账号失败: {}", e.getMessage());
        }
        writeLegacyFile("", "");
    }

    private void writeLegacyFile(String username, String password) {
        try {
            File settingsFile = new File(SETTINGS_FILE);
            ObjectNode node = objectMapper.createObjectNode();
            
            if (username != null && !username.isEmpty()) {
                node.put("username", EncryptionUtil.encrypt(username));
            } else {
                node.put("username", "");
            }
            
            if (password != null && !password.isEmpty()) {
                node.put("password", EncryptionUtil.encrypt(password));
            } else {
                node.put("password", "");
            }
            
            objectMapper.writeValue(settingsFile, node);
        } catch (IOException e) {
            logger.warn("写入 scraper-settings.json 失败: {}", e.getMessage());
        }
    }
}
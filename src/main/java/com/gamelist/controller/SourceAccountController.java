package com.gamelist.controller;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.gamelist.model.MediaSourceAccount;
import com.gamelist.service.MediaSourceAccountService;
import com.gamelist.service.media.FieldSpec;
import com.gamelist.service.media.MediaSourceProvider;
import com.gamelist.service.media.MediaSourceProviderRegistry;
import com.gamelist.service.media.QuotaSnapshot;
import com.gamelist.service.media.SourceDescriptor;

/**
 * 数据源账号管理接口（多源刮削 P2，设计文档 §4.2）。
 *
 * <ul>
 *   <li>GET    /api/source-accounts[?source=]        全部账号（凭据掩码）+ 配额概要</li>
 *   <li>POST   /api/source-accounts                  新建账号</li>
 *   <li>PUT    /api/source-accounts/{id}             更新账号（凭据留空表示不变）</li>
 *   <li>DELETE /api/source-accounts/{id}             删除账号</li>
 *   <li>PUT    /api/source-accounts/{id}/default     设为默认账号</li>
 *   <li>POST   /api/source-accounts/{id}/test        测试凭据/刷新配额（provider.checkQuota）</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/source-accounts")
public class SourceAccountController {

    private static final Logger logger = LoggerFactory.getLogger(SourceAccountController.class);

    private final MediaSourceAccountService accountService;
    private final MediaSourceProviderRegistry registry;

    public SourceAccountController(MediaSourceAccountService accountService,
                                   MediaSourceProviderRegistry registry) {
        this.accountService = accountService;
        this.registry = registry;
    }

    // ==================== 查询 ====================

    /** 账号列表（可选按 source 过滤；凭据掩码，密文永不出服务端） */
    @GetMapping
    public ResponseEntity<Map<String, Object>> list(
            @RequestParam(required = false) String source) {
        try {
            List<MediaSourceAccount> rows = (source != null && !source.isBlank())
                    ? accountService.listBySource(source.trim())
                    : accountService.listAll();
            List<Map<String, Object>> views = new ArrayList<>(rows.size());
            for (MediaSourceAccount row : rows) {
                views.add(toView(row));
            }
            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("success", true);
            resp.put("data", views);
            return ResponseEntity.ok(resp);
        } catch (Exception e) {
            logger.error("查询数据源账号列表失败", e);
            return ResponseEntity.status(500).body(fail("查询账号列表失败: " + e.getMessage()));
        }
    }

    // ==================== 增删改 ====================

    /** 新建账号 */
    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@RequestBody AccountRequest req) {
        try {
            if (req == null) {
                throw new IllegalArgumentException("请求参数为空");
            }
            validateSource(req.getSource());
            validateConcurrency(req.getSource(), req.getConcurrency());
            validateRequiredCredentials(req.getSource(), req.getCredentials());
            MediaSourceAccount created = accountService.create(
                    req.getSource(), req.getLabel(), req.getCredentials(),
                    req.getConcurrency(), req.getIsDefault(), req.getEnabled());
            return ResponseEntity.ok(okData(toView(created)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(fail(e.getMessage()));
        } catch (Exception e) {
            logger.error("新建数据源账号失败", e);
            return ResponseEntity.status(500).body(fail("新建账号失败: " + e.getMessage()));
        }
    }

    /** 更新账号（label/credentials/concurrency/isDefault/enabled 为 null 时保持原值；凭据留空不变） */
    @PutMapping("/{id}")
    public ResponseEntity<Map<String, Object>> update(@PathVariable Long id,
                                                      @RequestBody AccountRequest req) {
        try {
            if (req == null) {
                throw new IllegalArgumentException("请求参数为空");
            }
            MediaSourceAccount row = accountService.getById(id);
            if (row == null) {
                throw new IllegalArgumentException("账号不存在: id=" + id);
            }
            validateConcurrency(row.getSource(), req.getConcurrency());
            MediaSourceAccount updated = accountService.update(id, req.getLabel(), req.getCredentials(),
                    req.getConcurrency(), req.getIsDefault(), req.getEnabled());
            return ResponseEntity.ok(okData(toView(updated)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(fail(e.getMessage()));
        } catch (Exception e) {
            logger.error("更新数据源账号失败: id={}", id, e);
            return ResponseEntity.status(500).body(fail("更新账号失败: " + e.getMessage()));
        }
    }

    /** 删除账号 */
    @DeleteMapping("/{id}")
    public ResponseEntity<Map<String, Object>> delete(@PathVariable Long id) {
        try {
            accountService.delete(id);
            return ResponseEntity.ok(ok("账号 #" + id + " 已删除"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(fail(e.getMessage()));
        } catch (Exception e) {
            logger.error("删除数据源账号失败: id={}", id, e);
            return ResponseEntity.status(500).body(fail("删除账号失败: " + e.getMessage()));
        }
    }

    /** 设为默认账号 */
    @PutMapping("/{id}/default")
    public ResponseEntity<Map<String, Object>> setDefault(@PathVariable Long id) {
        try {
            MediaSourceAccount updated = accountService.setDefault(id);
            return ResponseEntity.ok(okData(toView(updated)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(fail(e.getMessage()));
        } catch (Exception e) {
            logger.error("设置默认数据源账号失败: id={}", id, e);
            return ResponseEntity.status(500).body(fail("设为默认失败: " + e.getMessage()));
        }
    }

    // ==================== 测试凭据 ====================

    /** 测试账号凭据（调 provider.checkQuota：SS ssuserInfos / TGDB API/Limit）并刷新配额快照 */
    @PostMapping("/{id}/test")
    public ResponseEntity<Map<String, Object>> test(@PathVariable Long id) {
        try {
            MediaSourceAccount row = accountService.getById(id);
            if (row == null) {
                throw new IllegalArgumentException("账号不存在: id=" + id);
            }
            MediaSourceProvider provider = registry.get(row.getSource());
            if (provider == null) {
                throw new IllegalArgumentException("未知数据源: " + row.getSource());
            }
            QuotaSnapshot snap = provider.checkQuota(accountService.toRuntimeAccount(row));
            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("success", true);
            resp.put("message", "连接成功");
            resp.put("quota", toQuotaMap(snap));
            return ResponseEntity.ok(resp);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(fail(e.getMessage()));
        } catch (Exception e) {
            logger.error("测试数据源账号失败: id={}", id, e);
            return ResponseEntity.status(500).body(fail("测试失败: " + e.getMessage()));
        }
    }

    // ==================== 视图组装 ====================

    private Map<String, Object> toView(MediaSourceAccount row) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", row.getId());
        m.put("source", row.getSource());
        SourceDescriptor desc = registry.descriptor(row.getSource());
        MediaSourceProvider provider = registry.get(row.getSource());
        m.put("displayName", desc != null && desc.getDisplayName() != null
                ? desc.getDisplayName() : row.getSource());
        m.put("label", row.getLabel());
        m.put("enabled", Boolean.TRUE.equals(row.getEnabled()));
        m.put("isDefault", Boolean.TRUE.equals(row.getIsDefault()));
        m.put("concurrency", row.getConcurrency());
        m.put("sortOrder", row.getSortOrder());
        m.put("maskedCredentials", accountService.maskedCredentials(row));
        Map<String, Object> quotaView = null;
        if (provider != null) {
            try {
                quotaView = toQuotaMap(provider.quotaSnapshot(accountService.toRuntimeAccount(row)));
            } catch (Exception e) {
                logger.debug("读取账号配额快照失败(忽略): accountId={}, err={}", row.getId(), e.getMessage());
            }
        }
        m.put("quota", quotaView);
        m.put("createdAt", row.getCreatedAt());
        m.put("updatedAt", row.getUpdatedAt());
        return m;
    }

    private static Map<String, Object> toQuotaMap(QuotaSnapshot q) {
        if (q == null) {
            return null;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("source", q.getSource());
        m.put("accountId", q.getAccountId());
        m.put("limit", q.getLimit());
        m.put("used", q.getUsed());
        m.put("remaining", q.getRemaining());
        m.put("unit", q.getUnit());
        m.put("perMinuteLimit", q.getPerMinuteLimit());
        m.put("concurrency", q.getConcurrency());
        m.put("resetAtEpochMs", q.getResetAtEpochMs());
        m.put("extras", q.getExtras());
        m.put("updatedAtEpochMs", q.getUpdatedAtEpochMs());
        return m;
    }

    // ==================== 校验 ====================

    private void validateSource(String source) {
        if (source == null || source.isBlank()) {
            throw new IllegalArgumentException("缺少数据源 source");
        }
        if (registry.descriptor(source.trim()) == null) {
            throw new IllegalArgumentException("未知数据源: " + source);
        }
    }

    private void validateConcurrency(String source, Integer concurrency) {
        if (concurrency == null) {
            return;
        }
        SourceDescriptor desc = registry.descriptor(source);
        if (desc == null) {
            return;
        }
        if (!desc.isConcurrencyAdjustable()) {
            throw new IllegalArgumentException("该数据源的并发数由服务端决定，不可手动配置");
        }
        if (concurrency < desc.getMinConcurrency() || concurrency > desc.getMaxConcurrency()) {
            throw new IllegalArgumentException("并发数必须在 " + desc.getMinConcurrency()
                    + "–" + desc.getMaxConcurrency() + " 之间");
        }
    }

    private void validateRequiredCredentials(String source, Map<String, String> credentials) {
        SourceDescriptor desc = registry.descriptor(source.trim());
        if (desc == null) {
            return;
        }
        for (FieldSpec f : desc.getCredentialFields()) {
            if (!f.isRequired()) {
                continue;
            }
            String v = credentials != null ? credentials.get(f.getKey()) : null;
            if (v == null || v.trim().isEmpty()) {
                throw new IllegalArgumentException("缺少必填凭据字段: " + f.getKey());
            }
        }
    }

    // ==================== 响应工具 ====================

    private static Map<String, Object> ok(String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        m.put("message", message);
        return m;
    }

    private static Map<String, Object> okData(Object data) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        m.put("data", data);
        return m;
    }

    private static Map<String, Object> fail(String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", false);
        m.put("message", message != null ? message : "操作失败");
        return m;
    }

    // ==================== 请求 DTO ====================

    /** POST/PUT /api/source-accounts 请求体 */
    public static class AccountRequest {
        private String source;
        private String label;
        private Map<String, String> credentials;
        private Integer concurrency;
        private Boolean isDefault;
        private Boolean enabled;

        public String getSource() {
            return source;
        }

        public void setSource(String source) {
            this.source = source;
        }

        public String getLabel() {
            return label;
        }

        public void setLabel(String label) {
            this.label = label;
        }

        public Map<String, String> getCredentials() {
            return credentials;
        }

        public void setCredentials(Map<String, String> credentials) {
            this.credentials = credentials;
        }

        public Integer getConcurrency() {
            return concurrency;
        }

        public void setConcurrency(Integer concurrency) {
            this.concurrency = concurrency;
        }

        public Boolean getIsDefault() {
            return isDefault;
        }

        public void setIsDefault(Boolean isDefault) {
            this.isDefault = isDefault;
        }

        public Boolean getEnabled() {
            return enabled;
        }

        public void setEnabled(Boolean enabled) {
            this.enabled = enabled;
        }
    }
}

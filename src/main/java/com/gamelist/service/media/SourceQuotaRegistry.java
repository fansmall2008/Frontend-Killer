package com.gamelist.service.media;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import org.springframework.stereotype.Component;

/**
 * 账号级配额快照注册表（多源刮削 P4，设计文档 §5.1）。
 *
 * <p>Map&lt;accountId, QuotaSnapshot&gt;：Provider 每次收到响应写入
 * （SS：ssuser 节点；TGDB：响应顶层 remaining_monthly_allowance 等），
 * listZones 读取用于媒体下载页按账号配额面板。
 */
@Component
public class SourceQuotaRegistry {

    private final Map<Long, QuotaSnapshot> snapshots = new ConcurrentHashMap<>();

    /** 整体写入/替换某账号快照（拷贝存储，防止外部改写） */
    public void record(QuotaSnapshot snapshot) {
        if (snapshot == null || snapshot.getAccountId() == null) {
            return;
        }
        QuotaSnapshot copy = copy(snapshot);
        if (copy.getUpdatedAtEpochMs() == null) {
            copy.setUpdatedAtEpochMs(System.currentTimeMillis());
        }
        snapshots.put(copy.getAccountId(), copy);
    }

    /** 读取某账号快照（无则 null；返回副本） */
    public QuotaSnapshot get(Long accountId) {
        if (accountId == null) {
            return null;
        }
        QuotaSnapshot q = snapshots.get(accountId);
        return q != null ? copy(q) : null;
    }

    /** 就地更新某账号快照（不存在则新建）；返回最新副本 */
    public QuotaSnapshot update(Long accountId, String source, Consumer<QuotaSnapshot> mutator) {
        if (accountId == null || mutator == null) {
            return null;
        }
        QuotaSnapshot updated = snapshots.compute(accountId, (k, existing) -> {
            QuotaSnapshot q = existing != null ? existing : new QuotaSnapshot();
            q.setAccountId(accountId);
            if (source != null) {
                q.setSource(source);
            }
            mutator.accept(q);
            q.setUpdatedAtEpochMs(System.currentTimeMillis());
            return q;
        });
        return copy(updated);
    }

    /** 清空全部快照（清缓存/测试用） */
    public void clear() {
        snapshots.clear();
    }

    /** 清空某源的全部账号快照 */
    public void clearSource(String source) {
        if (source == null) {
            return;
        }
        snapshots.entrySet().removeIf(e -> source.equals(e.getValue().getSource()));
    }

    private static QuotaSnapshot copy(QuotaSnapshot src) {
        QuotaSnapshot q = new QuotaSnapshot();
        q.setSource(src.getSource());
        q.setAccountId(src.getAccountId());
        q.setLimit(src.getLimit());
        q.setUsed(src.getUsed());
        q.setRemaining(src.getRemaining());
        q.setUnit(src.getUnit());
        q.setPerMinuteLimit(src.getPerMinuteLimit());
        q.setConcurrency(src.getConcurrency());
        q.setResetAtEpochMs(src.getResetAtEpochMs());
        q.setExtras(src.getExtras() != null ? new LinkedHashMap<>(src.getExtras()) : new LinkedHashMap<>());
        q.setUpdatedAtEpochMs(src.getUpdatedAtEpochMs());
        return q;
    }
}

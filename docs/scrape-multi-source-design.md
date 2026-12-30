# 多源可扩展刮削重做 — 设计文档

> 状态：已实施（2.1，2026-12-27）——ScreenScraper + TheGamesDB 多源、`media_source_account` 账号层、源优先媒体目录与启动自动迁移均已上线，参见 `CHANGELOG.md` 与 `application.properties`。
> 路线：**框架不变，变得是积木的颜色** —— 固定一条刮削链路，把现有 SS 线按动作拆开，每个数据源只提供自己那几块"积木"（识别 / 取文字 / 取媒体清单 / 下载请求修饰），以后加新源只新增一个 Provider。
> 参考：需求记录见 `output/scrape-rewrite-requirements.md`（R1–R13、A–E 复查项仍有效，本文件在此基础上细化多源架构与决策）。

---

## 1. 已敲定决策清单（对话逐条确认）

| # | 决策点 | 结论 |
|---|---|---|
| D1 | 架构路线 | 选路线 2：拆现有 SS 线为动作插槽，所有源走同一条链路 |
| D2 | 刮削按钮 | 平台管理页、游戏列表页（及游戏编辑页同类入口）统一改名 **「刮削」** |
| D3 | 选源弹窗 | 点「刮削」后第一步选 **数据源 + 账号**；选源后选项区按源切换渲染 |
| D4 | 选项界面 | 由源声明 `optionsSchema`，前端通用渲染器生成表单；新源零前端改动 |
| D5 | 账号模型 | 同一源可添加**多个账号**（多 SS 账号 / 多 TGDB key）；加密存储；默认 / 启用 / 删除 / 测试 |
| D6 | 系统设置页 | 原「SS 账户」区改为 **「添加刮削源」**：下拉选源 → 该源专属凭据弹窗 → 确定后展示「已添加的源」列表 |
| D7 | 旧配置 | 旧 `scraper-settings.json` 的 SS 账号启动时自动迁移为第一条 SS 账号 |
| D8 | TGDB 字段映射 | 见 §7.2：`banner → marquee`、`rating(ESRB)` 不取、`genreid` 不写、无译文、多值分隔符 `", "`、字典接口全量缓存 |
| D9 | 平台映射 | 建 `systemId ↔ TGDB platform id` 对应表（通用表 `media_source_platform_map`，内置种子） |
| D10 | 并发模型 | 并发是**账号级**资源：SS = 服务端 `maxThreads`；TGDB = 账号配置 **1–10，默认 5** |
| D11 | 调度并行 | 每账号最多 1 个 RUNNING；不同账号（同源或跨源）可并行跑；同账号再提交的任务进 PENDING 排队自动接力 |
| D12 | 拖拽语义 | 运行区每账号最多一张卡；把同账号另一张卡拖入运行区 = 同账号原卡让位回待下载顶部（保持现有手感，范围缩到账号） |
| D13 | 媒体目录 | 源优先：`data/scraper/games/ss/{sys}/{ssGameId}/`、`.../tgdb/{sys}/{tgdbId}/`；申请将引入 `local/` 命名空间统一（见 §8） |
| D14 | 目录迁移 | 启动时自动幂等迁移（文件搬移 + DB 路径重写，可中断续跑；迁移前自动 H2 备份），老用户升级零手工操作，见 §8 |
| D15 | 媒体面板 | media-download 按账号展示状态（使用中/空闲）、剩余额度、重置时间、并发、更新时间；每张任务卡显示源 + 账号 |
| D16 | 不动的边界 | `UnifiedScheduler` 三区模型/停止恢复删除/failed_urls 重试/B3 当前文件粒度/404 节流/`GameMediaLinker`/`media_asset`/`GameIdentityService` 表与匹配链 |

---

## 2. 总体架构：固定链路 + 动作插槽

### 2.1 固定链路（执行器通用，不含任何源词汇）

```
提交任务 (POST /api/media-jobs)
   → UnifiedScheduler 按账号挑空闲 PENDING 任务启动
   → 每游戏 item（N 个 worker 线程 = 账号 declareConcurrency）：
        ① identify(ctx, game, identity)        识别：拿到源游戏 ID + 源系统 ID
        ② fetchInfo(ctx, game)                 取文字信息 → 通用写回 applyGameInfo + 源钩子
        ③ listMedia(ctx, game)                 取媒体清单 → 通用清单处理
        ④ 写文字入库（通用）                    已并入 ②：applyGameInfo → provider.afterInfoApplied
        ⑤ 逐媒体串行：provider.fetch(ctx, item, target, overwrite)
                       → GameMediaLinker.link + MediaAssetService.indexFile
        收尾 DONE / PARTIAL / FAILED（逻辑不变）
```

允许「一步多产」：相邻动作共享 item 级 `ScrapeContext`。SS 在 ① 调一次 `jeuInfos` 拿到全部信息 → ②③ 从 `ctx.payload` 本地提取（**0 额外请求**）；TGDB 分步请求（① 搜索 / ② 详情 fields / ③ images），字段按需请求以省月度额度。

### 2.2 ScrapeContext（item 级，Provider 不得把 item 状态放实例字段）

```java
public class ScrapeContext {
    MediaJobParams params;          // 任务参数（含通用字段与 options）
    SourceAccount account;          // 本次绑定账号（明文凭据仅在服务内使用，不外泄）
    Map<String, Object> options;    // 源专属选项（由源自己解析，如 region/language/mediaTypes/fieldsToUpdate）
    // 以下由 ① identify 写入，②③⑤ 复用
    String sourceGameId;            // 源游戏 ID（SS jeuId / TGDB game id）
    String sourceSystemId;          // 源平台 ID（SS systemeid / TGDB platform id）
    boolean fuzzyHit;
    boolean manifestStored;         // SS：manifest 已缓存（原 cached 标记）
    String discSerial;
    Map<String, Object> payload;    // 源私有暂存（SS：jeuInfos JSON；TGDB：详情/图片 JSON）
}
```

### 2.3 各步骤返回值与失败语义

统一复用 `ResolveResult`（`found / skipped / notFound / rateLimited / fatal / failed`）：

| 返回 | 执行器行为 |
|---|---|
| `rateLimited` | `control.requestForcedStop(msg, code)` → 任务 STOPPED |
| `fatal` | 同 `rateLimited`（含鉴权无效、额度耗尽等） |
| `notFound` | item FAILED + `control.noteNotFoundAndShouldStop()`（404 节流不变） |
| `skipped` | item SKIPPED（如已刮削且无源 ID、options 未选任何项等） |
| `failed` | item FAILED（错误信息入库） |
| `found` | 继续下一步；`identify` 必须把 `sourceGameId/sourceSystemId` 写入 ctx |

- `identify` 只负责定位并填充 ctx，不返回媒体清单；
- `fetchInfo` 仅在 `params.scrapeInfo == true` 时调用，返回 `info`（`ScrapedGameInfo`）；
- `listMedia` 仅在需要媒体时调用，返回 `items`（`MediaItem` 列表，`relativePath` 由源生成，如 `ss/{sys}/{id}/{type}.{ext}`、`tgdb/{sys}/{id}/{type}.{ext}`）；
- failed_urls 重试路径：跳过 ①②③，直接从持久化 URL 调 `provider.fetch`（ctx 仍需账号与 options）。

### 2.4 执行器去 SS 化

- `MediaJobExecutor.applyGameInfo` 改为**通用写回**（name/translatedName/desc/translatedDesc/developer/publisher/genre/players/rating/releasedate + scraped/source/matched 标记），保留规则：`preserveLocalData`（**非空字段不覆盖**）与 `fieldsToUpdate`（**只写勾选字段，空值也写？沿用现状：仅非空覆盖，勾选控制是否写入**——实现时对齐现状语义）。
- SS 专属写回迁到 `SsProvider.afterInfoApplied(ctx, game)`：
  - `game.gameId = sourceGameId`、`game.ssGameId = Long`（**仅 SS 写**，TGDB 不碰 `ssGameId`）；
  - `game.discSerial` 写回；
  - manifest 缓存判定（`cached` 字段：`manifestStored || parentRom != null`）；
  - `parentRom` 投影（仅街机 cloneof）；
  - ``gameMediaLinker.migrateLocalToMatchedDir(game, sysId, ssGameId)`（local→ss 目录迁移）。
- 源 ID 统一走 `GameIdentityService.attachSourceId(identityId, source, sourceGameId, extra)`（已幂等，支持任意 source）；
- 媒体入库 `mediaAssetService.indexFile(provider.sourceId(), identityId, mediaType, region, dbPath)` 已是参数化 source，无需改；
- 404 节流、B3 停止边界、failed_urls 记录、收尾计数逻辑全部保留。

---

## 3. 数据源 SPI v2

`com.gamelist.service.media.MediaSourceProvider`（替换 v1）：

```java
public interface MediaSourceProvider {
    String sourceId();                                  // "ss" / "tgdb"
    default String displayName() { return sourceId(); }

    SourceDescriptor descriptor();                      // 源描述：凭据字段、options schema、并发设置、能力声明

    boolean isAvailable(SourceAccount account);         // 凭据齐全且启用（不再看全局配置）
    int declareConcurrency(SourceAccount account);      // <=0 拒绝启动（SS maxThreads=0；TGDB 配置值）
    QuotaSnapshot quotaSnapshot(SourceAccount account); // 读当前缓存快照（不发起网络请求）
    QuotaSnapshot checkQuota(SourceAccount account);    // 主动刷新（TGDB /v1/API/Limit 免费；SS ssuserInfos）

    // 动作插槽 ① ② ③ + ⑤ 下载（请求怎么发/怎么鉴权是源自己的事）
    ResolveResult identify(ScrapeContext ctx, Game game, GameIdentity identity);
    ResolveResult fetchInfo(ScrapeContext ctx, Game game);
    ResolveResult listMedia(ScrapeContext ctx, Game game);
    FetchOutcome fetch(ScrapeContext ctx, MediaItem item, Path targetPath, boolean overwrite);

    // ④ 之后的源专属钩子（默认空）
    default void afterInfoApplied(ScrapeContext ctx, Game game) { }
}
```

### 3.1 SourceDescriptor（同时驱动弹窗选项和设置页凭据表单）

```java
public class SourceDescriptor {
    String sourceId;
    String displayName;
    String descriptionKey;                 // i18n key
    List<FieldSpec> credentialFields;      // 凭据表单 schema
    List<FieldSpec> options;               // 刮削选项 schema
    boolean concurrencyAdjustable;         // SS=false（服务端定）；TGDB=true
    int minConcurrency, maxConcurrency, defaultConcurrency; // TGDB: 1/10/5
    boolean supportsText = true;           // 是否支持文字
    boolean supportsMedia = true;          // 是否支持媒体
    // 其余差异全部收进 FieldSpec（如 SS 有 language/region，TGDB 没有）
}

public class FieldSpec {
    String key;              // "username" / "region" / "mediaTypes" / "fieldsToUpdate" ...
    String labelKey;         // i18n key
    String type;             // text | password | select | multiSelect | checkbox | number
    String group;            // 分组标题 key（如 "文字字段" / "媒体类型" / "基础设置"）
    Object defaultValue;
    List<Option> choices;    // {value, labelKey}
    boolean required;
    // 可选：visibleWhen 等简单条件（暂不需要，留空）
}
```

- **SS**：凭据字段 `username(text)` + `password(password)`；选项：`language(select)`、`region(select)`、`fieldsToUpdate(multiSelect)`、`mediaTypes(multiSelect，来自 MediaType 可下载列表)`、`scrapeAllMedia(checkbox)`。
- **TGDB**：凭据字段 `apiKey(password, required)`；选项：`fieldsToUpdate(multiSelect：名称/简介/开发商/发行商/类型/人数/发售日)`、`mediaTypes(multiSelect：box-2D / box-2D-back / wheel / fanart / ss / sstitle / marquee / video)`、`scrapeAllMedia(checkbox)`。**无 language / region**。
- 通用区（框架固定渲染，不进 schema）：数据源下拉、账号下拉、`overwrite`（覆盖已有媒体）、`preserveLocalData`（保留本地已编辑数据）、`scrapeInfo`（只更新文字时关闭媒体）。

### 3.2 Provider 实现注意

- Provider 是单实例 Bean，**禁止持有 item 级状态**（SS `cachedMaxThreads` 这类全局字段一律取消，改由账号级配额注册表/账号服务持有）。
- SS 的 `RateLimitCounter` 从"客户端全局"改为**按账号**（`Map<accountId, RateLimitCounter>`）。
- 注册表 `MediaSourceProviderRegistry` 增加按 `sourceId` 取 `SourceDescriptor` 的能力，供 `/api/scrape-sources` 返回。

---

## 4. 账号层（media_source_account）

### 4.1 表结构（追加到 `init.sql` 末尾，幂等）

```sql
CREATE TABLE IF NOT EXISTS media_source_account (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  source VARCHAR(32) NOT NULL,            -- 'ss' / 'tgdb'
  label VARCHAR(100) NOT NULL,            -- 备注名（用户可改，同一源下唯一）
  credentials CLOB NOT NULL,              -- EncryptionUtil 加密后的 JSON（{username,password} / {apiKey}）
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  is_default BOOLEAN NOT NULL DEFAULT FALSE,  -- 同一源至多一个默认（服务层保证）
  concurrency INT,                        -- 可调并发（TGDB 1–10 默认 5；SS 为 NULL → 服务端 maxThreads）
  sort_order INT DEFAULT 0,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_source_account_label UNIQUE (source, label)
);
CREATE INDEX IF NOT EXISTS idx_source_account_source ON media_source_account(source);
```

- 密码/K 永不明文返回前端：`GET` 接口对凭据字段做掩码（如 `******`、`abcd…wxyz`）；更新时留空表示不变。
- 明文只在 Provider 调用时通过账号服务解密使用。
- 同一源允许多条；同一源必须至少（自动）有一个默认账号：首个添加的自动设默认；删除默认时自动把同源启用中的第一条设为默认；`isDefault=true` 时清掉同源其他行的默认。

### 4.2 服务与 API

- `MediaSourceAccountService`：CRUD、加密/解密、掩码、默认切换、启用/禁用、按源取默认账号、`test(account)`（调用 `provider.checkQuota` 验证凭据）。
- `GET /api/scrape-sources` → 已注册源的 `SourceDescriptor` 列表（设置页下拉、刮削弹窗源下拉共用）。
- `GET /api/source-accounts` → 全部账号（掩码），每行带 `source/displayName/label/maskedCredentials/enabled/isDefault/concurrency/quota 概要`。
- `POST /api/source-accounts` `{source, label, credentials, concurrency?, isDefault?, enabled?}`。
- `PUT /api/source-accounts/{id}`、`DELETE /api/source-accounts/{id}`、`PUT /api/source-accounts/{id}/default`、`POST /api/source-accounts/{id}/test`。
- 旧 SS 配置迁移：`ApplicationReadyEvent` 监听器（参照 `GameIdentityBackfillMigration`）：若 `scraper-settings.json` 有 username/password 且 `media_source_account` 无 SS 记录 → 插入一条 `source='ss', label='默认账号', is_default=true` 账号；落 `app_schema_migration` 标记 `media_source_account_v1`。`ScraperSettingsService` 改为兼容适配层（读写指向默认 SS 账号），保证旧 `/api/settings/scraper`、`/api/screenscraper/*` 接口和 `system-settings.html` 旧逻辑不崩（新 UI 上线后旧接口仅作兼容）。

### 4.3 系统设置页 UI

「SS 账户」区块改为 **「刮削源账号 / 添加刮削源」**：
1. 「添加刮削源」按钮 → 下拉菜单（来自 `GET /api/scrape-sources`：ScreenScraper、TheGamesDB…新源自动出现）。
2. 选中源 → 弹窗表单按该源 `credentialFields` 渲染（text/password + 可选并发 number，仅 `concurrencyAdjustable` 的源显示"并发线程数 1–10"）。
3. 确定 → 保存 → 刷新下方「已添加的刮削源」列表：每条显示 源名 + 备注名 + 掩码凭据 + 默认标记 + 启用开关 + 操作（测试 / 设为默认 / 编辑 / 删除）。同源多条按添加顺序或 sort_order 排列。
4. 旧 SS 账户卡片移除（其数据已迁移到列表第一条）。

---

## 5. 配额与并发模型

### 5.1 QuotaSnapshot（每账号一份，内存注册表 + 响应实时刷新）

```java
public class QuotaSnapshot {
    String source; Long accountId;
    Long limit; Long used; Long remaining;   // SS: used=requestsToday, limit=maxRequestsPerDay；TGDB: remaining=remaining_monthly_allowance+extra_allowance, limit 未知可为 null
    String unit;                             // "day" / "month"
    Long perMinuteLimit;                     // SS: maxRequestsPerMin；TGDB: null
    Integer concurrency;                     // 当前生效线程数
    Long resetAtEpochMs;                     // TGDB: now + allowance_refresh_timer；SS: 次日 0 点（显示"每日重置"）
    Map<String, Object> extras;              // SS: userNiveau/requestsKoToday；TGDB: extra_allowance/allowance_refresh_timer
    Long updatedAtEpochMs;
}
```

- 注册表 `SourceQuotaRegistry`：`Map<Long accountId, QuotaSnapshot>`；Provider 每次收到响应（SS `jeuInfos`/`ssuserInfos` 的 `ssuser`；TGDB 所有业务响应顶层 `remaining_monthly_allowance/extra_allowance/allowance_refresh_timer`）更新对应账号快照；`listZones` 读取。
- SS 原有 `ScrapeStatus` 单例保留为兼容门面（读写指向默认 SS 账号快照），旧 `/api/screenscraper/status` 等接口继续可用。
- TGDB 额度耗尽（remaining=0）→ 后续请求收到 403 → `rateLimited/fatal` → 任务强制停止，错误信息写明"TGDB 月度额度已用尽"。

### 5.2 并发与调度（A 方案：按账号并行）

```
账号 = 并发单元
 ├─ 线程池：任务启动时按 provider.declareConcurrency(account) 建（每任务独立池，现状如此）
 │    ├─ SS：ssuserInfos 的 maxThreads（0 = 拒绝启动）
 │    └─ TGDB：账号 concurrency 字段（1–10，默认 5；无服务端公开并发值，保守配置）
 ├─ 限速：SS 每分钟 RateLimitCounter（按账号）；TGDB 月度额度（响应回写）
 └─ 调度：同一账号同时只跑 1 个任务；不同账号（同源/跨源）并行，互不挤占
```

**UnifiedScheduler 改造**：
- `currentRunner` 单引用 → `Map<Long jobId, JobRunner>` + `Map<Long accountId, Long jobId>`；
- `tryStartNext()`：取 PENDING（按 sort_order），逐个解析 params → 解析绑定账号（`params.accountId`，缺省用该源默认启用账号）；账号忙则跳过继续往后找；空闲则校验 `isAvailable(account)`、`declareConcurrency(account) > 0`（失败：该任务 PENDING→STOPPED + 通知，继续下一个）→ CAS PENDING→RUNNING → 启动线程池 = declareConcurrency 的 JobRunner；
- `finalizeJob`：移除 runner、释放账号、`tryStartNext()`（finally 保证）；
- `JobControl` 增加 `getAccount()`；`JobRunner` 持有 params/account/provider；
- `pauseAll()`：对所有 RUNNING 任务 `requestStop`（各自进停止区）；`resumeAll()` 保持"恢复停止区最近一个"；
- `reorder(entries)` 重写为按账号：
  - 条目目标 RUNNING 且绑定账号 A：若 A 当前有 RUNNING 任务 J1（≠ 目标）→ 让位：`requestStopWithPostState(J1, PENDING, top)`，目标置 PENDING 且 sort=top-1（J1 收尾释放后立即启动）；若 A 空闲 → 目标置 PENDING 且 sort=top-1，`tryStartNext` 立即启动；
  - 同账号多条目标 RUNNING：第一条生效，其余入 PENDING 队尾；
  - 运行中任务被拖出 → 按 payload 目标状态（PENDING/STOPPED）走 `requestStopWithPostState`；
  - 其余（PENDING/STOPPED 区内、跨区）逻辑照旧；
- `listZones()`：`running/pending/stopped` 列表照旧（running 可多条），`toJobMap` 增加 `accountId/accountLabel/sourceName`；返回 `quotas` 数组（每账号：`accountId/source/label/enabled/isDefault/state(IN_USE|IDLE)/concurrency/quota`）；保留旧 `quota` 字段（默认 SS 账号快照）供过渡；
- `submit(params)`：校验源存在 → 解析账号（显式 accountId 或默认账号）→ `isAvailable(account)` → 至少文字或媒体一项 → `declareConcurrency(account)>0` → 其余（type 推导、范围解析、去重、活跃跳过、sortOrder 队尾）照旧；`MediaJob` 存 `source` + `params_json`（含 accountId）。

---

## 6. 任务参数与前端入口

### 6.1 MediaJobParams v2

```java
public class MediaJobParams {
    String source;                    // 源 id
    Long accountId;                   // 绑定账号
    String type;                      // single / batch / platform（推导逻辑照旧）
    Long platformId;
    List<Long> gameIds;
    Map<String, Object> filters;      // 现有筛选结构
    boolean overwrite;                // 公共：覆盖已有媒体
    boolean preserveLocalData;        // 公共：保留本地已编辑数据
    boolean scrapeInfo = true;        // 公共：是否写文字
    Map<String, Object> options;      // 源专属选项（schema 驱动）
    // 兼容旧 PENDING 任务：保留 region/language/mediaTypes/scrapeAllMedia/fieldsToUpdate 字段，
    // 当 options 为空时由 SsProvider 从旧字段回退读取
}
```

### 6.2 刮削弹窗（game-list / platform-management / game-edit）

1. 按钮文案统一 **「刮削」**（三语 locales 补 key）。
2. 弹窗结构：
   - **数据源**：下拉/卡片（`/api/scrape-sources`），仅显示有启用账号的源，默认上次选择（localStorage）或唯一可用源；
   - **账号**：该源已启用账号下拉（标签=备注名；只有一个时默认选中）；
   - **源专属选项区**：按 `options` schema 动态渲染（group 折叠分组，控件类型 text/password/select/multiSelect/checkbox/number）；切换源时重绘并恢复该源上次选择（localStorage，key 按 source 分桶）；
   - **公共区**：覆盖已有媒体 / 保留本地数据 / 只更新文字（关媒体）。
   - 提交时组装 `MediaJobParams{source, accountId, ...common, options}`。
3. 实现方式：抽成共享渲染逻辑（JS 函数 + 样式类），三处页面复用；不依赖 Thymeleaf 变量注入，用 `data-*` + 初始化函数传入上下文（参考既有 fragment 方案）。

### 6.3 media-download 页面

- **顶部配额/状态面板**：按账号卡片（`quotas` 数组）：
  - 源名 + 备注名（默认标记）、状态徽标（使用中 / 空闲 / 已禁用）
  - 额度：SS 今日 `used / limit` + 进度条 + 每分钟限制；TGDB `剩余 remaining 次/月`（+extra）
  - 并发线程数、重置说明（TGDB 重置时间点；SS "每日重置"）、最近更新时间
  - 保留旧 `quota` 字段兼容：若 `quotas` 不存在则回退渲染旧面板
- **任务卡**：头部增加 `源名 · 账号备注` 徽标（沿用现有 `md-job-source` 样式扩展）；进度/按钮/详情不变。
- **拖拽**：运行区可多卡；卡片带 `data-account-id`；`dragover` 到 RUNNING 时仅把**同账号**的已有运行卡挪到待下载区顶部（无同账号卡则直接落入）；其余拖拽/排序/提交 `/reorder` 逻辑不变。
- **全局按钮**：`pauseAll` 停所有运行中任务（文案调整）；`resumeAll` 不变。

---

## 7. TheGamesDB Provider

### 7.1 端点与鉴权

- Base：`https://api.thegamesdb.net`；每个请求带 `apikey`（账号 `apiKey`）。
- 用到的端点：
  - `GET /v1/Games/ByGameID?id={id}&fields=players,publishers,genres,overview,last_updated,rating,platform,alternates&include=platform`
  - `GET /v1.1/Games/ByGameName?name={q}&fields=...&filter[platform]={platformId}&include=platform`
  - `GET /v1/Games/ByGameHash?hash={crc8hex|md5}&filter[type]=crc|md5&filter[platform]={platformId}`
  - `GET /v1/Games/ByGameUniqueID?uid={serial}&filter[platform]={platformId}`
  - `GET /v1/Games/Images?games_id={id}&filter[type]=...`（或一次拿全）
  - `GET /v1/Games/Videos?games_id={id}`（仅当 mediaTypes 选了 video）
  - `GET /v1/Platforms`、`GET /v1/Genres`、`GET /v1/Developers`、`GET /v1/Publishers`（字典全量缓存）
  - `GET /v1/API/Limit?apikey=`（免费；测试账号 / 手动刷新配额）
- 每个响应顶层带 `remaining_monthly_allowance / extra_allowance / allowance_refresh_timer` → 每次更新 QuotaSnapshot；`allowance_refresh_timer` 秒数 → resetAt。
- 错误：403 + "Invalid API key" → fatal（凭据无效）；403 限额文案 → rateLimited；406 → failed。
- 图片 URL = `data.base_url.original + filename`（CDN，不扣 API 额度）。
- 凭据无效/额度用尽的识别写入错误信息，任务停止原因可见。

### 7.2 文字字段映射（定稿）

| TGDB | 我们字段 | 处理 |
|---|---|---|
| `id` | identity `identity_source_id(source='tgdb')` + 媒体目录键 | 写入 ctx.sourceGameId |
| `game_title` | `name` | 直接写 |
| `overview` | `desc` | 直接写（无译文） |
| `release_date` | `releasedate` | `YYYY-MM-DD` 直接写 |
| `players` | `players` | 数字转字符串 |
| `developers[]` → 名称解析 | `developer` | 多条 `", "` 拼接（空则跳过） |
| `publishers[]` → 名称解析 | `publisher` | 同上 |
| `genres[]` → 名称解析 | `genre` | 同上；**`genreid` 不写**（SS 体系，混写破坏类型筛选） |
| `rating` | — | **不取**（ESRB 文本，非 0–20 数值） |
| `alternates[]` | — | 仅用于名称匹配的辅助比对，不落库 |
| `coop/youtube/os/processor/ram/hdd/video/sound/last_updated/region_id/country_id` | — | 丢弃 |
| — | `translatedName/translatedDesc/discSerial/parentRom` | 不写 |

- 多值（developers/publishers/genres）名称通过字典缓存解析，字典缺失时按需 `ByXxxID` 补查并回填缓存。
- 字典缓存放内存 + 可选落盘 `data/scraper/tgdb-cache/*.json`（重启不重复消耗额度；具体落盘在实施时按需决定）。
- 匹配顺序（identify）：
  1. 身份已有 `source='tgdb'` 的源 ID → `ByGameID`；
  2. 有 CRC32（8 位小写 hex）/ md5 → `ByGameHash`（带 `filter[platform]`）；命中多条时按标题相似度/alternates 判定，仅唯一高置信才采纳；
  3. 有 serial（discSerial / 车牌）→ `ByGameUniqueID`；
  4. 名称搜索 `ByGameName`（v1.1，`filter[platform]`）：归一化后与 `game_title`/`alternates` 精确相等才采纳；无精确命中而唯一候选 → 标记 `fuzzyHit=true`（沿用现有模糊标记语义，`matched` 不自动置真）。

### 7.3 媒体类型映射（定稿）

| TGDB 图片 type / side | 我们标准 nomcourt | 我们 Game 字段（经 GameMediaLinker） |
|---|---|---|
| `boxart` side=front | `box-2D` | `box2d` |
| `boxart` side=back | `box-2D-back` | `box2dBack` |
| `screenshot` | `ss` | `ss` |
| `titlescreen` | `sstitle` | `sstitle` |
| `fanart` | `fanart` | `fanart` |
| `clearlogo` | `wheel` | `wheel` |
| `banner` | `marquee` | `marquee` |
| `/v1/Games/Videos` mp4 | `video` | `video` |

- `relativePath`：`tgdb/{sys}/{tgdbId}/{nomcourt}.{ext}`（ext 取 filename 后缀）。
- 我们标准里没有对应物的 TGDB 图片类型直接丢弃；TGDB 没有 box-2D-side / box-3D / wheel-hd / manuel 等。

### 7.4 平台映射（media_source_platform_map）

```sql
CREATE TABLE IF NOT EXISTS media_source_platform_map (
  source VARCHAR(32) NOT NULL,
  system_id INT NOT NULL,                  -- 本地系统编号（platform.system_id，与 SS systemid 编号体系一致）
  source_platform_id VARCHAR(32) NOT NULL, -- TGDB platform id（字符串化）
  source_platform_name VARCHAR(100),
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (source, system_id)
);
```

- TgdbProvider 内置种子映射（`resources/rules/scrape/tgdb-platforms.json`，首次启动幂等写入 `MERGE`），覆盖常见主机/掌机（NES→17 / SNES→6 / GB→4 / GBC→10? 等实施时对照 `/v1/Platforms` 实际 ID 核准；NGP/NGPC 等 TGDB 弱覆盖平台允许缺失 → identify 上报"TGDB 不支持该平台"并 skipped/failed 明确提示）。
- 找不到映射的平台：任务启动时提示或 item 级别 skipped（设计：item 级 skipped + 明确错误信息"TGDB 无对应平台映射"）。

### 7.5 并发与账号配置

- `descriptor.concurrencyAdjustable = true`，范围 1–10，默认 5；缺省取 5 写入账号 `concurrency`。
- 每个游戏典型 API 消耗：识别 1 次（hash/name/uid）+ 详情 0~1 次（搜索时已带 fields 则免）+ 图片 1 次（+视频 1 次）。额度低的现实意味着 TGDB 定位为补充源，后续可再做游戏详情本地缓存；本期先做到"每次响应回写剩余额度 + 字典缓存"。

---

## 8. 媒体目录布局与迁移

### 8.1 新布局（源优先）

```
data/scraper/games/
├── ss/{sys}/{ssGameId}/{nomcourt}.{ext}     ← SS 刮削（原 {sys}/{ssGameId}/）
├── tgdb/{sys}/{tgdbId}/{nomcourt}.{ext}     ← TGDB 刮削
├── local/{sys}/{stem}/{nomcourt}.{ext}      ← 未匹配 / 本地命名空间（原 {sys}/local/{stem}/）
└── libretro/{platform}/{stem}/...           ← 已是源优先（不动）
（{sys} 可为 "unknown"：platform.system_id 为空时）
```

`PathResolver` 改造：
- `resolveGameMediaDir(game, sysId, source, sourceGameId)` → `{MEDIA_BASE}/{source}/{sys}/{sourceGameId}`；
- `resolveLocalMediaDir(game, sysId)` → `{MEDIA_BASE}/local/{sys}/{stem}`；
- `findExistingMedia(normalizeForDb)` 不变（仍按目录 + nomcourt 找任意扩展名）；
- `GameMediaLinker.migrateLocalToMatchedDir`：`local/{sys}/{stem}` → `ss/{sys}/{ssGameId}`；
- `MediaCacheService` 扫描路径同步（原 L317-327 的 `{sys}/{ssGameId}`、`{sys}/local/{stem}` → 新路径，并加 TGDB 扫描 `tgdb/{sys}/{tgdbId}`）；
- `MediaJobService.cleanupDownloadedMedia`：按任务绑定源只清对应源目录（ss → `ss/{sys}/{id}`；tgdb → `tgdb/{sys}/{id}`；无源 id 时 `local/{sys}/{stem}`）；
- `CacheCleanupService` 以 `MEDIA_BASE` 整目录清理，逻辑不变；
- `MediaController` / 导出模板读取 DB 里的 `./data/scraper/games/...` 路径，前缀变化后自动跟随（实施时再全局 grep 一遍有无硬编码拼接 `{sys}/{ssGameId}` 的地方）。

### 8.2 迁移触发与标记

- 新类 `MediaPathLayoutMigration`，**启动期、Web 端口开始对外服务之前**执行（早于 WebServer 的 `SmartLifecycle` phase），沿用 `GameIdentityBackfillMigration` 的幂等 + marker 模式。
- 标记：`app_schema_migration` 的 `media_path_source_ns_v1`；存在则跳过。
- 迁移前先做数据库安全备份：`BACKUP TO ./data/backup/pre-media-path-<yyyyMMdd-HHmmss>.zip`（H2 原生一致性备份，运行中安全）；备份失败则中止迁移（不写 marker），下次重启重试。
- 搬运范围：仅处理 `MEDIA_BASE` 下旧布局目录（一级目录名为纯数字或 `unknown`）；新命名空间目录（`ss`/`tgdb`/`local`/`libretro`）及其它未知目录不动，仅日志提示。
- 失败语义：任一 Phase 抛错 → 不写 marker、记录告警、应用仍启动（下次重启自动续跑）；Phase 1 未全部成功则不执行 Phase 2。

### 8.3 迁移步骤（先文件、后 DB，幂等可续跑）

**Phase 0 探测**：marker 不存在 → 扫描 `MEDIA_BASE` 一级目录；无旧目录则直接落 marker 结束。

**Phase 1 文件搬移**（同盘 rename 原子，不占额外空间）：
- `{sys}/local/{stem}/` → `local/{sys}/{stem}/`
- `{sys}/{numericId}/` → `ss/{sys}/{numericId}/`
- 规则：
  - 目标不存在 → `Files.createDirectories(parent)` + `Files.move(src, dst)`；跨盘 fallback 复制后删源；
  - 目标已存在（上次崩溃续跑 / 用户已有内容）→ 逐文件合并：目标没有才移入，目标已有则保留目标并记录冲突日志，最后清空删除空旧目录；
  - 旧 `{sys}` 目录清空后删除。
  
**Phase 2 DB 路径重写**（`JdbcTemplate` 分批 500 行，单批事务）：
- 重写对象：
  1. `game` 表全部媒体路径列（以 `init.sql` 实际列清单为准，含 deprecated 遗留列）；
  2. `media_asset.file_path`（唯一键 `(source, file_path)` 理论上无冲突，遇冲突忽略并记日志）。
- 前缀规则（仅匹配旧布局，已迁移前缀天然不命中 → 幂等）：
  - `./data/scraper/games/{sys}/local/{stem}/...` → `./data/scraper/games/local/{sys}/{stem}/...`
  - `./data/scraper/games/{sys}/{id}/...`（sys∈纯数字|unknown，id∈纯数字）→ `./data/scraper/games/ss/{sys}/{id}/...`
  - 同时兼容无 `./` 前缀写法；新前缀（`.../ss/`、`.../tgdb/`、`.../local/`、`.../libretro/`）及非缓存路径（模板导入的 `media/...` 等）一律不动。

**Phase 3**：全部成功后写入 marker，日志输出"搬移目录 N 个 / 重写 game 行 M 条 / media_asset K 条 / 冲突 C 个"。

### 8.4 可恢复性论证

| 中断点 | 重启后行为 |
|---|---|
| Phase 1 中途（文件搬了一半） | 重扫：已搬的旧目录已不存在 → 跳过；半搬目录走逐文件合并；继续搬完 |
| Phase 1 完、Phase 2 前 | 旧目录已不存在 → Phase 1 无操作；Phase 2 按旧前缀重写全部 DB 行 |
| Phase 2 中途 | 已重写行不再匹配旧正则 → 跳过；未重写行继续；批次事务保证单批完整 |
| 全部完成 | marker 存在 → 直接跳过 |

文件只移动不删除内容（冲突保留两边），DB 只改路径前缀不改业务字段；迁移期间建议保留现有自动备份（`backup/`）。启动瞬间（文件已搬、DB 未改的窗口在 Web 端口对外服务前，外部不可见）。

### 8.5 其他用户升级（发布后老部署）

所有逻辑打包在 JAR/镜像内，对老用户同样**自动执行、零手工操作**：

1. 老用户升级动作只有替换 JAR 或 `docker compose pull && up -d`（Docker 的 `./data:/data` 卷保留 DB、`data/scraper/games`、`data/config/scraper-settings.json`）；
2. 新版本首次启动：`init.sql` 幂等建新表 → 账号层迁移（旧 SS 配置 → 第一条 SS 账号）→ `MediaPathLayoutMigration` 检测无 marker 自动迁移（先 H2 备份，再搬文件、重写 DB、写 marker）；
3. 没刮削过的老用户（无旧目录）：Phase 0 直接写 marker 结束；只刮过部分/自定义目录的：只动识别出的旧布局目录，其余不动并记日志；
4. 迁移完成后再次启动因 marker 直接跳过，不重复搬移/重写；
5. 回滚说明：旧版本程序只认 `{sys}/{ssGameId}` 旧布局，迁移后不能直接降级；如需降级，用 `data/backup/pre-media-path-*.zip` 恢复 DB 并把 `ss/`、`local/` 目录手工搬回旧位置（CHANGELOG / 升级说明中标注为破坏性布局变更）；
6. 启动日志明确输出迁移统计（搬移目录数 / 重写 game 行数 / media_asset 行数 / 冲突数 / 耗时 / 备份路径），便于用户确认与排障。

### 8.6 用户告知（三层，全部做）

| 层 | 时机 | 内容 | 落地 |
|---|---|---|---|
| ① 发布说明 | 升级前 | 媒体目录改源优先、首次启动自动迁移并自动备份 DB、首次启动稍慢、迁移后不可直接降级（回滚办法） | CHANGELOG / README / 升级说明（P7） |
| ② 启动日志 | 迁移时 | 横幅输出：备份路径、搬移目录数 / 重写 game 行 / media_asset 行 / 冲突数 / 耗时；失败输出告警「未迁移、旧数据未丢失、下次重启重试」 | `MediaPathLayoutMigration` 日志（P7） |
| ③ 应用内一次性提示 | 迁移完成后的首次页面打开 | 报告文件 `data/backup/pre-media-path-<ts>.json`（at / dirs / gameRows / assetRows / conflicts / backupFile / status）；`GET /api/system/media-path-migration` 返回最近报告 + 已读状态；`POST /api/system/media-path-migration/ack` 写已读标记 `media_path_source_ns_v1_ack`（`app_schema_migration`）；`index.html` 首次加载展示非阻塞提示条（成功=信息样式，含统计与备份路径；失败=告警样式），点「知道了」后不再出现 | P7 |

---

## 9. 实施分期（对应 todo）

| 阶段 | 内容 | 主要触点 |
|---|---|---|
| P1 账号层 | `media_source_account` DDL + model/mapper/service（加密/掩码/默认/并发）+ 旧 SS JSON 迁移 + 兼容门面 | init.sql、model/MediaSourceAccount、mapper、MediaSourceAccountService、迁移监听器、ScraperSettingsServiceImpl 适配 |
| P2 源/账号 API + 设置页 | `/api/scrape-sources`、`/api/source-accounts*`、system-settings.html「添加刮削源」+ 已添加列表 | Controller、system-settings.html、locales |
| P3 SPI v2 拆分 | Provider 接口 v2、ScrapeContext、SourceDescriptor/FieldSpec、MediaJobParams.options/accountId、执行器通用化、SS afterInfoApplied | MediaSourceProvider、MediaJobExecutor、ResolveResult、SsProvider 改造 |
| P4 配额/并发/调度 | QuotaSnapshot + SourceQuotaRegistry、UnifiedScheduler 按账号 Map 并行、JobControl、reorder/pauseAll/listZones、submit 校验 | UnifiedScheduler、JobControl、MediaJobService、MediaJobController、ScrapeStatus 门面 |
| P5 前端 | 按钮统一「刮削」+ 选源/账号弹窗 + schema 渲染（三页面）；media-download 配额面板按账号、任务卡源/账号徽标、拖拽按账号 | game-list/platform-management/game-edit/media-download、共享 JS、locales |
| P6 TgdbProvider | 端点/鉴权/字段映射/媒体映射/平台映射种子/字典缓存/配额回写/403 处理/并发配置/相对路径 `tgdb/...` | TgdbProvider、tgdb-platforms.json、media_source_platform_map 种子 |
| P7 路径迁移与收尾 | 新布局 PathResolver、MediaPathLayoutMigration（含 H2 备份 / 日志横幅 / 报告 JSON / 告知接口 / 首页提示条）、CHANGELOG 与 README 升级说明 / MediaCacheService/cleanup/migrateLocal 适配、硬编码源清理、回归测试 | PathResolver、迁移类、MediaPathMigrationController、index.html、MediaCacheService、MediaJobService、文档 |

依赖：P1 → P2；P1+P3 → P4；P3+P4 → P5；P3 → P6（P6 可与 P4/P5 交错）；路径布局（P7 前半）可与 P1 并行落地，风险隔离，建议**优先落地路径迁移**再做 SPI 改造（迁移只动路径前缀，不依赖新 SPI）。

---

## 10. 验收 / 回归要点

- 账号：多 SS 账号 + 多 TGDB key；默认/启用/删除/测试；旧配置自动迁移；秘密不回传前端。
- 调度：两个不同账号任务同时运行；同账号第二任务排队自动接力；拖拽同账号让位/跨账号不受影响；停止/恢复/删除/暂停全局按钮正常；运行区多卡显示源+账号。
- 刮削弹窗：按源切换选项；SS 行为与改造前一致（jeuInfos 一次多产）；TGDB 选项无语言/地区、字段缺 rating。
- TGDB：hash/uid/name/id 四条识别路；banner→marquee；无 rating/genreid；平台映射缺失时明确提示；额度随响应更新、耗尽自动停止。
- 配额面板：SS/TGDB 两源并存显示正确；状态（使用中/空闲）随任务变化。
- 迁移：造旧布局样本（`{sys}/{id}/`、`{sys}/local/{stem}/` + DB 旧路径）启动后目录/字段/索引全部指向新布局；中断续跑验证（手工删 marker 或模拟半搬目录）；重复启动幂等。
- 告知：老用户升级首次打开页面出现一次迁移提示条（含统计与备份路径），点知道了后不再出现；启动日志有横幅统计；迁移失败时提示条为告警样式且下次重启重试；CHANGELOG/README 含升级须知。
- 回归：failed_urls 重试、B3 当前文件停止边界、404 节流、manifest 缓存与 cached 标记、`migrateLocalToMatchedDir`、导出模板媒体复制、清缓存功能。

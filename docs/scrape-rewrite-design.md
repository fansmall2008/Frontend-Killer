# 刮削重写设计文档（缓存导入机制 + 下载机制）

> 来源：`output/scrape-rewrite-requirements.md`（R1–R12、A–E 全部 ✅ 定稿）
> 状态：已实施（P1–P5 于 2026-12-23 提交 `1604dba`）。后续 2.1 多源改造在此基础上调整了 §8.1 的媒体目录布局（见下方 8.1 注记与 `scrape-multi-source-design.md` §8）。
> 约束速记：无 SS 必须能工作（SS 是可选 Provider，不是地基）；核心系统零 SS 词汇；
> 本地匹配必须 100% 精确（serial → crc32 → stem；名称模糊不做；改版 ROM 不做本地匹配）；
> 页面改动已放开（三区拖拽任务页）；文件布局 SS 沿用不动、新源各自命名空间。

---

## 1. 总览

重写两套机制：

| 机制 | 旧实现（全废） | 新实现 |
|---|---|---|
| 下载机制 | `media_download_task` + `scrape_task(MEDIA_DOWNLOAD)` + `ScrapeWorkerPool` 常驻监听 + 平台轮转 | `media_job`（任务批次）+ `media_job_item`（游戏级项）+ 统一调度器 + 三区拖拽 UI |
| 缓存导入机制 | 只有 SS 缓存（`{ssSystemId}/{ssGameId}/`），无多源、无身份、无恢复关联 | 游戏身份模型 + 媒体资产索引 + source 区分 + Libretro 导入 + R3 手动关联 |

架构分层（自顶向下）：

```
用户请求（平台页/列表页/工具页）
   ↓ 统一提交入口（游戏范围 + 媒体类型 + overwrite + 可选 source + region）
MediaJobService（任务批次：三区状态机，全局同一时刻只跑 1 个 job）
   ↓
UnifiedScheduler（统一调度器：并发上限由源声明；maxthreads=0 直接拒绝）
   ↓  job 内按游戏 item 并行（池大小=源并发），item 内媒体项目串行
MediaSourceProvider SPI ── SsProvider（黑盒） / LibretroProvider（本地）
   ↓
GameIdentityService（serial → crc32 → stem 匹配链）
MediaAssetService（media_asset 索引 + 原子落盘 + 缓存找回/R3）
```

---

## 2. 数据模型

> **schema 落地方式（勿忘）**：项目 Flyway 已禁用，唯一 schema 来源是
> `src/main/resources/sql/init.sql`（`DatabaseInitializer` 启动时全量/幂等执行）。
> 所有新表/新列 DDL 追加到 init.sql 末尾（`CREATE TABLE IF NOT EXISTS` / `ALTER TABLE ... ADD COLUMN IF NOT EXISTS` / 索引同理）。

### 2.1 游戏身份三表（R11）

```sql
CREATE TABLE IF NOT EXISTS game_identity (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    name        VARCHAR(255),                       -- 概念游戏名（展示用）
    created_at  TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS identity_key (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    identity_id BIGINT NOT NULL,
    key_type    VARCHAR(16) NOT NULL,               -- serial | crc32 | stem
    key_value   VARCHAR(255) NOT NULL,
    created_at  TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (key_type, key_value)
);

CREATE TABLE IF NOT EXISTS identity_source_id (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    identity_id    BIGINT NOT NULL,
    source         VARCHAR(32) NOT NULL,            -- ss | libretro | ...
    source_game_id VARCHAR(64) NOT NULL,
    extra          VARCHAR(512),                    -- 如 ss 的 systemId
    created_at     TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (source, source_game_id)
);
```

约束与规则：
- `UNIQUE(key_type, key_value)` 保证「100% 精确命中，一个标识值只指向一个身份」。
- 匹配链固定顺序：`serial → crc32 → stem`；名称模糊不做；改版 ROM 放弃本地匹配（不做归并/别名挂接）。
- **匹配时检查**：`game` 行**不加** identity_id 字段；每次使用都按匹配链临查 identity（重导入/重建平台后自动重建关联）。
- `stem` 归一化：取 ROM 文件名去扩展名；跨平台同名由 `key_value = "{平台锚点}:{stem}"` 归组（平台锚点取 ssSystemId 或 platform_id，避免同名误配）。
- `key_value` 归一化：crc32 去 0x/前导零/大写；serial 去空白转大写；stem 原样（比较时不区分大小写）。
- identity 1:N 挂多个 key（原版 crc、改版 crc、serial、stem 都可挂同一身份）。

### 2.2 媒体资产索引 `media_asset`（R5/R11/E1）

R11 草案的「game × mediaType × source → 文件」权威索引，落地为挂 **identity**（稳定）而非 game 行（会重建）：

```sql
CREATE TABLE IF NOT EXISTS media_asset (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    identity_id BIGINT,                             -- 归属身份（可空=未识别，仅入缓存）
    source      VARCHAR(32) NOT NULL,               -- ss | libretro
    media_type  VARCHAR(64) NOT NULL,               -- nomcourt（如 box-2D）
    region      VARCHAR(16),                        -- 区域（R6 保留概念）
    file_path   VARCHAR(1024) NOT NULL,             -- 缓存库内路径（./data/scraper/games/...）
    file_size   BIGINT DEFAULT 0,
    created_at  TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (source, file_path)
);
CREATE INDEX IF NOT EXISTS idx_media_asset_identity ON media_asset(identity_id, source, media_type);
```

- source 是一等字段（R5）：两套来源分别入库、分别落盘、不设优先级（E1）；关联/覆盖由用户勾选决定。
- 只索引媒体文件；文字信息不进缓存（C3/A2）。
- 删除游戏/平台**不删** media_asset 与磁盘文件（C4）；清理另做入口。

### 2.3 任务模型 `media_job` / `media_job_item`（R10）

```sql
CREATE TABLE IF NOT EXISTS media_job (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    source        VARCHAR(32) NOT NULL,             -- 发起源（ss / libretro / future）
    params_json   CLOB,                             -- 请求快照：gameIds/范围、mediaTypes、overwrite、region、fieldsToUpdate、preserveLocalData
    status        VARCHAR(16) NOT NULL,             -- RUNNING | PENDING | STOPPED | COMPLETED | FAILED
    sort_order    INT DEFAULT 0,                    -- 区内排序（拖拽）
    total_games   INT DEFAULT 0,
    done_games    INT DEFAULT 0,
    failed_games  INT DEFAULT 0,
    error_message VARCHAR(1000),
    created_at    TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    started_at    TIMESTAMP,
    finished_at   TIMESTAMP,
    updated_at    TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS media_job_item (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    job_id        BIGINT NOT NULL,
    game_id       BIGINT NOT NULL,
    platform_id   BIGINT,
    status        VARCHAR(16) NOT NULL,             -- PENDING | RUNNING | DONE | PARTIAL | FAILED | SKIPPED | STOPPED
    failed_urls   CLOB,                             -- 失败 URL 复用（B4）：JSON 数组 [{mediaType,url,region}]
    error_message VARCHAR(1000),
    order_index   INT DEFAULT 0,
    created_at    TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_media_job_status_sort ON media_job(status, sort_order);
CREATE INDEX IF NOT EXISTS idx_media_job_item_job ON media_job_item(job_id, status);
CREATE INDEX IF NOT EXISTS idx_media_job_item_game ON media_job_item(game_id, status);
```

- 一次用户请求 = 一个 `media_job`（任务=请求批次）。UI 三区 = `RUNNING`（正在下载，全局唯一）/ `PENDING`（待下载）/ `STOPPED`（停止）。
- 新模型**统一承接**文字字段刮削 + 媒体下载（旧 `scrape_task` 信息刮削监听一并废弃）：item 执行时先向 Provider 取游戏信息（文字字段写入仍受现有 `fieldsToUpdate` / `preserveLocalData` 语义控制），再按媒体类型逐项下载/关联。缓存命中范围仍只限媒体（C3）。
- 去重（A3）：提交时该 game 已有 `PENDING/RUNNING` item → 跳过并在响应中报告 skipped。
- 已刮削游戏重复请求（A4）：不勾 overwrite 时按 R2 语义——文件已存在则直接关联，缺失才下载。

### 2.4 `game` 表新增列（R12）

```sql
ALTER TABLE game ADD COLUMN IF NOT EXISTS crc_file_size  BIGINT DEFAULT NULL;   -- 算 CRC 时 ROM 文件大小
ALTER TABLE game ADD COLUMN IF NOT EXISTS crc_file_mtime BIGINT DEFAULT NULL;   -- 算 CRC 时 ROM 修改时间
```

用途：CRC 懒算缓存有效性指纹（见 §7）。`game.crc32`、`game.disc_serial` 字段沿用。

### 2.5 删除清单（D1 全废）

| 项 | 处置 |
|---|---|
| `media_download_task` 表 + `MediaDownloadTaskMapper` + `MediaDownloadTask` 模型 | 删（init.sql 加 `DROP TABLE IF EXISTS media_download_task`） |
| `scrape_task` 表 + `ScrapeTaskMapper` + `ScrapeTask` 模型 | 删（同上 DROP） |
| `ScrapeWorkerPool` 双常驻监听（scrape-listener / media-download-listener） | 删 |
| `MediaDownloadServiceImpl` 旧下载队列逻辑、MEDIA_DOWNLOAD 死代码 | 删 |
| `/api/media-download/*`、`/api/tasks/*` 中媒体下载子接口、`/api/scraper/*` 旧进度接口 | 删（页面同步改造，无兼容要求） |
| 自动缓存开关 `auto_cache_game_info` | 砍（A1） |

`game_manifest`（SS jeuInfos 缓存）**保留**：属于 SS Provider 私有存储；C4 规定删除不清；导出找齐继续使用；不进公共层。

### 2.6 系统表彻底落地（R13）

用户补充确认：system 表彻底落地，不再从 SS 获取，只留基础信息。

- `scraper_system` → **本地系统字典**（只留基础信息）：
  - 保留列：`system_id`（编号）、`parent_id`、`name` 及多语言名、各前端别名（`nom_eu/us/launchbox/hyperspin/recalbox/retropie/noms_commun`）、`company`、`type`、`release_year`、`end_year`、`rom_type`、`support_type`、`extensions`
  - 砍列（SS 味字段）：`icon_url`、`media_scraped`
  - 数据源唯一 = 内置 `/data/system-baseline.json`（启动全量落库，**无网络**）；删掉「回退 SS API 拉列表」（`fetchAndSaveSystems`）与 `fetchSystemDetails`
- `platform.system_id` 语义 = 绑定**本地系统编号**（不再是「绑定 SS 系统」）；SS Provider 内部拿它当 `systemeid` 参数用（编号体系与 SS 一致，映射即编号本身）
- 系统媒体抓取（平台图标/系统视频）：**保留，收进 SS Provider 作为可选能力**（选项 A）——有 SS 账号可用；无 SS 时图标走手动上传；`logoRegion` 目录照旧（E2 仍成立）

---

## 3. 游戏身份链路（R11/C1）

- **建身份时机**：新游戏行入库 / 存量回填 / Libretro 导入 / 关联缓存时，按匹配链临查 identity：
  1. `serial`（`game.disc_serial` 光盘 serial，白名单系统提取）
  2. `crc32`（`game.crc32`，按 R12 懒算）
  3. `stem`（`PathResolver.extractGameStem(game)` + 平台锚点）
  命中 → 复用该 identity；未命中 → 新建 `game_identity` + 写入命中的 key。
- **挂源 ID**：见 identity 时把已知源 ID 写 `identity_source_id`（SS：`source='ss', source_game_id=ssGameId, extra=systemId`；Libretro：`source='libretro'`）。
- **缓存找回（C1）**：重导入/重建平台后新行按链临查 identity → 拿 `identity_source_id(ss)` 的 ssGameId → 定位旧目录 `{ssSystemId}/{ssGameId}/`（SS 布局不动）。天马包无 crc 由 stem 兜底。
- **改版 ROM**：放弃本地匹配——不归并、不挂别名；匹配必须 100% 正确。
- **存量回填（C1，要做）**：启动后一次性 migration step（幂等，`DataInitializer` 后执行；或手动接口触发）：遍历现有 game 表，用 `ss_game_id` / `crc32` / `disc_serial` / stem 建 identity + key + source_id。测试时会用到。

---

## 4. 源 Provider 抽象（R11）

```java
public interface MediaSourceProvider {
    String sourceId();                          // "ss" | "libretro"
    boolean isAvailable();                      // 凭据/配置就绪（无 SS 账号 → 不可用，不阻塞其它源）
    int declareConcurrency();                   // 本时刻并发上限（SS=maxthreads；libretro 本地=N；0=拒绝）
    /** 认游戏 + 取信息 + 返回媒体清单（可含文字字段，由调用方按 fieldsToUpdate 决定写不写） */
    ResolveResult resolve(Game game, GameIdentity identity, ResolveOptions opts);
    /** 按清单项取件到目标路径（SS=HTTP GET；libretro=本地复制） */
    FetchOutcome fetch(MediaItem item, Path targetPath, boolean overwrite);
}
```

规则：
- **SS Provider 黑盒**：jeuInfos 请求/认证/URL 构建/媒体清单解析/maxthreads 读取/429·430·431 语义全部收在内部；核心系统不出现 ssSystemId 做目录键、不假设 maxthreads 等 SS 词汇。
- 错误/限流语义由 Provider 声明（`isRateLimit(code)` 等），调度器按声明执行外层保护。
- 本地缓存 = 一种「离线源」（无网络、并发按本地 IO 定），支撑 R3 关联。
- 无 SS 账号/未配置：`isAvailable()=false`，其它源（Libretro 导入、关联缓存）照常工作。

---

## 5. 统一调度器与任务模型（R1/R7/R8/R10/B1–B5/D4）

### 5.1 统一调度器（D4）

- 原 `ThreadResourceManager` 与「进程数由源决定」**合并为一个统一调度器**：
  - 并发上限由当前源 `declareConcurrency()` 声明；SS 从最近一次 ssuser 响应更新 maxthreads。
  - **maxthreads=0 → 直接拒绝启动任务**（明确报错，不静默挂起）。
  - 429/430/431 限额暂停、404 过多停止、客户端限流（RateLimitCounter）、配额面板（ScrapeStatus 唯一配额源）全部保留（D3）。
- 全局同时只跑 **1 个 job**（RUNNING 唯一）；job 内按游戏 item 用进程池并行（池大小=源并发）；**item 内媒体项目串行**（B1）。

### 5.2 三区状态机与操作（R10）

| 区 | 状态 | 说明 |
|---|---|---|
| 正在下载 | RUNNING | 全局唯一；被删除/停止/完成后，待下载区第一条自动顶上 |
| 待下载 | PENDING | 按 sort_order 排序；新任务入队尾；可拖拽 |
| 停止 | STOPPED | 停止/暂停的任务；**恢复 = 从停止区手动拖回待下载区**（位置用户定） |
| 终态 | COMPLETED / FAILED | 完成后离开三区（进度与历史保留在表） |

- **任务级操作只有三个：停止、恢复、删除**（暂停=停止，不再区分两个概念）。
- **停止/暂停语义**：等当前正在下载的文件完成（B3）；任务循环在每个文件边界检查停止标志。
- **删除**：不等，直接停止；**正在下载中的文件直接删**；**已下载的文件弹窗问用户「删还是保留」**（`DELETE ?deleteDownloaded=true|false`）。
- **拖拽**：跨区/区内拖拽 → 前端提交整表 `PUT /api/media-jobs/reorder`（`[{id, status, sortOrder}]`）。拖入 RUNNING 区时原 RUNNING 降回 PENDING（顶回待下载区顶部）。
- **全局控制**：暂停（当前 RUNNING 进停止区）、恢复（停止区最近一个恢复）。
- **重启恢复（B2）**：应用启动时把残留 `RUNNING` 全部置 `STOPPED`（停止所有等用户操作），`PENDING` 保持原顺序不动——**队列顺序和完整度不能变**；写日志一句「有未完成的媒体刮削任务因意外停止」（小铃铛从简，打日志即可）。不自动开始。
- **恢复时重查并发（R8）**：从停止区拖回/恢复时按源当前状态重新取并发（SS 重查 maxthreads），谨防「下载前是一个值、恢复后是另一个值」。
- **失败重试（B4）**：部分失败 item 标 `PARTIAL/FAILED`；`failed_urls` 保留失败 URL（JSON）；重试入口照旧——重试时直接复用 failed_urls 不重新查询清单。

### 5.3 请求参数（R1/A2）

统一提交参数：`source`、游戏范围（platformId / gameIds / 筛选器 filters）、`mediaTypes`（刮削项目=媒体类型）、`overwrite`（复用刮削页现成「覆盖已存在的媒体文件」）、`region`（R6 保留区域概念，可设优先级）、`fieldsToUpdate`/`preserveLocalData`（文字字段级控制，现有语义保留）。

---

## 6. 下载引擎（R2/D2/D3）

- **R2 覆盖语义**（复用现有 `overwrite` 复选框）：
  - 不勾：下载进程发现文件已存在 → **不下载**，直接把已有文件入库关联（登记 game 媒体字段 + media_asset）。
  - 勾：重新下载并覆盖旧文件。
- **D2 原子落盘**：写入 `{target}.{uuid}.tmp` → 完成后 `Files.move(ATOMIC_MOVE, REPLACE_EXISTING)` 改名到目标；失败/中断删除临时文件（不留半截被误判「已存在」）。可参考现有 `variant/AtomicOutput` 先例。
- **D3 外层保护**：429/430/431 限额暂停、404 过多停止、客户端限流、配额面板刷新——全部保留（由 Provider 声明语义 + 调度器执行）。
- **R12 CRC**：见 §7。

---

## 7. CRC 取值策略（R12）

- **时机**：首次真正需要时（本地匹配 / 刮削开始 / 关联缓存 / 建 identity）算一次；**不是导入时同步算，也不是每次刮削重算**（砍掉「刮削每次重算」）。
- **缓存 + 指纹**：算一次写入 `game.crc32` + `crc_file_size` + `crc_file_mtime`；每次用前比对 `(size, mtime)`：一致直接用库存值；变了视为文件被换 → 重算。
- **按平台分级**：
  - 卡带/小文件：随时可算。
  - 压缩包：zip entry CRC 从 zip 头直接读（免解压）；街机 zip 自身 CRC 读流。
  - 光盘/大文件：serial 提取优先（白名单）；CRC 只在 serial 无效/确实需要时懒算；黑名单不做。

---

## 8. 缓存导入机制（R3/R4/R5/R6/C2–C5/E1/E2）

### 8.1 缓存库布局

| 源 | 布局 | 说明 |
|---|---|---|
| SS（现状不动，方案 1） | `./data/scraper/games/{ssSystemId}/{ssGameId}/{type}.{ext}` | 已匹配 SS |
| SS 未匹配 | `./data/scraper/games/{ssSystemId}/local/{stem}/{type}.{ext}` | 现状 local 兜底 |
| Libretro（新，C2 复制入库） | `./data/scraper/games/libretro/{libretroPlatform}/{stem}/{type}.{ext}` | 按统一布局复制一份，独立寿命（包删了缓存还在） |
| 未来新源 | `./data/scraper/games/{source}/...` 各自命名空间 | `media_asset.file_path` 为权威索引 |

> **2.1 注记（源优先布局）**：多源改造已把上述布局统一为**源优先**：`data/scraper/games/ss/{sys}/{ssGameId}/`、`data/scraper/games/tgdb/{sys}/{tgdbId}/`、`data/scraper/games/local/{sys}/{stem}/`、`data/scraper/games/libretro/...`。首次启动自动幂等迁移（H2 备份 → 搬目录 → 重写 `media_asset.file_path` → marker `media_path_source_ns_v1`），详见 `scrape-multi-source-design.md` §8 与 `CHANGELOG.md` 2.1。

- `{type}` = MediaType.nomcourt；`{ext}` 保持原扩展名。
- 原子落盘对复制同样生效（tmp + move）。
- R6：游戏媒体保留区域概念（可多区域、可设优先级），region 存 media_asset.region 并可参与 file_path 约定；E2：平台图标/系统媒体继续沿用 `logoRegion` 目录不动（`/scraper/system/{systemId}/{logoRegion}/...`）。

### 8.2 R4 Libretro Thumbnails 导入（仅加入缓存）

- 定位：**选 A——仅加入缓存，不主动改游戏**。导入后写 `media_asset(source='libretro')`，game 表媒体字段不动。
- 输入：Libretro Thumbnails 包目录（`<平台>/Named_Boxarts/<游戏名>.png` 等）。
- 类型映射（基础 4 类，可扩展）：

| Libretro 目录 | MediaType.nomcourt |
|---|---|
| Named_Boxarts | box-2D |
| Named_Snaps | ss |
| Named_Titles | sstitle |
| Named_Logos | wheel |

- 入库时尝试按 stem 匹配 identity（匹配不上也照常入缓存，identity_id 留空）。

### 8.3 R3「关联媒体缓存文件」（游戏列表页新功能）

- 入口形态：**单游戏 / 批量（选中）/ 整个平台** 都做。
- 使用时**必须选择 source 源**（如 ss / libretro）——即可用的源列表下拉。
- 行为：**默认只补缺失**；提供「覆盖 or 不覆盖」选项给用户勾选。
- 关联 = 给选定游戏按匹配链临查 identity → 找该身份名下所选 source 的缓存文件（media_asset + 布局目录）→ 写入 game 表媒体字段（只写媒体，文字字段不动，C3）。
- 不涉及下载（纯本地文件引用）；同步执行即可。
- E1：不设 source 优先级——用户选哪个源就按哪个源关联；是否覆盖旧数据由勾选决定。
- C5：**手动**——重导入/重建平台后**不做自动关联**，仅靠此按钮触发。

### 8.4 删除处置（C4）

- 删单个游戏 / 删平台：**不删**磁盘缓存文件、`media_asset`、`game_manifest`、`game_identity`（配合恢复关联）；孤儿文件清理另做入口。

---

## 9. 接口设计

### 9.1 新接口

| 方法/路径 | 说明 |
|---|---|
| `POST /api/media-jobs` | 统一提交刮削任务：`{source, platformId?, gameIds?, filters?, mediaTypes[], overwrite, region?}` → 创建 job（去重/拒绝 maxthreads=0 的处理在此返回错误） |
| `GET /api/media-jobs` | 三区列表（按 status 分组 + 计数 + 当前 job 进度），供三区拖拽页 |
| `GET /api/media-jobs/{id}` | job 详情 + item 列表 + 失败项 |
| `POST /api/media-jobs/{id}/stop` | 停止（当前文件完）→ 进停止区 |
| `POST /api/media-jobs/{id}/resume` | 恢复（移回待下载区末尾；重查源并发） |
| `DELETE /api/media-jobs/{id}?deleteDownloaded=true\|false` | 删除任务（含删正在下载文件；已下载文件按参数删/留） |
| `PUT /api/media-jobs/reorder` | 拖拽整表提交（跨区/区内 + sortOrder） |
| `POST /api/media-jobs/pause-all` / `resume-all` | 全局控制 |
| `POST /api/media-cache/relink` | R3 关联缓存：`{scope: gameId\|gameIds\|platformId, source, overwrite}` |
| `GET /api/media-cache/sources` | 可用 source 列表（R3 下拉用） |
| `POST /api/media-cache/libretro/import` | R4 Libretro 导入：`{path, platformId?}` |

### 9.2 保留的旧接口

- 单游戏搜索 `POST /api/scraper/search`（jeuRecherche）、`apply-ss-candidate`（候选应用）、失败重试入口语义（迁到新 job 的 failed_urls 复用）。
- 信息类设置/系统匹配页面接口不动（系统匹配绑定本地系统字典编号）；系统字典查询接口保留；系统媒体抓取接口保留但归 SS Provider 可选能力（无 SS 不可用）。

### 9.3 删除/废弃（D1）

- `/api/media-download/*` 全部、`/api/tasks/*` 媒体下载子接口、`/api/scraper/*` 旧进度与队列接口（thread-status / platform-progress / pause-all 等 → 由 media-jobs 新接口替代）。

---

## 10. 页面改造

| 页面 | 改造 |
|---|---|
| `media-download.html` | **重做为 Steam 式三区拖拽任务页**：正在下载（1 个，含进度）/ 待下载 / 停止；鼠标拖拽跨区/区内排序；全局暂停/恢复；任务删除弹窗（问「已下载文件删还是保留」） |
| `game-list.html` | 新增「关联媒体缓存文件」入口：单行按钮 + 批量选中操作；弹窗选 source + 覆盖选项 |
| `platform-management.html` | 新增平台级「关联媒体缓存文件」入口（同上弹窗） |
| `data-import.html` | 新增「Libretro Thumbnails 导入」区块（选目录 + 执行 + 结果统计） |
| `task-management.html` | 保留（非媒体类后台任务）；媒体任务的旧展示入口移除 |
| 刮削设置/自动缓存 | 移除 `auto_cache_game_info` 开关（A1） |
| `scraper-system-list.html` | 系统字典只读本地（无 SS 拉取）；系统详情拉取（icon_url 等）移除；系统媒体刮削保留（归 SS Provider 可选能力，无 SS 不可用） |

---

## 11. 实施顺序

| 阶段 | 内容 | 验收 |
|---|---|---|
| P1 身份层 | init.sql 建三表 + `GameIdentityService`（匹配链）+ CRC 懒算服务（R12）+ 存量回填 | 旧库启动回填后 identity 可查；匹配链命中正确 |
| P2 任务/调度 | `media_job`/`media_job_item` 建表 + 统一调度器 + SsProvider 迁移 + 原子落盘 + media-jobs API | 提交→三区流转；停止/恢复/删除/断电恢复符合语义 |
| P3 缓存导入 | `media_asset` + Libretro 导入 + R3 relink API | 导入仅入缓存；relink 单/批/平台按 source 关联 |
| P4 页面 | 三区拖拽页 + 列表/平台关联入口 + 导入区块 | 浏览器手工验收全流程 |
| P5 清理 | 删旧表/旧类/旧接口/旧页面逻辑（§2.5） | 全量编译通过；无残留引用 |

---

## 12. 关键映射（需求 → 设计落点）

| 定稿项 | 落点 |
|---|---|
| R1/R10/R7/R8/B1–B5 | §5 任务模型 + 三区状态机 |
| R2/D2/D3 | §6 下载引擎 |
| R3/R4/R5/R6/C2–C5/E1/E2 | §8 缓存导入机制 |
| R9/R11/C1 | §2.1/§3 身份模型 + §4 Provider 抽象 |
| R12 | §7 CRC 策略 + game 新增两列 |
| A1–A4 | §2.5 删除清单 + §5.3 参数 + §5.2 去重/补缺 |
| D1/D4 | §2.5 删除清单 + §5.1 统一调度器 |
| R13 | §2.6 系统表彻底落地 |

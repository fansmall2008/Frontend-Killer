# 使用指南：从导入到导出的完整流程

本指南以**数据流水线**为核心，介绍 Frontend-Killer 2.1 从获取数据到导出的完整流程。界面支持简体中文 / English / 日本語。

> 首次启动请先登录（见 [配置说明](Configuration)），登录后进入模式选择页 `/`：
> - **整理模式** `/curator` — 导入、刮削、编辑、导出
> - **游戏模式** `/gamemode` — 浏览器直接运行游戏（2.0+）
> - **大屏幕模式** `/bigscreen` — 掌机 / DIY 街机 / 瘦客户端的全屏手柄界面（2.0.3+）

---

## 📥 阶段一：获取数据

### 1.1 导入游戏

进入「整理模式 → 数据导入」，导入方式有两种：

#### 方式一：模板方式（推荐）

**说明**：使用 v3 JSON 导入模板（位于 `data/rules/import/`，仓库源在 `rules/import/`），按模板规则解析数据文件并匹配媒体文件。

**内置模板**：ES-DE（esde-v3）、RetroArch（retroarch-v3）、Pegasus（pegasus-v3）、RetroBat（retrobat-v3）、EmuELEC（emuelec-v3）、Skraper-ES（skraper-es-v3）、WebGamelistOper（webgamelistoper-v3，可无损往返）。

**特点**：灵活、模板可自定义、支持复杂媒体匹配与多盘（`.m3u`）展开。

> 📎 模板格式参考：`docs/v3-templates-cn.md`、`docs/v3-import-template-guide-cn.md`

#### 方式二：无数据文件导入

**适用场景**：没有 gamelist 等数据文件的纯 ROM 集合。

**说明**：只扫描 ROM 目录并按文件名生成游戏条目，媒体可通过规则匹配；无法获得描述等元数据（可后续刮削补全）。

> 注意：导入游戏集合时无需提前创建平台，导入动作会自动创建或复用平台。

### 1.2 刮削元数据与媒体（2.1 多源）

**入口**：平台管理页 / 游戏列表页的「刮削」按钮（先选**数据源 + 账号**，再按该源选项渲染表单），或「媒体下载」任务页（`/curator/media-download`）。

- **数据源**：ScreenScraper（SS）、TheGamesDB（TGDB）。在「系统设置 → 刮削与媒体 → 刮削源账号」中添加账号（同源可添加多个，凭据加密存储，可设默认/启用/测试）。
- **并发**：SS 由服务端 `maxThreads` 决定；TGDB 账号可设 1–10（默认 5）。每个账号同时只跑 1 个任务，不同账号可并行。
- **任务页**：三区拖拽（正在下载 / 待下载 / 停止），支持停止、恢复、删除（可选删除已下载文件）、全部暂停/恢复，卡片显示源 + 账号 + 额度（SS 每日 / TGDB 月度）。
- **媒体目录（源优先）**：`data/scraper/games/ss/{sys}/{ssGameId}/`、`tgdb/{sys}/{tgdbId}/`、`local/{sys}/{stem}/`、`libretro/...`。升级 2.1 首次启动会自动迁移旧目录（先备份 H2 到 `data/backup/pre-media-path-*.zip`，首页会显示一次性迁移提示，确认后 `POST /api/system/media-path-migration/ack` 关闭）。

### 1.3 媒体缓存工具

在「媒体下载」页或相关入口可以：

- **关联媒体缓存文件（relink）**：单游戏 / 批量 / 整个平台，选择 source，默认只补缺失，可选覆盖。
- **Libretro Thumbnails 导入**：把 `Named_Boxarts` / `Named_Snaps` / `Named_Titles` / `Named_Logos` 包导入缓存（不改动游戏字段，之后可用 relink 关联）。
- **缓存清理**：系统设置 → 数据与维护 → 缓存清理，按范围删除已下载媒体/孤儿缓存；不会删除平台/游戏记录、文字信息、`field_translation` 或 rom-db。

---

## 🔧 阶段二：数据加工

### 2.1 平台编辑与管理

| 功能 | 说明 |
|------|------|
| 查看 | 查看平台详情和游戏列表 |
| 编辑 | 修改平台名称、路径、绑定系统等信息 |
| 删除 | 删除平台及其游戏（谨慎操作；不删除磁盘媒体缓存） |
| 刮削 | 对平台内游戏发起刮削/媒体任务（2.1 先选数据源与账号） |
| 分离 / 合并 | 平台合并（数据合并）与按条件分离游戏子集 |

### 2.2 游戏信息编辑

- 游戏列表支持搜索、筛选（平台、开发商、类型、刮削状态等）、批量编辑、批量删除、批量迁移。
- 游戏编辑页可修改名称/译文、描述/译文、开发商、发行商、类型、人数、评分、日期、语言、区域、排序名、媒体路径等。
- **临时子集**：可把筛选出的游戏建为临时子集，在子集中任意编辑后同步回原平台，不影响原数据。

### 2.3 数据清洗

- 筛选出无效游戏（如文件不存在）后勾选删除。
- 用搜索/筛选查找重复或命名不统一的条目。

### 2.4 翻译游戏信息

- **工具箱 → 翻译工具**（`/curator/tools`）：批量翻译游戏 `name` / `desc` 与 ROM-DB `game_name` 到目标语种，结果写入 `field_translation`。
- 需要先在翻译工具里配置引擎（任意 OpenAI 兼容接口或自定义 raw JSON 服务），配置存于 `data/rules/translation-config.json`。
- 导出模板 `esde-v3-translated` / `pegasus-v3-translated` 可选择语种使用译文。

---

## 📤 阶段三：数据导出

### 3.1 选择导出模板

内置 v3 导出模板（`data/rules/export/`）：

| 模板 | 适用前端 | 说明 |
|------|---------|------|
| ES-DE（esde-v3 / esde-v3-translated） | PC / Linux / 掌机 | `gamelist.xml` + `downloaded_media/`，支持译文版 |
| RetroArch（retroarch-v3 / retroarch-folder-v3） | 多平台 | `gamelist.xml` / 目录布局 |
| Pegasus（pegasus-v3 / pegasus-v3-translated） | 多平台 | Pegasus metainfo，支持译文版 |
| RetroBat（retrobat-v3） | Windows | 集成 RetroArch |
| EmuELEC（emuelec-v3） | 嵌入式 | 多模拟器支持 |
| USB Loader GX（usbloadergx-wii-v3） | Wii | DiscID 命名、WBFS 分割（需 wit） |
| games-media-v3 | 通用 | 仅 ROM + 媒体目录布局，不生成 gamelist |

### 3.2 配置导出选项

1. 点击左侧菜单「数据导出」
2. **选择平台 / 游戏范围**
3. **选择模板**
4. **设置输出路径**（默认 `data/output`）
5. **选择导出内容**：游戏列表文件、媒体文件、ROM 文件（按模板能力）
6. **高级选项**：媒体缩放规则、`.m3u` / `.cue` 处理、模板动作（format-convert：chdman / ffmpeg / ciso / ECM；wbfs-split）、导出语种

### 3.3 执行导出

1. 点击「开始导出」
2. 查看导出进度与结果
3. 导出完成后检查输出目录与导出日志

> 外部工具（chdman / ffmpeg / wit）在「系统设置 → 常规 → 环境预检」或工具箱中配置，未配置时相关导出动作会提示不可用。

---

## 🕹️ 阶段四：其他工作模式

### 4.1 游戏模式（2.0+）

- 进入 `/gamemode`，平台绑定刮削系统后自动映射到对应机种（共 36 种）。
- 支持多级平台目录、全局 BIOS 批量导入（文件 / 文件夹 / ZIP）与逐机种 BIOS 分组 / 核心选项设置。
- 玩家自备核心（`data/webplayer/cores`）与 BIOS（`data/bios/{systemKey}/`），本软件不提供。
- 三层设置：游戏设置 > 平台设置 > 系统设置 > 内置默认。

### 4.2 大屏幕模式（2.0.3+）

- 进入 `/bigscreen`，全屏手柄/键盘导航，适合掌机、DIY 街机、瘦客户端。

### 4.3 游戏服务 / Agent（2.1）

- 系统设置 →「游戏服务」：启用服务、生成注册码（新码会作废旧码）、管理设备（重命名 / 轮换令牌 / 吊销）。
- 远程 FK Agent 设备使用 `POST /api/agent/v1/register` + 注册码完成配对，随后用 Bearer 令牌访问平台、游戏、ROM 文件与媒体。契约见 `docs/agent-api-v1.md`，Java SDK 见 fkl-sdk 仓库。

---

## ⚙️ 阶段五：软件设置

- **常规**：运行环境、环境预检（chdman / ffmpeg / wit）、语言、主题包、音效。
- **刮削与媒体**：刮削源账号（添加 ScreenScraper / TheGamesDB 账号）、Libretro Thumbnails 导入、游戏列表展示设置、ROM 识别数据库导入（DAT）。
- **数据与维护**：备份 / 恢复 / 初始化数据库、缓存清理。
- **游戏服务**：Agent 游戏服务开关与设备管理。
- **关于与版权**：版本与第三方声明。

---

## 🔄 完整流水线示例

```
获取数据 → 刮削元数据/媒体 → 数据加工 → 数据导出 → 部署
     ↓             ↓               ↓            ↓
 模板导入      选源+账号        编辑/翻译     选模板
 无数据扫描    三区任务队列      临时子集      设选项
 Libretro 导入  relink 缓存      批量编辑      执行导出
```

## 📚 相关文档

- [安装指南](Installation)
- [配置说明](Configuration)
- [功能说明](Features)
- [导入模板](Import) / [导出规则](Export)
- [翻译配置](Translation)
- [故障排除](Troubleshooting)

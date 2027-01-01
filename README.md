<p align="center">
  <img src="unraid/icon.png" alt="Frontend-Killer" width="160">
</p>

<h1 align="center">Frontend-Killer</h1>

<p align="center"><b>A one-stop, web-based ROM curation &amp; play platform for retro game frontends</b><br>
organise · match · scrape · export · play — self-hosted on your NAS or home server</p>

<p align="center">
  <a href="https://hub.docker.com/r/fansmall/frontendkiller">Docker Hub</a> ·
  <a href="https://github.com/fansmall2008/Frontend-Killer/wiki">Wiki</a> ·
  <a href="https://github.com/fansmall2008/Frontend-Killer/blob/main/CHANGELOG.md">Changelog</a> ·
  <a href="https://github.com/fansmall2008/Frontend-Killer/tree/main/docs/software-guide">User Manual</a> ·
  <a href="https://github.com/fansmall2008/Frontend-Killer/blob/main/docs/agent-api-v1.md">Agent API v1</a> ·
  <a href="https://github.com/fansmall2008/fkl-hub">fkl-hub Desktop</a>
</p>

<p align="center">
  <b>Desktop users:</b> <a href="https://github.com/fansmall2008/fkl-hub">fkl-hub</a> — the Frontend-Killer desktop suite for Windows / Linux ·
  <a href="https://github.com/fansmall2008/fkl-hub/releases">Download</a>
</p>

**English** · [中文](#中文) · [日本語](#日本語)

---

## English

### About Frontend-Killer

**Frontend-Killer** (formerly *webGamelistOper*) is a one-stop, web-based **ROM curation & play platform for retro game frontends**. It brings scattered game collections and frontend data into one place: organise and manage game lists, identify ROMs locally, scrape metadata and media from multiple sources, export to any frontend through declarative JSON templates — and play the games directly in the browser with **Game Mode**. It is self-hosted and runs on a NAS or home server (Docker, JAR, fnOS, unRAID).

> **Desktop users — start here**: not here to study the code or run a standalone deployment (JAR / Docker / fnOS / unRAID)? Head to the **[fkl-hub](https://github.com/fansmall2008/fkl-hub)** repository and download the **complete FK desktop package** from **[fkl-hub Releases](https://github.com/fansmall2008/fkl-hub/releases)** (one package for Windows / Linux; requires Java 17+ — no JRE/JDK is bundled). fkl-hub is the desktop companion of Frontend-Killer: one Windows / Linux package bundling the full FK kernel, FK Guard (starts, stops and supervises the local FK server), the device agent (RetroArch detection, game files / BIOS cache, launching games on this PC) and **Big Screen Mode v2** (full-screen Chromium shell).

The root page `/` is a **mode selector** with three working modes:

- **Curator Mode** (`/curator`) — the metadata workshop
  - **Game list & platform management** — CRUD, search, multi-select filters and pagination; platform merge, separation and multi-level folders; a platform becomes playable in Game Mode once its scraper system is bound
  - **v3 template system** — field mappings, expressions, variables, conditions and output rules live in JSON templates while Java only executes them: 7 import templates (ES-DE, RetroArch, Pegasus, RetroBat, EmuELEC, Skraper-ES, WebGamelistOper) and 10 export templates (ES-DE, RetroArch, Pegasus, RetroBat, EmuELEC, USB Loader GX for Wii, games + media, with translated variants), plus "no data file" scanning and Libretro Thumbnails import
  - **Local matching (rom_db)** — import libretro-database (No-Intro / Redump) and ClrMamePro data; 16 whitelisted systems read their in-ROM identifier (SYSTEM.CNF, PARAM.SFO, IP.BIN, cartridge headers) in milliseconds, while every other system falls back to whole-file CRC32; near-miss candidates wait for manual confirmation
  - **Multi-source scraping** — ScreenScraper + TheGamesDB with per-source accounts (multiple accounts, default account, encrypted credentials, connectivity / quota tests); a unified media job queue (three-zone drag-and-drop: stop / resume / delete / reorder / pause-all / resume-all; failed-URL reuse, restart recovery, atomic writes) and a source-first media layout (`ss/`, `tgdb/`, `local/`, `libretro/`); media cache tools (relink, Libretro Thumbnails import, cache cleanup)
  - **AI translation** — game names and descriptions into 10 target languages with built-in Google / Microsoft / DeepSeek presets (including one-request "both" variants) or any OpenAI-compatible engine; translations live in a dedicated `field_translation` table
  - **Toolbox & diagnostics** — batch translation, ClrMamePro DAT generator, ROM variant conversion (`chdman` / `ffmpeg` / `wit` / ciso / ECM), runtime-form detection (EXE / Docker / JAR) and environment pre-checks
  - **Security** — full-site access authentication (login page, HttpOnly + SameSite cookie, 30-day sliding session) and a LAN-only reminder
- **Game Mode** (`/gamemode`) — play in the browser
  - Bundled **EmulatorJS 4.2.3** runtime with **36 supported systems** across Atari, Commodore, Arcade / MAME, Nintendo, Sega, Sony, NEC / Hudson Soft, SNK, Bandai, DOS, 3DO and ColecoVision
  - **No emulator cores or BIOS files are bundled** — players provide their own, and FK recognises, renames and archives them (multi-file / folder / ZIP; MD5 → canonical filename → normalised name → regex; green / yellow / red status lights)
  - **Three-tier settings** — Game settings > Platform settings > System settings > Built-in defaults, with inheritance hints, per-key merged core-options preview and source labels; per-system BIOS groups and core-option dropdowns
  - Game library with **hover preview cards** (video → cover → system icon, plus genre / players / developer / publisher / rating / description), a fullscreen play page with launch diagnostics, and COOP/COEP cross-origin isolation for multi-threaded cores (e.g. PSP, DOS)
- **Big Screen Mode** (`/bigscreen`, v2.1, in testing) — a 10-foot / gamepad UI for Steam Deck, Windows handhelds and DIY devices (TVs and TV boxes most likely will not work)

**Game Service / Agent API v1** — expose the library to external devices and services: pair codes and device management in System Settings → Game Service, admin API `/api/agent-admin/*`, device API `/api/agent/v1/*` (Bearer `fka_*` tokens; contract in `docs/agent-api-v1.md`), a **control channel** (SSE command stream, command result reporting, heartbeat with playable systems / running game) and **Run on device** on Game Mode game cards — pick an online device and FK sends a launch command over the control channel so the agent (fkl-hub) starts the game locally, with the command status tracked in the dialog and in the Game Service tab; the Java SDK 0.2.0 ([fansmall2008/fkl-sdk](https://github.com/fansmall2008/fkl-sdk)) and the desktop hub fkl-hub ([fansmall2008/fkl-hub](https://github.com/fansmall2008/fkl-hub), [downloads](https://github.com/fansmall2008/fkl-hub/releases)).

**Get started** — open `http://localhost:8080` to reach the mode selector. The interface is available in Chinese, English and Japanese; see the [Wiki](https://github.com/fansmall2008/Frontend-Killer/wiki) and the [User Manual](https://github.com/fansmall2008/Frontend-Killer/tree/main/docs/software-guide) (20 chapters, zh / en / ja) for installation, configuration and usage details.

### What's New in 2.1 (2026-12-27)

#### 🎬 Multi-source scraping (TheGamesDB + source accounts)

- **Scrape source accounts**: manage multiple accounts per source (default account, encrypted credentials, connectivity / quota test) in the Source Accounts section under Settings → Scraping & Media; the legacy ScreenScraper configuration is auto-migrated into the first SS account on first start
- **Pick source & account at scrape time**: the scrape dialogs (game list / platform management / game edit) now offer a source selector and account dropdown; the Media Downloads page shows per-account quota cards
- **TheGamesDB provider**: search / details / artwork / quota endpoint, platform ↔ TGDB platform id mapping table seeded automatically, response caching and rate limiting

#### 🕷️ Scrape pipeline rewrite (identity, media assets, three-zone job queue)

- **Game identity & media asset index**: new `game_identity` (identity chain serial → crc32 → stem, `identity_source_id`, `identity_key`) and `media_asset` tables; media files are indexed per source / game / type and linked to game media fields through the single `GameMediaLinker` mapping
- **Unified media jobs**: `media_job` / `media_job_item` with a three-zone drag-and-drop queue (`/api/media-jobs`: stop / resume / delete with optional downloaded-file deletion / reorder / pause-all / resume-all); FAILED URL reuse, restart recovery (PENDING kept, RUNNING → STOPPED), atomic file writes (tmp + move)
- **Media cache tools**: relink cached media files per source (`POST /api/media-cache/relink`, fill-missing or overwrite), Libretro Thumbnails import (`POST /api/media-cache/libretro/import`), cache cleanup (`/api/settings/cache`)
- **Local system dictionary**: `scraper_system` is a read-only local baseline (no longer fetched from ScreenScraper); lazy CRC cache (`game.crc_file_size` / `crc_file_mtime`)

#### 🔌 Game Service / Agent API v1 (with control channel)

- **System Settings → Game Service** tab: enable/disable the service, generate pair codes (a new code invalidates the old one), device list with rename / rotate token / revoke, manual device creation — plus each device's control-channel status (online / offline), playable systems, running game, and the latest control commands with live status
- **Admin API** `/api/agent-admin/*` (login cookie): overview, settings, pair codes, devices, control commands (`POST /devices/{id}/commands` for `launch`, `GET /commands`)
- **Device API** `/api/agent/v1/*` (Bearer `fka_<64hex>`, JSON envelope `{success, ...}`): register (pair code, anonymous, no retry), meta (advertises the `control` capability), heartbeat (extended with `playableSystems` / `runningGameId`), platforms (+icon, BIOS), games, game detail, game files, file download with Range / ETag / 304 / 416, media, and the control channel: SSE `GET /control/stream` (`connected` / `command` events, one active stream per device, 15 s keep-alive) and `POST /control/{commandId}/result` (`ACCEPTED` → `RUNNING` → `COMPLETED` / `FAILED`, idempotent repeats, terminal states final) — commands expire after 30 s without a response, offline devices are rejected with 409; full contract in `docs/agent-api-v1.md`
- **Run on device (Game Mode)**: every game card has a "Run on device" button that opens a device picker (control stream online, playable systems, idle / running); confirming sends a `launch` command over the control channel and tracks its status in the dialog, and fkl-hub starts the game locally
- **Clients**: Java SDK 0.2.0 (`com.fkl:fkl-sdk:0.2.0`) at [fansmall2008/fkl-sdk](https://github.com/fansmall2008/fkl-sdk); desktop hub fkl-hub (FK guard + device agent + big-screen mode v2) at [fansmall2008/fkl-hub](https://github.com/fansmall2008/fkl-hub) (formerly fkl-agent; desktop packages on [fkl-hub Releases](https://github.com/fansmall2008/fkl-hub/releases))

#### 🔐 Security baseline tightening

- **Localhost now requires login by default**: `app.auth.localhost-bypass` default changed from `true` to `false`; set `APP_AUTH_LOCALHOST_BYPASS=true` only if you explicitly want local bypass (not recommended)
- **H2 console disabled by default**: enable temporarily with `H2_CONSOLE_ENABLED=true` (`web-allow-others` stays `false`)
- `/api/agent/v1/**` is delegated to the Bearer-token filter; `/api/system/local-shutdown` is protected by the guardian token (`FK_GUARDIAN_TOKEN`)

#### ⚠️ Breaking change — source-first media layout (upgrade notice)

- **New layout**: media under `data/scraper/games/` is now namespaced by source — `ss/{systemId}/{ssGameId}/`, `tgdb/{systemId}/{tgdbGameId}/`, `local/{systemId}/{stem}/`, `libretro/...` (previously `{systemId}/{ssGameId}/` and `{systemId}/local/{stem}/`) — so media downloaded from different sources never overwrite each other
- **Automatic migration on first launch (zero manual steps)**: before the web port opens, the app ① backs up the H2 database to `data/backup/pre-media-path-<timestamp>.zip` (if the backup fails, migration aborts without writing the marker and retries on the next start), ② moves old folders into the new namespaces (cross-volume falls back to copy, conflicts are merged file-by-file keeping both copies), ③ rewrites all media path columns of `game` and `media_asset.file_path` in batches, ④ writes migration marker `media_path_source_ns_v1`. A summary banner is logged, a report `data/backup/pre-media-path-<timestamp>.json` is generated, and the dashboard shows a one-time dismissible notice
- **First launch may be slower**: duration depends on the number of media files and database size (same-volume moves are renames and usually fast); an interrupted migration loses no data and resumes automatically on the next start, skipping already-moved folders and already-rewritten rows
- **No direct downgrade**: older versions only understand the old layout. To roll back, restore the H2 database from `data/backup/pre-media-path-*.zip` and manually move `data/scraper/games/ss/` and `local/` back to the old positions (`ss/{sys}/{id}` → `{sys}/{id}`, `local/{sys}/{stem}` → `{sys}/local/{stem}`)

Full history: [CHANGELOG.md](https://github.com/fansmall2008/Frontend-Killer/blob/main/CHANGELOG.md).

### Development Story

This story begins in 2023. It started as a small script just to quickly convert game collections between Pegasus and ES-DE; but conversion time and automation issues kept driving me crazy, so I turned it into a Java web project deployable on a NAS — a side benefit being a chance to practice Struts. That was the prototype of the software. All that remains today is the idea; the code has been rewritten from scratch many times over.

In 2024, AI became popular. With AI's help I built the second major version, and the software was officially named **webGamelistOper** — the original idea was modest: simply edit and convert game lists across platforms. Features at the time were limited to importing lists for editing and M3U merging.

In 2025, AI-assisted programming went mainstream. After evaluating the options, I used Trae to migrate the codebase entirely to Spring Boot, and the software slowly evolved into a retro game management platform: this period added extensive platform and game editing features, brought ScreenScraper API scraping onto the agenda, and introduced multilingual support with AI translation.

From late 2025 to early 2026, to give users full control over their own import/export needs, we modularized both the import and export pipelines and added customizable templates: we built our own template system supporting parameters, operations, and constants, iterating it all the way to v3 — every field mapping, expression, and output rule now lives in JSON templates while Java only executes them, covering data import/export needs across frontends, devices, and user setups such as Pegasus, ES-DE, RetroBat, EmuELEC, Lakka, and Skraper.

That same year, I kept polishing the ScreenScraper matching, but was never quite satisfied with its speed and hit rate — not a shortcoming of ScreenScraper, but of reality: ROMs are far too poorly standardized. So I added local matching, letting users import libretro-database and ClrMamePro data, and used every trick I could to raise the hit rate. Meanwhile, I switched my development tool to Qoder — no particular reason, it simply gave me the coolest UI proposals. The software therefore went through its second great migration and was renamed **Frontend-Killer**.

Then, in the second half of 2026, came the biggest leap yet: Frontend-Killer **2.0** introduced **Game Mode**. By bundling the EmulatorJS runtime, retro emulation moved into the browser itself — a three-tier settings chain (game > platform > system > built-in defaults), core and BIOS import, a library with hover previews and a fullscreen play page. The root page became a mode selector: Curator Mode for organizing, Game Mode for playing, and Big Screen Mode waiting in 2.1. After all these years of organizing other people's game lists, the software finally learned to play games itself.

At the end of 2026, **2.1** turned its attention from "lists and play" to "data and ecosystem": TheGamesDB arrived as a second scraping source with per-source accounts; the scrape pipeline was rewritten around a game identity layer (`game_identity`) and a media asset index (`media_asset`), with media jobs gathered into a unified queue; a source-first media layout with automatic first-launch migration; Agent API v1 and a Java SDK opened the library to external devices and services; and Big Screen Mode kept being polished. What started as a conversion script has grown into a self-hosted retro game platform with an API, an SDK and a browser to play in.

I have always strived to improve readability and guidance, even though the features have grown truly convoluted; with the pixel-RPG onboarding guides added in 1.4 and the two-mode split in 2.0, I hope it has become a little easier to read and to get started with.

### Project Scale & Tech Stack

After three rewrites and migrations, as of version 2.1 the codebase looks roughly like this:

| Category | Files | Lines of Code (approx.) |
|---|---|---|
| Java backend sources | 349 | 82,600 |
| Unit tests | 15 | 2,500 |
| HTML / Thymeleaf pages | 27 | 21,100 |
| CSS stylesheets | 26 | 14,600 |
| Standalone JS scripts | 14 | 9,200 |
| SQL (schema / migrations / seed data) | 30 | 2,000 |
| Bundled EmulatorJS 4.2.3 runtime (third-party, JS) | 13 | 8,000 |
| Built-in v3 templates, rule catalogs & mappings (JSON) | 24 | 3,000 |

Beyond the source tree: 37 REST controllers, 37 database tables, 36 Game Mode systems, 7 import + 10 export templates, a 15-page wiki and a 20-chapter user manual in three languages.

Core technologies and tools:

- **Backend**: Java 17, Spring Boot 3.2.x, MyBatis 3.5.16, embedded H2 database (schema managed by an idempotent `init.sql` plus 29 versioned SQL migrations; Flyway disabled)
- **Frontend**: Thymeleaf server-side rendering + vanilla HTML / CSS / JavaScript (no frontend framework)
- **Game Mode runtime**: bundled EmulatorJS 4.2.3 (GPL-3.0), 36 systems; multi-threaded cores via COOP/COEP cross-origin isolation
- **Scraping & integrations**: ScreenScraper + TheGamesDB multi-source providers (OkHttp), local `rom_db` matching (libretro-database / ClrMamePro), AI translation (Google / Microsoft / DeepSeek or any OpenAI-compatible engine), SSE notifications, external tools `chdman` / `ffmpeg` / `wit`
- **Service & security**: full-site cookie authentication, Agent API v1 (Bearer tokens) with Java SDK `fkl-sdk` 0.2.0
- **Build & distribution**: Maven; Docker image (`fansmall/frontendkiller`, bundles `chdman` / `ffmpeg` / `wit`), executable JAR, fnOS fpk and unRAID template
- **Development tools**: Trae (2025 Spring Boot migration) → Qoder (2026 Frontend-Killer rewrite)

### Acknowledgments

Thanks for tolerating this clumsy, convoluted little piece of software. Thanks to **ScreenScraper** and **TheGamesDB**, still dedicated to collecting retro game information; to **EmulatorJS**, whose browser-based emulator runtime makes Game Mode possible; to the **libretro** team, still curating and updating their database; to the frontend authors, building ever more user-friendly interfaces; and to the players who still love retro games.

Without your effort and support, this idea would never have existed, let alone come this far. One last thing — when am I ever going to find time to organize my own game collection?

---

## 中文

### 软件介绍

**Frontend-Killer**（原名 *webGamelistOper*）是一款面向复古游戏前端的一站式、Web 端 **ROM 整理与游玩平台**。它把散落各处的游戏收藏与前端数据汇集到一处：整理和管理游戏清单、在本地识别 ROM、从多个数据源刮削元数据与媒体、通过声明式 JSON 模板导出到各种前端——并且可以在浏览器里直接用**游戏模式**游玩。软件自托管，部署在 NAS 或家庭服务器上即可使用（Docker、JAR、飞牛 fnOS、unRAID 等形态）。

> **桌面用户看这里**：如果你不是来研究代码或单独部署（JAR / Docker / 飞牛 fnOS / unRAID），只想在个人电脑上直接用一套完整的 FK，请前往 **[fkl-hub](https://github.com/fansmall2008/fkl-hub)** 仓库，在 **[fkl-hub Releases](https://github.com/fansmall2008/fkl-hub/releases)** 下载**完整版 FK 桌面整合包**（Windows / Linux 通用；目标机器需自备 Java 17+，包内不含 JRE/JDK）。fkl-hub 是 Frontend-Killer 的桌面端搭档：一份 Windows / Linux 通用的整合包，内含完整 FK 内核、FK Guard（启动、停止并守护本地 FK 服务）、设备 Agent（RetroArch 探测、游戏文件与 BIOS 缓存、在本机启动游戏）以及**大屏幕模式 v2**（全屏 Chromium 壳）。

根页面 `/` 是**模式选择页**，分为三种工作模式：

- **整理模式**（`/curator`）——元数据整理工作台
  - **游戏列表与平台管理**：增删改查、搜索、多选筛选、分页；平台合并、分离与多级目录；平台绑定刮削系统后即可在游戏模式中游玩
  - **v3 模板系统**：字段映射、表达式、变量、条件与落盘规则全部写在 JSON 模板里，Java 只负责执行——7 个导入模板（ES-DE、RetroArch、Pegasus、RetroBat、EmuELEC、Skraper-ES、WebGamelistOper）、10 个导出模板（ES-DE、RetroArch、Pegasus、RetroBat、EmuELEC、USB Loader GX (Wii)、games + media，含翻译变体），另有「无数据文件导入」与 Libretro Thumbnails 导入
  - **本地匹配（rom_db）**：导入 libretro-database（No-Intro / Redump）与 ClrMamePro 数据；16 个白名单机种毫秒级读取 ROM 内部标识（SYSTEM.CNF、PARAM.SFO、IP.BIN、卡带头等），其余机种回退到整文件 CRC32；命中不确切的候选会等待人工确认
  - **多数据源刮削**：ScreenScraper + TheGamesDB，按数据源管理账号（多账号、默认账号、加密凭据、连通性 / 配额测试）；统一媒体任务队列（三区拖拽：停止 / 恢复 / 删除 / 调整顺序 / 全部暂停 / 全部恢复；失败 URL 复用、重启恢复、原子落盘）与源优先媒体布局（`ss/`、`tgdb/`、`local/`、`libretro/`）；媒体缓存工具（按源 relink、Libretro Thumbnails 导入、缓存清理）
  - **AI 翻译**：游戏名称与描述翻译为 10 种目标语言，内置 Google / Microsoft / DeepSeek 预设（含一次请求同时翻译名称与描述的 -both 变体）以及任意 OpenAI 兼容引擎；译文存放在独立的 `field_translation` 表
  - **工具箱与诊断**：批量翻译、ClrMamePro DAT 生成器、ROM 版本格式转换（`chdman` / `ffmpeg` / `wit` / ciso / ECM）、运行形态识别（EXE / Docker / JAR）与环境预检
  - **安全**：全站访问鉴权（登录页、HttpOnly + SameSite Cookie、30 天滑动会话）、仅限内网使用提醒
- **游戏模式**（`/gamemode`）——在浏览器里直接游玩
  - 内置 **EmulatorJS 4.2.3** 运行时，支持 **36 个机种**：Atari、Commodore、Arcade / MAME、任天堂、世嘉、索尼、NEC / Hudson Soft、SNK、Bandai、DOS、3DO、ColecoVision
  - **不随包分发任何模拟器核心（Core）与 BIOS 文件**——由玩家自备，软件负责识别、规范命名与归档（多文件 / 文件夹 / ZIP；MD5 → 规范文件名 → 归一化命名 → 正则；绿 / 黄 / 红状态灯）
  - **三层设置**：游戏设置 > 平台设置 > 系统设置 > 内置默认，带继承提示、核心选项逐键合并预览与来源标签；逐机种 BIOS 分组与核心选项下拉框
  - 游戏库带**悬停预览卡片**（视频 → 封面 → 系统图标，附类型 / 人数 / 开发商 / 发行商 / 评分 / 描述）、全屏播放页与启动诊断；多线程核心（如 PSP、DOS）通过 COOP/COEP 跨源隔离启用
- **大屏幕模式**（`/bigscreen`，v2.1 测试阶段）——面向 Steam Deck、Windows 掌机与 DIY 设备的手柄 / 10-foot 界面（电视与电视盒子大概率无法使用）

**游戏服务 / Agent API v1**——把游戏库开放给外部设备与服务：系统设置「游戏服务」中的配对码与设备管理、管理接口 `/api/agent-admin/*`、设备接口 `/api/agent/v1/*`（Bearer `fka_*` 令牌，契约见 `docs/agent-api-v1.md`），并支持**控制通道**（SSE 控制流、指令结果回传、心跳上报可玩系统与正在运行的游戏）与游戏模式中的**「在设备上运行」**——选择在线设备后由 FK 经控制通道下发启动指令，在 fkl-hub 所在设备上启动游戏，指令状态在游戏模式弹窗与游戏服务标签页中实时跟踪；另有 Java SDK 0.2.0（[fansmall2008/fkl-sdk](https://github.com/fansmall2008/fkl-sdk)）与桌面端 fkl-hub（[fansmall2008/fkl-hub](https://github.com/fansmall2008/fkl-hub)，[下载桌面整合包](https://github.com/fansmall2008/fkl-hub/releases)）。

**快速开始**——打开 `http://localhost:8080` 即进入模式选择页。界面支持中文、英文、日文；安装、配置与使用详情见 [Wiki](https://github.com/fansmall2008/Frontend-Killer/wiki) 与 [使用说明书](https://github.com/fansmall2008/Frontend-Killer/tree/main/docs/software-guide)（20 章，中 / 英 / 日）。

### 最新更新：2.1（2026-12-27）

#### 🎬 多数据源刮削（TheGamesDB + 刮削源账号）

- **刮削源账号**：在「设置 → 刮削与媒体」的源账号区块管理每个数据源的多个账号（默认账号、加密凭据、连通性 / 配额测试）；旧版 ScreenScraper 配置首次启动自动迁移为第一条 SS 账号
- **刮削时选择数据源与账号**：游戏列表 / 平台管理 / 游戏编辑的刮削弹窗新增数据源选择与账号下拉；媒体下载页按账号展示配额卡片
- **TheGamesDB 数据源**：搜索 / 详情 / 图片 / 配额接口，平台 ↔ TGDB platform id 映射表自动预置，带响应缓存与限流

#### 🕷️ 刮削流水线重写（身份层、媒体资产、三区任务队列）

- **游戏身份与媒体资产索引**：新增 `game_identity`（身份链 serial → crc32 → stem、`identity_source_id`、`identity_key`）与 `media_asset` 表；媒体文件按 源 / 游戏 / 类型 建立索引，通过统一的 `GameMediaLinker` 挂接到游戏媒体字段
- **统一媒体任务**：`media_job` / `media_job_item`，三区拖拽队列（`/api/media-jobs`：停止 / 恢复 / 删除（可选同时删除已下载文件）/ 调整顺序 / 全部暂停 / 全部恢复）；失败 URL 复用、重启恢复（PENDING 保留、RUNNING → STOPPED）、原子落盘（tmp + move）
- **媒体缓存工具**：按源重连缓存媒体（`POST /api/media-cache/relink`，补缺或覆盖）、Libretro Thumbnails 导入（`POST /api/media-cache/libretro/import`）、缓存清理（`/api/settings/cache`）
- **本地系统字典**：`scraper_system` 改为本地只读基线（不再从 ScreenScraper 在线拉取）；CRC 懒算缓存（`game.crc_file_size` / `crc_file_mtime`）

#### 🔌 游戏服务 / Agent API v1（含控制通道）

- **系统设置 → 游戏服务**标签页：启用 / 停用服务、生成配对码（新码使旧码失效）、设备列表（改名 / 轮换令牌 / 吊销）、手动创建设备——并显示每台设备的控制流在线状态、可运行系统、正在运行的游戏，以及最近的控制指令与实时状态
- **管理接口** `/api/agent-admin/*`（登录 Cookie）：overview、settings、pair codes、devices，以及控制指令（`POST /devices/{id}/commands` 下发 `launch`、`GET /commands` 查询）
- **设备接口** `/api/agent/v1/*`（Bearer `fka_<64hex>`，统一信封 `{success, ...}`）：register（配对码、匿名，不重试）、meta（能力列表新增 `control`）、heartbeat（扩展 `playableSystems` 可玩系统与 `runningGameId` 正在运行的游戏）、platforms（+ 图标、BIOS）、games、游戏详情、游戏文件、文件下载（Range / ETag / 304 / 416）、media，以及控制通道：SSE `GET /control/stream`（`connected` / `command` 事件、每设备仅一个活跃控制流、15 秒保活）与 `POST /control/{commandId}/result`（`ACCEPTED` → `RUNNING` → `COMPLETED` / `FAILED`，同状态幂等、终态后忽略后续上报）——指令下发后 30 秒未响应自动过期，设备未连接控制流时返回 409；完整契约见 `docs/agent-api-v1.md`
- **在设备上运行（游戏模式）**：游戏卡片新增「在设备上运行」按钮，弹窗列出已注册设备（控制流是否在线、可运行系统、空闲 / 运行中）；确认后经控制通道下发 `launch` 指令并在弹窗中跟踪状态，由 fkl-hub 在本地启动游戏
- **客户端**：Java SDK 0.2.0（`com.fkl:fkl-sdk:0.2.0`）见 [fansmall2008/fkl-sdk](https://github.com/fansmall2008/fkl-sdk)；桌面客户端 fkl-hub（守护 + Agent + 大屏幕模式）见 [fansmall2008/fkl-hub](https://github.com/fansmall2008/fkl-hub)（[桌面整合包下载](https://github.com/fansmall2008/fkl-hub/releases)）

#### 🔐 安全基线收紧

- **本机回环默认也要登录**：`app.auth.localhost-bypass` 默认值由 `true` 改为 `false`；仅在明确需要本机免登录时才设置 `APP_AUTH_LOCALHOST_BYPASS=true`（不推荐）
- **H2 控制台默认禁用**：需要时用 `H2_CONSOLE_ENABLED=true` 临时开启（`web-allow-others` 始终为 `false`）
- `/api/agent/v1/**` 交由 Bearer 令牌过滤器处理；`/api/system/local-shutdown` 受守护令牌（`FK_GUARDIAN_TOKEN`）保护

#### ⚠️ 破坏性变更 —— 源优先媒体布局（升级须知）

- **新布局**：`data/scraper/games/` 下的媒体改按数据源分命名空间——`ss/{systemId}/{ssGameId}/`、`tgdb/{systemId}/{tgdbGameId}/`、`local/{systemId}/{stem}/`、`libretro/...`（旧布局为 `{systemId}/{ssGameId}/` 与 `{systemId}/local/{stem}/`），不同来源下载的媒体不会再互相覆盖
- **首次启动自动迁移（无需手工操作）**：在 Web 端口打开前，程序会 ① 把 H2 数据库备份到 `data/backup/pre-media-path-<时间戳>.zip`（若备份失败则中止迁移、不写标记，下次启动重试），② 把旧目录搬入新命名空间（跨盘回退复制，冲突逐文件合并、两份都保留），③ 分批重写 `game` 表的全部媒体路径列与 `media_asset.file_path`，④ 写入迁移标记 `media_path_source_ns_v1`。完成后输出统计横幅与报告 `data/backup/pre-media-path-<时间戳>.json`，首页显示一次性提示条
- **首次启动可能稍慢**：耗时取决于媒体文件数量与数据库大小（同盘搬移是 rename，通常很快）；迁移中断不丢数据，下次启动自动续跑（已搬目录与已改写行自动跳过）
- **不可直接降级**：旧版本只认识旧布局。回滚需用 `data/backup/pre-media-path-*.zip` 恢复 H2 数据库，并手工把 `data/scraper/games/ss/`、`local/` 搬回旧位置（`ss/{sys}/{id}` → `{sys}/{id}`，`local/{sys}/{stem}` → `{sys}/local/{stem}`）

完整历史见 [CHANGELOG.md](https://github.com/fansmall2008/Frontend-Killer/blob/main/CHANGELOG.md)。

### 开发故事

这个故事要从 2023 年讲起。最初只是想写个小脚本，快速转换 Pegasus 和 ES-DE 平台的游戏集合；但转换的耗时与自动化问题实在让人抓狂，干脆把它改成了一个可部署在 NAS 上的 Java Web 项目——顺便还能练练 Struts。这便是软件的雏形。虽然如今只剩下理念，代码早已全部重写。

2024 年，AI 开始流行。我借助 AI 建立了第二个大版本，软件正式命名为 **webGamelistOper**——最初的想法很朴素，只是编辑并转换各平台的游戏列表。当时的功能也仅限于导入列表进行编辑、合盘等。

2025 年，AI 编程逐渐普及。我评估后借助 Trae 将代码彻底迁移到 Spring Boot 架构，软件也慢慢演变成一个复古游戏管理平台：这一时期加入了大量平台与游戏的修改功能，ScreenScraper 接口刮削被正式列入议程，还新增了多语种支持与 AI 翻译。

2025 年末到 2026 年上半年，为了解决用户自定义导入导出的需求，我们把导入和导出功能全部模块化，加入了模板自定义功能：自建了一套支持参数、操作、常量的可定制模板系统，并一路迭代到 v3 版本——所有字段映射、表达式和落盘规则都写在 JSON 模板里，Java 只负责执行，如今已能覆盖 Pegasus、ES-DE、RetroBat、EmuELEC、Lakka、Skraper 等各种前端与设备的数据导入导出需求。

也是在这一年，我一方面持续打磨 ScreenScraper 接口的匹配，但对速度和命中率始终不太满意——这不是 ScreenScraper 的问题，而是 ROM 标准化程度过低等现实所致的——于是增加了本地匹配功能，允许用户导入 libretro-database 以及 ClrMamePro 数据，并用各种手段提升匹配命中率。另一方面，我把开发工具换成了 Qoder：没什么特别针对性的考量，只是它给出的 UI 方案最酷。软件也因此进行了第二次大迁移，名字改成了 **Frontend-Killer**。

2026 年下半年，软件迎来了最大的一次跨越：Frontend-Killer **2.0** 加入了**游戏模式**。我们把 EmulatorJS 运行时内置进来，将复古模拟器搬进了浏览器——三层设置链（游戏 > 平台 > 系统 > 内置默认）、核心与 BIOS 导入、悬停预览游戏库与全屏播放页。根地址变成了模式选择页：整理模式负责整理，游戏模式负责游玩，大屏幕模式则在 2.1 等待登场。折腾了这么多年别人的游戏列表，软件终于也学会自己玩游戏了。

2026 年末，**2.1** 把目光从「列表与游玩」转向「数据与生态」：接入 TheGamesDB 作为第二个刮削源并带来源账号体系；用 `game_identity` 与 `media_asset` 重写刮削的身份层与媒体索引，把媒体任务收进统一队列；引入源优先媒体布局与首次启动自动迁移；开放 Agent API v1 与 Java SDK，让外部设备与服务也能读取游戏库；大屏幕模式也在持续打磨。至此，最初那个转换脚本，已经长成了一个有 API、有 SDK、能在浏览器里游玩的自托管复古游戏平台。

我一直致力于增加软件的可读性和引导，但功能实在太过繁杂；借 1.4 版加入的像素 RPG 引导系统与 2.0 版的双模式拆分，希望它变得好读一点，也好上手一点。

### 项目规模与技术栈

历经三次重写与迁移，截至 2.1 版本，代码规模大致如下：

| 类别 | 文件数 | 代码行数（约） |
|---|---|---|
| Java 后端源码 | 349 | 82,600 |
| 单元测试 | 15 | 2,500 |
| HTML / Thymeleaf 页面 | 27 | 21,100 |
| CSS 样式 | 26 | 14,600 |
| 独立 JS 脚本 | 14 | 9,200 |
| SQL（Schema / 迁移 / 种子数据） | 30 | 2,000 |
| 内置 EmulatorJS 4.2.3 运行时（第三方 JS） | 13 | 8,000 |
| 内置 v3 模板、规则与映射（JSON） | 24 | 3,000 |

代码之外：37 个 REST 控制器、37 张数据表、36 个游戏模式机种、7 个导入模板与 10 个导出模板、15 页 Wiki，以及 20 章 × 三语的使用说明书。

核心技术与工具：

- **后端**：Java 17、Spring Boot 3.2.x、MyBatis 3.5.16、H2 嵌入式数据库（schema 由幂等 `init.sql` 与 29 个版本化 SQL 迁移脚本管理；Flyway 已禁用）
- **前端**：Thymeleaf 服务端渲染 + 原生 HTML / CSS / JavaScript（无前端框架）
- **游戏模式运行时**：内置 EmulatorJS 4.2.3（GPL-3.0），36 个机种；多线程核心通过 COOP/COEP 跨源隔离启用
- **刮削与集成**：ScreenScraper + TheGamesDB 多源数据源（OkHttp）、本地 rom_db 匹配（libretro-database / ClrMamePro）、AI 翻译（Google / Microsoft / DeepSeek 或任意 OpenAI 兼容引擎）、SSE 实时通知、外部工具 chdman / ffmpeg / wit
- **服务与安全**：全站 Cookie 访问鉴权、Agent API v1（Bearer 令牌）及 Java SDK fkl-sdk 0.2.0
- **构建与分发**：Maven；Docker 镜像（`fansmall/frontendkiller`，内置 chdman / ffmpeg / wit）、可执行 JAR、飞牛 fnOS fpk、unRAID 模板
- **开发工具**：Trae（2025 Spring Boot 迁移期）→ Qoder（2026 Frontend-Killer 重构期）

### 致谢

感谢大家能容忍我这个蹩脚又繁杂的小软件。感谢仍然致力于复古游戏信息收集的 **ScreenScraper** 与社区维护的 **TheGamesDB**，感谢打造出浏览器端模拟器运行时的 **EmulatorJS**，感谢依然在做数据整合更新的 **libretro** 小组，感谢致力于做出各种方便用户的前端的作者们，以及依然对复古游戏怀有热爱的玩家们。

没有你们的付出与支持，我们不会有这个想法，更走不到今天这一步。最后我就想问一句，我自己的游戏啥时候能整理一下啊。

---

## 日本語

### ソフトウェア紹介

**Frontend-Killer**（旧称 *webGamelistOper*）は、レトロゲームのフロントエンド向けのオールインワンな **Web ベースの ROM 管理・プレイプラットフォーム**です。散らばったゲームコレクションとフロントエンドのデータを一か所に集め、ゲームリストの整理・管理、ローカルでの ROM 識別、複数データソースからのメタデータとメディアのスクレイピング、宣言型 JSON テンプレートによる各フロントエンドへのエクスポートを行い、さらに **ゲームモード** でブラウザから直接ゲームを遊べます。NAS やホームサーバーにセルフホストして使います（Docker、JAR、fnOS、unRAID などの形態）。

> **デスクトップユーザーの方へ**：コードの研究や単独デプロイ（JAR / Docker / fnOS / unRAID）ではなく、お使いの PC でそのまま使いたい場合は、**[fkl-hub](https://github.com/fansmall2008/fkl-hub)** リポジトリの **[fkl-hub Releases](https://github.com/fansmall2008/fkl-hub/releases)** から**フルセット版 FK のデスクトップパッケージ**をダウンロードしてください（Windows / Linux 共通。実行には Java 17+ が必要で、JRE/JDK は同梱されていません）。fkl-hub は Frontend-Killer のデスクトップ版コンパニオンです：Windows / Linux 共通の 1 つのパッケージに、完全な FK カーネル、FK Guard（ローカル FK サーバーの起動・停止・監視）、デバイスエージェント（RetroArch 検出、ゲームファイルと BIOS のキャッシュ、この PC でのゲーム起動）、**大画面モード v2**（フルスクリーン Chromium シェル）をまとめています。

ルートの `/` は **モード選択ページ** で、3 つのワークモードに分かれます：

- **整理モード**（`/curator`）——メタデータ管理のワークショップ
  - **ゲームリストとプラットフォーム管理**：CRUD、検索、複数選択フィルタ、ページ送り、プラットフォームの統合・分離・多階層フォルダ。プラットフォームをスクレイピングシステムにバインドするとゲームモードでプレイ可能になります
  - **v3 テンプレートシステム**：フィールドマッピング、式、変数、条件、出力ルールはすべて JSON テンプレートに記述し、Java は実行のみ担当します——インポートテンプレート 7 種（ES-DE、RetroArch、Pegasus、RetroBat、EmuELEC、Skraper-ES、WebGamelistOper）、エクスポートテンプレート 10 種（ES-DE、RetroArch、Pegasus、RetroBat、EmuELEC、USB Loader GX (Wii)、games + media、翻訳バリアント含む）、さらに「データファイルなしのインポート」と Libretro Thumbnails インポート
  - **ローカルマッチング（rom_db）**：libretro-database（No-Intro / Redump）と ClrMamePro データをインポート。ホワイトリストの 16 機種は ROM 内部の識別子（SYSTEM.CNF、PARAM.SFO、IP.BIN、カートリッジヘッダーなど）をミリ秒で読み取り、その他の機種はファイル全体の CRC32 にフォールバックします。候補が一意でない場合は手動確認を待ちます
  - **マルチデータソーススクレイピング**：ScreenScraper + TheGamesDB、データソースごとのアカウント管理（複数アカウント、デフォルトアカウント、暗号化された認証情報、接続・クォータテスト）、統一メディアジョブキュー（3 ゾーンのドラッグ＆ドロップ：停止 / 再開 / 削除 / 並べ替え / 全一時停止 / 全再開。失敗 URL の再利用、再起動からの復旧、アトミック書き込み）、ソース優先メディア構成（`ss/`、`tgdb/`、`local/`、`libretro/`）、メディアキャッシュツール（ソース別 relink、Libretro Thumbnails インポート、キャッシュクリーンアップ）
  - **AI 翻訳**：ゲーム名と説明文を 10 言語へ翻訳。Google / Microsoft / DeepSeek のプリセット（ゲーム名と説明文を 1 回のリクエストで翻訳する `-both` バリアントを含む）と任意の OpenAI 互換エンジンに対応。翻訳結果は専用の `field_translation` テーブルに保存されます
  - **ツールボックスと診断**：一括翻訳、ClrMamePro DAT ジェネレーター、ROM バリアント変換（`chdman` / `ffmpeg` / `wit` / ciso / ECM）、実行形態の自動検出（EXE / Docker / JAR）と環境プリチェック
  - **セキュリティ**：サイト全体のアクセス認証（ログインページ、HttpOnly + SameSite Cookie、30 日スライディングセッション）、LAN 専用の注意喚起
- **ゲームモード**（`/gamemode`）——ブラウザで直接プレイ
  - **EmulatorJS 4.2.3** ランタイムを内蔵し、**36 機種** に対応：Atari、Commodore、アーケード / MAME、任天堂、セガ、ソニー、NEC / Hudson Soft、SNK、Bandai、DOS、3DO、ColecoVision
  - **エミュレータのコア（Core）と BIOS ファイルは一切同梱しません**——プレイヤーが用意したファイルを本ソフトが識別・正規命名・アーカイブします（複数ファイル / フォルダ / ZIP、MD5 → 正規ファイル名 → 正規化名 → 正規表現、緑 / 黄 / 赤のステータスランプ）
  - **3 層設定**：ゲーム設定 > プラットフォーム設定 > システム設定 > 組み込みデフォルト。継承ヒント、コアオプションのキー単位マージプレビュー、出所ラベル付き。機種ごとの BIOS グループとコアオプションのドロップダウン
  - ライブラリの **ホバープレビューカード**（動画 → カバー → システムアイコン、ジャンル / 人数 / 開発元 / 発売元 / 評価 / 説明）、全画面プレイページと起動診断。マルチスレッドコア（PSP、DOS など）は COOP/COEP によるクロスオリジン分離で有効になります
- **大画面モード**（`/bigscreen`、v2.1 テスト段階）——Steam Deck、Windows ハンドヘルド、DIY 機器向けのゲームパッド / 10 フィート UI（テレビや TV ボックスではほぼ動作しません）

**ゲームサービス / Agent API v1**——ライブラリを外部デバイスやサービスに公開します：システム設定「ゲームサービス」のペアリングコードとデバイス管理、管理 API `/api/agent-admin/*`、デバイス API `/api/agent/v1/*`（Bearer `fka_*` トークン、契約は `docs/agent-api-v1.md`）、さらに**コントロールチャネル**（SSE コマンドストリーム、コマンド結果報告、プレイ可能システムと実行中ゲームのハートビート）とゲームモードの**「デバイスで実行」**——オンラインのデバイスを選ぶと FK がコントロールチャネル経由で起動コマンドを送信し、fkl-hub 側でゲームを起動します（コマンド状態はゲームモードのダイアログとゲームサービスタブで追跡）；Java SDK 0.2.0（[fansmall2008/fkl-sdk](https://github.com/fansmall2008/fkl-sdk)）とデスクトップ版 fkl-hub（[fansmall2008/fkl-hub](https://github.com/fansmall2008/fkl-hub)、[デスクトップパッケージのダウンロード](https://github.com/fansmall2008/fkl-hub/releases)）。

**はじめに**——`http://localhost:8080` を開くとモード選択ページが表示されます。UI は中国語・英語・日本語に対応。インストール・設定・使い方の詳細は [Wiki](https://github.com/fansmall2008/Frontend-Killer/wiki) と [使用説明書](https://github.com/fansmall2008/Frontend-Killer/tree/main/docs/software-guide)（20 章、中 / 英 / 日）をご覧ください。

### 最新アップデート：2.1（2026-12-27）

#### 🎬 マルチデータソーススクレイピング（TheGamesDB + ソースアカウント）

- **スクレイピングソースアカウント**：「設定 → スクレイピングとメディア」のソースアカウントセクションで、データソースごとに複数アカウントを管理（デフォルトアカウント、暗号化された認証情報、接続 / クォータテスト）。旧 ScreenScraper 設定は初回起動時に自動で最初の SS アカウントへ移行されます
- **スクレイピング時にソースとアカウントを選択**：ゲームリスト / プラットフォーム管理 / ゲーム編集のスクレイピングダイアログにソース選択とアカウントのドロップダウンが追加されました。メディアダウンロードページではアカウントごとのクォータカードを表示します
- **TheGamesDB プロバイダー**：検索 / 詳細 / 画像 / クォータの各エンドポイント、プラットフォーム ↔ TGDB platform id のマッピングテーブルを自動シード、レスポンスキャッシュとレート制限に対応

#### 🕷️ スクレイピングパイプラインの書き直し（アイデンティティ層、メディアアセット、3 ゾーンジョブキュー）

- **ゲームアイデンティティとメディアアセット索引**：新しい `game_identity`（アイデンティティチェーン serial → crc32 → stem、`identity_source_id`、`identity_key`）と `media_asset` テーブル。メディアファイルはソース / ゲーム / タイプごとに索引付けされ、統一の `GameMediaLinker` マッピングでゲームのメディアフィールドにリンクされます
- **統一メディアジョブ**：`media_job` / `media_job_item` の 3 ゾーンドラッグ＆ドロップキュー（`/api/media-jobs`：停止 / 再開 / 削除（ダウンロード済みファイルの削除も任意）/ 並べ替え / 全一時停止 / 全再開）。失敗 URL の再利用、再起動からの復旧（PENDING は保持、RUNNING → STOPPED）、アトミック書き込み（tmp + move）
- **メディアキャッシュツール**：ソース別にキャッシュメディアを再リンク（`POST /api/media-cache/relink`、不足分を補完または上書き）、Libretro Thumbnails インポート（`POST /api/media-cache/libretro/import`）、キャッシュクリーンアップ（`/api/settings/cache`）
- **ローカルシステム辞書**：`scraper_system` はローカルの読み取り専用ベースラインに（ScreenScraper からオンライン取得しなくなりました）。CRC の遅延計算キャッシュ（`game.crc_file_size` / `crc_file_mtime`）

#### 🔌 ゲームサービス / Agent API v1（コントロールチャネル対応）

- **システム設定 → ゲームサービス** タブ：サービスの有効 / 無効、ペアリングコードの生成（新しいコードで旧コードは無効化）、デバイス一覧（改名 / トークンローテーション / 失効）、デバイスの手動作成——各デバイスのコントロールストリームのオンライン状態、プレイ可能システム、実行中ゲーム、最近のコントロールコマンドとその状態も表示
- **管理 API** `/api/agent-admin/*`（ログイン Cookie）：overview、settings、pair codes、devices、コントロールコマンド（`POST /devices/{id}/commands` で `launch` を送信、`GET /commands` で一覧）
- **デバイス API** `/api/agent/v1/*`（Bearer `fka_<64hex>`、JSON エンベロープ `{success, ...}`）：register（ペアリングコード、匿名、リトライなし）、meta（ケイパビリティに `control` を追加）、heartbeat（`playableSystems` と `runningGameId` を拡張）、platforms（+ アイコン、BIOS）、games、ゲーム詳細、ゲームファイル、ファイルダウンロード（Range / ETag / 304 / 416）、media、コントロールチャネル：SSE `GET /control/stream`（`connected` / `command` イベント、1 デバイスにつき 1 本のストリーム、15 秒キープアライブ）と `POST /control/{commandId}/result`（`ACCEPTED` → `RUNNING` → `COMPLETED` / `FAILED`、同状態は冪等、終端状態後の報告は無視）——コマンドは 30 秒応答がなければ期限切れ、オフラインデバイスは 409；完全な契約は `docs/agent-api-v1.md`
- **デバイスで実行（ゲームモード）**：ゲームカードに「デバイスで実行」ボタンを追加。ダイアログで登録済みデバイス（コントロールストリームのオンライン状態、プレイ可能システム、アイドル / 実行中）を選択すると、コントロールチャネル経由で `launch` コマンドを送信し、ダイアログで状態を追跡します（fkl-hub がローカルでゲームを起動）
- **クライアント**：Java SDK 0.2.0（`com.fkl:fkl-sdk:0.2.0`）は [fansmall2008/fkl-sdk](https://github.com/fansmall2008/fkl-sdk)、デスクトップクライアント fkl-hub（ガード + Agent + 大画面モード）は [fansmall2008/fkl-hub](https://github.com/fansmall2008/fkl-hub)（[デスクトップパッケージのダウンロード](https://github.com/fansmall2008/fkl-hub/releases)）

#### 🔐 セキュリティベースラインの強化

- **ローカルホストもデフォルトでログイン必須に**：`app.auth.localhost-bypass` のデフォルト値が `true` から `false` に変更されました。ローカル免除を明示的に希望する場合のみ `APP_AUTH_LOCALHOST_BYPASS=true` を設定してください（非推奨）
- **H2 コンソールはデフォルトで無効**：必要なときだけ `H2_CONSOLE_ENABLED=true` で一時的に有効化（`web-allow-others` は常に `false`）
- `/api/agent/v1/**` は Bearer トークンフィルターに委譲。`/api/system/local-shutdown` はガーディアントークン（`FK_GUARDIAN_TOKEN`）で保護

#### ⚠️ 破壊的変更 — ソース優先メディア構成（アップグレード注意）

- **新構成**：`data/scraper/games/` 配下のメディアはソースごとの名前空間に分かれます — `ss/{systemId}/{ssGameId}/`、`tgdb/{systemId}/{tgdbGameId}/`、`local/{systemId}/{stem}/`、`libretro/...`（旧構成は `{systemId}/{ssGameId}/` と `{systemId}/local/{stem}/`）。異なるソースからダウンロードしたメディアが互いに上書きされなくなります
- **初回起動時の自動移行（手動作業ゼロ）**：Web ポートが開く前に、① H2 データベースを `data/backup/pre-media-path-<タイムスタンプ>.zip` にバックアップ（バックアップに失敗した場合は移行を中止してマーカーを書かず、次回起動時に再試行）、② 旧フォルダを新名前空間へ移動（ボリュームをまたぐ場合はコピーにフォールバック、衝突はファイル単位でマージし両方を保持）、③ `game` テーブルの全メディアパス列と `media_asset.file_path` をバッチで書き換え、④ 移行マーカー `media_path_source_ns_v1` を書き込みます。統計バナーをログに出力し、レポート `data/backup/pre-media-path-<タイムスタンプ>.json` を生成、ダッシュボードには一度きりの通知バーが表示されます
- **初回起動は少し遅くなる場合があります**：所要時間はメディアファイル数とデータベースサイズに依存（同一ボリューム内の移動は rename なので通常は高速）。移行が中断されてもデータ損失はなく、次回起動時に自動で再開します（移動済みフォルダと書き換え済みの行はスキップ）
- **直接ダウングレード不可**：旧バージョンは旧構成しか理解しません。ロールバックするには `data/backup/pre-media-path-*.zip` から H2 データベースを復元し、`data/scraper/games/ss/` と `local/` を旧位置へ手動で戻してください（`ss/{sys}/{id}` → `{sys}/{id}`、`local/{sys}/{stem}` → `{sys}/local/{stem}`）

完全な履歴は [CHANGELOG.md](https://github.com/fansmall2008/Frontend-Killer/blob/main/CHANGELOG.md) を参照してください。

### 開発ストーリー

この物語は2023年に始まりました。最初はPegasusとES-DEのゲームコレクションを素早く変換する小さなスクリプトを書くつもりでしたが、変換時間と自動化の問題に耐えかねて、NASにデプロイできるJava Webプロジェクトに作り替えました——ついでにStrutsの練習にもなりました。これがソフトウェアの雛形です。今日残っているのは理念だけで、コードはすでに完全に書き直されています。

2024年、AIが流行し始めました。AIの助けを借りて第二のメジャーバージョンを構築し、ソフトウェアは正式に**webGamelistOper**と名付けられました——当初のアイデアはシンプルで、各プラットフォームのゲームリストを編集・変換することだけでした。機能もリストのインポート編集やM3Uマージ程度のものでした。

2025年、AIプログラミングが普及し始めました。検討の末、Traeを使ってコードをSpring Bootアーキテクチャへ全面的に移行し、ソフトウェアは徐々にレトロゲーム管理プラットフォームへと進化していきました：この時期にプラットフォームとゲームの編集機能が大幅に追加され、ScreenScraper APIによるスクレイピングが正式に計画に組み込まれ、多言語対応とAI翻訳も追加されました。

2025年末から2026年前半にかけて、ユーザー自身のインポート・エクスポートの需要に応えるため、インポートとエクスポートの両機能をモジュール化し、テンプレートのカスタマイズ機能を追加しました：パラメータ・演算・定数をサポートする独自のカスタマイズ可能なテンプレートシステムを構築し、v3まで進化させました——すべてのフィールドマッピング、式、出力ルールはJSONテンプレートに記述し、Javaは実行のみを担当します。現在ではPegasus、ES-DE、RetroBat、EmuELEC、Lakka、Skraperなど、さまざまなフロントエンド・デバイス・ユーザー環境のデータインポート・エクスポートをカバーしています。

同年、ScreenScraperのマッチングを継続して磨いていましたが、速度と命中率にはいま一つ納得できませんでした——これはScreenScraperの問題ではなく、ROMの標準化度が低すぎるという現実に起因するものです——そこでローカルマッチング機能を追加し、libretro-databaseやClrMameProのデータをインポートできるようにし、さまざまな手段で命中率を高めました。一方で、開発ツールをQoderに切り替えました：特に戦略的な理由はなく、提示されたUI案が一番かっこよかったからです。ソフトウェアはこれにより二度目の大移行を行い、名前は**Frontend-Killer**に変更されました。

2026年後半、ソフトウェアは最大の飛躍を遂げました：Frontend-Killer **2.0** で**ゲームモード**を追加。EmulatorJS ランタイムを内蔵し、レトロエミュレーションをブラウザへ持ち込みました——3層の設定チェーン（ゲーム > プラットフォーム > システム > 組み込みデフォルト）、コアと BIOS のインポート、ホバープレビュー付きライブラリ、全画面プレイページ。ルートはモード選択ページとなり、整理モードは整理を、ゲームモードはプレイを担当し、大画面モードは 2.1 で登場予定です。長年他人のゲームリストを整理してきたソフトウェアが、ついに自分でもゲームを遊べるようになりました。

2026年末、**2.1** は「リストとプレイ」から「データとエコシステム」へと目を向けました。TheGamesDB を二つ目のスクレイピングソースとして迎えてソースアカウント制を導入し、`game_identity` と `media_asset` でスクレイピングのアイデンティティ層とメディア索引を書き直してメディアジョブを統一キューにまとめ、ソース優先のメディア構成と初回起動時の自動移行を追加。Agent API v1 と Java SDK を公開して外部のデバイスやサービスからもライブラリを読めるようにし、大画面モードの仕上げも続けました。気がつけば、あの変換スクリプトは API と SDK を備え、ブラウザで遊べるセルフホスト型レトロゲームプラットフォームになっていました。

可読性とガイドの向上にずっと努力してきましたが、機能は相変わらず入り組んでいます；1.4版で加わったピクセルRPG風ガイドツアーと 2.0版の2モード分割によって、少しは読みやすく、少しはとっつきやすくなったのではないかと思います。

### プロジェクト規模と技術スタック

三度の書き直しと移行を経て、2.1 時点のコード規模はおよそ下の表のとおりです：

| 種別 | ファイル数 | コード行数（約） |
|---|---|---|
| Java バックエンドソース | 349 | 82,600 |
| ユニットテスト | 15 | 2,500 |
| HTML / Thymeleaf ページ | 27 | 21,100 |
| CSS スタイル | 26 | 14,600 |
| 単独JSスクリプト | 14 | 9,200 |
| SQL（スキーマ / マイグレーション / シードデータ） | 30 | 2,000 |
| 内蔵 EmulatorJS 4.2.3 ランタイム（サードパーティ JS） | 13 | 8,000 |
| 内蔵 v3 テンプレート、ルール、マッピング（JSON） | 24 | 3,000 |

ソースツリーのほか、37 個の REST コントローラー、37 個のデータベーステーブル、36 機種のゲームモード、インポート 7 種とエクスポート 10 種のテンプレート、15 ページの Wiki、20 章 × 3 言語の使用説明書があります。

主要な技術とツール：

- **バックエンド**：Java 17、Spring Boot 3.2.x、MyBatis 3.5.16、H2 組み込みデータベース（スキーマは冪等な `init.sql` と 29 個のバージョン管理された SQL マイグレーションで管理、Flyway は無効）
- **フロントエンド**：Thymeleaf サーバーサイドレンダリング + ネイティブ HTML / CSS / JavaScript（フロントエンドフレームワークなし）
- **ゲームモードランタイム**：内蔵 EmulatorJS 4.2.3（GPL-3.0）、36 機種。マルチスレッドコアは COOP/COEP によるクロスオリジン分離で有効化
- **スクレイピングと統合**：ScreenScraper + TheGamesDB マルチソース（OkHttp）、ローカル rom_db マッチング（libretro-database / ClrMamePro）、AI 翻訳（Google / Microsoft / DeepSeek または任意の OpenAI 互換エンジン）、SSE リアルタイム通知、外部ツール chdman / ffmpeg / wit
- **サービスとセキュリティ**：サイト全体の Cookie 認証、Agent API v1（Bearer トークン）と Java SDK fkl-sdk 0.2.0
- **ビルドと配布**：Maven。Docker イメージ（`fansmall/frontendkiller`、chdman / ffmpeg / wit 内蔵）、実行可能 JAR、fnOS fpk、unRAID テンプレート
- **開発ツール**：Trae（2025年 Spring Boot移行期）→ Qoder（2026年 Frontend-Killer再構築期）

### 謝辞

この不格好で入り組んだ小さなソフトウェアを受け入れていただき、ありがとうございます。レトロゲーム情報の収集に今も取り組む **ScreenScraper** とコミュニティが支える **TheGamesDB**、ブラウザ向けエミュレータランタイムを作り上げた **EmulatorJS**、データの統合更新を続ける **libretro** チーム、使いやすいフロントエンドを作り続ける作者たち、そしてレトロゲームを愛し続けるプレイヤーのみなさんに感謝します。

みなさんの尽力と支援がなければ、このアイデアは生まれず、今日までの道もありませんでした。最後にひとことだけ——自分のゲームコレクションはいつ整理できるのだろう？

---

**Version**: 2.1

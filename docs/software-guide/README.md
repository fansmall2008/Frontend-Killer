# Frontend-Killer 使用说明书 / User Manual / 取扱説明書

> 本说明书面向**普通使用者**，只讲"怎么用"——界面在哪、按钮点哪、流程怎么走，不涉及代码、API、数据库结构等开发细节。
> This manual is for **end users**: it explains how to use the software through its interface and workflows, without any code, API, or database internals.
> 本取扱説明書は**一般利用者**向けです。画面操作と手順のみを説明し、コード・API・データベース内部には触れません。

---

## 📖 三语说明 / Languages / 言語について

本说明书提供**中文、English、日本語**三个语言版本，内容完全一致。
This manual is available in **Chinese, English, and Japanese**, with identical content.
本取扱説明書は**中国語・英語・日本語**の3言語で提供され、内容は同一です。

文件命名规则 / File naming / ファイル命名規則：`<序号>-<主题>-<语言>.md`

- 语言后缀 / Language suffix / 言語サフィックス：`cn` = 中文，`en` = English，`ja` = 日本語
- 例 / Example / 例：`06-平台管理-cn.md`、`06-platform-management-en.md`、`06-プラットフォーム管理-ja.md`

> 当前说明书对应 **2.1** 版本：Frontend-Killer 包含「整理模式」（管理并加工游戏库）、「游戏模式」（在浏览器中直接运行游戏）与「大屏幕模式」（`/bigscreen`，开发测试阶段，面向 Steam Deck / Windows 掌机 / DIY 设备；电视 / 电视盒子大概率无法使用）三大工作模式，统一从首页的模式选择页进入；2.1 起全站默认需登录（口令见 `data/config/access.properties`）。
> This manual covers version **2.1**: Frontend-Killer has three working modes — Curator Mode (manage and process your game library), Game Mode (play games directly in the browser) and Big Screen Mode (`/bigscreen`, in testing, aimed at Steam Deck / Windows handhelds / DIY devices; TVs and TV boxes most likely won't work) — all entered from the mode select page at the site root. Since 2.1, login is required by default (password in `data/config/access.properties`).
> 本取扱説明書は **2.1** 版に対応しています：Frontend-Killer には「整理モード」（ライブラリを管理・加工）、「ゲームモード」（ブラウザで直接プレイ）、「大画面モード」（`/bigscreen`、開発テスト段階、Steam Deck / Windows 携帯機 / DIY 端末向け。テレビ／TV ボックスではほぼ利用不可）の 3 つのワークモードがあり、ルートページのモード選択から入ります。2.1 以降はログインが必要です（パスワードは `data/config/access.properties`）。

---

## 🗂️ 目录 / Table of Contents / 目次

### 第一部分 · 入门 / Part 1 · Getting Started / パート1 · 入門

| # | 中文 | English | 日本語 |
|---|------|---------|--------|
| 01 | 认识软件 | Getting to Know the Software | ソフトウェアの紹介 |
| 02 | 快速上手 | Quick Start | クイックスタート |
| 03 | 界面与导航 | Interface & Navigation | 画面とナビゲーション |
| 04 | 端到端流程 | End-to-End Workflow | エンドツーエンドの流れ |

### 第二部分 · 核心功能 / Part 2 · Core Features / パート2 · コア機能

| # | 中文 | English | 日本語 |
|---|------|---------|--------|
| 05 | 首页仪表盘 | Dashboard | ダッシュボード |
| 06 | 平台管理 | Platform Management | プラットフォーム管理 |
| 07 | 游戏列表管理 | Game List Management | ゲームリスト管理 |
| 08 | 游戏编辑 | Game Editing | ゲーム編集 |
| 09 | 数据导入 | Data Import | データインポート |
| 10 | 数据导出 | Data Export | データエクスポート |
| 11 | 自动刮削 | Auto Scraping | 自動スクレイピング |
| 12 | 媒体文件管理 | Media File Management | メディアファイル管理 |
| 13 | 平台合并 | Platform Merge | プラットフォーム統合 |

### 第三部分 · 辅助功能 / Part 3 · Auxiliary Features / パート3 · 補助機能

| # | 中文 | English | 日本語 |
|---|------|---------|--------|
| 14 | 任务管理 | Task Management | タスク管理 |
| 15 | 临时子集管理 | Temporary Subset Management | 一時サブセット管理 |
| 16 | 日志查看器 | Log Viewer | ログビューア |
| 17 | 系统设置与个性化 | System Settings & Personalization | システム設定とパーソナライズ |

### 第四部分 · 进阶与排错 / Part 4 · Advanced & Troubleshooting / パート4 · 応用とトラブル対処

| # | 中文 | English | 日本語 |
|---|------|---------|--------|
| 18 | 模板系统详解 | Template System Guide | テンプレートシステム詳解 |
| 19 | 常见问题与故障排除 | FAQ & Troubleshooting | よくある質問とトラブル対処 |

### 第五部分 · 游戏模式 / Part 5 · Game Mode / パート5 · ゲームモード

| # | 中文 | English | 日本語 |
|---|------|---------|--------|
| 20 | 游戏模式 | Game Mode | ゲームモード |

---

## 🚀 建议阅读路径 / Suggested Reading Path / おすすめの読み方

**第一次使用 / First time / はじめての方**
1. `01 认识软件` → 了解它能帮你做什么 / Learn what it does / 何ができるか把握
2. `02 快速上手` → 装好并跑起来 / Install and run / インストールして起動
3. `03 界面与导航` → 认识每个页面在哪 / Know where every page is / 各画面の場所を把握
4. `04 端到端流程` → 走一遍完整主线 / Walk the full pipeline / 全体の流れを通す

**日常查用 / Daily reference / 日常の参照**
- 直接用上面的目录跳到对应功能章节 / Jump to the feature chapter from the table above / 上の目次から該当機能の章へ

**做导入导出模板 / Building import-export templates / インポート・エクスポートテンプレート作成**
- 必读 `18 模板系统详解`（含全部函数、变量、运算符、示例）/ Must read `18 Template System Guide` / 必読 `18 テンプレートシステム詳解`

**想在浏览器直接玩游戏 / Want to play games in the browser / ブラウザで直接ゲームを遊びたい**
- 必读 `20 游戏模式`（准备自备的核心与 BIOS、三层设置、开始游戏）/ Must read `20 Game Mode` (prepare your own cores & BIOS, three-tier settings, launch games) / 必読 `20 ゲームモード`（自前のコアと BIOS の準備、3 層設定、ゲーム起動）

**遇到问题 / When something goes wrong / 問題が起きたら**
- 先查 `19 常见问题与故障排除` / Check `19 FAQ & Troubleshooting` first / まず `19 よくある質問とトラブル対処`

---

## 🧭 术语速查 / Glossary / 用語早見

| 术语 / Term / 用語 | 含义 / Meaning / 意味 |
|---|---|
| 平台 Platform | 一组 ROM 加一套导入导出模板的集合（如 Pegasus、RetroBat、ES-DE）/ A set of ROMs plus an import-export template |
| 系统 System | 内置的本地只读系统字典（如 PS1、Saturn），平台绑定它才能刮削；2.1 起不再从 ScreenScraper 在线拉取 / Built-in read-only local system dictionary a platform binds to for scraping; no longer fetched from ScreenScraper online since 2.1 |
| 刮削 Scrape | 从 ScreenScraper、TheGamesDB 等多数据源拉取游戏元数据与媒体（刮削弹窗内选择数据源与账号）/ Fetching metadata & media from sources such as ScreenScraper and TheGamesDB (pick source & account in the scrape dialog) |
| 媒体 Media | 与游戏关联的图片、视频、手册等（50 种类型）/ Images, videos, manuals linked to games |
| 合盘 M3U merge | 把多个单文件游戏合并成一个 m3u 条目 / Merge multi-file games into one m3u entry |
| 方言映射 Dialect mapping | 把同义词归一化（如英文类型统一成中文）/ Normalize synonyms across languages/frontends |
| 主题包 Theme | 可切换的界面外观（配色/字体/音效）/ Switchable UI appearance |
| 整理模式 Curator Mode | 管理并加工游戏库的工作模式：导入、刮削、编辑、导出 / The working mode for managing and processing your library: import, scrape, edit, export |
| 游戏模式 Game Mode | 在浏览器中直接运行游戏的工作模式（见第 20 章）/ The working mode for playing games directly in the browser (see chapter 20) |
| 机种 System (WebPlayer) | EmulatorJS 支持的 36 种主机/平台类型（如 PlayStation、SNES）；平台绑定对应刮削系统后映射到机种 / One of the 36 console/platform types supported by EmulatorJS; a platform maps to one via its bound scraper system |
| 核心 Core | 运行游戏所需的模拟器核心文件，由玩家自备，本软件不提供 / Emulator core files needed to run games; supplied by the player, not provided by this software |
| BIOS | 部分机种启动所需的固件文件，由玩家自备，本软件不提供 / Firmware files some systems need to boot; supplied by the player, not provided by this software |
| 三层设置 Three-tier settings | 游戏设置 > 平台设置 > 系统设置 > 内置默认的逐级继承设置 / Game > Platform > System > built-in default, inherited tier by tier |

---

## 🔗 相关文档 / Related Docs / 関連ドキュメント

本手册只讲"怎么用"；模板语法、接口契约、安装部署等资料见以下文档（路径相对仓库根目录）：
This manual focuses on usage; for template syntax, API contracts and deployment see the docs below (paths relative to the repository root):
本取扱説明書は使い方のみを扱います。テンプレート構文・API 契約・インストール／デプロイについては以下を参照してください（パスはリポジトリルート基準）：

| 文档 / Doc / ドキュメント | 位置 / Location |
|---|---|
| v3 模板结构（中/英/日） | `docs/v3-templates-cn.md` / `docs/v3-templates-en.md` / `docs/v3-templates-ja.md` |
| v3 导入模板编写指南（中） | `docs/v3-import-template-guide-cn.md` |
| ScreenScraper 媒体映射（中） | `docs/screenscraper-media-mapping.md` |
| 游戏服务 / Agent API v1 契约与 Java SDK | `docs/agent-api-v1.md`、https://github.com/fansmall2008/fkl-sdk |
| 项目 Wiki（功能、安装、配置、API、翻译、排错等） | `wiki/`（建议从 `wiki/Home.md` 开始） |
| 安装与部署说明 | `wiki/Installation.md`、`distribution/INSTALL.md` / `distribution/INSTALL_zh.md` |
| 第三方组件许可 | `THIRD-PARTY-NOTICES.md` |

---

## 📌 关于《引导节点梳理》/ About the Guidance Nodes Doc / 「誘導ノード整理」について

原《引导节点梳理》现已移至 `docs/guidance-nodes-cn.md`，是一份**内部讨论用**的候选清单，记录"用户在哪些环节可能卡住、将来可能需要在软件里做引导"的点。它**不是**面向使用者的说明书章节，仅供团队日后设计引导系统时参考。
The former `引导节点梳理.md` now lives at `docs/guidance-nodes-cn.md`. It is an **internal discussion** candidate list of points where users may get stuck and may need in-app guidance in the future. It is not a user-facing manual chapter.
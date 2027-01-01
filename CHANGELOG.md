# Changelog

## [2.1] - 2026-12-27

### Added
- **多数据源刮削（TheGamesDB 接入 + 账号管理）**：新增刮削源账号体系（`media_source_account` 表、`/api/source-accounts` 账号管理与测试、`/api/scrape-sources` 源目录、系统设置「刮削与媒体」标签页中的刮削源账号区块），同一数据源可配置多个账号并设默认；旧 ScreenScraper 配置首次启动自动迁移为第一条 SS 账号。刮削弹窗（游戏列表 / 平台管理 / 游戏编辑）支持选择数据源与账号；新增 `TgdbProvider`（TheGamesDB 搜索 / 详情 / 图片 / 额度查询，平台 ↔ TGDB platform id 映射表 `media_source_platform_map` + 种子数据、缓存与限流）；媒体下载页配额面板按账号通用展示。
- **媒体目录改为源优先布局**：`data/scraper/games/` 下按数据源分命名空间——`ss/{systemId}/{ssGameId}/`、`tgdb/{systemId}/{tgdbGameId}/`、`local/{systemId}/{stem}/`、`libretro/...`（旧布局为 `{systemId}/{ssGameId}/`、`{systemId}/local/{stem}/`）。同一游戏可同时保留不同数据源下载的媒体而互不覆盖；媒体扫描 / relink / 任务清理 / 导出模板等触手均已适配新布局。
- **刮削流水线重写（P1–P5，`1604dba`，2026-12-23）**：新增 `game_identity`（身份链 serial → crc32 → stem、`identity_source_id`、`identity_key`）与 `media_asset` 媒体资产索引表，通过统一的 `GameMediaLinker` 把缓存媒体挂接到游戏字段；新增 `media_job` / `media_job_item` 统一媒体任务队列（`/api/media-jobs`：三区拖拽、停止 / 恢复 / 删除（可选删除已下载文件）/ 排序 / 全部暂停 / 全部恢复），失败 URL 复用、重启恢复（PENDING 保留、RUNNING → STOPPED）、原子落盘（tmp + move）；`/api/media-cache` 提供 `relink`（按源重连缓存媒体，填充缺失或覆盖）与 `libretro/import`（Libretro Thumbnails 导入）；`scraper_system` 改为本地只读系统字典（不再从 ScreenScraper 在线拉取）；新增 CRC 懒算缓存（`game.crc_file_size` / `crc_file_mtime`）。
- **游戏服务 / Agent API v1（含控制通道）**：系统设置新增「游戏服务」标签页（开关、生成配对码——新码使旧码失效、设备列表改名 / 轮换令牌 / 吊销、手动创建设备，并显示每台设备的控制流在线状态、可运行系统、运行中游戏与最近指令）；管理接口 `/api/agent-admin/*`（overview、settings、pair-codes、devices，以及控制指令 `POST /devices/{id}/commands` 下发 `launch`、`GET /commands` 查询）；设备接口 `/api/agent/v1/*`（Bearer `fka_<64hex>`、统一信封 `{success, ...}`：register（配对码 / 匿名，不重试）、meta（能力新增 `control`）、heartbeat（扩展 `playableSystems` / `runningGameId`）、platforms（+ icon、BIOS）、games、games/{id}、games/{id}/files、files/{id}（Range / ETag / 304 / 416）、media/**，以及控制通道：SSE `GET /control/stream`（每设备仅一个活跃流、15 秒保活）与 `POST /control/{commandId}/result`（`ACCEPTED` → `RUNNING` → `COMPLETED` / `FAILED`，同状态幂等、终态后忽略，30 秒未响应过期，设备未连接控制流返回 409）），契约见 `docs/agent-api-v1.md`；游戏模式新增「在设备上运行」（弹窗选择在线设备，经控制通道下发 `launch` 并在弹窗跟踪状态）；新增 `agent_device` / `agent_token` / `agent_pair_code` / `agent_command` 表（V1.0.33 迁移，同时 DROP 本地模拟器遗留表）；配套 Java SDK 0.2.0（`com.fkl:fkl-sdk:0.2.0`，https://github.com/fansmall2008/fkl-sdk）与桌面端 fkl-hub（https://github.com/fansmall2008/fkl-hub）。
- **缓存清理与媒体路径迁移提示**：新增缓存清理接口 `/api/settings/cache`（`CacheCleanupService`，不删除 platform / game 行、文字、`field_translation`、`rom_db` 数据）；媒体路径布局迁移完成后首页显示一次性提示条（`/api/system/media-path-migration` 查询、`/ack` 确认后不再出现）。

### ⚠️ Upgrade Notice
- **媒体目录布局为破坏性变更**：新版媒体目录按数据源分命名空间（`ss/`、`tgdb/`、`local/`、`libretro/`），旧版本程序只认识旧布局，迁移后**不可直接降级**。
- **首次启动自动迁移（无需手工操作）**：升级后首次启动会在 Web 端口对外开放前自动完成：① H2 原生备份到 `data/backup/pre-media-path-<时间戳>.zip`（备份失败则中止迁移、不写标记，下次重启重试）；② 将旧目录搬移到新命名空间（`{sys}/{numericId}/` → `ss/{sys}/{numericId}/`，`{sys}/local/{stem}/` → `local/{sys}/{stem}/`；跨盘回退复制、冲突逐文件合并并保留两边）；③ 分批重写 `game` 表全部媒体路径列与 `media_asset.file_path`；④ 写入迁移标记 `media_path_source_ns_v1`。完成后日志输出统计横幅并生成报告 `data/backup/pre-media-path-<时间戳>.json`，首页会显示一次性提示条（点「知道了」后不再出现）。
- **首次启动可能稍慢**：耗时取决于媒体文件数量与数据库大小（同盘搬移为 rename，通常很快）；迁移中途中断不会丢数据，下次重启会自动续跑（已搬移目录与已重写行自动跳过）。
- **回滚办法**：用 `data/backup/pre-media-path-*.zip` 恢复 H2 数据库，并把 `data/scraper/games/` 下的 `ss/` 与 `local/` 目录手工搬回旧位置（`ss/{sys}/{id}` → `{sys}/{id}`；`local/{sys}/{stem}` → `{sys}/local/{stem}`），即可使用旧版本程序。

### Changed
- **安全基线收紧**：`app.auth.localhost-bypass` 默认值由 `true` 改为 `false`（本机回环来源默认也需登录，显式设置 `APP_AUTH_LOCALHOST_BYPASS=true` 可恢复免登录）；`spring.h2.console.enabled` 默认 `false`（需 `H2_CONSOLE_ENABLED=true` 临时开启，`web-allow-others` 始终为 `false`）；`/api/agent/v1/**` 移交 Bearer 令牌过滤器 `AgentAuthFilter`，`/api/system/local-shutdown` 由守护令牌 `FK_GUARDIAN_TOKEN` 保护；`/api/agent-admin/**` 仍走登录 Cookie。

### Notes
- 2.1 发行包重打包（2027-01-01，版本号仍为 2.1）：补齐控制通道 / 「在设备上运行」前后端代码与契约文档，替换 2.1-jar.zip、fkl-hub v0.1.0 通用包（内嵌 FK 内核 jar）与 Docker 镜像（fansmall/frontendkiller:2.1 / latest）。
- 文档同步（2026-12-30）：wiki 全站 15 页按 2.1 重写（Home / Features / Quick-Start / Installation / Configuration / API（含 Agent API v1）/ How-to-Use（中英）/ Import（v3）/ Export（v3）/ Translation（UI 语言包 + 游戏字段 AI 翻译工具）/ Troubleshooting / Contributing）；`docs/scrape-multi-source-design.md`、`docs/scrape-rewrite-design.md`、`docs/screenscraper-media-mapping.md` 更新状态与代码位置；`THIRD-PARTY-NOTICES.md` 三语补充 TheGamesDB 段；README（中/英/日）功能、技术栈、路线图更新；三语使用说明书统一至 `docs/software-guide/`（20 章 × 中/英/日 + `README.md` 索引，原 `使用说明书/` 目录并入，内部讨论稿移至 `docs/guidance-nodes-cn.md`），移除重复的旧版 `docs/software-guide/{00–15}-{cn,en}.md` 与 `docs/software-guide-{cn,en,ja}.md`（其部署与配置细节已由 `wiki/Installation.md`、`wiki/Configuration.md` 覆盖）。

## [2.0.3] - 2026-12-21

### Added
- **大屏幕模式（v2.1）已可使用**：目前处于开发测试阶段，主要面向 Steam Deck、Windows 掌机、DIY 设备等使用；电视/电视盒子大概率无法使用，请注意。
- **全站访问鉴权（飞牛 fnOS 审核整改）**：新增 `com.gamelist.auth` 包（`AuthService` / `AuthFilter` / `AuthController`）与登录页 `login.html`、前端守卫 `auth-guard.js`。全局 Servlet Filter 覆盖所有请求（含静态资源、媒体、ROM 流、h2-console）：未登录访问页面 302 跳登录页，API 返回 401；登录成功颁发 HttpOnly + SameSite=Lax 的 `FK_AUTH` Cookie（30 天滑动过期，token 存内存）；口令初始化优先级为文件 `data/config/access.properties` > 环境变量 `FK_ACCESS_PASSWORD` > 自动生成 12 位随机口令；支持登出即时吊销、删除口令文件重置。
- **本机免登录旁路**：`app.auth.localhost-bypass`（默认 true）——本机回环来源免登录，保证 jar/exe 本地体验与飞牛统一网关（同机回环转发）衔接；任何非本机来源（局域网/公网映射）均需登录。
- **主页内网警告**：模式选择页新增「仅限内网使用」警示横幅（三语 i18n），提示勿将端口暴露公网。

### Notes
- 文档同步：wiki/Configuration.md 新增 Access Authentication 节；distribution/INSTALL_zh.md、docs/software-guide-cn.md 新增访问鉴权配置说明；fnos manifest desc/changelog 更新提审文案。

## [2.0.2] - 2026-12-19

### Added
- **新增 5 个游戏模式机种（目录共 36 机种）**：`src/main/resources/data/webplayer-systems.json` 追加 `ngp`（Neo Geo Pocket / Neo Geo Pocket Color）、`pce`（PC Engine / TurboGrafx-16，合并 HuCard 与 PC/CD-ROM²）、`pcfx`（PC-FX）、`ws`（WonderSwan / WonderSwan Color）、`dos`（DOS）5 个机种，依据 EmulatorJS 4.2.3 运行时核心（`mednafen_ngp` / `mednafen_pce` / `mednafen_pcfx` / `mednafen_wswan` / `dosbox_pure`）与各核心包 `core.json` / 源码整理；官方系统文档暂无对应页面，故省略 `docFile`（前端不显示文档链接）、以 `docNote` 备注来源。刮削映射：`ngp`→[25, 82]、`pce`→[31, 50, 105, 114]（TurboGrafx-16 / CoreGrafX / SuperGrafx / PC Engine-CD）、`pcfx`→[72]、`ws`→[45, 46, 237]（WonderSwan / WonderSwan Color / Pocket Challenge V2）、`dos`→[135]（MS-Dos）。
- **新机种核心选项**：`ngp`（`ngp_language`）、`pce`（`pce_cdbios` 6 张 System Card / `pce_arcadecard` / `pce_cdspeed`）、`pcfx`（`pcfx_cdimagecache`）、`ws`（`wswan_rotate_display`）内联 `settings.coreOptions`；`dosbox_pure` 无公开选项来源故未配置。`dosbox_pure` 为多线程核心，依赖播放页已有的 COOP/COEP 跨源隔离与 SharedArrayBuffer，DOS 游戏解压后由播放页注入临时启动配置 `.conf` 自动启动主程序（见下方 Fixed）。
- **新机种 BIOS 定义**：`pce` 登记 6 张系统卡的扁平 BIOS 表（`syscard3.pce` 为 `conditional`——仅 CD 游戏需要，HuCard 无需 BIOS，避免拦截 HuCard 启动；`syscard1/2/3u/2u.pce`、`gexpress.pce` 为 `optional`；核心按 `pce_cdbios` 选项读取，Games Express 光盘由核心 `DetectGECD()` 自动识别）；`pcfx` 的 `pcfx.rom`（1 MB）为 `required`；`ngp` / `ws` / `dos` 不需要 BIOS。种子规模：36 机种、20 条 notes、17 个核心选项预设，BIOS 定义 73 条（68 个唯一规范名）。
- **核心 / BIOS 导入包与清单更新**：`output/frontend-killer-2.0-cores.zip` 追加 10 个 `.data`（`mednafen_{ngp,pce,pcfx,wswan}` 及 legacy 变体、`dosbox_pure-thread-wasm.data` / `-thread-legacy-wasm.data`）与 5 个 `reports/*.json`（共 123 条目：81 个 `.data`、`ppsspp-assets.zip`、41 个核心报告，对应 42 个可用核心文件）；`output/frontend-killer-2.0-bios.zip` 追加 `pce/gexpress.pce`、`pce/syscard1.pce`、`pce/syscard3.pce`、`pce/syscard3u.pce`、`pcfx/pcfx.rom`（共 68 文件，覆盖 73 条定义中的 68 条；`syscard2.pce` / `syscard2u.pce` 暂缺并列入 MANIFEST 缺失区）；两份 MANIFEST 与 `docs/webplayer-cores-bios-inventory.md` 同步更新。
- **说明文档同步**：`README.md`（中/英/日）、使用说明书（`01`、`20` 三语及术语表 `README.md`）机种数与机种表更新为 36 个，补充 PC-FX / PC Engine CD System Card / Neo Geo Pocket / WonderSwan / DOS 的 BIOS 与核心说明。

### Fixed
- **修复 DOS 机种运行游戏提示「找不到可执行文件」**：EmulatorJS 的 `downloadRom()` 默认会先把 ROM 压缩包解压到虚拟文件系统，再按核心 `core.json` 的 `extensions` 挑选内容文件；`dosbox_pure` 的 `extensions` 只有 `conf`，普通 DOS 游戏 ZIP 不含 `.conf`，于是误把包内首个文件（`fileNames[0]`）当作内容传给核心（把原始 ZIP 直接交给该 wasm 核心也会崩溃），核心报找不到可执行文件。现已在 `gamemode-play.js` 的解压 hook 中为 DOS 平台注入临时 `__fk_dos_autoexec.conf`：解压完成后若包内没有 `.conf`，按候选优先级挑选主程序（跳过 install / setup / readme / sound 等辅助程序与带 `%1` 参数判断的工具脚本，`PLAY` / `START` 最高、`GAME` / `RUN` / `MAIN` 等次之，调用同包可执行文件的 `.bat` 启动脚本加分，浅目录优先、同分取大文件；扩展名限 `.exe` / `.com` / `.bat`），生成 `[autoexec]` 脚本——`mount c /` 将虚拟文件系统根目录挂载为 C:、`c:`、`cd` 进入游戏目录并执行主程序，由 DOSBox Pure 加载该 conf 自动进入游戏。包内自带 `.conf` 的游戏保持原有行为。已实测 PC原人2（`pre2.exe`）、大富翁2（`PLAY.BAT`）、毁灭战士2（`DOOM2.EXE`）均能正常进入游戏画面。
- **飞牛 fnOS fpk 安全审核整改**：`fnos/frontend-killer` 包修复审核指出的两项问题——① compose 增加 `network_mode: bridge`，复用 Docker 内置 bridge 网络，不再自动创建 `frontend-killer_default` 自定义网络、不额外占用网段；② 端口发布由 `"4448:8080"` 改为 `"${fk_bind_ip:-0.0.0.0}:4448:8080"`，默认仅绑定 IPv4 局域网、不监听公网 IPv6；安装向导新增「网络与安全」步骤，提供 `fk_bind_ip` 监听地址选项（默认 `0.0.0.0`，可改为 `::` 主动开启 IPv6）并在提示中明确公网暴露的安全风险。

### Notes
- 关于 MAME：`mame2003_plus`（默认）与 `mame2003` 早已在 Arcade / MAME 支持的核心列表、核心导入包与清单中；`mame` 机种仅作核心分组（`fkSystemIds` 为空）。EmulatorJS 4.2.3 官方 CDN 不提供完整版 `mame` 及其他 MAME 版本核心（mame2000/2010/2015/2016/mame2003_midway 均 404），如确需完整版 MAME 需自行编译 wasm 核心并调整 `emulator.js` 的 `getCores()` 映射。

## [2.0.1] - 2026-12-19

### Added
- **「强制运行」按钮**：播放页「运行核心未安装」错误面板新增橙色警告样式的「强制运行」按钮。仅在错误码为 `CORE_MISSING` 且该机种存在可用核心时显示；点击后跳过本地核心已安装校验，由 EmulatorJS 4.2.3 运行时内置的 failsafe 从官方 CDN（`cdn.emulatorjs.org`）在线获取核心并缓存到浏览器 IndexedDB（需要能访问外网；由用户在界面上主动触发、风险自负，服务端不会下载或保存任何核心文件）。
- 启动接口 `GET /api/gamemode/games/{gameId}/launch` 新增可选参数 `force=true`；强制运行时返回 `coreForced: true` 并在警告条中附带 `CORE_CDN_FALLBACK` 警告；必需 BIOS 校验不受影响（仍返回 `BIOS_REQUIRED_MISSING`）；核心为 `null` 时返回 `forceUnavailable`，前端不显示强制按钮。
- 强制模式下若 EmulatorJS 下载核心失败（如无法访问 CDN），错误面板切换为本地化的「核心下载失败」（`CORE_DOWNLOAD_FAILED`），引导用户导入本地核心；「重试」沿用上次是否处于强制模式。
- 三语语言包更新 `gm_play_err_core_missing_hint`，新增 `gm_play_force_run`、`gm_play_err_core_download_failed`、`gm_play_err_core_download_failed_hint`；使用说明书第 20 章（中/英/日）同步「强制运行」与「核心下载失败」说明。

## [2.0.0] - 2026-12-18

> 2.0.0 正式版：新增「游戏模式」——在浏览器中直接运行游戏（内置 EmulatorJS 4.2.3 运行时，**不随软件分发任何核心（core）与 BIOS 文件**，均由玩家自备，本软件提供自动识别、规范命名与导入服务）；同时带来模式选择页与 `/curator/*` 路由迁移、游戏/平台/系统三层设置链路、31 机种目录与核心选项、BIOS 导入与状态检测、运行形态识别与环境预检、游戏卡片悬停预览与媒体 Range 支持等 1.5–1.9 的连续开发成果。

### Added
- **游戏库卡片悬停预览**：游戏模式「游戏库」的游戏卡片（`.gm-game-card`）支持鼠标悬停弹出预览框（延迟 300ms，固定在卡片右侧，空间不足自动翻转到左侧并夹取到视口内，`pointer-events: none` 不阻挡操作；移出卡片、滚动、触摸、窗口失焦、点击或 ESC 即隐藏并释放视频资源）。媒体按优先级回退：**视频**（`video` / `videoNormalized`，静音循环自动播放，加载失败回退封面）→ **游戏封面**（`box2d` / `steamgrid` / `boxFront` 等，失败再尝试 `/api/media/icon?field=auto`）→ **系统图标**（`/scraper/system/{scraperSystemId}/wor/icon/icon.png`，失败转 `.svg`，仍失败显示 🎮 占位）；下方展示游戏名（优先译名，原名作副标题）、游戏类型 / 发行日期 / 游玩人数 / 开发商 / 发行商 / 评分（有值才显示）与游戏描述（4 行截断，空则显示「暂无游戏描述」，描述中字面 `\n` 还原为换行），三语语言包新增 8 个 `gm_hover_*` 键。
- **媒体预览视频 Range 支持**：`GET /api/media/view` 新增 `Range` 请求头解析，返回 `206 Partial Content`（`Content-Range` / `Accept-Ranges: bytes` / `Content-Length`，支持 `bytes=start-end`、`bytes=start-`、`bytes=-suffix`），越界或非法范围返回 `416` 与 `Content-Range: bytes */总长度`；完整请求返回 `200` 并带 `Accept-Ranges: bytes`。修复浏览器播放、循环或拖动预览视频时因无法分段读取导致 moov 位于文件末尾的 mp4 无法起播的问题。
- **网页运行设置三层链路（游戏设置 > 平台设置 > 系统设置 > 内置默认）**：`init.sql` 新增 `system_web_player`、`game_web_player` 表并将 `platform_web_player` 的 `core` / `display_mode` / `bios_mode` 等覆盖列改为可空（NULL 表示继承上级）；新增 `WebPlayerSettingsResolver` 做三级解析（核心须在该机种允许列表内，无效则跳过并告警；BIOS 模式与文件成对继承；options 逐键合并；输出 `own` / `inherited` / `effective` / `sources` / `warnings`），`WebPlayerSettingsMigration` 在启动时对旧数据做一次性归一化（标记 `webplayer_tiers_v1`），`GameLaunchServiceImpl` 启动游戏时接入三级解析结果。
- **三级设置接口**：`GameModeController` 新增 `GET /api/gamemode/settings/systems`、`GET/PUT/DELETE /api/gamemode/settings/systems/{systemKey}`、`GET/PUT/DELETE /api/gamemode/settings/games/{gameId}` 与 `GET /api/gamemode/settings/games/overrides?platformId=`；平台/系统/游戏保存均只写本层覆盖值（`null`/空串清除继承），全部清空时系统/游戏删除行、平台保留启用状态。
- **游戏模式三层设置界面**：侧边栏「游戏设置」页改为「系统设置」页（左侧全部支持机种列表 + 右侧统一表单，含继承提示、生效核心/合并选项预览与来源标签）；游戏卡片「开始游戏」按钮收窄并新增齿轮按钮打开「游戏设置」弹窗，存在独立设置的游戏显示「已自定义」徽标；游戏库右上角按钮改为「平台设置」并打开平台设置弹窗（保留平台启用与所属目录）；平台设置/游戏设置弹窗复用同一套三级表单（跟随上级选项、核心选项、schema / 旧版 BIOS、高级选项 JSON、保存与重置）；播放页启动失败提示与链接文案同步改为「系统设置」语义；补充三语语言包键，并修正 `gamemode.js` / `gamemode-play.js` 判断 `window.I18n` 导致动态文案未走翻译的问题。
- **运行形态识别（M1）**：新增 `InstanceInfoService`，按 `jpackage.app-path` → `FK_DEPLOYMENT` → `/.dockerenv`/cgroup → 兜底 JAR 的顺序自动判断当前是 Windows EXE、Docker 还是普通 JAR；官方 `Dockerfile` / `Dockerfile.cn` 显式写入 `ENV FK_DEPLOYMENT=docker`，第三方镜像仍由容器标识兜底。
- `GET /api/system/instance` 返回生效形态、自动检测值与依据、版本、OS/Java、数据目录、启动时间和端口；`POST /api/system/instance/override` 支持手动指定运行形态（auto/exe/docker/jar，保存在 `system_settings.instance.form.override`）；`GET /api/system/instance/diagnostics` 下载脱敏诊断 JSON（含平台/游戏计数，不含账号密码）。
- 关于页新增「运行环境」只读区块，展示形态徽章、识别来源、应用版本、操作系统、Java、数据目录、启动时间，并提供「导出诊断信息」；系统设置页新增「运行环境」区块，可手动覆盖运行形态。应用版本从 jar 清单 `Implementation-Version` 读取（`maven-jar-plugin` 已开启）。
- 启动完成时打印运行形态横幅（形态、来源、系统、数据目录、访问地址；Docker 下额外提示 `/data` 持久化）。
- `start.bat` 启动前检测端口占用：8080 被占（如 Steam 调试端口）时依次顺延 8081-8085，并打印实际访问地址。
- **设置预检（M2）**：新增统一工具探测内核 `ToolSpec` / `ToolLocator` / `ToolCatalog`，chdman / ffmpeg / wit 三个工具类不再各自复制约 150 行定位、试跑与版本解析代码，统一遵循五级定位（界面设置 → 配置文件 → 环境变量 → PATH → 程序目录）并在定位后空跑一次（5 秒超时）判定可用性。
- `POST /api/system/tools/validate` 对提交的工具路径做隔离试跑（不写库、不污染运行缓存），返回可用性、版本与失败原因；`GET /api/system/tools/health` 返回三工具状态与九个运行目录（data / rules / 导入模板 / 导出规则 / roms / output / variants / tools / data/tools）的存在性、可读写与剩余空间，缺失目录仅报告不自动创建。
- 体检中的 `tools` / `data/tools` 标记为**可选**：它们是外部工具的候选放置位置（任选其一，都不建也可以），未创建时状态显示「可选」并提示“放入工具可被自动发现”，不再报异常。
- 工具箱「外部工具」保存按钮改为「保存并检测」：非空路径先试跑，**跑不起来直接拒绝保存**（HTTP 400 + `rejected` 逐项原因）；留空仍表示回到自动探测。
- 系统设置页新增「环境预检」区块：一键体检外部工具与运行目录，结果区分正常/异常并标注原因（目录不存在、不可读写、剩余空间不足 1GB、路径含非 ASCII 字符）；只读、不落库。
- **EmulatorJS 系统与 BIOS 种子（阶段二）**：新增 `src/main/resources/data/webplayer-systems.json`，按 EmulatorJS 官方系统文档收录全部 31 个机种（18 个带 BIOS 表 + 13 个无 BIOS 机种：Arcade、Atari 2600、Atari 5200、Atari Jaguar、Commodore PET/Plus4/VIC20、MAME 2003、Nintendo 3DS、Nintendo 64、PSP、Sega 32X、Virtual Boy），共 69 条 BIOS 条目（MD5、必需/可选/条件/未标注、区域、限定核心、同哈希多规范名、无 MD5 文件名匹配等）；仅依据官方文档整理，**不内置任何 EmulatorJS 核心与 BIOS 文件**。
- **游戏模式数据层**：`init.sql` 新增 `platform_web_player` 表（平台级网页运行设置：`enabled` / `core` / `bios_mode` / `bios_files` / `display_mode` / `options`），配套实体、MyBatis Mapper 与 `WebPlayerCatalogService`；存量数据库启动时经幂等 DDL 自动补建此表。
- **BIOS 导入服务（`BiosService`）**：支持 ZIP 压缩包与文件夹多文件（multipart）上传，遍历压缩包/文件夹中每个文件识别后**按机种分文件夹写入 `data/bios/{systemKey}/{规范文件名}`**（根目录默认 `./data/bios`，可用 `BIOS_PATH` 覆盖，Docker 为 `/data/bios`；共享 BIOS 写入多个机种文件夹；旧版根目录扁平文件继续兼容识别）；识别分层：**MD5 → 规范文件名/别名（忽略大小写）→ 归一化命名（全角转半角+小写、去分隔符、剥离 `(1)`/`[2]`/`copy`/`副本` 后缀）→ 正则提取命名（括号片段/相邻词段，仅唯一命中才采用，避免歧义误配）**，MD5 优先级最高并可纠正错名；**采用「软 MD5」：MD5 与官方文档不一致（如自定义/汉化 BIOS）仍按识别结果写入并标记 `hashMatch=false`，不拦截使用**；自动跳过 `__MACOSX`、`.DS_Store`、`Thumbs.db`、空文件等无效条目，限制单文件 512MB / ZIP 条目 2000 / 总解压 2GB；返回逐文件导入报告（已写入/已替换/未变化/未识别/跳过/错误，目标路径均带机种前缀如 `psx/scph1001.bin`，含 `md5MatchedCount` / `filenameMatchedCount` / `normalizedMatchedCount` / `regexMatchedCount` / `hashMismatchCount` 统计与逐项 `matchMethod`（`md5` / `filename` / `filename-normalized` / `filename-regex`）/ `hashMatch` / `canonicalFiles`）。
- **BIOS 状态检测**：`GET /api/gamemode/bios/status` 与 `/api/gamemode/bios/status/{systemKey}` 按机种汇总已安装文件、缺失必需 BIOS、满足数与告警；机种条目优先读取 `data/bios/{systemKey}/` 内文件（旧版根目录扁平文件兼容回退），已安装文件清单新增 `path`（相对路径）与可选 `systemKey`，顶层新增 `biosLayout=system-folders`；**采用「文件存在即已安装」的软校验语义：`verification` 分为 `verified`（存在且 MD5 与官方文档一致）/ `unverified`（存在但 MD5 不一致，可能为自定义/汉化或其它版本，仅告警不拦截）/ `unchecked`（存在但官方文档未提供 MD5）/ `manual`（手动精确指定导入，不验证 MD5，不产生哈希不一致告警）/ `missing`；已安装文件总览另区分 `misnamed`（非规范名但 MD5 命中）与 `unrecognized`；告警新增非拦截的 `BIOS_HASH_MISMATCH`，`MISSING_REQUIRED_BIOS` 仅在文件缺失时触发**，无 BIOS 机种单独标注。
- **BIOS 按平台精确指定导入线路（手动指定，仅检查扩展名）**：新增 `POST /api/gamemode/bios/assign`（multipart：`systemKey` + `targetFile` + `file`），将文件按所选机种 BIOS 表中的指定规范条目写入 `data/bios/{systemKey}/{规范文件名}`；不匹配 MD5/文件名，仅校验上传文件扩展名属于该机种 BIOS 表（规范名 + 别名）允许的扩展名集合（如 psx 仅 `.bin`，amiga 含 `.a500/.a600/.a1200/.a4000/.cdtv/.cd32/.ext/.rom`），不合规返回 400；不做 MD5 验证（`validation=extension-only`），报告含 `targetPath` / `sourceExtension`；入库文件状态标记 `verification=manual`（手动指定、未验证），不产生 `BIOS_HASH_MISMATCH` 告警、不拦截，并在平台设置中作为可选 BIOS 正常出现；手动标记以「机种/规范文件名→MD5」存于 `data/bios/.manual-bios.properties`，文件内容变化或被自动导入线路替换后自动失效；状态接口新增 `manualCount` / `manualEntryCount`。
- **平台游戏设置服务（`GameModeSettingsService`）**：平台级网页运行设置的读取、保存、重置与校验（核心、显示模式、BIOS 模式 auto/manual、手动 BIOS 清单须属于该机种且文件已安装——按「存在即已安装」判定，未验证 BIOS 可正常选择，仅缺失文件拦截报错，平台告警透传 `BIOS_HASH_MISMATCH`、核心选项 JSON 对象），自动计算可用/生效 BIOS 清单，并给出 `UNSUPPORTED_SYSTEM`、`CORE_INVALID`、`BIOS_SELECTION_MISSING` 等告警。
- **游戏模式接口（`GameModeController`，`/api/gamemode`）**：系统目录（`GET /systems`）、BIOS 状态、BIOS 批量上传（`POST /bios/upload`，兼容 `files[]` / `file` / `zip` 字段）、BIOS 按平台精确指定导入（`POST /bios/assign`）、平台设置列表/详情/保存/重置（`/settings/platforms`）全部端点；新增 `/bios/**` 静态文件访问映射（支持 `/bios/{systemKey}/{file}` 子目录路径）。
- 上传大小上限由 10MB 提升为单文件 512MB / 单请求 1GB；`Dockerfile`、`Dockerfile.cn`、`entrypoint.sh` 新增 `/data/bios` 目录创建与权限设置。

### Changed
- **模式化路由迁移（阶段一）**：根路径 `/` 改为模式选择页（整理模式 / 游戏模式 / 大屏幕模式占位卡片）；整理模式全部页面迁至 `/curator/*`（原根路径仪表盘改为 `/curator`）；新增 `/gamemode` 游戏模式（游戏库 / 系统设置 / 开始游戏）；侧边栏新增「切换模式」入口返回 `/`；同步修正各页面硬编码跳转、语言包内链、首页导引选择器，并将 `i18n.js` 语言包加载改为绝对路径 `/locales/...`（避免 `/curator/*` 下相对路径 404）。
- 版本号由 `1.4.1` 升级为 `2.0.0`；首页模式选择页游戏模式卡片与三语语言包移除「开发中」占位文案，关于页与语言包 `version` 键更新为 `2.0.0`。

### Fixed
- **平台绑定系统后平台显示名被覆盖**：`PlatformServiceImpl.updatePlatform` 原先只要 `system` 非空就把 `name` 强制改成 `system`；绑定刮削系统（`bindSystem` / `/api/platforms/{id}/bind-system`）会把数据库中的完整平台对象交给 `updatePlatform`，导致用户自定义的平台显示名（如 `PS1`、`对战街机`）被导入时的长标识 `export_...` 覆盖。现改为只在 `system` 或 `name` 缺失一侧时互相补齐，两者均已提供时各自保留（内联改名的局部更新仍会同步另一侧）。

### 版本路线图（2026-12-15 公布，2.0.0 发布时更新）
- **1.5**：系统自动检测（运行形态识别）与外部软件检测（如 chdman 等工具是否可用、运行目录体检）——已包含于 2.0.0。
- **1.6–1.9**：接入 EmulatorJS 与相关设置、外部文件导入（**不随软件提供任何 EmulatorJS 核心（core）与 BIOS 文件**，均由玩家自备）——已包含于 2.0.0。
- **2.0**：正式发布游戏运行功能（游戏模式）——本次发布。
- **2.1**：发布大屏幕模式（规划中，模式选择页已预留占位卡片）。
- 今后 EXE 版与 Docker 版可能按两条不同路线分别实现。

## [1.4.1] - 2026-11-22

> 1.4.1 正式版：新增 Wii / USB Loader GX 导出（WBFS 支持与 FAT32 分片）、JSON 驱动的导出动作引擎，并扩展 v3 模板能力（变量绑定导出动作、图片 resize 规格、`discSerial` 变量、AI 生成模板指引），同时修复外接工具「假可用」问题、把获取指引按操作系统拆分。

### Added
- **USB Loader GX（Wii）导出模板**：面向 USB Loader GX 主机前端导出 Wii 游戏，ROM 与封面按 6 位 Disc ID 命名、落地 `wbfs/[{ID}]/{ID}.wbfs|.iso`，封面按 GX 规格缩放（box-2D→images/2D、box-3D→images/3D、support-2D→images/disc，等比只缩不放、宽高向下取 4 的倍数、重编码为 PNG）；不生成 gamelist/wiitdb 数据文件。
- **6 位 Disc ID 解析**：ID 优先取库字段 `discSerial`，为空则从镜像头偏移读取；仍拿不到的游戏跳过并写任务日志警告（GX 无 ID 无法索引）。
- **WBFS 产物（基于 wit）**：Wii ISO 可保持 `.iso`，或经 Wiimms ISO Tools（`wit`）转换为清洗后的 `.wbfs`；Docker 镜像已内置 `wit`，Windows/Linux 自动探测。
- **可选 WBFS FAT32 分片**：新增「WBFS 分片」导出动作，把超限 `.wbfs` 按 FAT32 单文件上限切成 `.wbfs` + `.wbf1`…（约 4GB/文件）。
- **导出时格式转换**：新增「导出时格式转换」动作，导出时按需把主文件转成用户选定格式（即使库里没有预生成该版本），候选来自系统产线；选「不转换」则维持现状。
- **JSON 驱动的导出动作引擎**：新导出能力以「动作目录 + 少量 Java 积木块（copy / transcode / split / rewrite-rom-path / cleanup）」声明式接入，不改导出主流程即可扩展；模板变量弹窗统一收集各动作暴露的选项。
- **模板变量绑定导出动作（`variables[].action`）**：v3 模板变量新增可选 `action` 字段，引用引擎内建动作 id（如 `format-convert`、`wbfs-split`），弹窗据此渲染勾选框 / 下拉，把「导出时格式转换」「WBFS 分片」变成模板 JSON 声明、用户每次导出可选的选项，无需 `{占位符}` 硬编码；下拉候选由系统产线自动算出，模板不写死 options，作用系统与单平台限定也由动作 scope 统一校验。
- **模板图片规格约束（`rules.*.resize`）**：媒体规则新增可选 `resize` 块（`fit`/`pad`/`stretch` 缩放模式、`upscale` 是否放大、`divisor` 宽高向下取倍数、`format` png/jpg 重编码），在导出时按目标前端的封面规格约束处理图片（如 USB Loader GX 的宽高 ÷4 铁律）；缺省不写则原样拷贝，向后兼容既有模板。此为通用能力、不绑定平台，任意前端在自己媒体规则里声明尺寸即可。
- **模板新变量 `discSerial`**：变量表新增 `discSerial`，暴露光盘 / 游戏 ID（如 Wii 6 位 DiscID）用于导出命名与匹配；优先取库字段，为空时引擎自动从镜像头偏移兜底读取。
- **AI 生成模板指引与完整范例**：v3 模板文档新增「用 AI 生成模板」规范提示词节，并提供一份用满「游戏 ID 命名 + 图片 resize + 导出动作绑定」三项能力的 USB Loader GX（Wii）完整范例（`rules/export/usbloadergx-wii-v3.json`）。

### Fixed
- **外接工具「假可用」**：`Wit` / `Chdman` / `Ffmpeg` 的可用性判定原先只检查主程序文件是否存在，导致 Windows 下只拷了 `wit.exe` 却没带同目录的 `cygwin1.dll`（或 `chdman.exe` 缺 `SDL2.dll`）时仍显示绿色「可用」，直到真正执行导出才失败。现改为定位到主程序后空跑一次（`wit --version` / `chdman --version` / `ffmpeg -hide_banner -version`，5 秒超时）：进程拉不起来或退不出即判为不可用，并在来源标签里写明「主程序能找到但无法运行」的具体原因。检测只针对当前需要的主文件，不逐项校验随附 dll。

### Changed
- **获取指引按平台拆分**：`GET /api/variants/tools` 新增顶层 `os` 字段（`windows` / `linux`），工具箱 → 外部工具面板的红/绿提示据此分支——Windows 指引解压完整 Cygwin 包并说明各主程序放置位置，Linux 指引使用官方预编译 tarball 或包管理器（`mame-tools`、`ffmpeg`），并注明 Docker 镜像已内置无需处理。
- 版本号由 `1.4.0` 升级为 `1.4.1`；页面版本号（关于页与三语语言包 `version` 键）移除「预览版 / Preview / プレビュー」字样，改为正式发布。

## [1.4.0] - 2026-11-16

> 1.4.0 正式版：在 1.4.0-PREVIEW 像素 RPG 导引系统基础上修复导引入口常驻问题，正式发布。

### Fixed
- **导引入口常驻**：`guide-engine.js` 的 `boot()` 原先在全局开关关闭（含首次选择“暂不需要”）时直接 `return`，导致右下角「导引」按钮一并消失、此后再无任何入口可启动导引。现改为全局开关仅控制“自动完整导引”的自动播放——只要当前页存在导引内容，「导引」按钮即常驻可点，分页面导引随时可用。

### Changed
- 版本号由 `1.4.0-PREVIEW` 升级为正式 `1.4.0`；README 移除预览警告横幅。

## [1.4.0-PREVIEW] - 2026-10-31

> ⚠️ **预览版**：像素 RPG 风新手导引系统首发，功能已开发完成并通过基础验证（JSON 合法性、选择器存在性、HTTP 内容、浏览器实测），但**尚未完全测试，可能存在 bug**，欢迎反馈。

### Added
- **导引功能（像素 RPG 风新手引导）**：全新自包含导引引擎 `static/js/guide-engine.js`（`window.FkGuide`，零外部依赖、离线可用），仅在 `fragments/layout.html` 的 common-scripts fragment 注入一行 `<script>` 即全站生效；页面按 `body[data-guide-page]` 或 URL 路径末段自动匹配 `static/guides/{page}.json`，无导引文件的页面静默不启用
- **像素精灵与 RPG 对话框 UI**：`static/guide-sprites/{idle,point,walk}.png` 透明像素精灵 + `static/css/guide.css`（RPG 对话框、黄名牌、遮罩挖洞高亮、pixelated 精灵动画）；打字机逐字对话（~28ms/字）、目标元素高亮指引、精灵指向/行走姿态与视口左侧自动镜像、键盘导航（Enter/Space 继续、←/→ 步进、Esc 关闭）
- **全站 11 页三语导引内容**（zh-CN / en-US / ja-JP）：home(7 步)、game-list(9)、data-import(8)、export(7)、platform-management(6)、platform-merge(6)、media-download(5)、task-management(4)、system-settings(7)、tools(6)、about(5)；全部选择器经渲染 DOM 校验存在性，标签页类页面（platform-management / tools）只指向默认可见元素避免被引擎静默跳过
  - 首页导引末尾附“首次使用建议从数据导入开始”上手建议
  - 数据导入导引讲解**导入模板**按媒体规则扫描磁盘、无列表文件也能匹配关联媒体；数据导出导引说明**导出范围**并非所有模板支持三类文件、不可用选项按模板自动置灰
- **导引开关持久化**：复用 `system_settings`（`guide_enabled` / `guide_prompted`，经 `/api/settings/get|save` 读写）；每页“跳过本页”与“已看过”状态存 localStorage（`guideSkipped_{page}` / `guideSeen_{page}`）；首次访问弹窗询问是否开启导引，页面右下角常驻「导引」按钮可随时重看

### Changed
- **导引引擎 UI 三语 locale**：`guide_name / guide_prev / guide_next / guide_skip / guide_help / guide_firstrun_msg / guide_firstrun_no / guide_firstrun_yes` 8 键正式并入 `locales/{zh-CN,en-US,ja-JP}.json`；引擎新增 `refreshLabels()`，在每次打开导引/显示入口时按当前语言重贴按钮、名牌与帮助标签并同步对话语言，规避语言包异步加载的首帧中文残留竞态

### Known Issues（预览版已知限制）
- 系统设置页暂无导引全局开关 UI（开关目前依赖首次询问与 localStorage/后端设置项）
- 精灵为单帧静态图 + CSS steps() 浮动动画，非真多帧逐帧动画
- 导引内容选择器基于当前版本页面结构，若后续页面改版元素 id 需同步更新对应 guides JSON，否则该步会被静默跳过

## [1.3.8] - 2026-10-26

> 版本机制重构 + ScreenScraper 刮削性能优化三项（统一连接池 / manifest 缓存全覆盖 / FAILED 任务 URL 复用）。

### Added
- **Column Operations tool**: batch copy/swap/overwrite/replace game column data with preview confirmation

### 版本机制重构
- **术语统一**："副本" 更名为 "版本"（UI 文案、日志、注释）；"裸 ROM" 更名为 "原始文件"（formats.json label、UI 显示）
- **运行时 version 属性**：游戏新增 `game.version`，从文件路径扩展名自动获取（如 `.nes` → `nes`、`.iso` → `iso`），不入库
- **导入自动识别**：导入时自动识别文件格式版本，无需手动指定
- `Game.java` 新增 `getVersion()` 瞬态方法；`formats.json` bare 格式 label 改为 "原始文件（解压后）"，id 保持 `bare` 不变
- 转换管线（bare/zip/7z/iso/cso/chd）逻辑完全不变；数据库表名和 Java 类名保持不变

### ScreenScraper 刮削优化
- **P0 — 统一 OkHttpClient 连接池**：新建 `OkHttpClientConfig.java` 共享 Bean（ConnectionPool 20/5min），`ScreenScraperApiServiceImpl`、`ScraperServiceImpl`、`GameManifestService`、`MediaDownloadServiceImpl` 全部改为注入共享客户端；媒体下载从 `HttpURLConnection` 迁移到 OkHttp，复用 TCP 连接节省 TLS 握手开销
- **P1 — manifest 缓存全覆盖**：`storeManifest()` 触发条件从"手动刮削+街机"简化为"所有刮削成功的游戏"（`ssGameId != null` 即缓存），后续刮削直接复用缓存 manifest，0 次 SS API 调用
- **P2 — FAILED 任务 URL 复用**：新增 `resetFailedTasksToPending()` 方法，重试时复用已存储的加密下载 URL，避免重新调用 jeuInfos 浪费配额

### Fixed
- **移除导出前 scraped 预检**：删除 export.html 预检流程与弹窗函数、`ExportController` `/preflight` 端点、`ExportService(Impl)` preflight 方法及 `GameMapper` `countUnscrapedGamesByPlatformId` 查询，多平台导出不再因未刮削游戏弹警告阻断；三语 locale 同步删除 9 个 `preflight_*` 键
- **i18n 语言包解析失败修复**：`zh-CN.json` 的 `confirm_reject_match` 值含未转义 ASCII 双引号导致 `response.json()` 抛异常、翻译表为空，数据导出/数据合并页面整页显示 i18n 键名；修复引号后，两页面自定义 i18n 应用逻辑增加 `translation !== key` 保护并消除异步加载时序竞态，三语补齐 8 个缺失文案（platforms_loaded、loading_frontends、frontends_loaded、please_select、merge_started、log_task_started、log_check_task_status、log_conflict_resolution）
- **v3 导出路径一致性修复**：`ExportOrchestrator` 在媒体拷贝前预计算每款游戏的 ROM 导出路径（单一计算源），并以 `romExportPaths` 注入 `TemplateV3ExportService`，保证数据文件中写入的媒体路径与实际拷贝位置完全一致；导出页模板下拉改用模板 shortName 显示
- **v3 导出路径表达式与占位符解析**：导出路径先做表达式求值、再应用简单变量替换（此前顺序相反导致表达式内变量未被替换）；目录创建前校验并拒绝未解析的 `{placeholder}`，避免生成字面量目录名
- **分离功能修复与弹窗筛选对齐**：`PlatformServiceImpl` 分离移动语义重构（单事务原子移动 + 目标平台字段补全），`TempSubsetGame` / `TempSubsetMapper` / `GameMapper` 补齐字段与查询；平台管理页分离弹窗的筛选条件与游戏列表检索区对齐

### Changed
- **v3 模板三语描述与内置模板同步**：全部 v3 导出/导入模板补充中/日/英三语 description；`retroarch-v3` / `retroarch-folder-v3` / `games-media-v3` 三份导出模板同步进 `src/main/resources/export-rules` 内置资源，升级后强制覆盖规则与内置模板保持一致

## [1.3.7] - 2026-10-25

> Patch release merging 1.3.1 fixes with critical media download architecture fixes, plus a brand-new **Toolbox** (translation / DAT generator / ROM variants). Headline: **media download tasks were written to the wrong database table, causing the UI to show 0 progress despite tasks completing in the background**.

### Fixed
- **Batch scrape under "Apply to all search results" produced no work** — the game-list page sends a nested `filters` object (the same contract every other batch endpoint already reads), but the scrape backend (`ScraperRequest` / `ScraperServiceImpl`) only inspected flat fields, so `hasFilters()` was always false and the batch branch resolved to an empty game list ("no games to scrape"). `ScraperRequest` now accepts the nested `filters` and flattens it (empty arrays/blanks normalized to null to avoid an empty `IN ()` returning 0 rows), and the batch branch now falls back to the **whole platform** when apply-to-all is selected with no filter conditions.
- **Media download tasks written to wrong database table** — `enqueueMediaTasksFromGameInfo()` created `ScrapeTask` objects inserted into `scrape_task` table, but the `platform-progress` API queried `media_download_task` table for media stats, so media completed/pending/failed counts always showed 0. Fixed to create `MediaDownloadTask` objects inserted via `mediaDownloadTaskMapper.insertBatch()` into `media_download_task` table.
- **ScrapeWorkerPool unable to dispatch media tasks from `media_download_task`** — The worker pool's listener thread only polled `scrape_task` table, so new media tasks in `media_download_task` were invisible and never dispatched. Added a second listener thread (`media-download-listener`) that picks PENDING tasks from `media_download_task` with optimistic locking (PENDING → DOWNLOADING), processes via `ScraperService.executeMediaDownloadTask(MediaDownloadTask)`, and updates status (COMPLETED/FAILED) in `media_download_task`. Both listeners share the same `workerPool` with automatic slot coordination.
- **SS quota (maxThreads) not synced to ScrapeStatus for UI display** — `getUserMaxThreads()` fetched the correct value from SS API but only stored it in `cachedMaxThreads` (ScraperServiceImpl field), not syncing to `ScrapeStatus`. Since `platform-progress` API reads `ScrapeStatus.getMaxThreads()`, the UI showed the hardcoded default (4) instead of the actual quota (6). Fixed by calling `scrapeStatus.updateQuotaFromSsuser(ssuserNode)` in `getUserMaxThreads()` after parsing the response.
- **Failed task modal trigger missing after media-download page rewrite** — The `showFailedTasks()` function existed in JS but no UI element called it after the Thymeleaf template rewrite. Made failed count numbers clickable links (`<a>` tags with `onclick="showFailedTasks('GAME_INFO')"` / `showFailedTasks('MEDIA_DOWNLOAD')`) and added `.md-fail-link` CSS styling (dashed underline, hover glow effect).
- **Container never had a `/data/rom-db` or `/data/tools` folder** — the image deliberately skips `data/rom-db/` (467 MB of libretro data is not shipped), but neither the Dockerfile nor the entrypoint created the folders, so inside a container there was nowhere to put DAT/RDB files and the import only logged “directory not found”. Both now create `/data/rom-db/metadat/generated`, `/data/rom-db/rdb` and `/data/tools`, `chown` them together with the other managed folders when `PUID`/`PGID` are set, and log one hint with the exact target paths while rom-db is still empty

### Added
- **Toolbox (工具箱, `/tools`)** — one page for offline and general-purpose utilities, holding three self-contained tools (translation, DAT generator, ROM variants) followed by shortcuts to the scraper-system and database pages. The translation and DAT panels are localized in zh-CN / en-US / ja-JP; the ROM-variant panel is currently Chinese-only
- **Translation Tool** — batch-translate `game.name`, `game.desc` and `rom_db.game_name` into any of 10 target languages (en/ja/zh/fr/es/de/it/ko/pt/ru; the source side also accepts auto-detect)
  - Scope is a single platform, a set of platforms (`rom_db`, picked with a multi-select) or the whole table; results are written to the dedicated `field_translation` table (`V1.0.29__field_translation.sql`) so originals are never overwritten, and “overwrite existing” decides whether already-translated rows are retried
  - Identical texts are translated once; live progress bar, per-item log and a stop button; the run happens on its own thread and keeps the last task id for polling
  - **Engine management** — add an OpenAI-compatible engine with Base URL + Model + API Key (optionally system prompt and temperature), then edit, delete, set as default or fire a one-sentence connectivity probe. An advanced mode accepts a raw provider JSON with `${var}` placeholders; secrets stay in config variables rather than inside the service JSON
- **DAT Generator** — export `rom_db` or the current game list as a standard ClrMamePro text DAT
  - Two sources: `rom_db` (grouped by platform name) and the game list (grouped by platform id). A per-platform pre-check lists total rows, exportable rows (name non-blank **and** CRC-or-serial present) and whether the ScreenScraper `systemId` resolves, so a platform that cannot be written back is visible before starting
  - Writes `{platform}.dat` into `data/rom-db/metadat/generated/` — the directory the DAT import already scans recursively — so the output can be fed straight back into `rom_db`; “import immediately after generating” does both in one run
  - Runs as a background job with progress / log / stop; generation and import are mutually exclusive so a half-written DAT is never imported
- **ROM Variants (ROM 副本)** — per-system copies of a game file in a chosen format, generated once and reused by export
  - **Capability matrix** — only qualifying systems are listed (console / handheld types; disc, optical and other ROM types and extensions excluded). Every system × format can be switched on or off and one export preference picked; state lives in `system_variant_capability` / `system_variant_preference`. The matrix is derived from `scraper_system` attributes at startup (and refreshed lazily by the API), so it is populated without manual entry
  - **Batch generation** — choose a platform, the formats and optionally force rebuild; runs as a background job with progress, per-item log and stop. Records live in `game_variant` (`V1.0.30__game_variant.sql`), files under `data/variants/` (override with `VARIANT_PATH`)
  - **Format survey** — read-only, per platform: classifies every game by extension (no file headers are read) into already present / can be added / cannot generate / needs repair, with per-format totals. Nothing is generated or written
  - **Pipeline overview** — the global module catalog (AVAILABLE / RESERVED) plus each system's declared routes and the chain the planner actually computes, so an unreachable target is visible before anyone clicks generate
- **Conversion pipeline (`com.gamelist.variant`)** — a planner returns the cheapest chain (fewest steps first, then total cost) and never routes through an unimplemented module
  - Pure-Java modules: `ecm2bin` (ECM decoder for record types 0–3 — literal, MODE1, MODE2 Form1/Form2 — regenerating each sector's EDC/ECC) and `cso2iso` / `iso2cso` (CISO v1 / zlib)
  - `chdman` modules: `bin2chd`, `iso2chd`, `multitrack2chd`, `gdi2chd`, `nrg2chd`, `toc2chd`; cue+bin, GDI, NRG and TOC all keep their track tables, so the CHD is a real multi-track disc rather than an empty shell
  - `ffmpeg` restores APE / FLAC CD audio to canonical 44.1 kHz / 16-bit WAV before `chdman` runs. ECM payloads are unpacked to a full 2352-sector image in a staging directory first, so the analysis card reports `payload=…` and warns that a whole-disc worth of free temp space is required
  - Still RESERVED (declared but not implemented, skipped by the planner): `bin2iso`, `iso2zso`, `iso2pbp`, `cso2bin`. `ECM → BIN` and `ECM → CHD` are READY; `ECM → ISO / CSO` reports INCOMPLETE because they both need `bin2iso`
  - `chdman` and `ffmpeg` are resolved in the same order: the path saved in the toolbox, then `gamelist.chdman.path` / `gamelist.ffmpeg.path` (i.e. `CHDMAN_PATH` / `GAMELIST_FFMPEG_PATH`), then a `CHDMAN` / `FFMPEG` environment variable, `PATH`, and `tools/`, `data/tools/` + `bin/` beside the program. The Docker image ships both `mame-tools` and `ffmpeg`, so neither needs installing in a container; JAR / EXE builds need them dropped into `data/tools/`, pointed at from the toolbox, or found on `PATH`
- **JSON-driven format and route tables** — `rules/variants/formats.json` (bare / ZIP / 7z generic; ISO and CSO scoped to PlayStation 57 and PSP 61; CHD scoped to 57/20/22/23/29/70/72/114/117), `capability-rules.json`, `system-pipelines.json` and `pipeline-modules.json`. `/api/variants/formats` feeds labels and column order to the UI, so adding or rescoping a format only touches JSON
- **Export integration** — the export page gained a per-system “ROM variant format” selector (`/api/variants/options`). `VariantResolver` resolves request → system preference → original, and falls back to the main file when a copy is missing, failed or stale (source size/mtime changed), recording the reason instead of silently shipping an outdated copy
- **Game-list variant indicator** — a fourth status icon (stacked layers): grey = none, blue = ready, yellow = stale, red = failed, with counts in the tooltip. Clicking it opens a per-game dialog carrying a live diagnosis (DIRECT / READY / SAME / INCOMPLETE / UNSUPPORTED / BLOCKED plus the chain text), the variant list, and generate-missing / force-rebuild / delete-all actions
- **External tool paths in the UI** — the ROM-variant panel gained an “External tools” (外部工具) sub-tab: one card each for `chdman` and `ffmpeg` showing available / unavailable, the resolved path, where it came from (UI setting / `gamelist.*.path` / environment variable / `PATH` / program directory) and the reported version, with a path field saved to `system_settings` (`chdman.path`, `ffmpeg.path`, `GET`+`POST /api/variants/tools`). Saving re-probes both tools immediately, no restart. An empty field returns to auto-discovery; a typed path that does not resolve is reported as unavailable rather than silently falling back to another binary on `PATH`
- **ffmpeg bundled in the Docker image** — `Dockerfile` / `Dockerfile.cn` now install `ffmpeg` alongside `mame-tools`, so APE/FLAC track extraction works in a container without mounting a binary
- **Third-party notices and install guides cover the external tools** — `THIRD-PARTY-NOTICES.md` gained a full ffmpeg section in all three languages (LGPL-2.1-or-later for official builds, GPL-2.0-or-later otherwise, source links, license-text location, separate-process statement). `INSTALL.md`, `INSTALL_zh.md` and the fnOS wizard now document the rom-db folders, where to drop `chdman` / `ffmpeg` (working-directory `data/tools/`, or `./data/tools/` on the Docker host), which builds to grab, the full resolution order, and how extra ROM folders (roms2 / roms3) are mapped into the single ROM root
- **Full-system filename matching** — `rom_db` now stores the real ROM filename from the DAT (`rom_file`, plus a normalized, indexed `rom_file_norm`), captured for every system (not just arcade) during DAT import. `filename_exact` matching resolves against `rom_file_norm`; content-level hits (crc/serial) stay confirmed (🟢) while name-level hits are flagged suspect (🟡) so they never masquerade as verified matches.
- **Dual-listener architecture in ScrapeWorkerPool** — `scrape-listener` continues handling `scrape_task` (GAME_INFO + legacy MEDIA_DOWNLOAD), while `media-download-listener` exclusively handles `media_download_task`. Both share the same `ThreadPoolExecutor` with backpressure via `availableSlots` calculation.
- **MediaDownloadTaskMapper optimistic lock methods** — `pickNextPendingMediaTasks(limit)` and `tryClaimMediaTask(id)` for safe concurrent task claiming from `media_download_task` table.

### Changed
- **Translations moved into a unified `field_translation` table** — `game.translated_name` / `translated_desc` are gone (`V1.0.29__field_translation.sql`). On the first start after upgrading, `FieldTranslationMigrationInitializer` copies any existing `translated_name` / `translated_desc` values into `field_translation` as `lang=zh`, then drops both columns. The guard checks whether the legacy columns still exist, so later restarts are no-ops
  - Export output is unchanged: `ExportRequest.translationLang` now injects the transient `translatedName` / `translatedDesc` that `-translated` fields and `coalesce(...)` already consumed, sourced from `field_translation` for the chosen language (empty = no injection, templates fall back to the originals)
  - Chinese names and synopses obtained for free during scraping are written to the same table (`lang=zh`) instead of the removed columns; `temp_subset_game` keeps its own copy of the two columns and is untouched
- ⚠️ **Breaking for anything reading the dropped columns** — custom SQL, external scripts or hand-written reports that query `game.translated_name` / `translated_desc` directly must switch to `field_translation` (`src_table='game'`, `src_field='name'|'desc'`, `lang='zh'`). The drop is irreversible, so back up the database before upgrading

## [1.3.0] - 2026-10-17

> Headline theme: **Local ROM matching** — import libretro-database (DAT/RDB) and ClrMamePro data to identify ROMs offline, speeding up scraping and improving match accuracy before ever hitting the ScreenScraper API.

### Added
- **Fast Local Matching** — identify ROMs offline against the local `rom_db` before ever calling ScreenScraper. Whitelisted systems (those exposing a reliable in-ROM identifier) take the millisecond-level serial / cartridge-header path and return instantly; every other system falls back to whole-file CRC32. It serves two purposes: users who don't want to scrape can quickly match local game data (basic info only), and successfully identified games automatically carry the authoritative CRC/serial into scraping — higher hit rate, fewer wasted API calls.
- **rom_db local matching database** (`V1.0.22__rom_db.sql`, `V1.0.24__rom_db_metadata.sql`, `V1.0.25__rom_db_md5_sha1.sql`, `V1.0.26__romdb_multilang_name.sql`)
  - Single `rom_db` table unifying cartridge platforms (CRC32) and disc platforms (serial), with standard EN/JP/CN game names, region, developer, publisher, release year, genre, MD5/SHA1
  - Data sources: libretro-database No-Intro + Redump DAT + RDB, and ClrMamePro DAT (`ClrMameProDatParser`)
  - Two-phase in-memory merge import: recursive DAT scan (auto-detects redump/no-intro/serial sub-dirs) deduped by `systemId:CRC` with complementary field fill, then RDB supplement for richer metadata
  - **Incremental merge mode** — same CRC only fills empty fields, never overwrites existing data; safe to import multiple sources repeatedly
- **Manual data-import UI in system settings**
  - Copy `.dat` files to `data/rom-db/metadat/` and `.rdb` files to `data/rom-db/rdb/`, then trigger import with a live progress bar (percent/count/detail)
  - Separate DAT and RDB import actions plus a “clear match database” (清零匹配库) destructive reset with confirmation
- **Unified multi-tier matching pipeline** (`RomDbServiceImpl`)
  - L0 filename serial regex → L1 CRC32 (all platforms) → L2 disc serial extraction (whitelist systems) → L3 cartridge header ID → name fallback for hacked/modified ROMs
  - Disc identifier extraction via `DiscSerialExtractor`: SYSTEM.CNF (PS1/PS2), PARAM.SFO (PS3), IP.BIN (Saturn/MegaCD/Dreamcast), NGC 6-byte game ID
  - Cartridge header reader via `CartridgeHeaderReader`: GB/GBC/GBA/N64/etc. millisecond-level header ID lookup (far faster than full-file CRC32)
  - ZIP/7z handling computes the **inner ROM entry CRC** (No-Intro convention) rather than the container CRC
- **Special (non-CRC) identifier matching — supported systems & formats**
  Local matching extracts an in-ROM identifier (serial / header ID) instead of whole-file CRC32 for the systems below; all other systems fall back to CRC32 (and blacklist systems are blocked).

  | System (id) | Identifier source | Supported image formats |
  |---|---|---|
  | PlayStation (57) | SYSTEM.CNF boot line | `.iso` `.bin` `.img` `.cso` `.pbp` |
  | PlayStation 2 (58) | SYSTEM.CNF boot2 line | `.iso` `.bin` `.img` `.cso` `.pbp` |
  | PlayStation 3 (59) | PARAM.SFO TITLE_ID | `.iso` `.bin` `.img` |
  | GameCube (13) | header 6-byte game ID | `.iso` `.gcm` `.bin` |
  | Sega Saturn (22) | IP.BIN `SEGA SEGASATURN` → +0x20 | `.bin` `.cue` `.iso` |
  | Sega Mega-CD (20) | IP.BIN `SEGA SEGAMEGADRIVE` → +0x20 | `.bin` `.cue` `.iso` |
  | Sega Dreamcast (23) | IP.BIN `SEGA SEGAKATANA` → +0x40 | `.bin` `.cue` `.iso` `.cdi` `.gdi` |
  | Game Boy (9) | header 0x0134 title | raw `.gb/.gbc` + `.zip` (inner entry) |
  | Game Boy Color (10) | header 0x0134 title | raw `.gb/.gbc` + `.zip` |
  | Game Boy Advance (12) | header 0xAC game code | raw `.gba` + `.zip` |
  | Nintendo 64 (14) | header 0x3C cart ID | raw `.z64/.n64/.v64` + `.zip` |
  | Genesis / Mega Drive (1) | header 0x180 domestic serial | raw `.bin/.md/.gen/.smd` + `.zip` |
  | SNES / SFC (4) | LoROM 0x7FC0 / HiROM 0xFFC0 internal title | raw `.smc/.sfc` + `.zip` |
  | Nintendo DS (15) | header 0x0C game code (4 bytes) | raw `.nds` + `.zip` (inner entry) |
  | Nintendo 3DS (17) | NCSD header product code (e.g. `CTR-P-A3RP`, scanned in first 64 KB) | `.3ds` `.cci` |
  | Nintendo Wii (16) | disc header game ID → 4-byte code (`.iso` @0x00 / `.wbfs` @0x200) | `.iso` `.gcm` `.wbfs` |

  - Cartridge platforms additionally read headers from inside `.zip` (inner ROM entry); Sega disc platforms do not unwrap `.zip`.
  - **New in 1.3:** Dreamcast `.cdi` (DiscJuggler images are uncompressed but IP.BIN sits at an arbitrary depth up to hundreds of MB → full-file magic scan) and `.gdi` (GD-ROM text index parsed, every data-track `.bin` scanned for the magic); Dreamcast serial offset corrected to `magic+0x40` (Saturn/MegaCD remain `+0x20`). Nintendo handheld/disc **NDS (15)** / **3DS (17)** / **Wii (16)** added: NDS reads the 4-byte game code at 0x0C, 3DS scans the first 64 KB for the NCSD product code, Wii reads the disc-header game ID (raw `.iso` at 0x00, or `.wbfs` at 0x200 behind the 512-byte WBFS header) and matches on the 4-byte code — verified against real NAS libraries (NDS 15/15, Wii-WBFS 15/15 matched; 3DS misses only where the title is absent from the local rom_db, not an extraction failure). Wii (16) moved from blacklist to whitelist.
  - **Not yet supported:** `.chd` disc images — planned (needs a Java CHD hunk reader; see roadmap). Blacklist (still blocked from local matching): PC-FX (72), PCE-CD (114), Neo Geo CD (70), 3DO (29), PSP (61).
- **Blacklist / whitelist matching configuration** (`RomDbMatchingConfig`) — a three-tier routing table that decides *how* (or whether) each system is matched locally
  - **Why a black/white list exists:** a whole-file CRC32 on a disc image costs 30–60s per file over NAS, and a hacked/translated ROM's CRC never matches a standard dump anyway (its metadata stays empty, so ScreenScraper is still required). Systems that expose a reliable in-ROM identifier are therefore fast-tracked to the millisecond-level serial/header path (**whitelist**), while disc systems with *no* reliable internal identifier are blocked from local matching entirely (**blacklist**) to avoid pointless full-file hashing.
  - **Whitelist (16 systems — serial / header extraction path):**
    - Disc: PlayStation (57, SYSTEM.CNF), PlayStation 2 (58, SYSTEM.CNF), PlayStation 3 (59, PARAM.SFO), GameCube (13, 6-byte header game ID)
    - Sega disc (IP.BIN magic): Saturn (22, magic+0x20), Mega-CD (20, magic+0x20), Dreamcast (23, magic+0x40; also `.cdi`/`.gdi`)
    - Cartridge (header ID): Game Boy (9), Game Boy Color (10), Game Boy Advance (12), Nintendo 64 (14), Genesis / Mega Drive (1), SNES / SFC (4)
    - Nintendo handheld / disc (new in 1.3): Nintendo DS (15, game code @0x0C), Nintendo 3DS (17, NCSD product code), Wii (16, disc-header game ID; `.iso` @0x00 / `.wbfs` @0x200)
  - **Blacklist (5 systems — local matching blocked):** PC-FX (72), PC Engine CD-ROM (114), Neo Geo CD (70), 3DO (29), PSP (61) — all disc-based with no reliable internal serial extraction
  - **Default:** every other cartridge / arcade system falls back to whole-file CRC32
  - **Strategy & precedence:** the blacklist is an absolute block (checked first — hides the UI button and rejects the API call); the whitelist routes to serial/header extraction; all others use CRC32. Within an enabled run the fixed order is serial → CRC → filename.
- **Platform mapping layer** (`RomDbPlatformMapping`): normalizes libretro-database platform names to ScreenScraper `systemId`
- **REST API** (`RomDbController`): `/api/rom-db/lookup` (unified serial→CRC with 5-level fallback), `/lookup/serial`, `/search`, `/check/{systemId}` (support/blacklist/whitelist status), `/import-dat`, and async batch match by platform
- **Front-end “本地匹配” (Local Match) action** on game-list: per-system support check, button tooltip distinguishes serial vs CRC matching; batch match runs as a background task (`ROM_DB_MATCH`, viewable in task management)
- `matched` flag on game (`V1.0.23__game_matched.sql`) records local-match results; `scrape_task.task_id` (`V1.0.27__scrape_task_add_task_id.sql`) links match tasks to the background task queue
- **Fuzzy match + manual confirmation** (`/api/rom-db/fuzzy-candidates`, `/api/rom-db/fuzzy-confirm`): after exact matching, still-unmatched games can be run through a candidate list (cleaned filename → `searchBySystemAndName`, up to 10 candidates each, batch capped at 30 games); the user picks the correct entry in `fuzzyMatchModal` before it is written back — no silent auto-fill, so near-miss titles (e.g. Contra vs Super Contra) are never force-matched. The filename-cleanup rule (strip extension/brackets, underscore→space, lowercase) is shared as a common utility.
- **Per-operation matching-method selection** for local match (game-list + platform-management modals)
  - Three checkboxes: serial extraction / CRC / filename match; unchecked methods are skipped entirely (no I/O at all)
  - Fixed execution order serial → CRC → filename applies only among checked methods; filename serial regex extraction moved into the filename branch
  - Modal explains the trade-off up front: serial is millisecond-fast but does not verify ROM integrity; CRC is exact but requires a slow full-file hash; filename only extracts a serial or does fuzzy name search
  - Serial checkbox auto-disabled and greyed out for non-whitelisted systems; API accepts a `methods` array (legacy `fileNameExtract` still supported)

### Changed
- Scraping pipeline now queries rom_db first and substitutes the authoritative CRC/serial before calling ScreenScraper (`ScraperServiceImpl`, “v1.3 ROM 数据库匹配 + CRC 管线”), improving SS hit rate and cutting wasted API calls

### Fixed
- `SsNameNormalizer` regex typo caused `ExceptionInInitializerError`, hanging ScreenScraper scraping for ~2 weeks; fixed the character-class pattern so class initialization succeeds again
- Rich-text i18n entries were being flattened to a single line: `I18n.updatePage()` assigned `textContent`, wiping all `<br/>`/`<b>`/`<a>` markup — the ROM-DB import tip lost its DAT/RDB path instructions and the libretro-database attribution link. Added a `data-i18n-html` attribute rendered via `innerHTML`, restored the full tri-lingual tip, and expanded the acknowledgment (libretro for data integration + No-Intro / Redump / TOSEC / ClrMamePro / MAME for the data sources)

### Planned for 1.4–1.5
- [ ] **Full-workflow onboarding / interactive guide** — a step-by-step walkthrough of the import → match → scrape → media → export pipeline for first-time users
- [ ] **Button / feature help** — inline explanations for every action button and dialog, making the (admittedly convoluted) feature set self-documenting
- [ ] **Possible: archive extraction & format conversion** — decompress packed ROMs and convert between image formats (e.g. ISO ↔ CHD, GDI/BIN ↔ CHD); scope still under evaluation

## [1.2] - 2026-09-28

### Added
- Removed export multi-threading option
  - Thread count selector removed from export page UI (no performance benefit on single-disk I/O)
  - ROM and media file copying now runs in single-threaded mode for simplicity and correctness
  - `ExportRequest.threadCount` field and related constants removed from backend
  - Eliminates misleading UI that suggested parallel speedup where none exists
- Batch platform operations on platform-management page
  - Checkbox column with select-all for each platform row
  - Always-visible batch toolbar with 5 actions: Scrape, Translate, Swap Translations, Scan Stats, Delete
  - Buttons disabled until platforms are selected; toolbar shows selected count
  - Batch scrape/translate open existing modals and apply to all selected platforms
  - Batch swap/scan fire API calls in parallel with confirmation dialog
  - `DELETE /api/platforms/batch` endpoint for batch platform deletion
- Failed task viewer modal
  - Click failed count on media-download page opens a styled modal listing failed tasks
  - Each row shows game name (clickable link to game-edit page), platform, error message, and retry button
  - Separate views for game info failures and media download failures
  - Full i18n support (zh-CN, en-US, ja-JP)
- Separate game info / media download progress cards on media-download page
  - `getStatus()` API returns categorized counts (gameInfoPending/Running/Completed/Failed + mediaPending/Running/Completed/Failed)
  - Two independent progress cards: "🎮 游戏信息刮削" and "🖼️ 媒体文件下载"
- `media_scope` field on `scrape_task` table persists media preferences so game info tasks produce media download tasks on completion
  - Flyway migration `V1.0.19__scrape_task_media_scope.sql`
  - `enqueueGameInfoTasks()` stores media scope; `executeGameInfoTask()` restores it
- Unified scraping task pool with dynamic worker threads
  - New `scrape_task` database table replaces in-memory thread management with persistent task queue
  - `ScrapeWorkerPool` with `ThreadPoolExecutor` supports runtime dynamic thread resizing (no restart needed when SS maxThreads changes)
  - Three-level priority scheduling: User scrape (0) > Media download (10) > Arcade auto-download (50)
  - JSON game info tasks automatically produce media download tasks in the same queue
  - SS quota validation on every API response; auto-adjusts thread pool when maxThreads changes
  - Periodic quota refresh every 100 media tasks when no JSON tasks are pending
  - `ScrapeStatus` replaces `ThreadResourceManager` for quota storage and real-time monitoring
  - App restart auto-recovers interrupted tasks (RUNNING → PENDING on startup)
- Theme package system
  - `ThemeController` REST API (`GET /api/themes`, `/api/themes/current`, `POST /api/themes/apply`) for listing, querying and switching themes
  - `ThemeManager` JS module loads theme config, injects CSS variable overrides and dynamically loads custom fonts
  - `SoundEngine` JS module for per-theme sound effect support
  - Theme grid UI in system-settings page with live preview cards and active indicator
  - Theme storage: `data/themes/{themeId}/theme.json` with colors (dark/light mode), fonts and sounds sections
  - Default theme (`data/themes/default/theme.json`) ships with the application
  - Active theme persisted in `localStorage` and applied on every page load via `theme-manager.js`
- Scraper media download resource isolation
  - Media download threads now use an independent `Semaphore` (3 concurrent permits) instead of sharing `ThreadResourceManager` with game info threads
  - Eliminates resource pool contention that caused scraping hangs and slow media downloads
  - Applied to both `ScraperServiceImpl` (in-scrape media download) and `MediaDownloadServiceImpl` (standalone media download)
- Template variables collection mechanism (v3 `variables` block)
  - Optional top-level `variables` block in v3 templates declares global variables the user sets before an import/export runs (e.g. a URL prefix, the ROM output folder)
  - `TemplateV3.TemplateVariable` model + `getValidVariables()`/`getDeclaredVariableNames()`/`buildEffectiveVariables()` helpers; names clashing with built-in variables are ignored (built-in wins)
  - `ExportRequest.templateVariables` and import request bodies carry user values; injected into the shared vars map so variables work in both `{var}` placeholders and `concat(...)`/`+` expressions (URL/string concatenation)
  - `ExportOrchestrator.applyTemplateVariables` resolves per-platform `default` expressions; `TemplateV3ImportService.setGlobalVariables` injects into `rawFields` via `putIfAbsent` (game-parsed fields win)
  - Server-side `required` validation on export/import entry points (400 with missing variable list)
  - `GET /api/export/rules` and `/api/import/templates` expose each template's `variables` declarations
  - Shared frontend modal `js/template-vars.js` (`tv-` prefixed, i18n keys `tv_*`) wired into `export.html` and `data-import.html`; multi-platform batch pops up once
  - Sample template `rules/export/retroarch-folder-v3.json` (`romSubdir` + `cdnBase`)
- Notification center with SSE real-time push
  - `notification` table + REST API (`/api/notifications`, `/unread-count`, `/read`, `/stream`)
  - `NotificationServiceImpl` with 5-minute timeout + 15-second heartbeat
  - `TaskServiceImpl.completeTask/failTask` auto-creates notifications
  - Frontend EventSource with `pagehide` graceful close
- Scrape media type preset from export template
  - `GET /api/export/rules` returns `mediaTypes` array per template
  - Scrape modals in platform-management and game-list add "Preset from template" row (dropdown + apply + clear)
- Batch aggregation endpoints for performance
  - `GET /api/media-download/platforms/summary` — single GROUP BY replaces N+1 COUNT queries
  - `GET /api/gamelist/statistics/platforms/{platformId}` — single-platform stats replaces full-table scan
- Scraper media path restructure (phase 1-2)
  - New path rule: `data/scraper/games/{ssSystemId}/{ssGameId}/{type}.{ext}`
  - Local reuse check skips already-downloaded media
  - `ss_game_id` column added to game and temp_subset_game tables
  - `PathResolver.resolveGameMediaDir` centralizes directory logic
  - DB indexes: `idx_mdt_platform_status`, `idx_mdt_status_order`, `idx_game_platform_id`, `idx_game_platform_scraped`, `idx_game_name`, `idx_game_path`
- Search area multi-select dropdowns
  - Developer, publisher and genre (two-level: top-level + sub-genre) filters upgraded from flat checkboxes to searchable multi-select dropdowns
  - `GET /api/gamelist/filter-options` returns developers, publishers and a genre tree (top-level with children)
  - `publishers` filter parameter added to game list and platform game endpoints
  - Built-in `ss-genres.json` caches ScreenScraper's 159 genres with parent-child relations (zero runtime API calls)
- Game list search state persistence
  - `sessionStorage` saves search term, filter selections, page number before navigating to game-edit page
  - `restoreSearchState()` auto-restores all search conditions on return (keyword, filters, pagination, search area visibility)
  - State keyed by platformId so different platforms maintain independent search contexts
  - User-initiated "Reset" clears saved state
- Game list icon type selector
  - Toolbar dropdown lets users choose icon display type: Auto (boxart priority), 2D Box, Screenshot, Logo (Wheel), Steam Grid, Fanart, Original Image
  - Default "Auto" mode prioritizes consistent boxart media (`box2d > steamgrid > image > boxFront > poster > ss > fanart`) instead of mixing logos/screenshots
  - Selection persisted in `localStorage` and applied instantly with re-render
- Fixed table scroll layout with sticky headers
  - Game list and platform management pages now scroll tables within fixed-height containers instead of whole-page scrolling
  - Toolbar, search area, and pagination controls remain visible at all times
  - Table headers (`th`) use `position: sticky` to stay visible when scrolling through data
  - Viewport locked with `.app-layout { height: 100vh }` to prevent page-level scroll
  - Search area has `max-height: 50vh` with internal scroll when expanded
- Empty field filters in game list search
  - New "Empty Field Filter" checkbox group in search area: game name, description, genre, players, publisher, rating
  - When checked, fetches all data and filters client-side for fields that are null/empty
  - Supports pagination on filtered results; state persisted in sessionStorage
- Empty/not-empty global toggle for field filters
  - Both game-list and platform-management pages now offer a global toggle: "为空" (empty) / "不为空" (not empty)
  - When "not empty" is selected, checked fields filter for games that HAVE values (IS NOT NULL AND not blank)
  - Client-side cache key includes the mode, so switching modes invalidates cached results
  - Session storage persists the selected mode across page navigations
- Separation modal filter UI restructure
  - Developer/publisher/genre dropdowns now have search input boxes for quick filtering
  - Language dropdown expanded to 12 languages (en/zh/ja/fr/de/es/it/pt/ko/ar/nl/ru)
  - New empty field filter section in separation modal (6 checkboxes: name/desc/genre/players/publisher/rating)
  - Scrape status checkboxes aligned to four-tier values: scraped/original/poor_quality/raw
  - Multi-select support for developers, publishers, genres, and players in backend SQL (OR LIKE matching)
- Game edit page search auto-fill with filename
  - "Search Game" modal now pre-fills search box with game filename (without extension) when game name is empty
  - Extracts filename from game path, strips extension for better ScreenScraper matching
- Genre dialect mapping (term mapping system)
  - `term_mapping` table with many-to-one structure: multiple source terms → single normalized target, keyed by `(source_term, category)`
  - 261 seed entries across 2 categories (`genre` for genre normalization, `system_alias` for platform matching)
  - `map(value)` and `mapFirst(value)` expression functions in v3 export templates for runtime genre lookup
  - `map()` returns all matching targets (for multi-value scenarios); `mapFirst()` returns single value (for directory names)
  - Racing/Driving dialect mapping added to unify synonymous genre terms
  - System alias `ss` → Sega Saturn (systemId 22) added for smart platform matching
- fnOS fpk v1.2.0 package
  - Rebuilt fnpack with detailed Chinese description and app metadata
  - Install wizard adds optional ROM directory 2 & 3 fields (`fk_roms2_path`, `fk_roms3_path`); leaving empty skips mounting
  - Docker compose mounts additional ROM paths to `/tmp/fk-romsN` transit paths
  - `entrypoint.sh` conditionally creates symlinks in `/data/roms/` only when mounted directories are non-empty

### Changed
- Platform management action column simplified: removed per-row scrape/translate/swap/delete/scan/view buttons, kept only edit/separation/statistics; all batch operations moved to toolbar
- Failed task modal redesigned with card-style grid layout, backdrop blur, and CSS design tokens (replaced inline styles)
- Full Thymeleaf migration: all 18 pages converted from static HTML to Thymeleaf templates with shared layout fragments
- Unified purple design system across all pages (`--accent-primary: #8b5cf6`, `.pg-container`, normalized button classes)
- Platform management action column: replaced text buttons with icon buttons (`action-icon-btn` + emoji + i18n tooltip)
- Platform management row click delegation restored (click row = view games, click name = inline edit)
- Import template description now shows `notes` field for richer context
- Frontend polling optimized: 3 requests per cycle (was 3+3N), reentry guard, visibilitychange pause
- Internationalization: ~50% of remaining untranslated Chinese text resolved (700→357 lines)
- Column sorting on platform-management and game-list tables (click header to sort, click again to reverse)

### Fixed
- Sortable table headers not staying fixed during scroll (`.game-table th.sortable` and `#platformTable th.sortable` had `position: relative` overriding `position: sticky`; changed to `position: sticky`)
- `changePageSize()` losing search conditions when changing page size (now preserves search term and filters)
- Circular dependency crash: `ScrapeWorkerPool → ScrapeStatus → ScraperServiceImpl → ScrapeWorkerPool` fixed with `@Lazy` on ScrapeWorkerPool fields
- Media download tasks never created: `executeGameInfoTask()` sent empty `ScraperRequest` without `mediaScope`, so `enqueueMediaTasksFromGameInfo()` never produced tasks; fixed by persisting and restoring media preferences
- Game edit URL in failed task modal: `/game-edit/{id}` → `/game-edit?id={id}` (page uses query parameter, not path variable)
- Notification bell playing multiple sounds simultaneously: MutationObserver now skips elements inside `#notificationModal` to prevent batch audio triggers
- Scraper hang / deadlock caused by `ThreadResourceManager` counter corruption
  - `MediaDownloadServiceImpl.finally` called `reset()` before `shutdownNow()`, but worker threads still called `releaseForMedia()` after reset, driving `mediaActive` to -6 and `availableThreads` to 12
  - Subsequent scraping tasks inherited corrupted state (12 game info threads running instead of max 6)
  - Fix: scraper now calls `reset()` at the start of each scraping task to ensure clean state
- Media downloads extremely slow due to shared resource pool contention with game info threads
  - Game info threads (high priority, 120s readTimeout) occupied all 6 resource slots, starving media download threads (low priority, 5s timeout)
  - Fix: media downloads use independent `Semaphore` with 3 permits, completely decoupled from `ThreadResourceManager`
- Media download throughput improved: buffer size increased from 8KB to 64KB in both `ScraperServiceImpl.downloadMediaFile` and `MediaDownloadServiceImpl.downloadMediaFileWithStatus`
- Media download page causing system-wide slowdown (N+1 request storm → batch GROUP BY)
- Platform details page freezing (full-table SUM CASE scan → single-platform query + index)
- Browser spinner on page navigation (SSE zombie connections exhausting HTTP/1.1 6-connection limit)
- Scrape results always showing 0 success 0 failure (missing `org.tukaani:xz` causing `NoClassDefFoundError` bypassing `catch(Exception)`; added xz dependency + `catch(Throwable)`)
- Media download page showing "no tasks" despite tasks existing (H2 unquoted SQL alias folded to uppercase, `row.get("platformId")` always null; fixed with `AS "platformId"`)
- temp-subset-edit notification unread count never decrementing
- platform-details JS null reference after banner removal
- Genre filtering broken for multi-genre games (`genre IN` exact match vs comma-separated values; now matches `genreid` with comma-boundary LIKE)
- Scrape-status filter not working (frontend sent `fully/partially/not` while SQL expected `scraped/original/poor_quality/raw`; search area now offers the same four statuses as platform management)
- Export genre subdirectory fragmentation: `map()` returned all matching dialect combos producing directory names like `ACT-AVG` instead of a single folder; switched to `mapFirst()` for single-value result
- `poor_quality` scrape-status filter too broad: original SQL matched any scraped game missing a single media type (box_2d/ss/wheel all null for every scraped game), making it indistinguishable from `scraped`; redefined to check metadata completeness (desc/developer/publisher/genre/releasedate)
- Notification modal positioning broken on data-import page (missing `position: fixed` CSS; moved `#notificationModal` positioning to global `theme.css` so all pages share correct fixed overlay + centering)
- `TermMappingInitializer` seed data bug: `hasSeedData()` checked total row count but `seedGenreMappings()` ran first inserting genre rows, causing `system_alias` seeds to be skipped; fixed by filtering on `category = 'system_alias'`
- Game list search state lost after editing a game: second `loadGames` function definition (line 1975) overrode the first but didn't fall back to global `currentSearchTerm`/`currentSearchParams` when called without parameters; pagination and `restoreSearchState()` calls lost search conditions and showed all games
- Empty field filter pagination causing 500 error: clicking "next page" re-requested server with `pageSize=99999`; added client-side cache (`window._emptyFieldCache`) so filtered results are fetched once and paginated locally
- Separation modal TypeError crash: JS referenced 6 non-existent element IDs (`yearMin/yearMax/developer/publisher/genre/minPlayers` instead of `startDate/endDate/developerSelect/publisherSelect/genreSelect/playersSelect`), causing null.value TypeError on submit
- Separation modal scrape status values mismatch: form sent `fully/partially/not` but SQL expected `scraped/original/poor_quality/raw`; now uses correct four-tier values
- `gameNameRegex` filter missing from `selectGamesByFilter` SQL (only existed in `countGamesByFilter`), causing regex filter to have no effect on separation results

### Breaking Changes
- ⚠️ Scraper media directory structure changed from `{platformName}/{localId}/{region}/` to `{ssSystemId}/{ssGameId}/`. Previously scraped media files are not directly reusable; users need to re-scrape or wait for a future compatibility migration.

### Removed
- Legacy v2 template documentation (import-templates, export-functionality, media-mapping docs)

## [1.1-RC1] - 2026-09-14

### Added
- ScreenScraper full integration
  - Game metadata and media scraping via ScreenScraper API v2
  - CRC32 calculation for accurate ROM identification
  - Real-time quota monitoring and thread resource management
  - Batch scraping with configurable concurrency
  - Media download task queue with pause/resume support
- v3 Template System
  - New generation import/export templates with expression engine
  - Template variables: {filename}, {filepath}, {stem}, {ext}, {dir}, {sub}, etc.
  - Built-in functions: upper(), lower(), trim(), replace(), if(), default()
  - mediaDiscovery configuration for intelligent media file matching
  - Support for Pegasus, ES-DE, RetroBat, EmuELEC, EmuELEC, Skraper-ES v3 templates
- Game Edit Page (game-edit.html)
  - Dedicated standalone page for game editing
  - Full field support with media preview
  - Path field enhancement with absolute path display
- File existence verification during import
  - Validates game files exist on filesystem
  - Visual indicators (red font) for missing files in game list
  - File status filtering in search and platform separation
- Background task recovery
  - Auto-resume interrupted media download tasks on startup
  - Auto-resume background tasks after application restart
- Windows EXE distribution
  - jpackage-based app-image packaging with bundled JRE
  - No Java installation required for end users

### Changed
- SS Standard Field Migration
  - Unified MediaType enum with 50 media types aligned to ScreenScraper nomcourt standard
  - Database schema updated with all SS standard columns
  - Frontend UI fields aligned with database schema
  - Backward compatibility maintained for legacy field names
- H2 Database schema completion
  - Added all missing columns via ALTER TABLE ... ADD COLUMN IF NOT EXISTS
  - init.sql now serves as single source of truth for schema
- Docker improvements
  - Runtime base image changed from openjdk:27-ea-17-jdk-slim to eclipse-temurin:17-jre (stable)
  - Health check no longer depends on actuator endpoint
  - Consolidated to 2 Dockerfile variants (standard + China mirror)
- Import media discovery moved to template-driven matching
  - Media file lookup now follows template rules instead of hardcoded paths
  - ROM filename vs display name priority strategy for media matching
- Pegasus v3 import handles multi-file entries via files field expansion

### Fixed
- Fixed Spring Boot circular dependency between ScraperService and MediaDownloadServiceImpl (@Lazy)
- Fixed H2 database FOR UPDATE SKIP LOCKED compatibility
- Fixed v3 import missing absolutePath causing scraper API 400 errors
- Fixed frontend relative path rendering for media files
- Fixed template parameter not passed to conversion method
- Fixed media type name case sensitivity
- Fixed platform statistics table overflow
- Fixed Flyway disabled causing init.sql and database schema inconsistency

### Improved
- Enhanced game filtering and search with file status options
- Improved XML parsing for better frontend template compatibility
- Added ErrorLogWriter for centralized error logging
- Template expression engine with comprehensive built-in function set
- Import media matcher with detailed logging for path resolution

## [1.0.6-beta3] - 2026-05-11

### Added
- Added file existence verification during game import
  - Supports traditional import and template import methods
  - Validates game files exist on the filesystem
- Added file status filtering in game list search
  - Filter games by "File Exists" or "File Not Exists" status
- Added file status filtering in platform separation modal
  - Filter games by file existence before separation
- Added internationalization support for file status UI elements
  - Added `file-status`, `file_status`, `file_exists`, `file_not_exists` keys
  - Supports Chinese, English, and Japanese languages

### Changed
- Game list displays games with missing files in red font
  - Game names shown in bold red (#ff4444) when file does not exist
  - Game paths shown in red (#ff6666) when file does not exist
- Updated Docker image tag to `dev` for development builds

### Fixed
- Fixed file existence verification logic not being properly set during import

### Improved
- Enhanced game-list.html search functionality with file status filter options
- Enhanced platform-management.html separation functionality with file status filter

## [1.0.6-beta2] - 2026-05-08

### Added
- Added EmuELEC import/export templates (`emuelec.json`)
  - Export template: Supports exporting game metadata and media files
  - Import template: Supports importing from EmuELEC gamelist.xml and downloaded_images
  - Supports three gamelist.xml lookup locations as per EmuELEC specification
  - Includes 15+ media types: box2dfront, box2dback, box2dside, box3d, fanart, screenshot, video, wheel, banner, manual, images, titlescreen, marquee, miximage, cartridge, bezel
- Added `exportOptions` configuration for export templates
  - `gameFiles`: Controls whether ROM files can be exported (default: true)
  - `mediaFiles`: Controls whether media files can be exported (default: true)
  - `gameListFile`: Controls whether gamelist.xml can be exported (default: true)
  - `showWarning`: Controls whether to display template limitation warnings (default: false)
- Added enhanced media file lookup logic
  - Now executes template rules regardless of whether media files exist in gamelist.xml
  - Supports filling in missing media types even when some are already present
  - Added detailed logging for media file matching paths
- Added missing media types to Skraper-EmulationStation import template
  - Added `boxFull`, `cartridge`, `manual`, `logo`, `bezel`, `panel`, `cabinetLeft`, `cabinetRight`, `tile`, `steam`, `poster`, `background`, `music`

### Fixed
- Fixed ES-DE import template not finding `downloaded_media` folder
  - Adjusted media path rules to use `../../downloaded_media/{platform}/{mediaType}/{filepath}.{ext}`
- Fixed media file matching not logging complete paths
  - Added detailed log output showing all attempted paths
- Fixed media type name case sensitivity issue
  - Added case-insensitive matching for media type names (e.g., `boxFront` vs `boxfront`)
- Fixed platform statistics page duplicate file conflict table overflow
  - Added vertical scroll (`max-height: 300px; overflow-y: auto;`)
  - Added horizontal scroll for wide tables
  - Set minimum table width for better readability
- Fixed template parameter not being passed to conversion method
  - Added `ImportTemplate template` parameter to `convertToGameModel` method

### Improved
- Improved ES-DE export template documentation
  - Added clear description about ROM file export restriction
  - Updated to English description for international compatibility
- Improved EmuELEC export template documentation
  - Added clear description about ROM file export restriction
  - Updated to English description for international compatibility
- Improved export page UI to reflect template restrictions
  - Automatically disables checkboxes based on `exportOptions` configuration
  - Shows warning message when template has export restrictions
  - Dynamically displays template description from JSON file
- Updated skraper-es.json import template with comprehensive media types
  - Now covers all standard Skraper media types
  - Added multiple path rules for better compatibility

### Known Issues
- Some text entries are still not fully translated

### Roadmap
- **1.1**: First official release
  - Import/export templates:
    - EmuDeck
    - ~~Lakka~~ ✅ Done
    - ~~EmuElec~~ ✅ Done
    - Recalbox
    - Batocera
  - Multi-file game support (e.g., DOS games) by treating entire game folders as game entries
  - Folder export configuration with configurable parent directory levels
  - Advanced game filtering options
  - Native Windows support with standalone EXE distribution
- **1.2**: Integrate with ScreenScraper API for game scraping functionality
- **1.3**: Statistics dashboard for game collection analytics

## [1.0.6-beta] - 2026-05-01

### Added
- Added Lakka .lpl playlist format import/export support
  - Support for 5-line and 6-line .lpl formats
  - Automatic format detection
  - Support for DETECT placeholder handling
  - ZIP ROM path parsing with `#` separator
- Added `{filepath}` template variable for media file matching
  - Supports media files organized in subdirectories
  - For example: `media/screenshot/{filepath}.{ext}` → `media/screenshot/path1/path2/game.png`
- Added Skraper-EmulationStation import template (`skraper-es.json`)
  - Supports Skraper-scraped data for EmulationStation frontend
  - Full support for deep subdirectory media file paths
  - Includes all Skraper media types: box2dfront, box2dback, box2dside, box3d, boxtexture, fanart, images, marquee, screenmarquee, screenmarquesmall, screenshot, screenshottitle, steamgrid, support, supporttexture, videos, wheel, wheelcarbon, wheelsteel
- Added EmulationStation DE (ES-DE) export template (`esde.json`)
  - Follows ES-DE official directory structure
  - gamelist.xml exported to `gamelists/{platform}/` folder
  - Media files exported to `downloaded_media/{platform}/` folder
  - Supports 15+ media types: boxfront, boxback, cartridge, titlescreen, miximage, marquee, fanart, video, manual, wheel, screenshot, banner, box3d, bezel, steamgrid
  - Automatic `./` path prefix for gamelist.xml entries
- Added EmulationStation DE (ES-DE) import template (`esde.json`)
  - Supports importing ES-DE gamelist.xml and media files
  - Note: Users must copy `downloaded_media` and `gamelists` folders to the same directory before importing
  - Uses `{filepath}` variable for subdirectory media file support
  - Supports 10+ media types: boxfront, boxback, box3d, screenshot, video, wheel, marquee, fanart, titlescreen, manual

### Fixed
- Fixed template description display: Now dynamically reads description from template JSON files instead of hardcoded values
- Fixed .lpl template file not found issue in Docker container
- Fixed game_id NULL constraint error during Lakka import
- Fixed frontend filter not recognizing .lpl file type

### Improved
- Improved XML parsing logic for better compatibility with various frontend templates
- Added ErrorLogWriter utility for centralized error logging
- Enhanced game filtering and search functionality
- Added FilterResult model for improved data processing
- Updated import template documentation with new {filepath} variable

## [1.0.5-beta] - 2026-04-30

### Fixed
- Fixed page internationalization logic in multiple HTML files
- Corrected numerous untranslated internationalization entries
- Fixed translation keys not being applied after dynamic content updates
- Resolved language switching issues in game-list.html, task-management.html, and other pages
- Fixed syntax errors and undefined variable errors (translation, currentLanguage)

### Improved
- Added complete multi-language support (Chinese, English, Japanese)
- Enhanced translation loading mechanism
- Improved updateTranslations() function to properly handle dynamically generated content

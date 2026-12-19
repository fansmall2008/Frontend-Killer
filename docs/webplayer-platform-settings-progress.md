# Web 游戏模式：平台设置逐平台推进记录

本文件记录「游戏设置」页各平台（EmulatorJS 机种）逐平台核对/实现的进度：每个平台做了哪些选项、哪些 BIOS 文件是固定的、哪些是可选的、是否有额外的模拟器设置，以及实现方式。每完成一个平台追加一节。

- 配置权威来源：`src/main/resources/data/webplayer-systems.json`（各机种 `bios` 条目、`settings.biosGroups`、`settings.coreOptions`）
- 前端：`src/main/resources/static/js/gamemode.js`、`static/css/gamemode.css`、`templates/gamemode.html`
- 后端：`BiosServiceImpl`、`WebPlayerBiosSchemaSupport`、`GameModeSettingsServiceImpl`、`GameLaunchServiceImpl`、`GameModeController`

---

## 通用能力（所有平台共用）

### 1. 全局 BIOS 面板（不限定系统）
- 设置页左侧平台列表顶部固定入口「全局 BIOS」（带聚合状态圆点，右侧平台项保留）。
- **批量导入**：支持多文件 / 文件夹 / ZIP 压缩包，不限定某一个系统；后端遍历每个文件，按 `MD5 → 规范文件名/别名 → 归一化文件名 → 正则命名` 识别，命中后归档到 `data/bios/{systemKey}/`；未识别 / 跳过的文件列入报告。
- **红黄绿灯规则**：
  - 🟢 绿灯：MD5 与 EmulatorJS 要求一致；或该条目官方未提供 MD5（未校验）
  - 🟡 黄灯：文件已按文件名导入，但 MD5 与官方要求不一致（仍可使用，仅提示）
  - 🔴 红灯：缺失 / 未识别 / 跳过 / 错误
- **状态总览**：按机种分组列出官方条目与自定义条目，每个机种显示 🟢/🟡/🔴 计数与机种聚合灯，展开可查看文件名、说明、MD5、需求/校验徽章。

### 2. 平台设置页 BIOS 选择（下拉框）
- `settings.biosGroups` 中：
  - `type: "one"` → **下拉框**（选项带 🟢/🟡/🔴 前缀 + 描述 + 文件名，缺失项 `disabled` 不可选）；必选组无可用文件时显示占位项并阻止保存；非必选组提供「不使用」。
  - `type: "all"` → 紧凑多选列表（缺失项禁用，带状态灯）；`required` 组要求全部勾选。
  - `type: "multi"` → 复选框多选列表（与 `all` 同 UI，缺失项禁用）：「至少选 1 个、可多选」，`required: true` 时至少勾选一个已安装条目；典型用于 Sega CD 区域 BIOS（按游戏区域选一个或多个，启动时全部注入）。BIOS 自动模式取该组全部可用项。
  - `type: "profile"` → **机型档案组**：下拉框选择机型（`profiles[]` 的 `title`），每个机型一个独立面板展示自己的必选 BIOS（`items`，全部必需）与可选 BIOS（`optionalItems`，已安装时随该机型一并注入）；选中机型的 `options`（如 `melonds_console_mode`）在切换下拉时立即合并进「附加选项」JSON 文本域，后端保存与启动时也会按当前机型兜底合并。当前生效机型由平台已保存 `options` 全量匹配某机型 `options` 决定，未匹配时回退 `defaultProfile`。手动模式保存时要求当前机型必选项全选且不得混入其他机型 BIOS；自动模式仅解析当前机型的可用项；`biosGroups` 校验按当前机型执行。
- 选中项下方显示详情提示：状态灯、校验徽章、自定义徽章、描述、备注、MD5。
- 保存时按 `biosGroups` 校验：`one` 组至多选择一个；`all` 组须全部勾选；`multi` 组允许勾选多个、`required` 时至少勾选一个；`profile` 组须勾选当前机型的全部必选 BIOS 且不能混入其他机型 BIOS（`required` 时缺项阻止保存并提示）；`required` 组必须有一个已安装条目；所有选中文件必须归属某个分组。
- 自定义上传候选与自定义 `injectName` 映射仅对 `one` 组生效（`all` / `multi` 组不追加自定义项、不映射 `injectName`）。
- 可选组可空选：下拉框选择「不使用」时保存为 `biosMode=manual` 且 `biosFiles=[]`（schema 机种不套用「manual 至少选一个」的通用校验，`required` 组仍强制校验；非 schema 机种行为不变）。

### 3. 按平台上传 BIOS
- 每个 BIOS 分组提供「上传 BIOS」按钮（`accept` 取自 `customExtensions`），上传到 `POST /api/gamemode/bios/system-upload`（参数 `systemKey`、`groupId`、`file`）。
- 处理逻辑：
  - 能匹配官方条目（规范文件名/别名/归一化等）→ 按规范文件名落盘到 `data/bios/{systemKey}/`，按 MD5 判定 🟢/🟡；
  - 未命中官方条目且该机种 `allowCustom: true` 且扩展名在 `customExtensions` 中 → 保留原文件名存入 `data/bios/{systemKey}/`，标记 `custom: true`（`desc = 自定义上传 BIOS`、`requirement = optional`），并**自动出现在该分组下拉框中**；
  - 上传成功后前端自动选中该文件并刷新状态（黄灯时以 warning toast 提示）。
- 自定义条目注入：`biosGroups` 声明 `allowCustom` 的机种，启动时自定义文件通过 `/api/gamemode/bios/inject/{systemKey}/{injectName}?source={file}&v={md5}` 以规范名（`injectName`）流式注入 EmulatorJS；ZIP bundle 条目名同样使用 `injectName`。

### 4. 设置页通用选项
- 启用平台（游戏模式可见）
- 执行核心（Core，含街机 romset 分组说明）
- 显示模式（全屏 / 窗口）
- BIOS 选择方式（自动 / 手动）及上述 `biosGroups` 选择
- EmulatorJS 附加选项（JSON）
- **机种级默认核心选项**：`webplayer-systems.json` 的机种节点可声明 `defaultOptions`（如 PS1 的 `pcsx_rearmed_show_bios_bootlogo=enabled`）；设置页展示与启动接口 `options` 以 `defaultOptions` 为基线，再叠加平台已保存的附加选项（同名键以平台配置为准），重置平台设置后回到机种默认值。EmulatorJS 4.2.3 `getCoreSettings()` 原先在 localStorage 无当前游戏设置时直接返回空串，导致 `EJS_defaultOptions` 首次启动进不了核心 `.opt` 文件（核心 `retro_load_game` 读不到默认选项）；已在 `static/emulatorjs/src/emulator.js` 与 `emulator.min.js` 修补为无本地设置时也输出 `defaultOptions`（已有本地设置仍优先）。
- **机种核心选项下拉框（`settings.coreOptions`）**：机种 `settings` 节点可声明 `coreOptions[]`，每项 `{ key, title, note, defaultValue, choices: [{ value, label }] }`。设置页在 BIOS 区之后、高级选项之前渲染「模拟器设置（核心选项）」分组（`.gm-fieldset#gmCoreOptionsFieldset`，每个选项一个下拉框 `select.gm-core-option-select`，默认取平台已保存 `options[key]` → `defaultValue` → 第一项，并显示 `note` 说明）。选中值写入平台 `options`（EmulatorJS 附加选项 JSON）并在启动时透传给核心（`EJS_defaultOptions`）；下拉框与「EmulatorJS 附加选项（JSON）」文本域双向同步，保存时下拉框值是该键的权威来源（会覆盖文本域同名键并回写 JSON），同时保留文本域里其它未声明键。后端 `GameModeSettingsServiceImpl.validateCoreOptions` 在保存时校验已声明选项的取值必须在 `choices` 内（非法值返回 400 并提示可选值，未声明的键不限制）。首个使用机种：Sega Saturn `yabause_addon_cartridge`。该机制已升级为支持顶层 `coreOptionPresets` 预设复用、按当前核心过滤（`cores`）与按组展示（`group`），详见 §10。
- 导入核心（Core）、导入 BIOS 文件（当前平台）、重置为默认
- **可选 BIOS 提醒**：当该平台所有 BIOS 条目/分组均非必需（没有 `required`/`conditional`，如 Atari 7800 仅 `requirement=optional`）时：
  - 设置页 BIOS 设置区顶部显示提示条 `.gm-bios-optional-note`：「该机种的 BIOS 为可选项：不安装也可正常启动游戏；安装后启动时会按所选文件注入。」
  - 「已安装且可用的 BIOS 文件」为空时的文案改为说明可不安装；BIOS 检测明细上方也显示可选说明。
  - 平台卡片状态徽标显示「BIOS 可选（非必需）」；全局面板对应机种标题旁标注「无必需 BIOS」。
  - `biosGroups` 中存在 `required: false` 的非必选分组时，分组下方也会显示「此 BIOS 为可选项：可以不选择直接保存……」。

### 5. 仅显示 EmulatorJS 支持的平台
- 游戏模式仅展示已绑定 `webplayer-systems.json` 中 31 个受支持机种的平台：`GET /api/gamemode/settings/platforms` 在服务端过滤 `system == null` 的平台（未绑定刮削系统或机种不在目录中），前端再做一层防御性过滤。
- 「选择平台」页与「游戏设置」页的左侧平台列表不再出现未支持/未绑定平台；空状态提示在整理模式为平台绑定受支持机种。

### 6. 平台目录层次（自定义文件夹）
- **数据表**（`sql/init.sql`，幂等 DDL）：`platform_web_player_folder`（id / name / parent_id / sort_order / created_at / updated_at，多级层次，`parent_id` 为空表示顶层）；`platform_web_player_folder_assign`（platform_id 主键 → folder_id，未归类时无记录，独立于 `platform_web_player`，重置平台设置不会清掉目录归属）。
- **后端接口**（`GameModeController` + `GameModeFolderServiceImpl`）：
  - `GET /api/gamemode/settings/platforms` 响应新增 `folders` 数组，每个平台项新增 `folderId`。
  - `GET/POST /api/gamemode/settings/folders`、`PUT/DELETE /api/gamemode/settings/folders/{folderId}`：创建/重命名/移动/删除目录。校验：名称非空且 ≤100 字符、同级不重名（忽略大小写）、上级目录存在、不能移动到自身或后代目录。删除目录时子目录与已归类平台迁移到上一级目录（顶层目录则平台变为未归类）。
  - `PUT /api/gamemode/settings/platforms/{platformId}/folder`（body `{folderId}`，`null` 表示未归类）：立即保存平台所属目录。
- **前端交互**：
  - 游戏设置左侧平台列表：顶部「新建目录」按钮；目录行支持折叠/展开（状态持久化到 `localStorage: gm_folders_collapsed`）、显示含后代平台数量，行内操作：新建子目录（＋）、编辑重命名/移动（✎）、删除（✕）；平台按目录层次缩进显示，未归属平台的目录显示在「未归类」分组（无目录时平铺）。
  - 平台设置详情「基础设置」新增「所属目录」下拉框（含「未归类（顶层）」与多级缩进目录选项）与「新建目录」按钮；切换后立即生效，只局部刷新左侧列表/选择平台页，不重渲染详情表单以免丢失未保存输入。
  - 「选择平台」页按目录分组显示平台卡片（有平台的目录递归展示，空目录隐藏，折叠状态共用；未归类平台单独分组）。
  - 目录弹窗 `#gmFolderModal`：目录名称 + 上级目录（默认顶层；编辑时排除自身及后代），支持回车保存。

> 约束：不随发行包提供 EmulatorJS core / BIOS，仅提供玩家自备文件的识别与自动导入服务。

### 7. MAME 系核心加载失败检测（避免误入 RetroArch 菜单）
- **根因**：EmulatorJS 的 `mame2003` / `mame2003_plus` 核心内置 RetroArch 前端。当 ROM 无法被核心识别时（如 FBNeo / HBMAME 改版 Hack ROM、romset 版本不匹配），核心不报错退出，而是显示 RetroArch 主菜单（Main Menu / Load Content / Online Updater …），EmulatorJS 侧仍视为启动成功。
- **实现**（`src/main/resources/static/js/gamemode-play.js`，不改 EmulatorJS 运行时文件）：
  - 页面初始化时用 `Object.defineProperty(window, 'EJS_Runtime', {get,set})` 拦截核心运行时赋值：包装 `print` / `printErr` 捕获核心日志；包装 `Module.callMain` 自动追加 `-v`（非调试模式下 EmulatorJS 不传 `-v`，核心会抑制错误日志）。
  - 捕获到 `Failed to load content` 或 `Game driver not found for` 时判定核心加载失败：显示本地化错误面板 `CORE_LOAD_FAILED`（标题「当前核心无法运行该游戏」，明细含核心名与 ROM 名，按钮「重试 / 前往游戏设置 / 返回游戏库」），并延迟一拍调用 `EJS_emulator.pause(true)` 暂停核心主循环，避免 RetroArch 菜单继续运行。
- **文案**：`zh-CN` / `en-US` / `ja-JP` 新增 `gm_play_err_core_load_failed`、`gm_play_err_core_load_failed_hint`、`gm_play_err_core_load_failed_detail`；游戏设置核心分组提示补充「FBA / FBNeo / HBMAME 改版（Hack）ROM 通常只能由 fbneo 系核心识别」。
- **验证记录（2026-12-17，本地 8081，测试后已清理并恢复平台基线）**：
  - 失败用例：`4223`（平台 174，core `mame2003_plus`，`kovplus12dw.zip`）与 `7612`（平台 195，core `mame2003`，`kovpluss122.zip`）均弹出「当前核心无法运行该游戏」错误面板，核心暂停（`paused=true`）。
  - 成功用例：`4264`（平台 175，core `mame2003_plus`，`downtown.zip`）正常进入游戏画面，无误报。

### 8. ZIP 内部 GBK 文件名兼容（修复核心 `Aborted` / 无法开始游戏）
- **现象**：GBA 游戏 `6733`（`CT特种部队1.zip`，mgba）启动报「无法开始游戏」，控制台可见核心日志 `[ERROR] [Content]: Could not read content file "/CT…"` 与 `Aborted(undefined)`。
- **根因**：中文 Windows 制作的 ZIP 把内部文件名按 GBK 写入且未置 UTF-8 标志位（0x0800）。EmulatorJS 解压 worker（`compression/extractzip.js`，旧版 Emscripten `Pointer_stringify` 宽松 UTF-8 解码）把 GBK 字节解成乱码，吞掉「.」并产生孤立代理项（如 `CT\u0318\u0596\ufe0f\uDC6Egba`）。该名写入 Emscripten 虚拟文件系统后，核心经 C 字符串取路径时孤立代理项被编码为 U+FFFD，路径不再匹配，核心读内容失败并 abort。
- **实现**（`src/main/resources/static/js/gamemode-play.js`，不改 EmulatorJS 运行时文件）：
  - 页面初始化时用 `Object.defineProperty(window, 'EJS_COMPRESSION', {get,set})` 拦截解压类，包装 `prototype.decompressFile`，在解压回调处净化文件名：
    - 往返编码安全（`encodeURIComponent` 不抛错，含解码正确的 UTF-8 中文名）且有扩展名 → 原样保留；纯 ASCII 无扩展名也保留。
    - 否则按末尾 ASCII 字母数字串推导扩展名（如 `…gba` → `gba`，再回退到核心 `extensions[0]`），重命名为 `rom.<ext>`（重名追加序号 `rom1.<ext>`）；目录条目（以 `/` 结尾）保持原样。
  - 无回调场景（核心包 / BIOS 等）同步重建 `{ 文件名: 数据 }` 映射，保证与回调分支行为一致。
- **验证记录（2026-12-18，本地 8081，测试后已清理并恢复平台基线）**：
  - 修复前：`6733` 失败（`failedToStart=true`，文件名含孤立代理项，FS 中存在该名但核心报 `Could not read content file`）；同一 ROM 以 ASCII 名（`tmp-ct1.gba`）或 UTF-8 标志 ZIP 均可正常启动，确认问题只在 GBK 文件名。
  - 修复后：`6733`（CT特种部队1）与 `6734`（CT特种部队2）均 `started=true`，`fileName=rom.gba`，正常进入标题画面；`5600`（平台 187，NES / fceumm，`8只眼.zip`，乱码但往返安全、扩展名正确 → 原样保留）正常启动（测试后 187 恢复 `enabled=false`）。
- **补充修复（2026-12-18，GG 部分游戏停在核心内置 RetroArch 主菜单）**：
  - 现象：Game Gear 部分 ZIP 游戏启动后显示 Genesis Plus GX 内置的 RetroArch 风格 Main Menu（底部 `1.21.0 - Genesis Plus GX (v1.7.4 ...)`），如 `7442`（007 决斗.zip）、`7503`（F-15飞鹰.zip）；同目录 ASCII 条目名的游戏正常。扫描全部 385 个 GG/SMS ZIP：106 个条目名为 GBK（未置 UTF-8 标志）+ 1 个无标志 UTF-8 + 278 个 ASCII。
  - 根因：`Pointer_stringify` 宽松解码把 GBK 条目名吞掉扩展名并产生代理项乱码 → 上面的净化逻辑推导不出扩展名 → 回退核心 `extensions[0]`；`genesis_plus_gx` 的 EJS `extensions` 首项是 `m3u` → 文件被写成 `/rom.m3u` 并按播放列表加载失败，核心不报错而是停在自身内置菜单。
  - 修复（`gamemode-play.js` 的 `patchCompressionClass`）：① 包装 `prototype.getWorkerFile('zip')`，向解压 worker 源码注入 `__gmDecodeZipName`（严格 UTF-8 → GB18030 → `Pointer_stringify` 回退），从源头恢复真实文件名与扩展名；② 扩展名兜底新增 `pickFallbackExtension`，跳过 `m3u/m3u8/cue/ccd/toc/sub`。
  - 验证（无头 Edge）：`7442`、`7503`、`7504`（上尉密令）、`7506`（吃豆人）、`7319`（女神转生外传）均正常进入游戏画面，`fileName` 为正确 `.gg`（不再是 `rom.m3u`）；回归 `7494`、`7204`、`7553`（SMS 条目）及 `11247`（SMS 平台）、`10526`（SFC）、`5589`（NES）均正常启动。

### 9. 多线程核心支持（`SharedArrayBuffer` / 播放页跨源隔离）
- EmulatorJS 将 `ppsspp`、`dosbox_pure` 列为 `requiresThreads` 核心：核心包仅提供 `-thread-wasm.data` 版本，且 `loader.js` 通过 `window.EJS_threads` 传入 `config.threads`；未设置时 `downloadGameCore()` 直接报「Error for site owner / Check console」（中文界面「给站长的错误提醒 / 检查控制台」）。
- 多线程核心需要浏览器暴露 `SharedArrayBuffer`：顶层文档响应必须带 `Cross-Origin-Opener-Policy: same-origin` 与 `Cross-Origin-Embedder-Policy: require-corp`（跨源隔离），且处于安全上下文（`localhost` 或 HTTPS；纯 HTTP 的局域网 IP 无法启用）。
- **实现**：
  - `WebConfig.java` 拦截器 `preHandle` 仅对 `/gamemode/play` 与 `/gamemode/play/**` 响应加上述两个头（不影响其它页面）；`theme.css` 引入的 Google Fonts 自身带 `Access-Control-Allow-Origin: *` 与 `Cross-Origin-Resource-Policy: cross-origin`，兼容 COEP `require-corp`。
  - `gamemode-play.js` `applyLaunch()`：对 `ppsspp` / `dosbox_pure`（或 `systemKey=psp`）设置 `window.EJS_threads = true`；若 `typeof window.SharedArrayBuffer !== 'function'`（如通过纯 HTTP 局域网 IP 访问），加载运行时前直接显示本地化错误面板 `THREADS_UNSUPPORTED`「当前访问方式不支持多线程核心」（提示改用 localhost 或 HTTPS）；`zh-CN` / `en-US` / `ja-JP` 新增 `gm_play_err_threads_unsupported`、`gm_play_err_threads_unsupported_hint`。

### 10. 核心选项（coreOptions）：预设复用、按核心过滤与分组展示
- **数据结构**（`webplayer-systems.json`）：
  - 顶层 `coreOptionPresets`（17 个：`desmume`、`fbalpha2012_cps1`、`fbalpha2012_cps2`、`fbneo`、`fceumm`、`genesis_plus_gx`、`mame2003`、`mame2003_plus`、`mednafen_psx_hw`、`melonds`、`mupen64plus_next`、`nestopia`、`parallel_n64`、`pcsx_rearmed`、`picodrive`、`smsplus`、`vice`）：每个预设为选项对象数组，选项可带 `cores`（适用核心列表）与 `group`（分组标题，同一 `group` 的连续项在前端渲染为一个可折叠 `<details class="gm-core-option-group" open>`）。
  - 机种 `settings.coreOptions[]` 元素可为字符串（引用 preset 名）或内联对象（单核心机种通常无 `cores`/`group`，直接平铺渲染）。
  - 模型与加载：`WebPlayerCoreOption` 新增 `cores`（`List<String>`）与 `group`（`String`）；`WebPlayerCatalogServiceImpl.expandCoreOptionPresets(root)` 在 `readTree` 后、`convertValue` 前把字符串引用原地展开为对象副本并注入/继承 `cores`/`group`（`GET /api/gamemode/settings/platforms` 的 `settings.coreOptions` 返回展开结果）。
- **前端渲染**（`gamemode.js` / `gamemode.css` / 三语 locales）：
  - `coreOptionAppliesToCore(def, currentCore)`：`def.cores` 为空/未声明或当前核心为空时不过滤，否则仅显示归属核心包含当前核心的选项。
  - `renderCoreOptionsFieldset(defs, options, currentCore)`：过滤后按 `def.group` 连续分组渲染 `details.gm-core-option-group`（无 `group` 直接平铺 `div.gm-field`）；某核心无可用选项时显示提示（新增 locale 键 `gm_settings_core_options_none_for_core`）。
  - `#gmCoreOptionsHost[data-default-core]` 包裹渲染结果；切换「执行核心」下拉 `#gmSetCore` 时触发 `rerenderCoreOptionsForCore(value)`，从 `#gmSetOptions` 文本域解析已保存/编辑中的 options 重新渲染（已编辑值经 `onCoreOptionChange` 即时写入文本域而保留）；核心留空（默认核心）时回退 `data-default-core`。
  - 保存仍只收集当前渲染的 `select.gm-core-option-select` 写入 `options`，并保留文本域中其它核心的旧键；校验仍由 `validateCoreOptions` 仅对已声明键在 `choices` 内检查。
- **覆盖机种（28 个，2026-12-18）**：
  - 多核心分组：`arcade`（25 项 / 5 组：fbneo 6、fbalpha2012_cps1 1、fbalpha2012_cps2 2、mame2003_plus 8、mame2003 8）、`mame`（16 项 / 2 组）、`nes`（9：fceumm 4 / nestopia 5）、`n64`（19：mupen64plus_next 9 / parallel_n64 10）、`nds`（9：melonds 3 / desmume 6 / desmume2015 4）、`psx`（11：pcsx_rearmed 5 / mednafen_psx_hw 6）、`segaMD` 与 `segaCD`（各 16：genesis_plus_gx 8 / picodrive 8）、`segaMS`（20：smsplus 4 / genesis_plus_gx 8 / picodrive 8）。
  - 单核心平铺：`3do` 10、`atari5200` 3、`atari7800` 1、`jaguar` 4、`lynx` 2、`coleco` 2、`c128` 9（vice_x128 7）、`c64` 9（vice_x64sc 7）、`amiga` 11（puae）、`pet` 9（vice_xpet 3）、`plus4` 9（vice_xplus4 6）、`vic20` 9（vice_xvic 7）、`gb` 5、`gba` 6、`psp` 6（本轮新增：ppsspp_psp_model / cpu_core / language / backend / memstick_inserted / enable_wlan）、`sega32x` 8、`segaGG` 8、`segaSaturn` 6（本轮在 `yabause_addon_cartridge` 基础上新增 frameskip / force_hle_bios / multitap_port1 / multitap_port2 / numthreads）、`snes` 5（新增 snes9x_region / overclock_superfx / overclock_cycles / reduce_sprite_flicker / block_invalid_vram_access）、`vb` 3（vb_3dmode / vb_cpu_emulation / vb_color_mode）。
  - 未添加原因：`atari2600`（stella2014）无合适核心选项可加；`3ds` 无核心无法核对源码；NDS `melonds_console_mode` 由 profile 机型档案组管理不重复放入 coreOptions；`opera_bios`、`vice_cartridge` 等路径/动态型选项不做下拉。
- **验证记录（2026-12-18，本地 8081，测试后已恢复平台基线）**：
  - 数据校验：`webplayer-systems.json` 解析通过（31 机种 / 17 预设），0 错误 0 警告，各机种按核心可见选项数符合预期。
  - API：`GET /api/gamemode/settings/platforms` 中 `coreOptions` 已带 `cores`/`group` 且 preset 正确展开（arcade 25 项 5 组、nds 9 项、psp/segaSaturn 内联无 `cores`/`group`）；`PUT /api/gamemode/settings/platforms/{id}` 对 228 psp、257 segaSaturn、211 sega32x、217 nds、187 nes 的合法值返回 200 并在启动 `options` 中透传，非法值返回 400 中文提示（含可选值），`options=null` 可恢复，未知键放行；测试后上述 5 个平台基线逐字段比对一致。
  - 无头 Edge CDP（`/gamemode#/settings`）：arcade 180 fbneo 6 项 1 组 → 切 mame2003_plus 8 项 → 编辑 `mame2003-plus_neogeo_bios` 写入文本域 → 切 mame2003 8 项 → 切回编辑值保留 → 核心清空回退 fbneo 6 项 → fbalpha2012_cps1 1 项 / cps2 2 项；segaMD 208 picodrive 8 → genesis_plus_gx 8；segaSaturn 257 6 项无分组；psp 228 6 项无分组；nds 217 melonds 3 → desmume 6 → desmume2015 4 → 清空回退 melonds 3；分组样式与内联布局正常（控制台唯一 404 为原有 `/favicon.ico`）。

---

## 已完成平台

### 3DO（systemKey: `3do`）— ✅ 已完成（2026-12-17，用户实机测试通过，未发现问题）

**设置页选项**
- 启用平台：✅
- 执行核心：`opera`（默认 `opera`）
- 显示模式：全屏 / 窗口
- BIOS 设置：单个下拉框「启动 BIOS（主机型号）」
  - `biosGroups[0]`：`id=main`、`type=one`、`required=true`、`defaultFile=panafz1.bin`
  - `allowCustom=true`，`customExtensions=[".bin", ".rom"]`
  - 分组备注：3DO 各型号 BIOS 互为替代，只需选择一个作为启动 BIOS；可选择主机型号/区域对应版本，或上传自备 `.bin` 文件
  - 提供「上传 BIOS」按钮（按平台上传，上传后自动选中并出现在下拉框）
- EmulatorJS 附加选项（JSON）：✅（通用能力）
- 重置为默认：✅
- 模拟器额外设置：暂无（除启动 BIOS 外不需要 EmulatorJS 额外参数）

**BIOS 文件分类**
- 固定文件：**无**（3DO 没有必须全部齐备的固定文件集合，各型号 BIOS 互为替代，启动时只需选一个）
- 官方可选文件（10 个，均 `requirement=unspecified`，任选其一作为启动 BIOS）：

| # | 文件 | 说明 | MD5 |
|---|---|---|---|
| 1 | `panafz1.bin` | Panasonic FZ-1（默认） | `f47264dd47fe30f73ab3c010015c155b` |
| 2 | `panafz10.bin` | Panasonic FZ-10 | `51f2f43ae2f3508a14d9f56597e2d3ce` |
| 3 | `panafz10-norsa.bin` | Panasonic FZ-10 [RSA Patch] | `1477bda80dc33731a65468c1f5bcbee9` |
| 4 | `panafz10e-anvil.bin` | Panasonic FZ-10-E [Anvil] | `a48e6746bd7edec0f40cff078f0bb19f` |
| 5 | `panafz10e-anvil-norsa.bin` | Panasonic FZ-10-E [Anvil RSA Patch] | `cf11bbb5a16d7af9875cca9de9a15e09` |
| 6 | `panafz1j.bin` | Panasonic FZ-1J | `a496cfdded3da562759be3561317b605` |
| 7 | `panafz1j-norsa.bin` | Panasonic FZ-1J [RSA Patch] | `f6c71de7470d16abe4f71b1444883dc8` |
| 8 | `goldstar.bin` | Goldstar GDO-101M | `8639fd5e549bd6238cfee79e3e749114` |
| 9 | `sanyotry.bin` | Sanyo IMP-21J TRY | `35fa1a1ebaaeea286dc5cd15487c13ea` |
| 10 | `3do_arcade_saot.bin` | Shootout At Old Tucson（街机游戏专用，运行普通 3DO 游戏请选择主机型号 BIOS） | `8970fc987ab89a7f64da9f8a8c4333ff` |

- 自定义上传：允许 `.bin` / `.rom`，上传后保留原文件名出现在下拉框中（标记「自定义」，`requirement=optional`）；若与官方 MD5 不一致显示 🟡 黄灯但仍可选中保存。

**注入与启动行为**
- 启动时仅注入下拉框选中的一个 BIOS（未选中的其他 BIOS 不会注入）。
- 官方文件：返回 `/bios/{file}?v={md5}`（旧版根目录文件仍兼容）。
- 自定义文件（basename ≠ `panafz1.bin`）：返回 `/api/gamemode/bios/inject/3do/panafz1.bin?source={file}&v={md5}`，由后端流式返回 `data/bios/3do/{file}` 内容并以 `panafz1.bin` 规范名交给 EmulatorJS（`application/octet-stream`、`Cache-Control: no-cache`、支持 HEAD）。
- ZIP bundle 场景条目名按 `injectName` 命名（3DO 自定义文件即 `panafz1.bin`）。

**接口验证记录（2026-12-17，本地 8081，测试后已清理并恢复基线）**
- `GET /api/gamemode/settings/platforms/165`：`biosGroups[0]` 含 `allowCustom=true`、`customExtensions=[".bin",".rom"]`、10 个官方 items。
- `POST /api/gamemode/bios/system-upload`（systemKey=3do, groupId=main, 自定义假文件）：返回 `custom=true`、`targetFile=test_custom_3do.bin`、`verification=unverified`、`hashMatch=false`；再次 GET 设置，items 追加自定义条目（custom=true、installed=true）。
- `PUT /api/gamemode/settings/platforms/165` 选择自定义文件为启动 BIOS：保存成功、`resolvedBiosFiles` 为该自定义文件、无警告。
- `GET /api/gamemode/games/2799/launch`：返回 `biosUrl=/api/gamemode/bios/inject/3do/panafz1.bin?source=test_custom_3do.bin&v=...`；GET 该 URL 返回 200、`application/octet-stream`、`Cache-Control: no-cache`，内容与上传文件一致。
- `POST /api/gamemode/bios/upload`（全局导入，文件名 `3do_arcade_saot.bin` + 假内容）：`recognized=1`、`hashMismatch=1`、归档至 `3do/3do_arcade_saot.bin`、`hashMatch=false`（对应 🟡 黄灯）。
- 清理：删除测试文件与空目录，恢复 platform 165 基线（`enabled=true, core=null, displayMode=fullscreen, biosMode=manual, biosFiles=["panafz1.bin"], options={}`）；`GET /api/gamemode/bios/status/3do` 恢复 10 条目/4 已安装/0 未验证/0 自定义；`launch` 恢复 `/bios/panafz1.bin?v=...`。
- 用户实机验证：2026-12-17 测试完成，未发现问题。

---

### Atari 2600（systemKey: `atari2600`）— ✅ 已完成（2026-12-17，用户实机测试通过，未发现问题）

**设置页选项**
- 启用平台：✅
- 执行核心：`stella2014`（单核心，默认即 `stella2014`）
- 显示模式：全屏 / 窗口
- BIOS 设置分组：不显示（`hasBiosTable=false`，该机种没有 `bios` 条目，也没有 `settings.biosGroups`）
- EmulatorJS 附加选项（JSON）：✅（通用能力）
- 重置为默认：✅
- 模拟器额外设置：暂无

**BIOS 文件分类**
- 固定文件：**无**（Atari 2600 不需要 BIOS）
- 官方可选文件：**无**（`bios: []`）
- 自定义上传：不适用（无 BIOS 分组，`allowCustom` 不启用）

**启动与注入行为**
- 启动时不注入任何 BIOS，仅使用 `stella2014` 核心加载 ROM。
- 参考平台记录：`platformId=167`（`export_1797509789453_pegasus_ATARI2600`），基线 `enabled=true, core=null, effectiveCore=stella2014, displayMode=fullscreen, biosMode=auto, options={}`。
- 说明：设置页底部仍保留通用的「导入核心（Core）」「导入 BIOS 文件」按钮；BIOS 导入为全局识别，不影响本机种（不会为其生成 BIOS 条目）。

**用户实机验证记录**
- 2026-12-17 用户测试完成，未发现问题（无需额外模拟器设置）。

---

### Atari 5200（systemKey: `atari5200`）— ✅ 已完成（2026-12-17，用户实机测试通过，未发现问题）

**设置页选项**
- 启用平台：✅
- 执行核心：`a5200`（单核心，默认即 `a5200`）
- 显示模式：全屏 / 窗口
- BIOS 设置分组：不显示（`hasBiosTable=false`，该机种没有 `bios` 条目，也没有 `settings.biosGroups`）
- EmulatorJS 附加选项（JSON）：✅（通用能力）
- 重置为默认：✅
- 模拟器额外设置：暂无

**BIOS 文件分类**
- 固定文件：**无**（Atari 5200 不需要 BIOS）
- 官方可选文件：**无**（`bios: []`）
- 自定义上传：不适用（无 BIOS 分组，`allowCustom` 不启用）

**启动与注入行为**
- 启动时不注入任何 BIOS，仅使用 `a5200` 核心加载 ROM。
- 参考平台记录：`platformId=168`（`export_1797509800610_pegasus_ATARI5200`），基线 `enabled=true, core=null, effectiveCore=a5200, displayMode=fullscreen, biosMode=auto, options={}`。

**用户实机验证记录**
- 2026-12-17 用户测试完成，未发现问题（无需额外模拟器设置）。

---

### Atari 7800（systemKey: `atari7800`）— ✅ 已完成（2026-12-17，用户实机测试通过，无 BIOS 也可正常游玩）

**设置页选项**
- 启用平台：✅
- 执行核心：`prosystem`（单核心，默认即 `prosystem`）
- 显示模式：全屏 / 窗口
- BIOS 设置（通用模式，无 `biosGroups`）：
  - BIOS 选择方式：自动（使用全部已安装的 BIOS）/ 手动选择已安装的 BIOS 文件
  - 已安装且可用的 BIOS 文件列表：当前为空
  - BIOS 检测明细表：显示 `7800 BIOS (U).rom`（可选、缺失），带「指定导入」按钮
- EmulatorJS 附加选项（JSON）：✅（通用能力）
- 重置为默认：✅
- 模拟器额外设置：暂无

**BIOS 文件分类**
- 固定文件：**无**（没有必须安装才能启动的 BIOS）
- 官方可选文件（1 个，`requirement=optional`）：
  - `7800 BIOS (U).rom` — 说明 `7800 BIOS - Optional`，MD5 `0763f1ffb006ddbe32e52d497ee848ae`
- 自定义上传：不适用（无 `biosGroups`，通用上传按官方条目归档）

**实际行为（重要说明）**
- 用户实测：**完全不安装 BIOS 也能正常启动并游玩**。
- 原因：`7800 BIOS (U).rom` 在 EmulatorJS 文档/种子中标记为 `optional`（ProSystem 核心无 BIOS 可运行）；启动校验只拦截 `required` 缺失，`biosRequiredSatisfied=true`、`warnings=[]`，所以不会阻止启动。
- 安装后行为：若放入 `7800 BIOS (U).rom` 且 MD5 一致→绿灯并会注入（自动模式全部注入，手动模式按勾选）；MD5 不一致→黄灯仍可用；不装→全局面板/检测明细中会显示为缺失（红灯/缺失徽章），但不影响启动。
- UI 提醒（2026-12-17 追加）：因用户反馈「没 BIOS 也能玩」，已为该机种（通用逻辑对所有全可选机种生效）在设置页 BIOS 区顶部、空文件提示、检测明细上方补充「BIOS 为可选项」提醒；平台卡片徽标为「BIOS 可选（非必需）」，全局面板标注「无必需 BIOS」。
- 参考平台记录：`platformId=169`（`export_1797509807296_pegasus_ATARI7800`），基线 `enabled=true, core=null, effectiveCore=prosystem, displayMode=fullscreen, biosMode=auto, options={}`。

**用户实机验证记录**
- 2026-12-17 用户无 BIOS 实机测试通过，未发现问题。

---

### Atari Lynx（systemKey: `lynx`）— ✅ 已完成（2026-12-18，用户实机测试通过：导入 `lynxboot.img` 后游戏正常）

**设置页选项**
- 启用平台：✅
- 执行核心：`handy`（单核心，默认即 `handy`）
- 显示模式：全屏 / 窗口
- BIOS 设置（通用模式，无 `biosGroups`）：
  - BIOS 选择方式：自动（使用全部已安装的 BIOS）/ 手动选择已安装的 BIOS 文件（当前为手动，选中 `lynxboot.img`）
  - 已安装且可用的 BIOS 文件列表：`lynxboot.img`（🟢 绿灯，MD5 校验一致）
  - BIOS 检测明细表：显示 `lynxboot.img`（必需、已安装、已验证）
- EmulatorJS 附加选项（JSON）：✅（通用能力）
- 重置为默认：✅
- 模拟器额外设置：暂无（除 `lynxboot.img` 外不需要 EmulatorJS 额外参数）

**BIOS 文件分类**
- 固定文件（1 个，`requirement=required`）：
  - `lynxboot.img` — 说明 `Lynx Boot Image - Required`，MD5 `fcd403db69f54290b51035d82f835e7b`
  - 已安装：`data/bios/lynx/lynxboot.img`（512 字节，文件 MD5 与官方一致 → 🟢 绿灯 / `verified`）
- 官方可选文件：**无**
- 自定义上传：不适用（无 `biosGroups`，通用上传按官方条目归档）
- 备注：EmulatorJS 官方文档正文写有 “There is no bios for this system.”，但同页 BIOS 表仍列出 `lynxboot.img`（Required）；本项目种子照录 BIOS 表标为 `required`。

**启动与注入行为**
- 启动时按所选 `lynxboot.img` 注入 BIOS：`launch` 返回 `biosUrl=/bios/lynx/lynxboot.img?v=...`（GET/HEAD 200，`application/octet-stream`，512 字节），校验 `biosRequiredSatisfied=true`、`warnings=[]`。
- 参考平台记录：`platformId=196`（`export_1797510121870_pegasus_LYNX`），基线 `enabled=true, core=null, effectiveCore=handy, displayMode=fullscreen, biosMode=manual, biosFiles=["lynxboot.img"], options={}`。

**用户实机验证记录**
- 2026-12-18 用户导入 `lynxboot.img` 后实机测试通过，游戏正常游玩（例：游戏 `7666` `万宝路向前冲.zip`，`handy` 核心，launch 返回 `biosUrl=/bios/lynx/lynxboot.img?v=...`）。未发现问题。

---

### Nintendo Game Boy / Game Boy Color（systemKey: `gb`）— ✅ 已完成（2026-12-18，用户实机测试通过：GB 与 GBC 平台均正常；BIOS 改为下拉，仅 GBC 游戏时 `gb_bios.bin` 无需使用）

**设置页选项**
- 启用平台：✅
- 执行核心：`gambatte`（单核心，默认即 `gambatte`）
- 显示模式：全屏 / 窗口
- BIOS 设置：单个下拉框「启动 BIOS（GB / GBC）」
  - `biosGroups[0]`：`id=main`、`type=one`、`required=false`、`defaultFile=gbc_bios.bin`、`items=["gbc_bios.bin", "gb_bios.bin"]`、`allowCustom=false`
  - 下拉选项：「不使用」/ 🟢 `Game Boy Color BIOS - Optional — gbc_bios.bin`（默认）/ 🟢 `Game Boy BIOS - Optional — gb_bios.bin`
  - 分组备注：GB/GBC BIOS 仅用于官方开机 bootloader（开机 logo 动画），可选；gambatte 按游戏机型读取对应文件名：GBC 游戏用 `gbc_bios.bin`，GB/DMG 游戏用 `gb_bios.bin`；本页只注入所选中的一个文件；GBC 平台若只有 `.gbc` 游戏，选 `gbc_bios.bin` 即可
- EmulatorJS 附加选项（JSON）：✅（通用能力）
- 重置为默认：✅
- 模拟器额外设置：无（gambatte 的 `gambatte_gb_bootloader` 在 EmulatorJS 分支默认 `enabled`，存在对应 BIOS 时自动加载官方 bootloader；缺失时回退内置 HLE 启动；如需关闭可在附加选项 JSON 写 `{"gambatte_gb_bootloader":"disabled"}`）

**BIOS 文件分类**
- 固定文件：**无**（均为 `requirement=optional`）
- 官方可选文件（2 个）：

| 文件 | 说明 | MD5 | 实际作用 |
|---|---|---|---|
| `gbc_bios.bin` | Game Boy Color BIOS - Optional | `dbfce9db9deaa2567f6a84fde55f9680` | GBC 游戏（isgbc）使用；默认选中 |
| `gb_bios.bin` | Game Boy BIOS - Optional | `32fbbd84168d3482956eb3c5051637f5` | 仅 GB/DMG 游戏（`.gb`/`.dmg`）使用；当前 GBC 平台 20 个游戏全为 `.gbc`，实际用不到 |

- 已安装：`data/bios/gbc_bios.bin`（2304 字节，🟢 verified）、`data/bios/gb_bios.bin`（256 字节，🟢 verified），旧版根目录扁平文件兼容识别
- 自定义上传：不适用（`allowCustom=false`；上传官方文件名或 MD5 匹配的文件仍按规范条目落库）
- 技术结论（印证用户经验）：**GBC 不需要 BIOS 也能正常运行**。EmulatorJS 版 gambatte 源码 `get_bootloader_from_file`：`isgbc=true` 读 `gbc_bios.bin`（0x900 字节），否则读 `gb_bios.bin`（0x100 字节）；`gambatte_gb_bootloader=enabled`（默认）时存在对应文件才播放官方开机动画/Logo，缺失时自动回退 HLE 启动。`gb_bios.bin` 对纯 `.gbc` 平台无作用。

**接口验证记录（2026-12-18，本地 8081，测试后已恢复基线）**
- `GET /api/gamemode/settings/platforms/193`：新增 `settings.biosGroups[0]`（one、可选、defaultFile `gbc_bios.bin`、2 个 items 均已安装 verified）；`biosMode=auto` → `resolvedBiosFiles=["gbc_bios.bin"]`（只注入默认选中的 GBC BIOS）。
- `GET /api/gamemode/games/7130/launch`：auto 下 `biosFiles=["gbc_bios.bin"]`、`biosUrl=/bios/gbc_bios.bin?v=...`、warnings=[]。
- `PUT` 选择「不使用」（`biosMode=manual, biosFiles=[]`）：保存成功，`resolvedBiosFiles=[]`；`launch` 成功且 `biosUrl=null`（不注入 BIOS）。
- `PUT` 选择 `gb_bios.bin`：`launch` 返回 `biosUrl=/bios/gb_bios.bin?v=...`。
- 恢复平台 193 基线：`enabled=true, core=null, effectiveCore=gambatte, displayMode=fullscreen, biosMode=auto, biosFiles=[], options={}`；`launch` 恢复 `resolved=["gbc_bios.bin"]`。
- 实机验证：2026-12-18 用户实机测试通过，未发现问题。

---

### Nintendo Game Boy Advance（systemKey: `gba`）— ✅ 已完成（2026-12-18，用户实机测试通过；BIOS 精简为仅 `gba_bios.bin` 并改为下拉）

**设置页选项**
- 启用平台：✅
- 执行核心：`mgba`（单核心，默认即 `mgba`）
- 显示模式：全屏 / 窗口
- BIOS 设置：单个下拉框「启动 BIOS（GBA）」
  - `biosGroups[0]`：`id=main`、`type=one`、`required=false`、`defaultFile=gba_bios.bin`、`items=["gba_bios.bin"]`、`allowCustom=false`
  - 下拉选项：「不使用」/ 🟢 `Game Boy Advance BIOS - Optional — gba_bios.bin`
  - 分组备注：GBA BIOS 为可选项（开机 logo 与部分兼容性）；不选择/未安装时 mgba 以 HLE 启动；mgba 的 gb/gbc/sgb BIOS 仅在运行 GB/GBC/SGB 游戏时读取，GBA 平台不需要
- EmulatorJS 附加选项（JSON）：✅（通用能力）
- 重置为默认：✅
- 模拟器额外设置：无（mgba 默认 `mgba_use_bios=ON` 会尝试加载 `gba_bios.bin`；如需跳过 BIOS 动画可写 `{"mgba_skip_bios":"ON"}`）

**BIOS 文件分类**
- 固定文件：**无**
- 官方可选文件（1 个）：`gba_bios.bin` — `Game Boy Advance BIOS - Optional`，MD5 `a860e8c0b6d573d191e4ec7db1b1e4f6`
- 已移除的无关条目（原照录 EmulatorJS 文档 mgba BIOS 表，2026-12-18 从 gba 机种移除）：`gb_bios.bin`、`gbc_bios.bin`、`sgb_bios.bin`（在种子 `docNote` 中保留说明）
  - 依据一：EmulatorJS mgba 源码 `src/platform/libretro/libretro.c` 按运行平台读取 BIOS：`mPLATFORM_GBA` → `gba_bios.bin`；`mPLATFORM_GB` 按机型 CGB/AGB/SCGB → `gbc_bios.bin`、SGB → `sgb_bios.bin`、DMG → `gb_bios.bin`。GBA 平台（scraperSystemId=12）游戏全部为 `.zip`（内含 `.gba`），只会走 GBA 分支。
  - 依据二：打包的 `mgba_libretro.wasm` 字符串中仅见 `gbc_bios.bin` / `sgb_bios.bin` / `gba_bios.bin`（未见 `gb_bios.bin`），均与 GBA 平台无关。
  - 磁盘旧文件：`data/bios/gb_bios.bin`、`gbc_bios.bin` 仍被 `gb` 机种引用（保持已安装）；`data/bios/sgb_bios.bin` 已不属于任何机种（旧版根目录文件，不再出现在机种 BIOS 列表，全局状态里显示为未识别文件，可按需删除）。
- 已安装：`data/bios/gba_bios.bin`（16384 字节，🟢 verified）
- 自定义上传：不适用（`allowCustom=false`）
- 技术结论：**GBA 游戏只读取 `gba_bios.bin`**；`gb/gbc/sgb` BIOS 对 GBA 平台无作用（不需要安装）；`gba_bios.bin` 为可选项，缺失时 mgba 同样可 HLE 启动（部分游戏可能存在兼容性差异）。

**接口验证记录（2026-12-18，本地 8081）**
- `GET /api/gamemode/settings/platforms/192`：`settings.biosGroups[0]`（one、可选、defaultFile/items 均为 `gba_bios.bin`）；`biosStatus.entries` 仅 1 项（`gba_bios.bin`，verified），`availableBiosFiles=["gba_bios.bin"]`。
- 基线保持未改：`enabled=true, core=null, effectiveCore=mgba, displayMode=fullscreen, biosMode=manual, biosFiles=["gba_bios.bin"], options={}`。
- `GET /api/gamemode/games/6733/launch`：`biosFiles=["gba_bios.bin"]`、`biosUrl=/bios/gba_bios.bin?v=...`、warnings=[]。
- 实机验证：2026-12-18 用户实机测试通过，未发现问题。

**通用修复**
- `GameModeSettingsServiceImpl.savePlatformSettings`：schema 机种（配置了 `settings.biosGroups`）允许可选分组在手动模式下选「不使用」（`biosMode=manual` 且 `biosFiles=[]`），必选分组仍由 `validateSchemaSelection` 校验；非 schema 机种保持原「手动至少选一个」校验。

---

### Sega Mega Drive（systemKey: `segaMD`）— ✅ 已完成（2026-12-18，用户实机测试通过：MD 游戏与 `★阿斯特堡的恶魔` 自动切 picodrive 均正常）

**核心支持结论（源码取证）**
- EmulatorJS 核心映射：`segaMD` / `segaCD` → `["genesis_plus_gx", "picodrive"]`，`sega32x` → `["picodrive"]`。
- `genesis_plus_gx`（EmulatorJS 构建）：`MAXROMSIZE=10485760`（10MB），ROM 解压后超过 10MB 时 `load_archive()` 报 "ROM size exceeds maximum permitted size/value" 并拒绝加载；支持 MD-CD（按区域只加载 1 个 BIOS），**不支持 32X**。
- `picodrive`（本地核心为 2025-06-14 构建，晚于 EmulatorJS issue #579 修复；官方文档遗留的 "picodrive currently broken" 已过时）：无 ROM 上限（按不小于 ROM 的 2 的幂分配，>4MB 自动启用 SSF2 mapper，512K bank 切换）；**支持 32X**（未提供 32X BIOS 时走内置 HLE）；**支持 MD-CD**（按区域加载 1 个 BIOS）。
- 种子 `coreNotes.picodrive` 已更新（segaMD / segaCD / segaMS）。

**设置页选项**
- 启用平台：✅
- 执行核心：`genesis_plus_gx`（默认）/ `picodrive`
- 显示模式：全屏 / 窗口
- BIOS 设置（通用模式，无 `biosGroups`）：手动选中 `bios_MD.bin`（已安装但 MD5 不一致 → 🟡 黄灯 `BIOS_HASH_MISMATCH`，不拦截）
- 参考平台记录：`platformId=208`（`export_1797510165399_pegasus_MD`），基线 `enabled=true, core=null, effectiveCore=genesis_plus_gx, displayMode=fullscreen, biosMode=manual, biosFiles=["bios_MD.bin"], options={}`

**★阿斯特堡的恶魔（gameId 8081）运行报错修复**
- 根因：`★阿斯特堡的恶魔.zip`（6,412,350 字节）内单条目 `★阿斯特堡的恶魔.md` 未压缩大小 **15,335,424 字节（约 14.6 MB）**，超过 `genesis_plus_gx` 的 10MB 编译上限被核心拒绝加载（EmulatorJS fork 的 `md_cart.c` 已有该游戏 SSF2+SRAM mapper 分支，但被上限拦住）；该 ZIP 条目名为 GBK 编码（未置 UTF-8 标志）。
- 修复（`GameLaunchServiceImpl`）：启动前探测 ROM 实际载荷（ZIP 取最大条目未压缩大小；JDK `ZipFile` 默认 UTF-8 解析失败时回退 `GBK` charset，避开 `invalid CEN header (bad entry name)`）；当核心为 `genesis_plus_gx`、机种为 `segaMD/segaMS/segaGG`、载荷 > 10MB 且 `picodrive` 已安装时，自动切换 `core=picodrive` 并追加警告 `CORE_AUTO_SWITCHED`（"ROM 解压后约 14.6 MB，超过 genesis_plus_gx 核心的 10 MB 上限，已自动切换为 picodrive 核心运行"）。CD 镜像走 `cdd_load`，不受此上限影响。
- 接口验证（2026-12-18，本地 8081）：
  - `GET /api/gamemode/games/8081/launch` → `core=picodrive`、`warnings[0]={code:"CORE_AUTO_SWITCHED", ...}`，`biosUrl=/bios/segaMD/bios_MD.bin?v=...`。
  - 普通 MD 游戏 `8108`（`EX异种.zip`，558,768 字节）→ 仍 `core=genesis_plus_gx`，无 `CORE_AUTO_SWITCHED`。
  - 平台 208 基线未改动；`settings/platforms/208` 返回更新后的 `coreNotes.picodrive`。

---

### Sega 32X（systemKey: `sega32x`）— ✅ 已完成（2026-12-18，用户实机测试通过：PicoDrive 内置 HLE 32X BIOS 无需 BIOS 文件）

**核心与 BIOS 支持结论**
- EmulatorJS 中 32X 仅 `picodrive` 核心；官方文档 Sega 32X 页无 BIOS 表。
- PicoDrive 源码 `pico/32x/32x.c`：未提供 32X BIOS（`p32x_bios_m/s == NULL`）时走内置 HLE 初始化主/从 SH-2；libretro 构建的外置 32X BIOS 加载在 `#if 0` 内未启用；`pico/pico.h` 注明 32X BIOS 为可选。
- 种子 `sega32x`：`cores=["picodrive"]`、`defaultCore=picodrive`、`bios=[]`（`hasBiosTable=false`，设置页不显示 BIOS 区）、`fkSystemIds=[19]`；新增 `defaultCoreNote`（"PicoDrive 内置 32X BIOS 的 HLE 实现，无需安装 32X BIOS 文件即可运行 32X 游戏。"）与 `docNote`。
- 使用方式：新建/导入 32X 平台（绑定刮削系统 19）后自动绑定到 `sega32x`，无需安装 BIOS。

---

### Sega CD（systemKey: `segaCD`）— ✅ 已完成（2026-12-18，用户实机测试通过：区域 BIOS 多选分组 + 全部注入；装齐并勾选 J/U/E 三区 BIOS 后美/欧/日版光盘均正常运行）

**核心与 BIOS 支持结论**
- `genesis_plus_gx` 与 `picodrive` 均支持 MD-CD 镜像（cue/bin、iso、chd、m3u 等）；两核心都必须有 BIOS，但按游戏区域**只加载对应的 1 个**（固定 128KB，缺对应区域文件核心报 `Unable to open CD BIOS` / `Missing BIOS`）：
  - 美版/世界版：`bios_CD_U.bin`（MD5 `2efd74e3232ff260e371b99f84024f7f`）
  - 欧版：`bios_CD_E.bin`（MD5 `e66fa1dc5820d254611fdcdba0662372`）
  - 日版：`bios_CD_J.bin`（MD5 `278a9397d192149e84e820ac621a8edd`）

**系统支持实现**
- 新增 BIOS 分组类型 `type: "multi"`（至少选 1 个、可多选）：
  - `WebPlayerBiosSchemaSupport`：`resolveGroupAuto` 对 `multi` 取全部可用项；`findUnsatisfiedRequiredGroups` 要求至少选中一个可用项。
  - `GameModeSettingsServiceImpl`：`validateSchemaSelection` 允许 `multi` 组选多个（`required` 时至少选一个，复用已有必选校验）；`buildSettingsView` 不为 `multi` 组追加自定义候选。
  - `BiosServiceImpl.customInjectionName` 跳过 `multi` 组。
  - `gamemode.js`：`multi` 渲染为复选框多选列表（与 `all` 同 UI/上传按钮），`saveSettings` 收集勾选项并在 `required` 时要求至少勾一个。
- 种子 `segaCD`：
  - 三个 `bios` 条目 `requirement` 由 `required` 改为 `unspecified`（同 3DO schema 做法，避免 flat `biosRequiredSatisfied` 误要求三个全部安装；无任何 BIOS 时 flat 给 `NO_BIOS_INSTALLED` 警告，必选约束由 schema 分组承担），并新增 `region`（EU/US/JP）与 `note`；`desc` 保留官方 "…- Required" 字样。
  - `settings.biosGroups[0]`：`id=region`、`type=multi`、`required=true`、`title="MD-CD 区域 BIOS"`、`items=["bios_CD_U.bin", "bios_CD_E.bin", "bios_CD_J.bin"]`、`allowCustom=false`；备注说明按游戏区域选择/上传对应 BIOS（至少一个）并支持同时勾选多个。
  - `coreNotes.picodrive` 更新；新增 `docNote`。
- 启动注入：勾选多个区域 BIOS 时通过 `/api/gamemode/bios/bundle?systemKey=segaCD&files=...` 以 ZIP 全部注入，核心按游戏区域取用对应文件；只玩单区域游戏时安装/勾选对应那一个即可。
- 接口验证（2026-12-18，本地 8081）：`GET /api/gamemode/bios/status/segaCD` → 3 条目 `unspecified` + `region`/`note`、`biosRequiredSatisfied=true`、`warnings=[NO_BIOS_INSTALLED]`；`GET /api/gamemode/systems` 中 `segaCD.settings.biosGroups` 为 `multi` 必选组。
- 当前库中已新增 Sega CD 平台 `platformId=212`（`export_1797510178137_pegasus_MD-CD`，`folderPath=Z:\emu\out\MD-CD`，35 个 `.chd` 游戏）；新建/导入 Sega CD 平台（绑定系统 20）后设置页即出现「MD-CD 区域 BIOS」多选组。

**实机测试记录（2026-12-18，部分游戏无法启动排查）**
- 现象：用户反馈 MD-CD 部分游戏运行不了（如 光明力量）；平台 212 设置为 `core=picodrive, biosMode=manual, biosFiles=["bios_CD_J.bin"]`，`data/bios/segaCD/` 仅安装 `bios_CD_J.bin`（🟢 verified）。
- 排查：用 `chdman extractcd` 抽取每个 CHD 首个扇区读光盘头（MODE1/2352 数据在偏移 16，MODE1/2048 在偏移 0；区域字节位于数据 `0x1F0`）：
  - **J 区（9 个，可用日版 BIOS 运行）**：魔法少女莉普、毁灭者、天使之翼、午夜出击、机甲突袭、拦截者、银星战机、快打旋风、时空女孩
  - **U 区（24 个，需 `bios_CD_U.bin`）**：光明力量、终结者、索尼克、蜘蛛侠对抗金并、英雄、海豚历险记1、海豚历险记2、流星之铠、猴岛小英雄、蝙蝠侠归来、露娜1 银河之星、露娜2 永恒之蓝、龙穴、龙之崛起、地下城探险家、庆应游击队、太空海盗哥普拉、啵咕物语、午夜陷阱、暴力摩托、星魂、梦见馆物语、恐慌、星际之刃
  - **JU 区（1 个）**：道路复仇者（日版或美版 BIOS 均可）
  - **E 区（1 个，需 `bios_CD_E.bin`）**：雷鹰
- 根因：光明力量为美版光盘（光盘头 `region=U`、卷标 `SHINING FORCE CD (C)SEGA 1995.FEB`），而系统仅安装日版 `bios_CD_J.bin`；两核心均按光盘区域选取对应 BIOS，区域不匹配导致无法启动。
- 解决：上传/导入 `bios_CD_U.bin`（MD5 `2efd74e3232ff260e371b99f84024f7f`）与 `bios_CD_E.bin`（MD5 `e66fa1dc5820d254611fdcdba0662372`），在「MD-CD 区域 BIOS」多选组中同时勾选 J/U/E 三个区域 BIOS 保存；启动时三个文件全部注入，核心按游戏区域自动取用对应 BIOS。
- 用户实机验证：2026-12-18 按上述方式处理后 MD-CD 游戏正常，未再反馈问题。

---

### Sega Saturn（systemKey: `segaSaturn`）— ✅ 已完成（2026-12-18，用户实机测试通过，暂未发现问题）

**设置页选项**
- 启用平台：✅（参考平台 `platformId=257`，`export_1797586696506_pegasus_SS`，`scraperSystemId=22`）
- 执行核心：`yabause`（唯一）
- 显示模式：全屏 / 窗口
- BIOS 设置（通用模式，无 `biosGroups`）：当前 `biosMode=auto`、`biosFiles=[]`
  - 官方条目（1 个，`requirement=unspecified`）：`saturn_bios.bin` — `Saturn BIOS`，MD5 `af5828fdff51384f99b3c4926be27762`
  - 已安装：`data/bios/saturn_bios.bin`（524288 字节，MD5 一致 → 🟢 verified）；自动模式解析 `resolvedBiosFiles=["saturn_bios.bin"]`，`warnings=[]`
  - 核心查找文件名（对照 issue #594 日志）：`saturn_bios.bin`、`sega_101.bin`、`mpr-17933.bin`；均缺失时 yabause 回退 HLE BIOS（核心提示使用真 BIOS，否则问题较多）
- EmulatorJS 附加选项（JSON）：✅（当前 `options={}`）
- 重置为默认：✅
- 模拟器额外设置（核心选项）：✅「模拟器设置（核心选项）」分组内置「扩展卡（Add-on Cartridge）」下拉框（`settings.coreOptions` → `yabause_addon_cartridge`，默认不插入；见下）

**核心支持结论（为什么只有 yabause）**
- 本地 EmulatorJS 4.2.3 `src/emulator.js` `getCores()`：`"segaSaturn": ["yabause"]`；`requiresThreads` / `requiresWebGL2` 均不含 Saturn。
- 上游 EmulatorJS main（4.3.0-pre）`data/src/consts.js` 仍为 `"segaSaturn": ["yabause"]`；官方 nightly CDN `data/cores/` 与 npm `@emulatorjs/cores` 4.2.3 的 Saturn 仅构建 `yabause`；EmulatorJS/build `cores.json` 也仅有 `yabause`（来源 `https://github.com/EmulatorJS/yabause`，本地核心 `yabause-wasm.data` 为 2.0.2，构建时间 2025-06-14，`core.json` 显示 `options={}`）。
- 上游无其他可直接使用的 Saturn 核心：issue #705 请求 `beetle_saturn`（2023-10 提出，仍 open、无进展）；issue #594 Saturn 兼容性问题（Virtua Cop 等黑屏、音频/画面差等，2023-08 提出，维护者回复「will not likely be fixed」）；Kronos 被提及但未落地；npm 无 `@emulatorjs/core-mednafen_saturn`。
- 理论上可自建 EmulatorJS 格式的 `mednafen_saturn`：`libretro/beetle-saturn-libretro` 上游 Makefile 有 `platform=emscripten` 段（`-pthread -msimd128`、STATIC_LINKING、输出 `.bc`），但未适配 EmulatorJS/build 的 `EMULATORJS_THREADS` / `EMULATORJS_LEGACY` 构建参数，需要 fork 适配并在 Linux/emsdk 下编译并打包为 `.data`；且 Mednafen Saturn 对 CPU 要求极高（原生建议 4 核 Haswell 3.3GHz+），WASM 多线程（需跨源隔离，播放页 COOP/COEP 已就绪）实际性能未知；按项目原则 core 不随包分发、由玩家自备。当前不引入，若上游后续支持新核心，只需在 `webplayer-systems.json` 的 `segaSaturn.cores` 加入核心名即可（设置页核心下拉已支持多核心）。
- 升级注意：issue #594 于 2026-11-22 的评论反馈 nightly / 4.3.0-pre 的 yabause 2.0.3 出现 CHD 无法加载（`Drive empty` / `Cannot initialize ISO-File Virtual Drive`），而当前 4.2.3 + yabause 2.0.2 可正常使用；暂不建议升级 EmulatorJS 前端或 yabause 核心。

**yabause 核心选项**
- **扩展卡（`yabause_addon_cartridge`，已做成设置页下拉框）**：通过 `settings.coreOptions` 声明，设置页「模拟器设置（核心选项）」分组内选择，写入平台 `options` 并随启动透传：
  - 不插入（`none`，默认，与核心默认值一致）/ 1MB RAM 卡（`1M_ram`）/ 4MB RAM 卡（`4M_ram`）
  - 很多游戏必须插入对应容量的 RAM 卡才能运行：Capcom 系格斗游戏（如《X 战警对街头霸王》《恶魔战士》《快打旋风 Zero 3》）需要 4MB RAM 卡，SNK 系游戏（如《拳皇'96/'97》《侍魂 3》《合金弹头》）通常使用 1MB RAM 卡；少数游戏插入后可改善性能。改动后需重新开始游戏生效。
  - 保存后的 `options` 形如 `{"yabause_addon_cartridge":"4M_ram"}`；后端保存时校验取值仅允许 `none` / `1M_ram` / `4M_ram`（非法值返回 400），未声明的键仍可自由写入 JSON。
- 以下选项暂未做下拉框，仍按需写入「EmulatorJS 附加选项」JSON：
  - `{"yabause_frameskip":"enabled"}`：跳帧以改善性能（默认 `disabled`）
  - `{"yabause_multitap_port1":"enabled"}` / `yabause_multitap_port2`：6 人分插（默认 `disabled`）
  - `{"yabause_force_hle_bios":"enabled"}`：强制 HLE BIOS（核心说明不推荐，问题多于收益；默认 `disabled`）
  - `yabause_numthreads` 仅在 threads 构建中存在；当前非线程版 `yabause-wasm.data` 不含该选项

**扩展卡设置实现与验证记录（2026-12-18，本地 8081）**
- 新增通用机制：`WebPlayerCoreOption` 模型、`WebPlayerSystemSettings.coreOptions`、`GameModeSettingsServiceImpl` 视图输出与 `validateCoreOptions` 校验、`webplayer-systems.json` 的 `segaSaturn.settings.coreOptions`、`gamemode.js` 下拉框渲染/双向同步/保存合并、三语 locale 新增 `gm_settings_core_options`。
- 接口验证：`GET /api/gamemode/settings/platforms` 中平台 257 返回 `settings.coreOptions`（`yabause_addon_cartridge`：`none` / `1M_ram` / `4M_ram`，中文文案 UTF-8 正常）；`PUT /api/gamemode/settings/platforms/257` 保存 `{"yabause_addon_cartridge":"4M_ram"}` 成功；`GET /api/gamemode/games/11827/launch` 返回 `options.yabause_addon_cartridge="4M_ram"`（1M_ram 同样透传）；非法值 `8M_ram` 返回 400「核心选项…不支持取值…」；未声明键 `yabause_frameskip` 可透传保存。
- 浏览器实测（无头 Edge + CDP）：设置页 Saturn 正确渲染「模拟器设置（核心选项）」分组与下拉框（默认 `none`，选项 none/1M_ram/4M_ram）；下拉切到 `4M_ram` 后 JSON 文本域变为 `{"yabause_addon_cartridge":"4M_ram"}`；编辑文本域发 `change` 后下拉框反向同步为 `1M_ram`；点击「保存设置」后接口保存 `options` 含所选值且保留文本域其它键，toast「设置已保存」；测试后恢复平台 257 基线 `options={}`，刷新后下拉框回到 `none`、文本域为空。

**用户实机验证记录**
- 2026-12-18 用户实机测试 Sega Saturn，暂未发现问题（平台 257，核心 `yabause`，BIOS `saturn_bios.bin` 已安装且 MD5 校验通过）。用户同时反馈 yabause 是已知最差的核心，询问能否更换其它 core；经核对 EmulatorJS 官方当前仅有 `yabause`，无现成替代核心，结论见上。

---

### Nintendo 64（systemKey: `n64`）— ✅ 已完成（2026-12-18，用户实机测试通过，未发现问题）

**设置页选项**
- 启用平台：✅
- 执行核心：`mupen64plus_next`（默认）/ `parallel_n64`
- 显示模式：全屏 / 窗口
- BIOS 设置：无（`hasBiosTable=false`，N64 不需要 BIOS，设置页不显示 BIOS 区）
- EmulatorJS 附加选项（JSON）：✅（通用能力）
- 重置为默认：✅

**参考平台记录**
- `platformId=215`（`export_1797510185116_pegasus_N64`，`scraperSystemId=14`）基线：`enabled=true, core=null, effectiveCore=mupen64plus_next, displayMode=fullscreen, biosMode=auto, biosFiles=[], options={}`
- `GET /api/gamemode/bios/status/n64`：`hasBiosTable=false`、`entries=[]`、`biosRequiredSatisfied=true`、`warnings=[]`。
- 实机验证：2026-12-18 用户实机测试通过，未发现问题。

---

### Nintendo DS / DSi（systemKey: `nds`）— ✅ 已完成（2026-12-18，NDS 机型用户实机测试通过，未发现问题）

**设置页选项**
- 启用平台：✅
- 执行核心：`melonds`（默认）/ `desmume` / `desmume2015`
- 显示模式：全屏 / 窗口
- BIOS 设置：**机型档案组** `biosGroups[0]`（`id=console`、`type=profile`、`required=true`、`defaultProfile=nds`）：
  - 下拉「机型（NDS / DSi）」：`Nintendo DS（NDS）` / `Nintendo DSi（DSi）`，各机型面板独立展示其 BIOS 复选列表并带「上传 BIOS」按钮（上传成功后自动选中并激活对应机型面板）
  - **NDS 机型**：`bios7.bin`（ARM7）、`bios9.bin`（ARM9）、`firmware.bin`（固件）——全部必需；`options={"melonds_console_mode":"DS"}`
  - **DSi 机型**：`dsi_bios7.bin`（ARM7）、`dsi_bios9.bin`（ARM9）、`dsi_firmware.bin`（固件）、`dsi_nand.bin`（系统 NAND）——全部必需；`dsi_sd_card.bin`（SD 卡镜像）可选，已安装时随 DSi 机型一并注入；`options={"melonds_console_mode":"DSi"}`
  - 切换机型下拉时，当前机型 `options` 立即合并进「附加选项」JSON 文本域（如 `melonds_console_mode` 在 `DS` / `DSi` 间切换）；保存与启动时后端也会按已保存 `options` 解析生效机型并兜底合并
  - 校验：手动模式保存时要求当前机型必选项全选且不得混入其他机型 BIOS（400 报错带机型名与缺失文件清单）；`required` 组缺项前端 toast 提示（三语新增 `gm_settings_schema_need_profile_bios`）
- EmulatorJS 附加选项（JSON）：✅（自动维护 `melonds_console_mode`，其余选项可自行追加）
- 重置为默认：✅
- 模拟器额外设置：`melonds_console_mode`（`DS` / `DSi`，已由机型档案组自动联动）

**BIOS 文件分类**
- 固定文件：**无**（随机型变化）
- 官方条目（8 个）：

| 文件 | 说明 | 机型归属 |
|---|---|---|
| `bios7.bin` | NDS ARM7 BIOS | NDS 必需（`requirement=unspecified`，由 profile 组约束） |
| `bios9.bin` | NDS ARM9 BIOS | NDS 必需（`requirement=unspecified`，由 profile 组约束） |
| `firmware.bin` | NDS Firmware | NDS 必需（`requirement=unspecified`，由 profile 组约束） |
| `dsi_bios7.bin` | DSi ARM7 BIOS | DSi 必需（官方文档标 Optional，libretro melonDS DSi 模式必需；`requirement=optional`，由 profile 组约束） |
| `dsi_bios9.bin` | DSi ARM9 BIOS | DSi 必需（同上） |
| `dsi_firmware.bin` | DSi Firmware | DSi 必需（同上） |
| `dsi_nand.bin` | DSi NAND | DSi 必需（同上） |
| `dsi_sd_card.bin` | DSi SD Card | DSi 可选（已安装时随 DSi 机型注入） |

- 自定义上传：不适用（`allowCustom=false`；上传官方文件名/MD5 匹配的文件按规范条目落盘）
- 核心兼容：`biosCoreOnly=melonds`。`desmume` / `desmume2015` 不使用 BIOS，选中这些核心时启动校验与设置页 warnings/自动解析跳过 BIOS 注入（`biosApplicable=false`）
- 种子 `nds` 变更：`bios` 8 条补充 `note`；`bios7.bin`/`bios9.bin`/`firmware.bin` 的 `requirement` 由 `required` 改为 `unspecified`（避免 flat 校验误要求 NDS 与 DSi 文件同时安装，必选约束由 profile 组承担）；新增 `settings.biosGroups`（profile 组）与机种说明 note

**接口验证记录（2026-12-18，本地 8081，测试后已恢复平台 217 基线）**
- `GET /api/gamemode/settings/platforms/217`：`biosGroups[0]` 为 `type=profile`、`defaultProfile=nds`、`profiles=[nds, dsi]`（nds 3 项均已安装 verified/manual，dsi 4 必需 + 1 可选）；默认解析 `resolvedBiosFiles=[bios7.bin, bios9.bin, firmware.bin]`，`options={}`。
- `GET /api/gamemode/games/9120/launch`：`core=melonds`、`biosFiles` 3 个 NDS 文件、`options={"melonds_console_mode":"DS"}`、`biosUrl` 已生成。
- `PUT` 手动保存 NDS 文件 + `options={}`：响应 `options={"melonds_console_mode":"DS"}`（服务端合并回写）、`resolvedBiosFiles` 3 个、`warnings=[]`。
- `PUT` 手动保存 NDS 文件但 `options={"melonds_console_mode":"DSi"}`：400，提示「BIOS 机型「机型（NDS / DSi） / Nintendo DSi（DSi）」需要选择全部必需文件: dsi_bios7.bin, dsi_bios9.bin, dsi_firmware.bin, dsi_nand.bin」。
- `PUT` 自动模式 + `options={"melonds_console_mode":"DSi"}`：保存成功，`options` 保持 DSi，`resolvedBiosFiles=[]`，`warnings=[MISSING_REQUIRED_BIOS]`（提示缺少「机型（NDS / DSi） · Nintendo DSi（DSi）」所需文件）。
- `GET launch`（DSi 缺 BIOS）：400 `BIOS_REQUIRED_MISSING`，`missingBiosFiles` 为 4 个 DSi 必需文件，`biosGroupId=console`。
- 恢复平台 217 基线（`biosMode=auto`、`options={"melonds_console_mode":"DS"}`）：`resolvedBiosFiles` 3 个 NDS 文件，`warnings=[]`，`launch` 200。
- 实机验证：2026-12-18 用户 NDS 机型实机测试通过（机型下拉 NDS / DSi、NDS BIOS 注入与游戏运行正常）；DSi 机型待用户自备 `dsi_*` BIOS 后再验证。

---

### NES / Famicom（systemKey: `nes`）— ✅ 已完成（2026-12-18，用户确认无 FDS 游戏，按通过处理）

**设置页选项**
- 启用平台：✅
- 执行核心：`fceumm`（默认）/ `nestopia`
- 显示模式：全屏 / 窗口
- BIOS 设置（通用模式，无 `biosGroups`）：
  - BIOS 选择方式：自动 / 手动；当前自动且未安装任何附加 BIOS
  - BIOS 检测明细：2 条 `conditional` 均未安装（`disksys.rom`、`gamegenie.nes`）
- EmulatorJS 附加选项（JSON）：✅（通用能力）
- 重置为默认：✅

**BIOS 文件分类**
- 固定文件：**无**（普通 NES / FC 卡带游戏不需要 BIOS）
- 官方条件文件（2 个，均 `requirement=conditional`，缺失不阻止游戏启动）：

| 文件 | 说明 | MD5 |
|---|---|---|
| `disksys.rom` | Family Computer Disk System BIOS（FDS 磁盘游戏需要） | `ca30b50f880eb660a320674ed365ef7a` |
| `gamegenie.nes` | Game Genie 附加卡带（仅 `fceumm` 核心支持） | `7f98d77d7a094ad7d069b74bd553ec98` |

- 自定义上传：不适用（无 `biosGroups`，通用上传按官方条目归档）
- 行为说明：两个条件 BIOS 均未安装时仅给出 `NO_BIOS_INSTALLED` 提醒（“未检测到 BIOS；该机种部分游戏/功能需要 BIOS”），普通 NES/FC 游戏正常启动；如需玩 FDS 游戏（`.fds`）需安装 `disksys.rom`。用户确认手里没有 FDS 游戏，按通过处理。
- 参考平台记录：`platformId=187`（`export_1797510007274_pegasus_FC`），基线 `enabled=false, core=null, effectiveCore=fceumm, displayMode=fullscreen, biosMode=auto, biosFiles=[], options={}`。

**实机验证记录**
- 2026-12-18 用户确认 NES 游戏正常（无 FDS 游戏，无需安装 `disksys.rom`），未发现问题；此前 ZIP 内部 GBK 文件名兼容修复中也已验证过 FC 游戏 `8只眼.zip`（平台 187，`fceumm`）可正常启动。

---

### PlayStation（systemKey: `psx`）— ✅ 已完成（含开机画面修复，2026-12-18 用户实机确认）

**设置页选项**
- 启用平台：✅（参考平台 `platformId=227` 当前基线 `enabled=false`，需先在「选择平台」启用）
- 执行核心：`pcsx_rearmed`（默认）/ `mednafen_psx_hw`
- 显示模式：全屏 / 窗口
- BIOS 设置：单个下拉框「启动 BIOS（主机型号）」
  - `biosGroups[0]`：`id=main`、`type=one`、`required=true`、`defaultFile=scph5501.bin`
  - `allowCustom=true`，`customExtensions=[".bin"]`
  - 下拉选项（7 个官方型号，缺失项 `disabled`；当前已安装 3 个）：`scph5500.bin`（JP）、`scph5501.bin`（US，默认）、`scph5502.bin`（EU）、`PSXONPSP660.bin`（PSP 提取）、`scph101.bin`、`scph7001.bin`、`scph1001.bin`
  - 提供「上传 BIOS」按钮：可上传汉化专用 / 自备 BIOS（`.bin`）；未命中官方条目时保留原文件名出现在下拉框（🟡 黄灯 custom 条目）；若上传文件名本身命中官方名（如汉化组提供的 `scph5500.bin`）则按官方条目录入为 🟡 unverified（`data/bios/psx/` 优先于旧根目录文件）
  - 分组备注：说明各型号互为替代、只选一个启动 BIOS；汉化专用 BIOS 上传后以 `scph5501.bin` 注入；默认开启 PS 开机画面（`pcsx_rearmed_show_bios_bootlogo` 默认 `enabled`，改 `disabled` 可跳过）；`mednafen_psx_hw` 按游戏区域读取区域文件名且不识别 `scph101/scph7001/scph1001`
- EmulatorJS 附加选项（JSON）：✅（通用能力；PS1 机种级 `defaultOptions` 默认合并 `{"pcsx_rearmed_show_bios_bootlogo": "enabled"}`，设置页文本域可见并可改）
- 重置为默认：✅
- 模拟器额外设置：暂无

**BIOS 文件分类**
- 固定文件：**无**（7 个官方 BIOS 为主机型号/区域互替文件，官方文档仅 JP/US/EU 标 `conditional`，无 `required`）
- 官方可替代文件（7 个，任选其一作为启动 BIOS，启动时只注入选中的 1 个）：

| # | 文件 | 说明 | MD5 | 区域 | 已安装 |
|---|---|---|---|---|---|
| 1 | `scph5500.bin` | PS1 JP BIOS - Required for JP games | `8dd7d5296a650fac7319bce665a6a53c` | JP | ✅ 🟢 verified |
| 2 | `scph5501.bin` | PS1 US BIOS - Required for US games | `490f666e1afb15b7362b406ed1cea246` | US | ✅ 🟢 verified（默认） |
| 3 | `scph5502.bin` | PS1 EU BIOS - Required for EU games | `32736f17079d0b2b7024407c39bd3050` | EU | ✅ 🟢 verified |
| 4 | `PSXONPSP660.bin` | Extracted from a PSP | `c53ca5908936d412331790f4426c6c33` | - | ❌ 缺失 |
| 5 | `scph101.bin` | Version 4.4 03/24/00 A | `6e3735ff4c7dc899ee98981385f6f3d0` | - | ❌ 缺失 |
| 6 | `scph7001.bin` | Version 4.1 12/16/97 A | `1e68c231d0896b7eadcad1d7d8e76129` | - | ❌ 缺失 |
| 7 | `scph1001.bin` | Version 2.0 05/07/95 A | `924e392ed05558ffdb115408c263dccf` | - | ❌ 缺失 |

- 已安装路径：`data/bios/scph5500.bin`、`scph5501.bin`、`scph5502.bin`（旧版根目录扁平文件，524288 字节，MD5 与官方一致）
- 自定义上传：允许 `.bin`；保留原文件名存 `data/bios/psx/`，作为下拉候选（`custom=true`、`desc=自定义上传 BIOS`、`requirement=optional`、MD5 不一致黄灯）。启动时以 `defaultFile` 规范名 `scph5501.bin` 注入（`/api/gamemode/bios/inject/psx/scph5501.bin?source={file}&v={md5}`），使默认核心 `pcsx_rearmed` 可直接加载（核心只按固定文件名列表 / 目录前缀扫描查找 BIOS，不会读取任意文件名）。
- 汉化专用 BIOS：PS1 汉化游戏（如《三国志 孔明传 汉化版》等基于原版修改的汉化版）有时要求配套的修改版 BIOS。可任意文件名上传（走自定义候选以 `scph5501.bin` 注入），或按官方名上传（如 `scph5500.bin`，落盘 `data/bios/psx/` 优先于旧根目录文件）供对应区域/核心使用。

**核心 BIOS 查找行为（取证 EmulatorJS 4.2.3 核心包与源码）**
- `pcsx_rearmed`（默认）：`loadPSXBios()` 先依次尝试 `PSXONPSP660`、`scph101`、`scph5501`、`scph7001`、`scph1001`（大小写变体）；都未命中则 `find_any_bios()` 扫描 system 目录内以 `scph` / `ps` 开头的 512KB（也接受 4MB）文件：第一轮排除名称含 `00.` 或 `j.bin` 的日版 BIOS（`scph5500.bin` 因含 `00.` 被排除），第二轮通用扫描接受 `scph5500.bin`；`scph5502.bin` 第一轮即接受；都没有则回退 HLE 并提示 “No PlayStation BIOS file found”。即 7 个官方型号任选一个注入都能被 `pcsx_rearmed` 加载（启动只注入选中的 1 个）。
- `mednafen_psx_hw`：按游戏区域读取 `scph5500.bin`（JP）/ `scph5501.bin`（US）/ `scph5502.bin`（EU）（wasm 含 `psx.bios_jp/na/eu`、`beetle_psx_hw_override_bios` 与 `ps1_rom.bin` / `psxonpsp660.bin`）；**不识别** `scph101/scph7001/scph1001`；`override_bios` 开启时才使用 `ps1_rom.bin` / `psxonpsp660.bin`。自定义上传文件以 `scph5501.bin` 注入，在 mednafen 下仅对美版区域生效。
- 结论：默认核心 `pcsx_rearmed` 下 7 个官方型号 + 任意文件名汉化 BIOS 均可加载；若切换 `mednafen_psx_hw`，请选择与游戏区域对应的 `scph5500/5501/5502.bin`（或在附加选项开启 `beetle_psx_hw_override_bios`）。

**开机画面（BIOS Boot Logo）默认开启（2026-12-18 修复）**
- 原因取证：`pcsx_rearmed` 核心选项 `pcsx_rearmed_show_bios_bootlogo`（菜单名 Show BIOS Boot Logo）默认 `disabled` → `Config.SlowBoot = 0`；`libpcsxcore/misc.c` 的 `LoadCdrom()` 在 `SlowBoot=0` 时直接快启跳过 BIOS 开机画面（并非 BIOS 未加载）。核心在 `retro_load_game()` 内先 `update_variables(false)` 立即读取该选项再 `CheckCdrom()`/`SysReset()`/`LoadCdrom()`，因此选项必须在核心加载前写入 `.opt`。
- 核心取值：EmulatorJS 本地核心包（v2.0.2，4 个 wasm 变体均含 `pcsx_rearmed_show_bios_bootlogo` / `Show BIOS Boot Logo`）仅支持 `disabled`/`enabled`，**不含 `enabled_no_pcsx`**；`enabled` → `SlowBoot=1` 显示开机画面，但 `libpcsxcore/cdrom.c` 的 CdlID 在 `SlowBoot==1` 时把开机画面区域标识替换为 `PCSX`（非 SCEA/SCEE/SCEI），属该核心固定行为。
- 默认选项机制：`WebPlayerSystem` 新增 `defaultOptions` 字段；`GameLaunchServiceImpl.buildLaunch` 与 `GameModeSettingsServiceImpl.buildPlatformItem` 均以 `system.defaultOptions` 为基线再叠加平台已保存 `options`（同名键平台覆盖）；种子 `psx` 节点新增 `"defaultOptions": { "pcsx_rearmed_show_bios_bootlogo": "enabled" }`。
- 首次启动生效修复：EmulatorJS 4.2.3 `getCoreSettings()` 在 localStorage 无当前游戏 `coreSpecific` 时返回 `""`（默认选项仅在 `setupSettingsMenu` 中晚于 `callMain` 下发，来不及影响已在 `retro_load_game` 消费的 `SlowBoot`）；已修补 `static/emulatorjs/src/emulator.js` 与 `static/emulatorjs/emulator.min.js` 的 `getCoreSettings()`：无本地设置时仍输出 `defaultOptions`，有本地设置时已保存键优先。
- 跳过开机画面：在「EmulatorJS 附加选项」将 `pcsx_rearmed_show_bios_bootlogo` 改为 `disabled`（或留空文本域无法关闭，必须显式为 `disabled`）并保存即可；`mednafen_psx_hw` 默认不跳过 BIOS（`beetle_psx_hw_skip_bios` 默认 disabled，wasm 说明：开启会引发部分游戏兼容问题），同样显示开机动画，可用 `{"beetle_psx_hw_skip_bios": "enabled"}` 跳过。

**接口验证记录（2026-12-18，本地 8081，测试后已清理并重置平台基线）**
- 种子 `psx` 新增 `docNote` 与 `settings.biosGroups`（one 必选组，`defaultFile=scph5501.bin`、`allowCustom=true`、`customExtensions=[".bin"]`、7 个 items）；`notes` 追加 PS1 说明。
- `GET /api/gamemode/settings/platforms/227`：`settings.biosGroups[0]` 含 7 个 items（3 已安装 🟢 verified + 4 缺失）；`biosMode=auto` → `resolvedBiosFiles=["scph5501.bin"]`（只注入默认选中的一个，不再是原来的 3 个全部注入）。
- `POST /api/gamemode/bios/system-upload`（systemKey=psx, groupId=main, 512KB 假文件 `tmp_psx_hanhua.bin`）：返回 `custom=true`、`targetFile=tmp_psx_hanhua.bin`、`targetPath=psx/tmp_psx_hanhua.bin`、`verification=unverified`、`hashMatch=false`；GET 设置 items 末尾追加 custom 条目（`custom=true`、`desc=自定义上传 BIOS`、`requirement=optional`、`installed=true`、`verification=unverified`），`availableBiosFiles` 含该文件。
- `PUT` 手动选择自定义文件：保存成功，`resolvedBiosFiles=["tmp_psx_hanhua.bin"]`（仅 `BIOS_HASH_MISMATCH` 提示，不拦截）；`GET /api/gamemode/games/9870/launch` 返回 `biosUrl=/api/gamemode/bios/inject/psx/scph5501.bin?source=tmp_psx_hanhua.bin&v=...`；GET 该 URL 返回 200、`application/octet-stream`、`Cache-Control: no-cache`、524288 字节且内容与上传文件一致。
- `PUT` 手动选择 `scph5500.bin` / `scph5502.bin`：`launch` 分别返回 `/bios/scph5500.bin?v=...`、`/bios/scph5502.bin?v=...`。
- `PUT` 手动选择未安装 `scph101.bin` → 400「BIOS 文件未安装: scph101.bin」；手动空选 → 400「BIOS 分组「启动 BIOS（主机型号）」至少需要选择一个已安装的 BIOS 文件」。
- `PUT` 自动模式 → `resolvedBiosFiles=["scph5501.bin"]`，`launch` 返回 `/bios/scph5501.bin?v=...`。
- 清理：删除 `data/bios/psx/tmp_psx_hanhua.bin` 与空目录（`data/bios/psx/` 恢复不存在）；`DELETE /api/gamemode/settings/platforms/227` 重置后恢复基线（`saved=false, enabled=false, core=null, effectiveCore=pcsx_rearmed, biosMode=auto, biosFiles=[], options={}`）；`bios/status/psx` 恢复 7 条目 / 3 已装 / 3 verified / 0 未验证 / `warnings=[]`。
- 参考平台记录：`platformId=227`（`export_1797510254372_pegasus_PS1`，`scraperSystemId=57`，277 个 `.chd` 游戏）。

**开机画面修复验证记录（2026-12-18，本地 8081，保留用户当前平台设置）**
- `GET /api/gamemode/settings/platforms/227`：`options` 返回 `{"pcsx_rearmed_show_bios_bootlogo": "enabled"}`（`defaultOptions` 基线合并）；`GET /api/gamemode/games/9870/launch`：`core=pcsx_rearmed`、`options` 同上、`biosUrl=/bios/scph5502.bin?v=...`。
- `PUT /api/gamemode/settings/platforms/227` 附加选项设为 `{"pcsx_rearmed_show_bios_bootlogo": "disabled"}`：设置页与 `launch` 的 `options` 均变为 `disabled`（平台覆盖生效）；随后 `PUT` 将 `options` 置回 `null`：恢复为 `enabled`（机种默认），平台其余字段（`enabled=true`、`biosMode=manual`、`biosFiles=["scph5502.bin"]`）保持用户原状。
- 静态资源验证：`GET /emulatorjs/emulator.min.js`（200）含 `getCoreSettings()` 默认选项兜底补丁；`GET /emulatorjs/src/emulator.js`（200）含对应注释与逻辑。
- 补丁事故与修复（2026-12-18）：此前对 `emulator.min.js` 的写入把源码中的 `\n` 转义序列错误展开成了真实换行（814 处），导致压缩脚本解析 `SyntaxError: Invalid or unexpected token`、页面卡在「正在准备启动游戏...」转圈。已按官方 4.2.3 `emulator.min.js` 对照恢复（仅保留 `getCoreSettings()` 的 213 字节兜底补丁，无其他差异），并用 Edge 无头模式验证脚本可正常解析、补丁返回带换行分隔的 `.opt` 文本；HTTP 下发已确认 `Cache-Control: no-store`。
- 用户实机确认（2026-12-18）：PS1 启动与显示正常，开机画面修复生效；如遇个别游戏因慢速启动不兼容，可在设置页附加选项显式设 `disabled`。

---

### 街机 Arcade（systemKey: `arcade` / `mame`）— ✅ 已完成（2026-12-17 用户实机测试，MAME 系核心加载失败检测已落地；2026-12-18 用户确认街机测试通过）

**设置页选项**
- 启用平台：✅
- 执行核心（`arcade`）：`fbneo`（默认）/ `fbalpha2012_cps1` / `fbalpha2012_cps2` / `mame2003_plus` / `mame2003`；`mame` 机种：`mame2003_plus`（默认）/ `mame2003`
- 显示模式：全屏 / 窗口
- BIOS 设置：无（`hasBiosTable=false`，街机无 BIOS 条目，设置页不显示 BIOS 区）
- EmulatorJS 附加选项（JSON）：✅（通用能力）
- 重置为默认：✅

**核心与 romset 说明**
- 街机 romset 必须与核心对应：`fbneo` / `fbalpha2012_cps1` / `fbalpha2012_cps2` 用 FBNeo/CPS romset；`mame2003_plus` / `mame2003` 用对应版本的 MAME romset；FBA / FBNeo / HBMAME 改版（Hack）ROM 通常只能由 fbneo 系核心识别。
- `mame2003` / `mame2003_plus` 核心内置 RetroArch 前端，ROM 不被识别时不报错退出而是进入 RetroArch 主菜单（详见上方通用能力 §7 MAME 系核心加载失败检测：`gamemode-play.js` 拦截核心日志 `Failed to load content` / `Game driver not found for`，判定失败后弹出「当前核心无法运行该游戏」面板并暂停核心）。
- 参考平台记录：当前库中 4 个街机平台 —— `174`（FBNEO ACT hack，`mame2003_plus`）、`175`（FBNEO ACT V，`mame2003_plus`）、`195`（ACT，`mame2003`）、`198`（MAME ACT，`mame2003`），均 `enabled=false`、无 BIOS、无 warnings。

**实机验证记录**
- 2026-12-17：用户实测街机，排查部分游戏打不开原因，落地 MAME 系核心加载失败检测；失败用例 `4223`（平台 174，`mame2003_plus`，`kovplus12dw.zip`）与 `7612`（平台 195，`mame2003`，`kovpluss122.zip`）均弹出错误面板并暂停核心，成功用例 `4264`（平台 175，`mame2003_plus`，`downtown.zip`）正常进入游戏画面。
- 2026-12-18（再次测试）：重点测试 **PGM1** 与 **Neo Geo** 两类需要把 BIOS romset（如 `pgm.zip`、`neogeo.zip`）放在与 ROM **同一目录**的基板，实机运行正常（不经过设置页 BIOS 注入，直接放游戏库 ROM 目录即可）；剩余打不开的游戏大概率是 romset 版本不匹配或核心不支持，属预期行为。
- 2026-12-18：用户确认街机已测过，按通过处理。

---

### PlayStation Portable（systemKey: `psp`）— 🟡 已修复待用户实机确认（2026-12-18）

**设置页选项**
- 启用平台：✅（参考平台 `platformId=228`，`export_1797510300710_pegasus_PSP`，`scraperSystemId=61`；当前已启用）
- 执行核心：`ppsspp`（唯一）
- 显示模式：全屏 / 窗口
- BIOS 设置：无（`bios: []`，PSP 核心不需要 BIOS 文件，设置页不显示 BIOS 区）
- EmulatorJS 附加选项（JSON）：✅（通用能力）
- 重置为默认：✅

**PSP 系统资源文件（非 BIOS，无需用户上传）**
- 用户猜想「PSP 不用 BIOS 但肯定有 PSP 系统需要的一些文件」属实：`ppsspp` 核心运行需要一组系统资源（`flash0/font/*.pgf` 字体、`font_atlas.zim`、`lang/*.ini`、`compat.ini` 等 166 个条目）。
- 该资源由 EmulatorJS 通过 `cores/ppsspp-assets.zip` 提供：`GameManager.loadPpssppAssets()` 下载后解压写入 Emscripten 虚拟文件系统 `/PPSSPP/`；本地外部核心目录 `data/webplayer/cores/ppsspp-assets.zip`（10,873,836 字节，166 个条目）已存在，经 `WebConfig` 的 `/emulatorjs/cores/**` 映射对外提供（`GET /emulatorjs/cores/ppsspp-assets.zip` 返回 200）。仅当该 ZIP 缺失时页面才会显示红色 `Network Error`。
- 核心文件同样已就位：`data/webplayer/cores/ppsspp-thread-wasm.data`（4,581,537 字节，ppsspp 只有线程版，没有非线程版）。

**报错根因与修复（2026-12-18）**
- 现象：PSP 游戏启动后容器内显示「给站长的错误提醒 / 检查控制台」（EmulatorJS `Error for site owner` / `Check console`），并非缺少 BIOS 或 PSP 系统资源文件。
- 根因 1：`ppsspp` 属于 EmulatorJS `requiresThreads` 核心（`["ppsspp", "dosbox_pure"]`），而 `gamemode-play.js` 的 `applyLaunch()` 从未设置 `window.EJS_threads`；`emulator.js` `downloadGameCore()` 在 `!config.threads && requiresThreads(core)` 时直接报通用错误（控制台：`This core requires threads, but EJS_threads is not set!`）。
- 根因 2：`config.threads=true` 时还要求 `typeof window.SharedArrayBuffer === "function"`（否则同样报通用错误）；`WebConfig.java` 原先未对播放页返回 COOP/COEP，浏览器不会开启跨源隔离，`SharedArrayBuffer` 不可用。
- 修复内容见上方通用能力 §9（`WebConfig.java` 播放页 COOP/COEP、`gamemode-play.js` 设置 `EJS_threads` 与 `THREADS_UNSUPPORTED` 明确提示、三语 locales）。
- 其它要求：`ppsspp` 同时属于 `requiresWebGL2` 核心，需浏览器支持 WebGL2（现代桌面浏览器默认满足；不支持时 EmulatorJS 提示 `Outdated graphics driver`）。
- 使用注意：播放页需通过 `localhost` 或 HTTPS 访问才能启用 `SharedArrayBuffer`；通过纯 HTTP 局域网 IP 访问 PSP 时会显示「当前访问方式不支持多线程核心」提示。

**无头 Edge 验证记录（2026-12-18，本地 8081，保留用户当前平台设置）**
- `GET /gamemode/play/10181` 响应头：`Cross-Origin-Opener-Policy: same-origin`、`Cross-Origin-Embedder-Policy: require-corp`、`Cache-Control: no-cache, no-store, must-revalidate`。
- CDP 实测页面：`window.crossOriginIsolated === true`、`typeof SharedArrayBuffer === "function"`、`window.EJS_threads === true`；加载流程依次「解压游戏核心（`ppsspp-thread-wasm.data`）→ 解压游戏数据（`ppsspp-assets.zip`）→ 下载游戏数据（ROM）」后 `EJS_emulator.started === true`、canvas 已挂载、自定义加载层隐藏、`document.querySelector('.ejs_error_text')` 为空、`failedToStart === false`；控制台无异常（唯一 404 为浏览器自动请求的 `/favicon.ico`）。
- 参考游戏记录：`gameId=10181`（平台 228，《428 被封锁的涩谷 汉化版》，`.iso`），launch 接口返回 `core=ppsspp`、`systemKey=psp`、`biosUrl=null`。

---

## 待推进平台

按用户经验表逐平台确认「选项 / 固定文件 / 可选文件 / 额外模拟器设置」后在此追加，并同步更新 `webplayer-systems.json` 的 `biosGroups`：

- [ ] 待测（13 个机种 + 1 个已修复待用户实机确认；2026-12-18 核对 `webplayer-systems.json` 共 31 个机种，已完成 17 个）：
  - 主机：SNES（`snes`）/ Sega Master System（`segaMS`）/ Sega Game Gear（`segaGG`）/ Virtual Boy（`vb`）/ Atari Jaguar（`jaguar`）/ ColecoVision（`coleco`）/ Nintendo 3DS（`3ds`）
  - Commodore 家用电脑：C64（`c64`）/ C128（`c128`）/ Amiga（`amiga`）/ PET（`pet`）/ Plus/4（`plus4`）/ VIC-20（`vic20`）
  - 🟡 PlayStation Portable（`psp`）：多线程 / 跨源隔离修复已完成并通过无头 Edge 验证，待用户实机确认。
  - 测试 ROM 已就位（2026-12-18，已导入并实机验证）：Virtual Boy 平台 `294`（`Z:\emu\out\Virtual Boy` 现有 40 个 `.vb`，`beetle_vb`）；Jaguar 平台 `295`（`Z:\emu\out\Jaguar\padtest.j64`，Apache-2.0，`virtualjaguar` + 附加选项 `{"virtualjaguar_bios":"enabled"}`）；ColecoVision 平台 `296`（`Z:\emu\out\ColecoVision` 9 个 homebrew `.rom`，`gearcoleco`）。
  - 另：NDS 已完成，但 DSi 机型需自备 `dsi_*` BIOS 后再验证；PS2 / PCE-CD 等未列入当前 31 个机种目录。
- 核心选项（coreOptions）覆盖：31 个机种中 28 个已配置（顶层 17 个 `coreOptionPresets` + 各机种 `settings.coreOptions`，多核心按 `cores` 过滤、按 `group` 分组），详见通用能力 §10；`atari2600` 无可加、`3ds` 无核心可核对。

> 注（2026-12-19）：上文「31 个机种」为 2026-12-18 时的历史快照。当日按 EmulatorJS 运行时核心补充新增 `ngp` / `pce` / `pcfx` / `ws` / `dos` 5 个机种后，目录共 **36 个机种**（33 个带 `coreOptions`：新增 4 个机种为内联核心选项，`dos` 的 dosbox_pure 无公开选项未配置）；其中 `pce` 合并 PC Engine HuCard 与 PC/CD-ROM²（`pce` / `pcfx` 等不再属于「未列入」机种，PS2 仍未列入）。

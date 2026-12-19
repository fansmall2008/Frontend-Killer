# Frontend-Killer 2.0 游戏模式 Core / BIOS 资源清单（按机种整理）

> 数据源：`src/main/resources/data/webplayer-systems.json`（EmulatorJS 4.2.3，官方系统文档快照 2026-12-15；其中 ngp、pce、pcfx、ws、dos 5 个机种为 2026-12-19 按 EJS 4.2.3 运行时 getCores()、核心包 core.json 与核心源码补充，官方系统文档无对应页面）
> 核对日期：2026-12-19（同时核对了 EmulatorJS stable CDN 核心文件与本机 `data/webplayer/cores`、`data/bios` 目录）
> 规模：36 个机种；42 个候选核心（41 个可获取，1 个缺失）；20 个机种有 BIOS 表，共 73 条 / 68 个唯一规范文件名；16 个机种无 BIOS 表。
> 声明：本软件不随包分发任何核心或 BIOS 文件，均由玩家自备；本文只整理规范文件名、MD5、需求级别与存放位置。

## 一、存放与命名规范

- **核心（Core）**：平铺存放在 `data/webplayer/cores/`，按 EmulatorJS 规范命名：`{core}[-thread][-legacy]-wasm.data`。
  - 常规核心最简只需 1 个 `{core}-wasm.data`；无 WebGL2 的旧浏览器会回退寻找 `{core}-legacy-wasm.data`（建议一并准备以防万一）。
  - 多线程核心 `ppsspp` 只提供 `ppsspp-thread-wasm.data`，并且必须配套 `ppsspp-assets.zip`；`dosbox_pure` 只提供 `dosbox_pure-thread-wasm.data`（及 `-thread-legacy`）；两者均需 HTTPS 或 localhost 以启用 SharedArrayBuffer。
  - `isInstalled(core)` 只要发现该核心任一合法变体文件即判定已安装；`reports/{core}.json` 为可选构建报告，不必要。
- **BIOS**：按机种分目录存放在 `data/bios/{systemKey}/{规范文件名}`（如 `data/bios/psx/scph5501.bin`）；旧版扁平放 `data/bios/` 根目录也能识别。
  - 导入识别顺序：MD5 → 规范文件名/别名 → 归一化命名 → 正则提取；MD5 仅用于校验提示（不一致仍会以规范名导入并提示未验证，不拦截）。
  - 可通过系统设置/平台设置/游戏设置中的「导入 BIOS」上传 ZIP/多文件，或手动放置到上述目录后在界面勾选。
- **需求级别**：`required` = 必需（缺失会拦截启动）；`conditional` = 条件必需（特定功能/区域）；`optional` = 可选；`unspecified` = 官方未标注（不拦截）；部分机种另由 `biosGroups` 分组约束（见各机种明细）。

## 二、缺失与待补清单

### 2.1 本机数据目录实际核对

- `data/webplayer/cores/`：目录不存在（0 个核心文件） → 全部 41 个可用核心的文件 + `ppsspp-assets.zip` 均未安装。
- `data/bios/`：目录存在但为空（0 个文件） → 全部 20 个有 BIOS 机种的 73 条 BIOS 均未安装。
- 结论：如果要在本机开发/测试游戏模式，需要按下方清单补齐核心与 BIOS；如果只是部署到飞牛/其他环境，则把对应文件导入那边的 data 卷即可。

### 2.2 目录/定义缺口（需要你提供文件或确认）

1. **3DS 的 `azahar` 核心缺失（阻断：该机种当前实际不可玩）**
   - 后端种子列了 `azahar`，但 EmulatorJS 4.2.3 运行时 `getCores()` 没有 `3ds`/`azahar` 映射；官方 CDN `stable` / `latest` / `nightly` 的 `cores/azahar-wasm.data` 全部 404（已实测）。
   - 即使本地放入 `azahar-wasm.data`，运行时也会按 `3ds-wasm.data` 查找，仍无法加载；需要你补一份适配 EJS 4.2.3 的 azahar 核心文件 **并** 修改 `emulator.js` 注册 `"3ds": ["azahar"]`，或者 2.0 暂时把 3DS 标注为不可用/隐藏。
2. **3DO 缺少 3 个 Kanji 字体 ROM（可选，官方文档属 FONT ROM，仅部分日文游戏需要）**：种子只收录了 10 个主 BIOS，没有以下文件；如你手上有，请放入 `data/bios/3do/`，我再补种子条目与可选注入逻辑。
   - `panafz1-kanji.bin` — Panasonic FZ-1 Kanji ROM — MD5 `b8dc97f778a6245c58e064b0312e8281`
   - `panafz10ja-anvil-kanji.bin` — Panasonic FZ-10JA Kanji ROM — MD5 `428577250f43edc902ea239c50d2240d`
   - `panafz1j-kanji.bin` — Panasonic FZ-1J Kanji ROM — MD5 `c23fb5d5e6bb1c240d02cf968972be37`
3. **NDS DSi 的 5 个 BIOS 缺 MD5（不影响按文件名导入）**：`dsi_bios7.bin`、`dsi_bios9.bin`、`dsi_firmware.bin`、`dsi_nand.bin`、`dsi_sd_card.bin` 种子未收录 MD5（官方文档未给）。如你提供这 5 个文件，我可以算出 MD5 补进种子。
4. **Sega Master System 的 `smsplus` 核心 BIOS 文件名不一致（可选，默认不阻断）**：默认核心 `smsplus` 查找的规范名是 `bios.sms`，而种子只有 `bios_E.sms` / `bios_U.sms` / `bios_J.sms`（`genesis_plus_gx` / `picodrive` 的命名），且 `smsplus_sms_bios` 选项默认 `disabled`（缺失时走内置 HLE）。若你想用 `smsplus` 的官方 BIOS 开机画面，需要提供一份 `bios.sms`，我补种子的别名/分组。
5. **Amiga 的 `kick40060.CD32` 同名两个不同 MD5 条目（需确认保留哪个版本）**：
   - `5f8924d013dd57a89cf349f4cdedc6b1` — CD32 Kickstart v3.1 rev 40.060
   - `f2f241bf094168cfb9e7805dc2856433` — CD32 KS + extended v3.1 rev 40.060（Kickstart 与扩展 ROM 合并版）
   - 同一规范文件名在 `data/bios/amiga/` 只能存一份；若你同时有 `kick40060.CD32` 合并版和 `kick40060.CD32.ext`，可直接提供，我按需整理条目。
6. **新增 5 机种（2026-12-19 接入）的文档缺口与缺失 BIOS**：
   - `ngp`、`pce`、`pcfx`、`ws`、`dos` 在 EmulatorJS 官方系统文档（emulatorjs.org/docs/systems 与 GitHub content/1.docs/8.systems）均无页面，种子条目依据 EJS 4.2.3 运行时 getCores()、对应核心包 core.json 与核心源码整理（见种子 notes 第 20 条），故未配置 docFile（设置页不显示官方文档链接）。
   - `pce` 的 6 张系统卡中，`syscard2.pce` 与 `syscard2u.pce` 的标准 MD5 版本本机未找到（PEGASUS 的 syscard2.pce 带 512 字节头且去头后内容 MD5 为 `3a456f0eccff039eb5ff045f56ec1c3b`，不是标准版，未采用），已列入 BIOS 导入包 MANIFEST 缺失区，需要时按下方 MD5 自行补；`syscard3.pce` 为条件必需（仅 CD 游戏需要，HuCard 无需 BIOS，不拦截 HuCard 启动），其余 5 张为可选。
   - `pcfx.rom` 为全部 PC-FX 游戏必需（缺失拦截启动）；`ngp` / `ws` / `dos` 核心不需要 BIOS。
   - 完整版 `mame` 核心在 EJS 4.2.3 运行时与官方 CDN 均未提供（实测 404）；运行时仅提供 `mame2003` 与 `mame2003_plus`（已收录，arcade 与 mame 机种均可用）。

### 2.3 需要补的核心文件（41 个可用核心，共 42 个文件）

- **常规核心（39 个）**：每个准备 `{core}-wasm.data`；旧浏览器可再补 `{core}-legacy-wasm.data`（可选）。
  - `a5200`、`beetle_vb`、`desmume`、`desmume2015`、`fbalpha2012_cps1`、`fbalpha2012_cps2`、`fbneo`、`fceumm`、`gambatte`、`gearcoleco`、`genesis_plus_gx`、`handy`、`mame2003`、`mame2003_plus`、`mednafen_ngp`、`mednafen_pce`、`mednafen_pcfx`、`mednafen_psx_hw`、`mednafen_wswan`、`melonds`、`mgba`、`mupen64plus_next`、`nestopia`、`opera`、`parallel_n64`、`pcsx_rearmed`、`picodrive`、`prosystem`、`puae`、`smsplus`、`snes9x`、`stella2014`、`vice_x128`、`vice_x64sc`、`vice_xpet`、`vice_xplus4`、`vice_xvic`、`virtualjaguar`、`yabause`
- **多线程核心**：`ppsspp-thread-wasm.data` + `ppsspp-assets.zip`（2 个文件）；`dosbox_pure-thread-wasm.data`（1 个文件；可选再补 `dosbox_pure-thread-legacy-wasm.data`）。
- **缺失核心**：`azahar-wasm.data`（EJS 4.2.3 无，见 2.2 第 1 条）。
- 以上核心文件在 EmulatorJS 官方 CDN `https://cdn.emulatorjs.org/stable/data/cores/` 均可获取（除 azahar 外全部实测 200/206）；也可直接从 EmulatorJS 4.2.3 发行包解压。

### 2.4 会拦截启动的 BIOS（优先补这 7 个机种）

| 机种 | 缺失时行为 | 需要准备（满足任一/全部即可） |
|---|---|---|
| `3do` | 阻断（main 组 `one` 必选） | 10 个主机型号 BIOS 任选 1 个（默认推荐 `panafz1.bin`，或与游戏区域匹配的版本） |
| `lynx` | 阻断（`lynxboot.img` 必需） | `lynxboot.img` |
| `coleco` | 阻断（`colecovision.rom` 必需） | `colecovision.rom` |
| `nds` | 阻断（仅 melonDS 核心；desmume 系列不校验 BIOS） | NDS 机型：`bios7.bin` + `bios9.bin` + `firmware.bin`；或 DSi 机型：`dsi_bios7.bin` + `dsi_bios9.bin` + `dsi_firmware.bin` + `dsi_nand.bin`（`dsi_sd_card.bin` 可选） |
| `pcfx` | 阻断（`pcfx.rom` 必需） | `pcfx.rom`（1 MB，PC-FX 全部游戏必需） |
| `psx` | 阻断（main 组 `one` 必选） | 7 个中任选 1 个（默认推荐 `scph5501.bin`；日版 `scph5500.bin`，欧版 `scph5502.bin`；也支持汉化/自备 `.bin` 以 `scph5501.bin` 规范名注入） |
| `segaCD` | 阻断（region 组 `multi` 必选至少 1 个） | `bios_CD_U.bin` / `bios_CD_E.bin` / `bios_CD_J.bin` 按游戏区域至少准备 1 个（可同时准备多个） |

其余 BIOS 均可选/未标注，不补也能进游戏（不拦截）；但补全可获得开机动画、兼容特定附加功能。

> `pce` 的 `syscard3.pce` 标为 `conditional`（仅 CD 游戏需要，HuCard 游戏无需 BIOS），不拦截 HuCard 启动；未安装任何 PCE 系统卡时启动会得到 `NO_BIOS_INSTALLED` 提醒但不阻断；若只玩 CD 游戏建议至少安装 `syscard3.pce`（默认 System Card 3，对应核心选项 `pce_cdbios` 默认值）。

## 三、36 机种总览

| # | key | 机种 | 可用核心（★默认） | BIOS 概况 | 启动强制要求 BIOS |
|---|---|---|---|---|---|
| 1 | `3do` | 3DO | `opera`★ | 启动 BIOS（主机型号）·多选一 | 是（分组约束） |
| 2 | `arcade` | 街机（Arcade / MAME） | `fbneo`★、`fbalpha2012_cps1`、`fbalpha2012_cps2`、`mame2003_plus`、`mame2003` | 无 BIOS 表 | 否 |
| 3 | `atari2600` | Atari 2600 | `stella2014`★ | 无 BIOS 表 | 否 |
| 4 | `atari5200` | Atari 5200 | `a5200`★ | 无 BIOS 表 | 否 |
| 5 | `atari7800` | Atari 7800 | `prosystem`★ | 1 项（可选） | 否 |
| 6 | `jaguar` | Atari Jaguar | `virtualjaguar`★ | 无 BIOS 表 | 否 |
| 7 | `lynx` | Atari Lynx | `handy`★ | 1 项（必需） | 是 |
| 8 | `coleco` | ColecoVision | `gearcoleco`★ | 1 项（必需） | 是 |
| 9 | `c128` | Commodore 128 | `vice_x128`★ | 5 项（未标注） | 否 |
| 10 | `c64` | Commodore 64 | `vice_x64sc`★ | 4 项（未标注） | 否 |
| 11 | `amiga` | Commodore Amiga | `puae`★ | 13 项（未标注） | 否 |
| 12 | `pet` | Commodore PET | `vice_xpet`★ | 无 BIOS 表 | 否 |
| 13 | `plus4` | Commodore Plus/4 | `vice_xplus4`★ | 无 BIOS 表 | 否 |
| 14 | `vic20` | Commodore VIC-20 | `vice_xvic`★ | 无 BIOS 表 | 否 |
| 15 | `mame` | MAME（仅作核心分组，不直接绑定平台） | `mame2003_plus`★、`mame2003` | 无 BIOS 表 | 否 |
| 16 | `nes` | NES / Famicom | `fceumm`★、`nestopia` | 2 项（条件必需） | 否 |
| 17 | `3ds` | Nintendo 3DS | `azahar`★（缺失） | 无 BIOS 表 | 否 |
| 18 | `n64` | Nintendo 64 | `mupen64plus_next`★、`parallel_n64` | 无 BIOS 表 | 否 |
| 19 | `nds` | Nintendo DS | `melonds`★、`desmume`、`desmume2015` | 机型档案（Nintendo DS（NDS） / Nintendo DSi（DSi）） | 是（分组约束） |
| 20 | `gb` | Nintendo GameBoy | `gambatte`★ | 启动 BIOS（GB / GBC）·多选一 | 否 |
| 21 | `gba` | Nintendo Game Boy Advance | `mgba`★ | 启动 BIOS（GBA）·多选一 | 否 |
| 22 | `psx` | PlayStation | `mednafen_psx_hw`、`pcsx_rearmed`★ | 启动 BIOS（主机型号）·多选一 | 是（分组约束） |
| 23 | `psp` | PlayStation Portable（PSP） | `ppsspp`★ | 无 BIOS 表 | 否 |
| 24 | `sega32x` | Sega 32X | `picodrive`★ | 无 BIOS 表 | 否 |
| 25 | `segaCD` | Sega CD | `genesis_plus_gx`★、`picodrive` | MD-CD 区域 BIOS·可多选 | 是（分组约束） |
| 26 | `segaGG` | Sega Game Gear | `genesis_plus_gx`★ | 1 项（可选） | 否 |
| 27 | `segaMS` | Sega Master System | `smsplus`★、`genesis_plus_gx`、`picodrive` | 3 项（未标注） | 否 |
| 28 | `segaMD` | Sega Mega Drive | `genesis_plus_gx`★、`picodrive` | 1 项（未标注） | 否 |
| 29 | `segaSaturn` | Sega Saturn | `yabause`★ | 1 项（未标注） | 否 |
| 30 | `snes` | SNES | `snes9x`★ | 2 项（可选） | 否 |
| 31 | `vb` | Virtual Boy | `beetle_vb`★ | 无 BIOS 表 | 否 |
| 32 | `ngp` | Neo Geo Pocket / Neo Geo Pocket Color | `mednafen_ngp`★ | 无 BIOS 表 | 否 |
| 33 | `pce` | PC Engine / TurboGrafx-16（含 PC Engine CD） | `mednafen_pce`★ | 6 项（1 条件必需 + 5 可选；仅 CD 游戏需要） | 否（不拦截；未装任何系统卡时提醒） |
| 34 | `pcfx` | PC-FX | `mednafen_pcfx`★ | 1 项（必需） | 是 |
| 35 | `ws` | WonderSwan / WonderSwan Color | `mednafen_wswan`★ | 无 BIOS 表 | 否 |
| 36 | `dos` | DOS | `dosbox_pure`★（多线程） | 无 BIOS 表 | 否 |

## 四、按机种明细

### 1. 3DO (`3do`)

- **可用核心**：
  - `opera`（★ 默认）→ `opera-wasm.data`（可选再补 `opera-legacy-wasm.data`）
- **BIOS 生效规则**：
  - 分组 `main`（多选一（任一满足），必选，默认 `panafz1.bin`，允许自定义（.bin、.rom））：3DO 各型号 BIOS 互为替代，只需选择一个作为启动 BIOS；请选择与主机型号/游戏区域对应的版本，或者上传一份自备的 .bin 文件。
- **BIOS 清单**：

  | 规范文件名 | 说明 | 需求 | MD5 | 备注 |
  |---|---|---|---|---|
  | `panafz1.bin` | Panasonic FZ-1 | 未标注 | `f47264dd47fe30f73ab3c010015c155b` |  |
  | `panafz10.bin` | Panasonic FZ-10 | 未标注 | `51f2f43ae2f3508a14d9f56597e2d3ce` |  |
  | `panafz10-norsa.bin` | Panasonic FZ-10 [RSA Patch] | 未标注 | `1477bda80dc33731a65468c1f5bcbee9` |  |
  | `panafz10e-anvil.bin` | Panasonic FZ-10-E [Anvil] | 未标注 | `a48e6746bd7edec0f40cff078f0bb19f` |  |
  | `panafz10e-anvil-norsa.bin` | Panasonic FZ-10-E [Anvil RSA Patch] | 未标注 | `cf11bbb5a16d7af9875cca9de9a15e09` |  |
  | `panafz1j.bin` | Panasonic FZ-1J | 未标注 | `a496cfdded3da562759be3561317b605` |  |
  | `panafz1j-norsa.bin` | Panasonic FZ-1J [RSA Patch] | 未标注 | `f6c71de7470d16abe4f71b1444883dc8` |  |
  | `goldstar.bin` | Goldstar GDO-101M | 未标注 | `8639fd5e549bd6238cfee79e3e749114` |  |
  | `sanyotry.bin` | Sanyo IMP-21J TRY | 未标注 | `35fa1a1ebaaeea286dc5cd15487c13ea` |  |
  | `3do_arcade_saot.bin` | Shootout At Old Tucson | 未标注 | `8970fc987ab89a7f64da9f8a8c4333ff` | 街机游戏 Shootout At Old Tucson 专用 BIOS；运行普通 3DO 游戏请选择主机型号 BIOS |


### 2. 街机（Arcade / MAME） (`arcade`)

- **可用核心**：
  - `fbneo`（★ 默认）→ `fbneo-wasm.data`（可选再补 `fbneo-legacy-wasm.data`）
  - `fbalpha2012_cps1`（备选）→ `fbalpha2012_cps1-wasm.data`（可选再补 `fbalpha2012_cps1-legacy-wasm.data`）
  - `fbalpha2012_cps2`（备选）→ `fbalpha2012_cps2-wasm.data`（可选再补 `fbalpha2012_cps2-legacy-wasm.data`）
  - `mame2003_plus`（备选）→ `mame2003_plus-wasm.data`（可选再补 `mame2003_plus-legacy-wasm.data`）
  - `mame2003`（备选）→ `mame2003-wasm.data`（可选再补 `mame2003-legacy-wasm.data`）
- **BIOS**：无 BIOS 表（无需准备 BIOS）。

### 3. Atari 2600 (`atari2600`)

- **可用核心**：
  - `stella2014`（★ 默认）→ `stella2014-wasm.data`（可选再补 `stella2014-legacy-wasm.data`）
- **BIOS**：无 BIOS 表（无需准备 BIOS）。

### 4. Atari 5200 (`atari5200`)

- **可用核心**：
  - `a5200`（★ 默认）→ `a5200-wasm.data`（可选再补 `a5200-legacy-wasm.data`）
- **BIOS**：无 BIOS 表（无需准备 BIOS）。

### 5. Atari 7800 (`atari7800`)

- **可用核心**：
  - `prosystem`（★ 默认）→ `prosystem-wasm.data`（可选再补 `prosystem-legacy-wasm.data`）
- **BIOS 清单**：

  | 规范文件名 | 说明 | 需求 | MD5 | 备注 |
  |---|---|---|---|---|
  | `7800 BIOS (U).rom` | 7800 BIOS - Optional | 可选 | `0763f1ffb006ddbe32e52d497ee848ae` |  |


### 6. Atari Jaguar (`jaguar`)

- **可用核心**：
  - `virtualjaguar`（★ 默认）→ `virtualjaguar-wasm.data`（可选再补 `virtualjaguar-legacy-wasm.data`）
- **BIOS**：无 BIOS 表（无需准备 BIOS）。

### 7. Atari Lynx (`lynx`)

- **可用核心**：
  - `handy`（★ 默认）→ `handy-wasm.data`（可选再补 `handy-legacy-wasm.data`）
- **BIOS 清单**：

  | 规范文件名 | 说明 | 需求 | MD5 | 备注 |
  |---|---|---|---|---|
  | `lynxboot.img` | Lynx Boot Image - Required | 必需 | `fcd403db69f54290b51035d82f835e7b` |  |


### 8. ColecoVision (`coleco`)

- **可用核心**：
  - `gearcoleco`（★ 默认）→ `gearcoleco-wasm.data`（可选再补 `gearcoleco-legacy-wasm.data`）
- **BIOS 清单**：

  | 规范文件名 | 说明 | 需求 | MD5 | 备注 |
  |---|---|---|---|---|
  | `colecovision.rom` | ColecoVision BIOS - Required | 必需 | `2c66f5911e5b42b8ebe113403548eee7` |  |


### 9. Commodore 128 (`c128`)

- **可用核心**：
  - `vice_x128`（★ 默认）→ `vice_x128-wasm.data`（可选再补 `vice_x128-legacy-wasm.data`）
- **BIOS 清单**：

  | 规范文件名 | 说明 | 需求 | MD5 | 备注 |
  |---|---|---|---|---|
  | `JiffyDOS_C128.bin` | JiffyDOS C128 Kernal | 未标注 | `cbbd1bbcb5e4fd8046b6030ab71fc021` |  |
  | `JiffyDOS_C64.bin` | JiffyDOS C64 Kernal | 未标注 | `be09394f0576cf81fa8bacf634daf9a2` |  |
  | `JiffyDOS_1541-II.bin` | JiffyDOS 1541 drive BIOS | 未标注 | `1b1e985ea5325a1f46eb7fd9681707bf` |  |
  | `JiffyDOS_1571_repl310654.bin` | JiffyDOS 1571 drive BIOS | 未标注 | `41c6cc528e9515ffd0ed9b180f8467c0` |  |
  | `JiffyDOS_1581.bin` | JiffyDOS 1581 drive BIOS | 未标注 | `20b6885c6dc2d42c38754a365b043d71` |  |


### 10. Commodore 64 (`c64`)

- **可用核心**：
  - `vice_x64sc`（★ 默认）→ `vice_x64sc-wasm.data`（可选再补 `vice_x64sc-legacy-wasm.data`） — newer more cycle accurate core
- **BIOS 清单**：

  | 规范文件名 | 说明 | 需求 | MD5 | 备注 |
  |---|---|---|---|---|
  | `JiffyDOS_C64.bin` | JiffyDOS C64 Kernal | 未标注 | `be09394f0576cf81fa8bacf634daf9a2` |  |
  | `JiffyDOS_1541-II.bin` | JiffyDOS 1541 drive BIOS | 未标注 | `1b1e985ea5325a1f46eb7fd9681707bf` |  |
  | `JiffyDOS_1571_repl310654.bin` | JiffyDOS 1571 drive BIOS | 未标注 | `41c6cc528e9515ffd0ed9b180f8467c0` |  |
  | `JiffyDOS_1581.bin` | JiffyDOS 1581 drive BIOS | 未标注 | `20b6885c6dc2d42c38754a365b043d71` |  |


### 11. Commodore Amiga (`amiga`)

- **可用核心**：
  - `puae`（★ 默认）→ `puae-wasm.data`（可选再补 `puae-legacy-wasm.data`）
- **BIOS 清单**：

  | 规范文件名 | 说明 | 需求 | MD5 | 备注 |
  |---|---|---|---|---|
  | `kick33180.A500` | Kickstart v1.2 rev 33.180 | 未标注 | `85ad74194e87c08904327de1a9443b7a` | 别名 `amiga-os-120.rom` |
  | `kick34005.A500` | Kickstart v1.3 rev 34.005 | 未标注 | `82a21c1890cae844b3df741f2762d48d` | 别名 `amiga-os-130.rom` |
  | `kick37175.A500` | Kickstart v2.04 rev 37.175 | 未标注 | `dc10d7bdd1b6f450773dfb558477c230` | 别名 `amiga-os-204.rom` |
  | `kick37350.A600` | Kickstart v2.05 rev 37.350 | 未标注 | `465646c9b6729f77eea5314d1f057951` | 别名 `amiga-os-205-a600.rom` |
  | `kick40063.A600` | Kickstart v3.1 rev 40.063 | 未标注 | `e40a5dfb3d017ba8779faba30cbd1c8e` | 别名 `amiga-os-310-a600.rom` |
  | `kick39106.A1200` | Kickstart v3.0 rev 39.106 | 未标注 | `b7cc148386aa631136f510cd29e42fc3` | 别名 `amiga-os-300-a1200.rom` |
  | `kick40068.A1200` | Kickstart v3.1 rev 40.068 | 未标注 | `646773759326fbac3b2311fd8c8793ee` | 别名 `amiga-os-310-a1200.rom` |
  | `kick39106.A4000` | Kickstart v3.0 rev 39.106 | 未标注 | `9b8bdd5a3fd32c2a5a6f5b1aefc799a5` | 别名 `amiga-os-300-a4000.rom` |
  | `kick40068.A4000` | Kickstart v3.1 rev 40.068 | 未标注 | `9bdedde6a4f33555b4a270c8ca53297d` | 别名 `amiga-os-310-a4000.rom` |
  | `kick34005.CDTV` | CDTV extended ROM v1.00 | 未标注 | `89da1838a24460e4b93f4f0c5d92d48d` | 别名 `amiga-os-130-cdtv-ext.rom` |
  | `kick40060.CD32` | CD32 Kickstart v3.1 rev 40.060 | 未标注 | `5f8924d013dd57a89cf349f4cdedc6b1` | 别名 `amiga-os-310-cd32.rom` |
  | `kick40060.CD32.ext` | CD32 extended ROM rev 40.060 | 未标注 | `bb72565701b1b6faece07d68ea5da639` | 别名 `amiga-os-310-cd32-ext.rom` |
  | `kick40060.CD32` | CD32 KS + extended v3.1 rev 40.060 | 未标注 | `f2f241bf094168cfb9e7805dc2856433` |  |


### 12. Commodore PET (`pet`)

- **可用核心**：
  - `vice_xpet`（★ 默认）→ `vice_xpet-wasm.data`（可选再补 `vice_xpet-legacy-wasm.data`）
- **BIOS**：无 BIOS 表（无需准备 BIOS）。

### 13. Commodore Plus/4 (`plus4`)

- **可用核心**：
  - `vice_xplus4`（★ 默认）→ `vice_xplus4-wasm.data`（可选再补 `vice_xplus4-legacy-wasm.data`）
- **BIOS**：无 BIOS 表（无需准备 BIOS）。

### 14. Commodore VIC-20 (`vic20`)

- **可用核心**：
  - `vice_xvic`（★ 默认）→ `vice_xvic-wasm.data`（可选再补 `vice_xvic-legacy-wasm.data`）
- **BIOS**：无 BIOS 表（无需准备 BIOS）。

### 15. MAME（仅作核心分组，不直接绑定平台） (`mame`)

- **可用核心**：
  - `mame2003_plus`（★ 默认）→ `mame2003_plus-wasm.data`（可选再补 `mame2003_plus-legacy-wasm.data`）
  - `mame2003`（备选）→ `mame2003-wasm.data`（可选再补 `mame2003-legacy-wasm.data`）
- **BIOS**：无 BIOS 表（无需准备 BIOS）。

### 16. NES / Famicom (`nes`)

- **可用核心**：
  - `fceumm`（★ 默认）→ `fceumm-wasm.data`（可选再补 `fceumm-legacy-wasm.data`）
  - `nestopia`（备选）→ `nestopia-wasm.data`（可选再补 `nestopia-legacy-wasm.data`）
- **BIOS 清单**：

  | 规范文件名 | 说明 | 需求 | MD5 | 备注 |
  |---|---|---|---|---|
  | `disksys.rom` | Family Computer Disk System BIOS - Required for Famicom Disk System emulation | 条件必需 | `ca30b50f880eb660a320674ed365ef7a` | Required for Famicom Disk System emulation |
  | `gamegenie.nes` | Game Genie add-on cartridge - Required for Game Genei Add-on emulation (Only supported on the fceumm core) | 条件必需 | `7f98d77d7a094ad7d069b74bd553ec98` | Required for Game Genie add-on emulation (Only supported on the fceumm core)；仅核心 `fceumm` |


### 17. Nintendo 3DS (`3ds`)

- **可用核心**：
  - `azahar`（★ 默认）→ `azahar-wasm.data`（缺失：EJS 4.2.3 运行时与官方 CDN 均无）
- **BIOS**：无 BIOS 表（无需准备 BIOS）。

### 18. Nintendo 64 (`n64`)

- **可用核心**：
  - `mupen64plus_next`（★ 默认）→ `mupen64plus_next-wasm.data`（可选再补 `mupen64plus_next-legacy-wasm.data`）
  - `parallel_n64`（备选）→ `parallel_n64-wasm.data`（可选再补 `parallel_n64-legacy-wasm.data`）
- **核心说明**：On iOS mobile, n64 will default to parallel_n64.
- **BIOS**：无 BIOS 表（无需准备 BIOS）。

### 19. Nintendo DS (`nds`)

- **可用核心**：
  - `melonds`（★ 默认）→ `melonds-wasm.data`（可选再补 `melonds-legacy-wasm.data`）
  - `desmume`（备选）→ `desmume-wasm.data`（可选再补 `desmume-legacy-wasm.data`）
  - `desmume2015`（备选）→ `desmume2015-wasm.data`（可选再补 `desmume2015-legacy-wasm.data`）
- **BIOS 生效规则**：
  - 机型档案组 `console`（必选=是，默认机型 `nds`）：选择机型后只使用该机型对应的 BIOS，并自动向 melonDS 核心传入 melonds_console_mode 选项（NDS 为 DS、DSi 为 DSi）；切换机型请重新确认下方勾选的 BIOS。desmume / desmume2015 核心不使用 BIOS，切换核心后本分组自动忽略。
    - **Nintendo DS（NDS）**（`nds`）：必选 `bios7.bin` + `bios9.bin` + `firmware.bin`；可选 无；核心选项 {"melonds_console_mode": "DS"}
    - **Nintendo DSi（DSi）**（`dsi`）：必选 `dsi_bios7.bin` + `dsi_bios9.bin` + `dsi_firmware.bin` + `dsi_nand.bin`；可选 `dsi_sd_card.bin`；核心选项 {"melonds_console_mode": "DSi"}
- **BIOS 清单**：

  | 规范文件名 | 说明 | 需求 | MD5 | 备注 |
  |---|---|---|---|---|
  | `bios7.bin` | NDS ARM7 BIOS - Required | 未标注 | `df692a80a5b1bc90728bc3dfc76cd948` | NDS 机型必选，由下方「机型（NDS / DSi）」分组约束 |
  | `bios9.bin` | NDS ARM9 BIOS - Required | 未标注 | `a392174eb3e572fed6447e956bde4b25` | NDS 机型必选，由下方「机型（NDS / DSi）」分组约束 |
  | `firmware.bin` | NDS Firmware - Required | 未标注 | `145eaef5bd3037cbc247c213bb3da1b3` | NDS 机型必选，由下方「机型（NDS / DSi）」分组约束 |
  | `dsi_bios7.bin` | DSi ARM7 BIOS - Optional | 可选 | 缺失（未收录） | DSi 机型必选（官方文档标 Optional，libretro melonDS 的 DSi 模式必需），由下方「机型（NDS / DSi）」分组约束 |
  | `dsi_bios9.bin` | DSi ARM9 BIOS - Optional | 可选 | 缺失（未收录） | DSi 机型必选（官方文档标 Optional，libretro melonDS 的 DSi 模式必需），由下方「机型（NDS / DSi）」分组约束 |
  | `dsi_firmware.bin` | DSi Firmware - Optional | 可选 | 缺失（未收录） | DSi 机型必选（官方文档标 Optional，libretro melonDS 的 DSi 模式必需），由下方「机型（NDS / DSi）」分组约束 |
  | `dsi_nand.bin` | DSi NAND - Optional | 可选 | 缺失（未收录） | DSi 机型必选（官方文档标 Optional，libretro melonDS 的 DSi 模式必需），由下方「机型（NDS / DSi）」分组约束 |
  | `dsi_sd_card.bin` | DSi SD Card - Optional | 可选 | 缺失（未收录） | DSi 机型可选，已安装时随 DSi 机型一并注入 |

- **BIOS 适用核心**：`melonds`

### 20. Nintendo GameBoy (`gb`)

- **可用核心**：
  - `gambatte`（★ 默认）→ `gambatte-wasm.data`（可选再补 `gambatte-legacy-wasm.data`）
- **BIOS 生效规则**：
  - 分组 `main`（多选一（任一满足），可选，默认 `gbc_bios.bin`）：GB/GBC BIOS 仅用于官方开机 bootloader（开机 logo 动画），属于可选项：选择「不使用」或未安装时 gambatte 以内置 HLE 启动，游戏照常运行。gambatte 按游戏机型读取对应文件名：GBC 游戏用 gbc_bios.bin，GB/DMG 游戏用 gb_bios.bin；本页只注入所选中的那一个文件。GBC 平台若只有 .gbc 游戏，选 gbc_bios.bin 即可（gb_bios.bin 仅 GB/DMG 游戏需要）。
- **BIOS 清单**：

  | 规范文件名 | 说明 | 需求 | MD5 | 备注 |
  |---|---|---|---|---|
  | `gb_bios.bin` | Game Boy BIOS - Optional | 可选 | `32fbbd84168d3482956eb3c5051637f5` | 仅 GB/DMG 游戏（.gb/.dmg）使用；GBC 平台仅有 .gbc 游戏时无需此文件 |
  | `gbc_bios.bin` | Game Boy Color BIOS - Optional | 可选 | `dbfce9db9deaa2567f6a84fde55f9680` | GBC 游戏使用（gambatte 默认开启 gambatte_gb_bootloader 时读取，用于官方开机动画；缺失时以内置 HLE 启动） |


### 21. Nintendo Game Boy Advance (`gba`)

- **可用核心**：
  - `mgba`（★ 默认）→ `mgba-wasm.data`（可选再补 `mgba-legacy-wasm.data`）
- **BIOS 生效规则**：
  - 分组 `main`（多选一（任一满足），可选，默认 `gba_bios.bin`）：GBA BIOS 为可选项：供 mgba 启动 GBA 游戏时加载（开机 logo 与部分兼容性）；选择「不使用」或未安装时 mgba 以 HLE 方式启动，游戏照常运行。mgba 的 gb/gbc/sgb BIOS 仅在用 mGBA 运行 GB/GBC/SGB 游戏时才读取，GBA 平台不需要。
- **BIOS 清单**：

  | 规范文件名 | 说明 | 需求 | MD5 | 备注 |
  |---|---|---|---|---|
  | `gba_bios.bin` | Game Boy Advance BIOS - Optional | 可选 | `a860e8c0b6d573d191e4ec7db1b1e4f6` | GBA 游戏启动时 mgba 读取（默认会自动加载；缺失时以 HLE 方式启动，游戏照常运行） |


### 22. PlayStation (`psx`)

- **可用核心**：
  - `mednafen_psx_hw`（备选）→ `mednafen_psx_hw-wasm.data`（可选再补 `mednafen_psx_hw-legacy-wasm.data`）
  - `pcsx_rearmed`（★ 默认）→ `pcsx_rearmed-wasm.data`（可选再补 `pcsx_rearmed-legacy-wasm.data`）
- **BIOS 生效规则**：
  - 分组 `main`（多选一（任一满足），必选，默认 `scph5501.bin`，允许自定义（.bin））：PS1 各型号 BIOS 互为替代，只需选择一个作为启动 BIOS：日版游戏选 scph5500.bin、美版选 scph5501.bin（默认）、欧版选 scph5502.bin；汉化专用或自备 BIOS 可直接点「上传 BIOS」上传 .bin 文件，未命中官方条目时保留原文件名出现在下拉框，启动时以 scph5501.bin 注入并由默认核心 pcsx_rearmed 加载。默认开启 PS 开机画面（附加选项 pcsx_rearmed_show_bios_bootlogo 默认 enabled，改为 disabled 可跳过）；mednafen_psx_hw 默认也显示开机动画（beetle_psx_hw_skip_bios 默认 disabled）。mednafen_psx_hw 核心按游戏区域查找对应区域文件名的 BIOS（日版 scph5500.bin / 美版 scph5501.bin / 欧版 scph5502.bin），且不识别 scph101 / scph7001 / scph1001。
- **BIOS 清单**：

  | 规范文件名 | 说明 | 需求 | MD5 | 备注 |
  |---|---|---|---|---|
  | `scph5500.bin` | PS1 JP BIOS - Required for JP games | 条件必需 | `8dd7d5296a650fac7319bce665a6a53c` | Required for JP games |
  | `scph5501.bin` | PS1 US BIOS - Required for US games | 条件必需 | `490f666e1afb15b7362b406ed1cea246` | Required for US games |
  | `scph5502.bin` | PS1 EU BIOS - Required for EU games | 条件必需 | `32736f17079d0b2b7024407c39bd3050` | Required for EU games |
  | `PSXONPSP660.bin` | Extracted from a PSP | 未标注 | `c53ca5908936d412331790f4426c6c33` |  |
  | `scph101.bin` | Version 4.4 03/24/00 A | 未标注 | `6e3735ff4c7dc899ee98981385f6f3d0` |  |
  | `scph7001.bin` | Version 4.1 12/16/97 A | 未标注 | `1e68c231d0896b7eadcad1d7d8e76129` |  |
  | `scph1001.bin` | Version 2.0 05/07/95 A | 未标注 | `924e392ed05558ffdb115408c263dccf` |  |


### 23. PlayStation Portable（PSP） (`psp`)

- **可用核心**：
  - `ppsspp`（★ 默认）→ `ppsspp-thread-wasm.data` + `ppsspp-assets.zip`（多线程核心）
- **BIOS**：无 BIOS 表（无需准备 BIOS）。

### 24. Sega 32X (`sega32x`)

- **可用核心**：
  - `picodrive`（★ 默认）→ `picodrive-wasm.data`（可选再补 `picodrive-legacy-wasm.data`）
- **核心说明**：PicoDrive 内置 32X BIOS 的 HLE 实现，无需安装 32X BIOS 文件即可运行 32X 游戏。
- **BIOS**：无 BIOS 表（无需准备 BIOS）。

### 25. Sega CD (`segaCD`)

- **可用核心**：
  - `genesis_plus_gx`（★ 默认）→ `genesis_plus_gx-wasm.data`（可选再补 `genesis_plus_gx-legacy-wasm.data`）
  - `picodrive`（备选）→ `picodrive-wasm.data`（可选再补 `picodrive-legacy-wasm.data`） — 已修复 EmulatorJS issue #579（本地 2025-06-14 构建）；支持 MD-CD 镜像（cue/bin、iso、chd、m3u 等），与 genesis_plus_gx 共用区域 BIOS 文件名
- **BIOS 生效规则**：
  - 分组 `region`（可多选（至少一个），必选）：按游戏区域选择/上传对应 BIOS（至少一个）：美版/世界版用 bios_CD_U.bin，欧版用 bios_CD_E.bin，日版用 bios_CD_J.bin。可同时勾选多个区域 BIOS：启动时会全部注入模拟器，核心按游戏区域自动加载对应文件；只玩单区域游戏时安装/勾选对应那一个即可。
- **BIOS 清单**：

  | 规范文件名 | 说明 | 需求 | MD5 | 备注 |
  |---|---|---|---|---|
  | `bios_CD_E.bin` | MegaCD EU BIOS - Required | 未标注 | `e66fa1dc5820d254611fdcdba0662372` | 欧版游戏必需（每个游戏只需对应区域的 1 个 BIOS；官方文档标 Required，由 biosGroups 的 multi 必选组约束至少安装一个） |
  | `bios_CD_U.bin` | SegaCD US BIOS - Required | 未标注 | `2efd74e3232ff260e371b99f84024f7f` | 美版/世界版游戏必需（每个游戏只需对应区域的 1 个 BIOS；官方文档标 Required，由 biosGroups 的 multi 必选组约束至少安装一个） |
  | `bios_CD_J.bin` | MegaCD JP BIOS - Required | 未标注 | `278a9397d192149e84e820ac621a8edd` | 日版游戏必需（每个游戏只需对应区域的 1 个 BIOS；官方文档标 Required，由 biosGroups 的 multi 必选组约束至少安装一个） |


### 26. Sega Game Gear (`segaGG`)

- **可用核心**：
  - `genesis_plus_gx`（★ 默认）→ `genesis_plus_gx-wasm.data`（可选再补 `genesis_plus_gx-legacy-wasm.data`）
- **BIOS 清单**：

  | 规范文件名 | 说明 | 需求 | MD5 | 备注 |
  |---|---|---|---|---|
  | `bios.gg` | GameGear BIOS (bootrom) - Optional | 可选 | `672e104c3be3a238301aceffc3b23fd6` |  |


### 27. Sega Master System (`segaMS`)

- **可用核心**：
  - `smsplus`（★ 默认）→ `smsplus-wasm.data`（可选再补 `smsplus-legacy-wasm.data`）
  - `genesis_plus_gx`（备选）→ `genesis_plus_gx-wasm.data`（可选再补 `genesis_plus_gx-legacy-wasm.data`）
  - `picodrive`（备选）→ `picodrive-wasm.data`（可选再补 `picodrive-legacy-wasm.data`） — 已修复 EmulatorJS issue #579（本地 2025-06-14 构建）
- **BIOS 清单**：

  | 规范文件名 | 说明 | 需求 | MD5 | 备注 |
  |---|---|---|---|---|
  | `bios_E.sms` | MasterSystem EU BIOS | 未标注 | `840481177270d5642a14ca71ee72844c` |  |
  | `bios_U.sms` | MasterSystem US BIOS | 未标注 | `840481177270d5642a14ca71ee72844c` |  |
  | `bios_J.sms` | MasterSystem JP BIOS | 未标注 | `24a519c53f67b00640d0048ef7089105` |  |


### 28. Sega Mega Drive (`segaMD`)

- **可用核心**：
  - `genesis_plus_gx`（★ 默认）→ `genesis_plus_gx-wasm.data`（可选再补 `genesis_plus_gx-legacy-wasm.data`）
  - `picodrive`（备选）→ `picodrive-wasm.data`（可选再补 `picodrive-legacy-wasm.data`） — 已修复 EmulatorJS issue #579（本地 2025-06-14 构建）；无 10MB ROM 上限且 >4MB 自动 SSF2 mapper，可运行 ★阿斯特堡的恶魔 等大容量 ROM（genesis_plus_gx 超过 10MB 时启动会自动切到本核心）
- **BIOS 清单**：

  | 规范文件名 | 说明 | 需求 | MD5 | 备注 |
  |---|---|---|---|---|
  | `bios_MD.bin` | MegaDrive TMSS startup ROM | 未标注 | `45e298905a08f9cfb38fd504cd6dbc84` |  |


### 29. Sega Saturn (`segaSaturn`)

- **可用核心**：
  - `yabause`（★ 默认）→ `yabause-wasm.data`（可选再补 `yabause-legacy-wasm.data`）
- **BIOS 清单**：

  | 规范文件名 | 说明 | 需求 | MD5 | 备注 |
  |---|---|---|---|---|
  | `saturn_bios.bin` | Saturn BIOS | 未标注 | `af5828fdff51384f99b3c4926be27762` |  |


### 30. SNES (`snes`)

- **可用核心**：
  - `snes9x`（★ 默认）→ `snes9x-wasm.data`（可选再补 `snes9x-legacy-wasm.data`）
- **BIOS 清单**：

  | 规范文件名 | 说明 | 需求 | MD5 | 备注 |
  |---|---|---|---|---|
  | `BS-X.bin` | BS-X - Sore wa Namae o Nusumareta Machi no Monogatari (Japan) (Rev 1) - Optional | 可选 | `fed4d8242cfbed61343d53d48432aced` |  |
  | `STBIOS.bin` | Sufami Turbo (Japan) - Optional | 可选 | `d3a44ba7d42a74d3ac58cb9c14c6a5ca` |  |


### 31. Virtual Boy (`vb`)

- **可用核心**：
  - `beetle_vb`（★ 默认）→ `beetle_vb-wasm.data`（可选再补 `beetle_vb-legacy-wasm.data`）
- **BIOS**：无 BIOS 表（无需准备 BIOS）。

### 32. Neo Geo Pocket / Neo Geo Pocket Color (`ngp`)

- **可用核心**：
  - `mednafen_ngp`（★ 默认）→ `mednafen_ngp-wasm.data`（可选再补 `mednafen_ngp-legacy-wasm.data`）
- **核心选项**：
  - `ngp_language`（english / japanese，默认 english，需重启）：游戏语言（仅部分游戏生效）。
- **刮削映射**：25（SNK Neo Geo Pocket）、82（SNK Neo Geo Pocket Color）；扩展名 ngp / ngc。
- **备注**：EmulatorJS 官方系统文档无该机种页面（2026-12-19 按运行时与核心源码补充）。
- **BIOS**：无 BIOS 表（无需准备 BIOS）。

### 33. PC Engine / TurboGrafx-16 (`pce`)

- **可用核心**：
  - `mednafen_pce`（★ 默认）→ `mednafen_pce-wasm.data`（可选再补 `mednafen_pce-legacy-wasm.data`）
- **合并说明**：`pce` 合并 PC Engine HuCard（.pce）与 CD-ROM² / PC Engine CD（.cue/.ccd/.iso/.img/.bin/.chd）为一个机种，同一核心 `mednafen_pce`；刮削映射 31（NEC TurboGrafx-16）、50（CoreGrafX）、105（PC Engine SuperGrafx）、114（NEC PC Engine-CD）。
- **核心选项**：
  - `pce_cdbios`（默认 System Card 3，需重启）：选择 CD 游戏使用的系统卡，取值 → 核心读取文件名：System Card 3 → `syscard3.pce`；System Card 2 → `syscard2.pce`；System Card 1 → `syscard1.pce`；System Card 3 US → `syscard3u.pce`；System Card 2 US → `syscard2u.pce`；Games Express → `gexpress.pce`。放入 Games Express 光盘时核心 DetectGECD() 会自动识别并切换。
  - `pce_arcadecard`（默认 enabled，需重启）：Arcade Card 扩展内存，为支持 ACD 增强的 Super CD-ROM² 游戏提供扩展内存；个别旧游戏兼容问题时关闭。
  - `pce_cdspeed`（1 / 2 / 4 / 8，默认 1）：CD 读取倍速。
- **BIOS 生效规则**：扁平 BIOS 表（无 biosGroups）：自动模式下已安装的系统卡会全部注入（多个文件以 ZIP bundle 写入核心根目录，核心按 `pce_cdbios` 选择对应文件名）；HuCard 游戏不使用 BIOS。`syscard3.pce` 为条件必需（仅 CD 游戏需要，不拦截 HuCard 启动），其余 5 张为可选；同名改版/汉化 BIOS 直接替换即可（软 MD5 不拦截）。
- **BIOS 清单**：

  | 规范文件名 | 说明 | 需求 | MD5 | 备注 |
  |---|---|---|---|---|
  | `syscard3.pce` | Super CD-ROM2 System Card V3.0 (Japan) - Required for CD games | 条件必需 | `38179df8f4ac870017db21ebcbf53114` | 仅 CD 游戏需要（HuCard 无需 BIOS）；核心选项 `pce_cdbios` 默认 System Card 3 对应此文件 |
  | `syscard2.pce` | CD-ROM System Card V2.0 (Japan) - Optional | 可选 | `3cdd6614a918616bfc41c862e889dd79` | 对应 `pce_cdbios` = System Card 2 |
  | `syscard1.pce` | CD-ROM System Card V1.0 (Japan) - Optional | 可选 | `2b7ccb3d86baa18f6402c176f3065082` | 对应 `pce_cdbios` = System Card 1 |
  | `syscard3u.pce` | TurboGrafx-CD System Card V3.0 (US) - Optional | 可选 | `0754f903b52e3b3342202bdafb13efa5` | 对应 `pce_cdbios` = System Card 3 US |
  | `syscard2u.pce` | TurboGrafx-CD System Card V2.0 (US) - Optional | 可选 | `94279f315e8b52904f65ab3108542afe` | 对应 `pce_cdbios` = System Card 2 US |
  | `gexpress.pce` | Games Express CD Card - Optional | 可选 | `6d2cb14fc3e1f65ceb135633d1694122` | Games Express 非授权游戏需要；核心 DetectGECD() 可自动识别 |

### 34. PC-FX (`pcfx`)

- **可用核心**：
  - `mednafen_pcfx`（★ 默认）→ `mednafen_pcfx-wasm.data`（可选再补 `mednafen_pcfx-legacy-wasm.data`）
- **核心选项**：
  - `pcfx_cdimagecache`（disabled / enabled，默认 disabled，需重启）：启动时整盘镜像载入内存，可减少读盘卡顿但延长启动时间。
- **刮削映射**：72（NEC PC-FX）；扩展名 cue / ccd / toc / chd。
- **备注**：EmulatorJS 官方系统文档无该机种页面（2026-12-19 按运行时与核心源码补充）；全部 PC-FX 游戏都需要 `pcfx.rom`。
- **BIOS 清单**：

  | 规范文件名 | 说明 | 需求 | MD5 | 备注 |
  |---|---|---|---|---|
  | `pcfx.rom` | PC-FX BIOS (v1.0) - Required | 必需 | `08e36edbea28a017f79f8d4f7ff9b6d7` | mednafen_pcfx 固定读取 pcfx.rom（1 MB）；缺失时启动被拦截 |

### 35. WonderSwan / WonderSwan Color (`ws`)

- **可用核心**：
  - `mednafen_wswan`（★ 默认）→ `mednafen_wswan-wasm.data`（可选再补 `mednafen_wswan-legacy-wasm.data`）
- **核心选项**：
  - `wswan_rotate_display`（manual / landscape / portrait，默认 manual）：屏幕方向；manual 通过控制器手动旋转（默认按键 SELECT），landscape 横屏不旋转，portrait 竖屏旋转 90 度。
- **刮削映射**：45（WonderSwan）、46（WonderSwan Color）、237（Pocket Challenge V2）；扩展名 ws / wsc / pc2。
- **备注**：EmulatorJS 官方系统文档无该机种页面（2026-12-19 按运行时与核心源码补充）。
- **BIOS**：无 BIOS 表（无需准备 BIOS）。

### 36. DOS (`dos`)

- **可用核心**：
  - `dosbox_pure`（★ 默认）→ `dosbox_pure-thread-wasm.data`（可选再补 `dosbox_pure-thread-legacy-wasm.data`；多线程核心，仅 `-thread` 变体）
- **运行说明**：`dosbox_pure` 的 core.json 声明 `requireThreads=true`、`supportsMouse=true`、`useKeyboard=true`，需要浏览器支持 SharedArrayBuffer；游戏模式播放页已启用 COOP/COEP 跨源隔离并开启 threads，满足条件。DOS 游戏 ZIP 解压后由播放页注入临时启动配置 `__fk_dos_autoexec.conf`（包内不含 `.conf` 时）：自动挑选主程序（`.exe` / `.com` / `.bat`，跳过安装/设置等辅助程序），以 `[autoexec]` 中的 `mount c /` 将虚拟文件系统根目录挂载为 C: 后进入游戏目录执行主程序，由 DOSBox Pure 加载该 conf 自动启动。包内自带 `.conf` 的游戏保持原样）。
- **刮削映射**：135（MS-Dos）。
- **备注**：EmulatorJS 官方系统文档无该机种页面（2026-12-19 按运行时与核心包补充）；未找到 dosbox_pure 公开选项源码，暂未内联核心选项。
- **BIOS**：无 BIOS 表（无需准备 BIOS）。

## 五、Core 去重总表（42 个）

| 核心 | 对应机种 | 建议本地文件 | CDN 核对（2026-12-19） | 核心选项预设 |
|---|---|---|---|---|
| `a5200` | `atari5200` | `a5200-wasm.data`（+ 可选 `a5200-legacy-wasm.data`） | 可用（4 变体齐全） | 无 |
| `azahar` | `3ds` | `azahar-wasm.data` | 缺失（stable/latest/nightly 均 404） | 无 |
| `beetle_vb` | `vb` | `beetle_vb-wasm.data`（+ 可选 `beetle_vb-legacy-wasm.data`） | 可用（4 变体齐全） | 无 |
| `desmume` | `nds` | `desmume-wasm.data`（+ 可选 `desmume-legacy-wasm.data`） | 可用（4 变体齐全） | 有 |
| `desmume2015` | `nds` | `desmume2015-wasm.data`（+ 可选 `desmume2015-legacy-wasm.data`） | 可用（4 变体齐全） | 有 |
| `dosbox_pure` | `dos` | `dosbox_pure-thread-wasm.data`（+ 可选 `dosbox_pure-thread-legacy-wasm.data`） | 可用（仅 `-thread` 变体：thread / thread-legacy） | 有（内联） |
| `fbalpha2012_cps1` | `arcade` | `fbalpha2012_cps1-wasm.data`（+ 可选 `fbalpha2012_cps1-legacy-wasm.data`） | 可用（4 变体齐全） | 有 |
| `fbalpha2012_cps2` | `arcade` | `fbalpha2012_cps2-wasm.data`（+ 可选 `fbalpha2012_cps2-legacy-wasm.data`） | 可用（4 变体齐全） | 有 |
| `fbneo` | `arcade` | `fbneo-wasm.data`（+ 可选 `fbneo-legacy-wasm.data`） | 可用（4 变体齐全） | 有 |
| `fceumm` | `nes` | `fceumm-wasm.data`（+ 可选 `fceumm-legacy-wasm.data`） | 可用（4 变体齐全） | 有 |
| `gambatte` | `gb` | `gambatte-wasm.data`（+ 可选 `gambatte-legacy-wasm.data`） | 可用（4 变体齐全） | 无 |
| `gearcoleco` | `coleco` | `gearcoleco-wasm.data`（+ 可选 `gearcoleco-legacy-wasm.data`） | 可用（4 变体齐全） | 无 |
| `genesis_plus_gx` | `segaCD`、`segaGG`、`segaMS`、`segaMD` | `genesis_plus_gx-wasm.data`（+ 可选 `genesis_plus_gx-legacy-wasm.data`） | 可用（4 变体齐全） | 有 |
| `handy` | `lynx` | `handy-wasm.data`（+ 可选 `handy-legacy-wasm.data`） | 可用（4 变体齐全） | 无 |
| `mame2003` | `arcade`、`mame` | `mame2003-wasm.data`（+ 可选 `mame2003-legacy-wasm.data`） | 可用（4 变体齐全） | 有 |
| `mame2003_plus` | `arcade`、`mame` | `mame2003_plus-wasm.data`（+ 可选 `mame2003_plus-legacy-wasm.data`） | 可用（4 变体齐全） | 有 |
| `mednafen_ngp` | `ngp` | `mednafen_ngp-wasm.data`（+ 可选 `mednafen_ngp-legacy-wasm.data`） | 可用（wasm / legacy 2 变体） | 有（内联） |
| `mednafen_pce` | `pce` | `mednafen_pce-wasm.data`（+ 可选 `mednafen_pce-legacy-wasm.data`） | 可用（wasm / legacy 2 变体） | 有（内联） |
| `mednafen_pcfx` | `pcfx` | `mednafen_pcfx-wasm.data`（+ 可选 `mednafen_pcfx-legacy-wasm.data`） | 可用（wasm / legacy 2 变体） | 有（内联） |
| `mednafen_psx_hw` | `psx` | `mednafen_psx_hw-wasm.data`（+ 可选 `mednafen_psx_hw-legacy-wasm.data`） | 可用（4 变体齐全） | 有 |
| `mednafen_wswan` | `ws` | `mednafen_wswan-wasm.data`（+ 可选 `mednafen_wswan-legacy-wasm.data`） | 可用（wasm / legacy 2 变体） | 有（内联） |
| `melonds` | `nds` | `melonds-wasm.data`（+ 可选 `melonds-legacy-wasm.data`） | 可用（4 变体齐全） | 有 |
| `mgba` | `gba` | `mgba-wasm.data`（+ 可选 `mgba-legacy-wasm.data`） | 可用（4 变体齐全） | 无 |
| `mupen64plus_next` | `n64` | `mupen64plus_next-wasm.data`（+ 可选 `mupen64plus_next-legacy-wasm.data`） | 可用（4 变体齐全） | 有 |
| `nestopia` | `nes` | `nestopia-wasm.data`（+ 可选 `nestopia-legacy-wasm.data`） | 可用（4 变体齐全） | 有 |
| `opera` | `3do` | `opera-wasm.data`（+ 可选 `opera-legacy-wasm.data`） | 可用（4 变体齐全） | 无 |
| `parallel_n64` | `n64` | `parallel_n64-wasm.data`（+ 可选 `parallel_n64-legacy-wasm.data`） | 可用（4 变体齐全） | 有 |
| `pcsx_rearmed` | `psx` | `pcsx_rearmed-wasm.data`（+ 可选 `pcsx_rearmed-legacy-wasm.data`） | 可用（4 变体齐全） | 有 |
| `picodrive` | `sega32x`、`segaCD`、`segaMS`、`segaMD` | `picodrive-wasm.data`（+ 可选 `picodrive-legacy-wasm.data`） | 可用（4 变体齐全） | 有 |
| `ppsspp` | `psp` | `ppsspp-thread-wasm.data`、`ppsspp-assets.zip` | 可用（仅 `-thread-wasm.data`） | 无 |
| `prosystem` | `atari7800` | `prosystem-wasm.data`（+ 可选 `prosystem-legacy-wasm.data`） | 可用（4 变体齐全） | 无 |
| `puae` | `amiga` | `puae-wasm.data`（+ 可选 `puae-legacy-wasm.data`） | 可用（4 变体齐全） | 无 |
| `smsplus` | `segaMS` | `smsplus-wasm.data`（+ 可选 `smsplus-legacy-wasm.data`） | 可用（4 变体齐全） | 有 |
| `snes9x` | `snes` | `snes9x-wasm.data`（+ 可选 `snes9x-legacy-wasm.data`） | 可用（4 变体齐全） | 无 |
| `stella2014` | `atari2600` | `stella2014-wasm.data`（+ 可选 `stella2014-legacy-wasm.data`） | 可用（4 变体齐全） | 无 |
| `vice_x128` | `c128` | `vice_x128-wasm.data`（+ 可选 `vice_x128-legacy-wasm.data`） | 可用（4 变体齐全） | 有 |
| `vice_x64sc` | `c64` | `vice_x64sc-wasm.data`（+ 可选 `vice_x64sc-legacy-wasm.data`） | 可用（4 变体齐全） | 有 |
| `vice_xpet` | `pet` | `vice_xpet-wasm.data`（+ 可选 `vice_xpet-legacy-wasm.data`） | 可用（4 变体齐全） | 有 |
| `vice_xplus4` | `plus4` | `vice_xplus4-wasm.data`（+ 可选 `vice_xplus4-legacy-wasm.data`） | 可用（4 变体齐全） | 有 |
| `vice_xvic` | `vic20` | `vice_xvic-wasm.data`（+ 可选 `vice_xvic-legacy-wasm.data`） | 可用（4 变体齐全） | 有 |
| `virtualjaguar` | `jaguar` | `virtualjaguar-wasm.data`（+ 可选 `virtualjaguar-legacy-wasm.data`） | 可用（4 变体齐全） | 无 |
| `yabause` | `segaSaturn` | `yabause-wasm.data`（+ 可选 `yabause-legacy-wasm.data`） | 可用（4 变体齐全） | 无 |

> 注：核心选项预设按核心归类（如 VICE 预设同时服务 `vice_x64sc`/`vice_x128`/`vice_xpet`/`vice_xplus4`/`vice_xvic`；DeSmuME 预设服务 `desmume`/`desmume2015`），未配置预设的核心使用机种 `settings.coreOptions` 内联项或无需额外选项。

## 六、BIOS 去重总表（68 个唯一规范文件名）

| 规范文件名 | 机种 | 需求 | MD5 |
|---|---|---|---|
| `3do_arcade_saot.bin` | 3do | 未标注 | `8970fc987ab89a7f64da9f8a8c4333ff` |
| `7800 BIOS (U).rom` | atari7800 | 可选 | `0763f1ffb006ddbe32e52d497ee848ae` |
| `bios.gg` | segaGG | 可选 | `672e104c3be3a238301aceffc3b23fd6` |
| `bios7.bin` | nds | 未标注 | `df692a80a5b1bc90728bc3dfc76cd948` |
| `bios9.bin` | nds | 未标注 | `a392174eb3e572fed6447e956bde4b25` |
| `bios_CD_E.bin` | segaCD | 未标注 | `e66fa1dc5820d254611fdcdba0662372` |
| `bios_CD_J.bin` | segaCD | 未标注 | `278a9397d192149e84e820ac621a8edd` |
| `bios_CD_U.bin` | segaCD | 未标注 | `2efd74e3232ff260e371b99f84024f7f` |
| `bios_E.sms` | segaMS | 未标注 | `840481177270d5642a14ca71ee72844c` |
| `bios_J.sms` | segaMS | 未标注 | `24a519c53f67b00640d0048ef7089105` |
| `bios_MD.bin` | segaMD | 未标注 | `45e298905a08f9cfb38fd504cd6dbc84` |
| `bios_U.sms` | segaMS | 未标注 | `840481177270d5642a14ca71ee72844c` |
| `BS-X.bin` | snes | 可选 | `fed4d8242cfbed61343d53d48432aced` |
| `colecovision.rom` | coleco | 必需 | `2c66f5911e5b42b8ebe113403548eee7` |
| `disksys.rom` | nes | 条件必需 | `ca30b50f880eb660a320674ed365ef7a` |
| `dsi_bios7.bin` | nds | 可选 | 缺失 |
| `dsi_bios9.bin` | nds | 可选 | 缺失 |
| `dsi_firmware.bin` | nds | 可选 | 缺失 |
| `dsi_nand.bin` | nds | 可选 | 缺失 |
| `dsi_sd_card.bin` | nds | 可选 | 缺失 |
| `firmware.bin` | nds | 未标注 | `145eaef5bd3037cbc247c213bb3da1b3` |
| `gamegenie.nes` | nes | 条件必需 | `7f98d77d7a094ad7d069b74bd553ec98` |
| `gb_bios.bin` | gb | 可选 | `32fbbd84168d3482956eb3c5051637f5` |
| `gba_bios.bin` | gba | 可选 | `a860e8c0b6d573d191e4ec7db1b1e4f6` |
| `gbc_bios.bin` | gb | 可选 | `dbfce9db9deaa2567f6a84fde55f9680` |
| `gexpress.pce` | pce | 可选 | `6d2cb14fc3e1f65ceb135633d1694122` |
| `goldstar.bin` | 3do | 未标注 | `8639fd5e549bd6238cfee79e3e749114` |
| `JiffyDOS_1541-II.bin` | c128、c64 | 未标注 | `1b1e985ea5325a1f46eb7fd9681707bf` |
| `JiffyDOS_1571_repl310654.bin` | c128、c64 | 未标注 | `41c6cc528e9515ffd0ed9b180f8467c0` |
| `JiffyDOS_1581.bin` | c128、c64 | 未标注 | `20b6885c6dc2d42c38754a365b043d71` |
| `JiffyDOS_C128.bin` | c128 | 未标注 | `cbbd1bbcb5e4fd8046b6030ab71fc021` |
| `JiffyDOS_C64.bin` | c128、c64 | 未标注 | `be09394f0576cf81fa8bacf634daf9a2` |
| `kick33180.A500` | amiga | 未标注 | `85ad74194e87c08904327de1a9443b7a` |
| `kick34005.A500` | amiga | 未标注 | `82a21c1890cae844b3df741f2762d48d` |
| `kick34005.CDTV` | amiga | 未标注 | `89da1838a24460e4b93f4f0c5d92d48d` |
| `kick37175.A500` | amiga | 未标注 | `dc10d7bdd1b6f450773dfb558477c230` |
| `kick37350.A600` | amiga | 未标注 | `465646c9b6729f77eea5314d1f057951` |
| `kick39106.A1200` | amiga | 未标注 | `b7cc148386aa631136f510cd29e42fc3` |
| `kick39106.A4000` | amiga | 未标注 | `9b8bdd5a3fd32c2a5a6f5b1aefc799a5` |
| `kick40060.CD32` | amiga | 未标注 | `5f8924d013dd57a89cf349f4cdedc6b1` / `f2f241bf094168cfb9e7805dc2856433` |
| `kick40060.CD32.ext` | amiga | 未标注 | `bb72565701b1b6faece07d68ea5da639` |
| `kick40063.A600` | amiga | 未标注 | `e40a5dfb3d017ba8779faba30cbd1c8e` |
| `kick40068.A1200` | amiga | 未标注 | `646773759326fbac3b2311fd8c8793ee` |
| `kick40068.A4000` | amiga | 未标注 | `9bdedde6a4f33555b4a270c8ca53297d` |
| `lynxboot.img` | lynx | 必需 | `fcd403db69f54290b51035d82f835e7b` |
| `panafz1.bin` | 3do | 未标注 | `f47264dd47fe30f73ab3c010015c155b` |
| `panafz10-norsa.bin` | 3do | 未标注 | `1477bda80dc33731a65468c1f5bcbee9` |
| `panafz10.bin` | 3do | 未标注 | `51f2f43ae2f3508a14d9f56597e2d3ce` |
| `panafz10e-anvil-norsa.bin` | 3do | 未标注 | `cf11bbb5a16d7af9875cca9de9a15e09` |
| `panafz10e-anvil.bin` | 3do | 未标注 | `a48e6746bd7edec0f40cff078f0bb19f` |
| `panafz1j-norsa.bin` | 3do | 未标注 | `f6c71de7470d16abe4f71b1444883dc8` |
| `panafz1j.bin` | 3do | 未标注 | `a496cfdded3da562759be3561317b605` |
| `pcfx.rom` | pcfx | 必需 | `08e36edbea28a017f79f8d4f7ff9b6d7` |
| `PSXONPSP660.bin` | psx | 未标注 | `c53ca5908936d412331790f4426c6c33` |
| `sanyotry.bin` | 3do | 未标注 | `35fa1a1ebaaeea286dc5cd15487c13ea` |
| `saturn_bios.bin` | segaSaturn | 未标注 | `af5828fdff51384f99b3c4926be27762` |
| `scph1001.bin` | psx | 未标注 | `924e392ed05558ffdb115408c263dccf` |
| `scph101.bin` | psx | 未标注 | `6e3735ff4c7dc899ee98981385f6f3d0` |
| `scph5500.bin` | psx | 条件必需 | `8dd7d5296a650fac7319bce665a6a53c` |
| `scph5501.bin` | psx | 条件必需 | `490f666e1afb15b7362b406ed1cea246` |
| `scph5502.bin` | psx | 条件必需 | `32736f17079d0b2b7024407c39bd3050` |
| `scph7001.bin` | psx | 未标注 | `1e68c231d0896b7eadcad1d7d8e76129` |
| `STBIOS.bin` | snes | 可选 | `d3a44ba7d42a74d3ac58cb9c14c6a5ca` |
| `syscard1.pce` | pce | 可选 | `2b7ccb3d86baa18f6402c176f3065082` |
| `syscard2.pce` | pce | 可选 | `3cdd6614a918616bfc41c862e889dd79` |
| `syscard2u.pce` | pce | 可选 | `94279f315e8b52904f65ab3108542afe` |
| `syscard3.pce` | pce | 条件必需 | `38179df8f4ac870017db21ebcbf53114` |
| `syscard3u.pce` | pce | 可选 | `0754f903b52e3b3342202bdafb13efa5` |

> 同一文件名在多个机种出现时，按机种目录分别存放（如 `jiffydos` 系列同时供 `c64`/`c128` 使用）；`kick40060.CD32` 在 `amiga` 下有两个不同 MD5 版本，详见 2.2 第 5 条。
>
> 需求列标为「未标注」的 3DO / PSX / Sega CD / NDS BIOS，实际受各机种 `biosGroups` 分组强制约束（3DO、PSX 为多选一必选；Sega CD 为至少一个区域 BIOS；NDS 仅在 melonDS 核心下按机型档案必选），详见 2.4 节与第四节各机种明细。
>
> 新增的 5 机种中，`pce` 为扁平 BIOS 表（无 biosGroups）：`syscard3.pce` 标为条件必需（仅 CD 游戏需要，不拦截 HuCard 启动），其余 5 张系统卡为可选；`pcfx.rom` 标为必需（缺失拦截启动）；`ngp` / `ws` / `dos` 无 BIOS 表。


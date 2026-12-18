# EmulatorJS 机种 BIOS / 多文件运行核对表

> 用途：核对并补充各机种在真实模拟器里对 BIOS 与多文件 ROM 的实际要求。
> 填写方式：在最后一列写下你的经验结论即可，可参考以下要点：
> - **BIOS 必需性**：必需 / 可选 / 不需要（种子当前标注可能来自官方文档，未必准确）
> - **多文件 BIOS**：必须同时具备多个文件（如 `bios7.bin` + `bios9.bin` + `firmware.bin`），还是任意一个即可
> - **按区域选择 BIOS**：同一机种多区域文件任选其一（如 PSX 的 SCPH-5500/5501/5502），或需与游戏区域匹配
> - **多文件 ROM**：单文件即可运行，还是必须多文件/整包（如 `cue+bin`、`ccd+img+sub`、`gdi`、`m3u`、街机 romset zip 等）

| # | key | 机种 | 可用核心（★默认） | 现有种子 BIOS（括号为官方文档标注） | 你的经验补充 |
|---|---|---|---|---|---|
| 1 | `3do` | 3DO | `opera`★ | `panafz1.bin`、`panafz10.bin`、`panafz10-norsa.bin`、`panafz10e-anvil.bin`、`panafz10e-anvil-norsa.bin`、`panafz1j.bin`、`panafz1j-norsa.bin`、`goldstar.bin`、`sanyotry.bin`、`3do_arcade_saot.bin`（均未标注） |  |
| 2 | `arcade` | 街机（Arcade，含 MAME） | `fbneo`★、`fbalpha2012_cps1`、`fbalpha2012_cps2`、`mame2003_plus`、`mame2003` | 无 BIOS 表 |  |
| 3 | `atari2600` | Atari 2600 | `stella2014`★ | 无 BIOS 表 |  |
| 4 | `atari5200` | Atari 5200 | `a5200`★ | 无 BIOS 表 |  |
| 5 | `atari7800` | Atari 7800 | `prosystem`★ | `7800 BIOS (U).rom`（可选） |  |
| 6 | `jaguar` | Atari Jaguar | `virtualjaguar`★ | 无 BIOS 表 |  |
| 7 | `lynx` | Atari Lynx | `handy`★ | `lynxboot.img`（必需） |  |
| 8 | `coleco` | ColecoVision | `gearcoleco`★ | `colecovision.rom`（必需） |  |
| 9 | `c128` | Commodore 128 | `vice_x128`★ | `JiffyDOS_C128.bin`、`JiffyDOS_C64.bin`、`JiffyDOS_1541-II.bin`、`JiffyDOS_1571_repl310654.bin`、`JiffyDOS_1581.bin`（均未标注） |  |
| 10 | `c64` | Commodore 64 | `vice_x64sc`★ | `JiffyDOS_C64.bin`、`JiffyDOS_1541-II.bin`、`JiffyDOS_1571_repl310654.bin`、`JiffyDOS_1581.bin`（均未标注） |  |
| 11 | `amiga` | Commodore Amiga | `puae`★ | `kick33180.A500`、`kick34005.A500`、`kick37175.A500`、`kick37350.A600`、`kick40063.A600`、`kick39106.A1200`、`kick40068.A1200`、`kick39106.A4000`、`kick40068.A4000`、`kick34005.CDTV`、`kick40060.CD32`、`kick40060.CD32.ext`（均未标注） |  |
| 12 | `pet` | Commodore PET | `vice_xpet`★ | 无 BIOS 表 |  |
| 13 | `plus4` | Commodore Plus/4 | `vice_xplus4`★ | 无 BIOS 表 |  |
| 14 | `vic20` | Commodore VIC-20 | `vice_xvic`★ | 无 BIOS 表 |  |
| 15 | `mame` | MAME（仅作核心分组，不直接绑定平台） | `mame2003_plus`★、`mame2003` | 无 BIOS 表 |  |
| 16 | `nes` | NES / Famicom | `fceumm`★、`nestopia` | `disksys.rom`（条件必需）、`gamegenie.nes`（条件必需，仅 fceumm） |  |
| 17 | `3ds` | 3DS | `azahar`★ | 无 BIOS 表 |  |
| 18 | `n64` | Nintendo 64 | `mupen64plus_next`★、`parallel_n64` | 无 BIOS 表 |  |
| 19 | `nds` | Nintendo DS | `melonds`★、`desmume`、`desmume2015` | `bios7.bin`、`bios9.bin`、`firmware.bin`（必需）；`dsi_bios7.bin`、`dsi_bios9.bin`、`dsi_firmware.bin`、`dsi_nand.bin`、`dsi_sd_card.bin`（可选） |  |
| 20 | `gb` | GameBoy | `gambatte`★ | `gb_bios.bin`、`gbc_bios.bin`（可选） |  |
| 21 | `gba` | GameBoy Advance | `mgba`★ | `gb_bios.bin`、`gbc_bios.bin`、`gba_bios.bin`、`sgb_bios.bin`（可选） |  |
| 22 | `psx` | PlayStation | `mednafen_psx_hw`★、`pcsx_rearmed` | `scph5500.bin`、`scph5501.bin`、`scph5502.bin`（条件必需）；`PSXONPSP660.bin`、`scph101.bin`、`scph7001.bin`、`scph1001.bin`（未标注） |  |
| 23 | `psp` | PlayStation Portable | `ppsspp`★ | 无 BIOS 表 |  |
| 24 | `sega32x` | Sega 32X | `picodrive`★ | 无 BIOS 表 |  |
| 25 | `segaCD` | Sega CD | `genesis_plus_gx`★、`picodrive` | `bios_CD_E.bin`、`bios_CD_U.bin`、`bios_CD_J.bin`（必需） |  |
| 26 | `segaGG` | Game Gear | `genesis_plus_gx`★ | `bios.gg`（可选） |  |
| 27 | `segaMS` | Master System | `smsplus`★、`genesis_plus_gx`、`picodrive` | `bios_E.sms`、`bios_U.sms`、`bios_J.sms`（未标注） |  |
| 28 | `segaMD` | Mega Drive | `genesis_plus_gx`★、`picodrive` | `bios_MD.bin`（未标注） |  |
| 29 | `segaSaturn` | Sega Saturn | `yabause`★ | `saturn_bios.bin`（未标注） |  |
| 30 | `snes` | SNES | `snes9x`★ | `BS-X.bin`、`STBIOS.bin`（可选） |  |
| 31 | `vb` | Virtual Boy | `beetle_vb`★ | 无 BIOS 表 |  |

## 备注（可选，按需补充）

- 

<p align="center">
  <img src="unraid/icon.png" alt="Frontend-Killer" width="160">
</p>

<h1 align="center">Frontend-Killer</h1>

<p align="center">A one-stop, web-based ROM curation &amp; play tool for retro game frontends — import, manage, scrape and export game metadata across multiple frontend formats, and play your games directly in the browser with Game Mode.</p>

## What's New in 2.1

### 🎬 Multi-source scraping (TheGamesDB + source accounts)

- **Scrape source accounts**: manage multiple accounts per source (default account, encrypted credentials, connectivity / quota test) in the Source Accounts section under Settings → Scraping & Media; the legacy ScreenScraper configuration is auto-migrated into the first SS account on first start
- **Pick source & account at scrape time**: the scrape dialogs (game list / platform management / game edit) now offer a source selector and account dropdown; the Media Downloads page shows per-account quota cards
- **TheGamesDB provider**: search / details / artwork / quota endpoint, platform ↔ TGDB platform id mapping table seeded automatically, response caching and rate limiting

### 🕷️ Scrape pipeline rewrite (identity, media assets, three-zone job queue)

- **Game identity & media asset index**: new `game_identity` (identity chain serial → crc32 → stem, `identity_source_id`, `identity_key`) and `media_asset` tables; media files are indexed per source / game / type and linked to game media fields through the single `GameMediaLinker` mapping
- **Unified media jobs**: `media_job` / `media_job_item` with a three-zone drag-and-drop queue (`/api/media-jobs`: stop / resume / delete with optional downloaded-file deletion / reorder / pause-all / resume-all); FAILED URL reuse, restart recovery (PENDING kept, RUNNING → STOPPED), atomic file writes (tmp + move)
- **Media cache tools**: relink cached media files per source (`POST /api/media-cache/relink`, fill-missing or overwrite), Libretro Thumbnails import (`POST /api/media-cache/libretro/import`), cache cleanup (`/api/settings/cache`)
- **Local system dictionary**: `scraper_system` is a read-only local baseline (no longer fetched from ScreenScraper); lazy CRC cache (`game.crc_file_size` / `crc_file_mtime`)

### 🔌 Game Service / Agent API v1

- **System Settings → Game Service** tab: enable/disable the service, generate pair codes (a new code invalidates the old one), device list with rename / rotate token / revoke, manual device creation
- **Admin API** `/api/agent-admin/*` (login cookie): overview, settings, pair codes, devices
- **Device API** `/api/agent/v1/*` (Bearer `fka_<64hex>`, JSON envelope `{success, ...}`): register (pair code, anonymous, no retry), meta, heartbeat, platforms (+icon, BIOS), games, game detail, game files, file download with Range / ETag / 304 / 416, media — full contract in `docs/agent-api-v1.md`
- **Clients**: Java SDK 0.1.0 (`com.fkl:fkl-sdk:0.1.0`) at [fansmall2008/fkl-sdk](https://github.com/fansmall2008/fkl-sdk); Agent skeleton at [fansmall2008/fkl-agent](https://github.com/fansmall2008/fkl-agent)

### 🔐 Security baseline tightening

- **Localhost now requires login by default**: `app.auth.localhost-bypass` default changed from `true` to `false`; set `APP_AUTH_LOCALHOST_BYPASS=true` only if you explicitly want local bypass (not recommended)
- **H2 console disabled by default**: enable temporarily with `H2_CONSOLE_ENABLED=true` (`web-allow-others` stays `false`)
- `/api/agent/v1/**` is delegated to the Bearer-token filter; `/api/system/local-shutdown` is protected by the guardian token (`FK_GUARDIAN_TOKEN`)

### ⚠️ Breaking change — source-first media layout (upgrade notice)

- **New layout**: media under `data/scraper/games/` is now namespaced by source — `ss/{systemId}/{ssGameId}/`, `tgdb/{systemId}/{tgdbGameId}/`, `local/{systemId}/{stem}/`, `libretro/...` (previously `{systemId}/{ssGameId}/` and `{systemId}/local/{stem}/`) — so media downloaded from different sources never overwrite each other
- **Automatic migration on first launch (zero manual steps)**: before the web port opens, the app ① backs up the H2 database to `data/backup/pre-media-path-<timestamp>.zip` (if the backup fails, migration aborts without writing the marker and retries on the next start), ② moves old folders into the new namespaces (cross-volume falls back to copy, conflicts are merged file-by-file keeping both copies), ③ rewrites all media path columns of `game` and `media_asset.file_path` in batches, ④ writes migration marker `media_path_source_ns_v1`. A summary banner is logged, a report `data/backup/pre-media-path-<timestamp>.json` is generated, and the dashboard shows a one-time dismissible notice (click “Got it” to hide it permanently)
- **First launch may be slower**: duration depends on the number of media files and database size (same-volume moves are renames and usually fast); an interrupted migration loses no data and resumes automatically on the next start, skipping already-moved folders and already-rewritten rows
- **No direct downgrade**: older versions only understand the old layout. To roll back, restore the H2 database from `data/backup/pre-media-path-*.zip` and manually move `data/scraper/games/ss/` and `local/` back to the old positions (`ss/{sys}/{id}` → `{sys}/{id}`, `local/{sys}/{stem}` → `{sys}/local/{stem}`)

## What's New in 2.0.3

### 📺 Big Screen Mode (v2.1) — now usable

- **Big Screen Mode is now usable** and in the development / testing stage; it mainly targets **Steam Deck, Windows handhelds and DIY devices** — **TVs / TV boxes will most likely NOT work**, please note

### 🔒 Access authentication (fnOS review remediation)

- **Full-site access control**: a global auth filter now guards every page and API — anonymous visitors are redirected to a login page (pages) or receive 401 (APIs), covering static assets, media files, ROM streams and the H2 console; login issues an HttpOnly + SameSite cookie with a 30-day sliding session
- **Password bootstrap**: first launch auto-generates a 12-char random password stored in `data/config/access.properties` (delete the file to reset, or preset via the `FK_ACCESS_PASSWORD` env)
- **Localhost bypass**: requests from the machine itself skip login by default (`app.auth.localhost-bypass=true`), keeping jar/exe local use friction-free and working with the fnOS unified gateway; every other source must log in *(changed in 2.1: the default is now `false` — localhost requires login too, see What's New in 2.1)*
- **Homepage warning banner**: the mode-select home page now carries a "LAN-only software" notice urging users not to expose the service to the public internet

## What's New in 2.0.2

### 🕹️ Game Mode — 5 new systems (catalog now 36)

- **New systems**: Neo Geo Pocket / Neo Geo Pocket Color, PC Engine / TurboGrafx-16 (HuCard + PC/CD-ROM²), PC-FX, WonderSwan / WonderSwan Color, and DOS, via EmulatorJS 4.2.3 cores (`mednafen_ngp` / `mednafen_pce` / `mednafen_pcfx` / `mednafen_wswan` / `dosbox_pure`); PC Engine registers 6 System Card BIOS files (SysCard3 required only for CD games), PC-FX needs `pcfx.rom`, the rest need no BIOS

### 🐛 Fixes

- **DOS "executable not found"**: for DOS ZIPs without a `.conf`, the play page now injects a temporary `__fk_dos_autoexec.conf` that mounts the virtual filesystem as `C:`, enters the game directory and launches the main program (auto-picked by candidate scoring, skipping install/setup/readme helpers), so `dosbox_pure` boots straight into the game; ZIPs that already ship a `.conf` keep their original behavior

### 🔒 fnOS packaging

- **App-center security remediation**: the fnOS fpk now defaults to IPv4-only bind (no public IPv6 listener), reuses Docker's built-in bridge network (no extra custom network / subnet), and adds a "Network & Security" install-wizard step with an optional bind-address field

## What's New in 2.0.0

> **Game Mode is here** — browse your library and run games directly in the browser. Frontend-Killer bundles the EmulatorJS 4.2.3 runtime but **ships no emulator cores or BIOS files**; players provide their own, and FK recognizes and imports them for you.

### 🕹️ Game Mode (runs in the browser)

- **Mode select & routing**: the root page `/` is now a mode selector (Curator Mode / Game Mode / Big Screen Mode placeholder for 2.1); all curator pages moved to `/curator/*`
- **Game library**: browse enabled platforms and their games, with platform folders, search/filter and a **hover preview card** on game cards — plays the game video (with HTTP Range support), falls back to cover art then to the system icon, and shows genre / release date / players / developer / publisher / rating / description
- **Launch games in the browser**: bundled EmulatorJS 4.2.3 runtime (GPL-3.0, see `THIRD-PARTY-NOTICES.md`) with a catalog of 36 supported systems; multi-threaded cores (e.g. PSP, DOS) supported via COOP/COEP cross-origin isolation; **Force Run** (2.0.1) — when a core is not installed, the error panel offers a Force Run button (user-initiated, at your own risk): it skips the local core check and lets EmulatorJS fetch the core from its official CDN (needs internet), while required BIOS checks still apply
- **Three-tier settings** — Game settings > Platform settings > System settings > Built-in defaults: every game can override its platform, and every platform can override its system, resolved with inheritance hints, merged options preview and source labels; editable from the game card (gear button), the platform settings dialog and the system settings page
- **Cores & BIOS**: player-supplied import for emulator cores and BIOS files (multi-file / folder / ZIP; MD5 → canonical filename → normalized name → regex recognition; soft MD5 verification with green / yellow / red status lights), per-platform exact BIOS assignment, core option presets covering 33 of 36 systems, BIOS profile groups, and BIOS/core status checks
- **Compatibility fixes**: MAME-family core load-failure detection (avoids being trapped in the RetroArch menu), ZIP entries with GBK filenames on Chinese Windows, and more

<details>
<summary><b>Supported systems (36)</b> — grouped by vendor; cores &amp; BIOS are player-supplied</summary>

| Vendor / Lineage | Systems |
|---|---|
| Atari | Atari 2600, Atari 5200, Atari 7800, Atari Jaguar, Atari Lynx |
| Commodore | Commodore 64, Commodore 128, Commodore Amiga, Commodore PET, Commodore Plus/4, Commodore VIC-20 |
| Arcade | Arcade, MAME |
| Nintendo | NES / Famicom, SNES, Nintendo 64, Nintendo GameBoy, Nintendo GameBoy Advance, Nintendo DS, 3DS, Virtual Boy |
| Sega | Sega Master System, Sega Mega Drive, Sega Game Gear, Sega CD, Sega 32X, Sega Saturn |
| Sony | PlayStation, Playstation Portable (PSP) |
| NEC / Hudson Soft | PC Engine / TurboGrafx-16, PC-FX |
| SNK | Neo Geo Pocket / Neo Geo Pocket Color |
| Bandai | WonderSwan / WonderSwan Color |
| Microsoft | DOS |
| Other | 3DO, ColecoVision |

Some systems need BIOS files to boot (e.g. NES, PlayStation, Sega CD, PC-FX; PC Engine CD games need a System Card while HuCard games do not); others need no BIOS at all (e.g. Arcade, Atari 2600, Nintendo 64, Sega 32X, Virtual Boy, Neo Geo Pocket, WonderSwan). A platform becomes playable in Game Mode once its scraper system in Curator Mode is bound to one of these systems.

</details>

### 🩺 Runtime & environment

- **Runtime form detection**: automatic (or manual) detection of EXE / Docker / JAR deployments, shown on the About page with a diagnostics JSON export and in the startup banner
- **External tool health check**: `chdman` / `ffmpeg` / `wit` are actually executed once to verify they work; the toolbox's Save & Probe rejects a path that cannot run
- **Environment pre-check**: one-click check of external tools and runtime directories from System Settings
- **start.bat port fallback**: automatically tries 8080–8085 when 8080 is occupied

### 🐛 Fixes

- Fixed the platform display name being overwritten when binding a scraper system

## What's New in 1.4.1

### Wii — USB Loader GX export & WBFS

- **USB Loader GX (Wii) export template**: export Wii games for the USB Loader GX homebrew frontend — ROMs and media are named by the 6-character Disc ID and laid out as `wbfs/[ID]/{ID}.wbfs|.iso`, with cover art resized to GX spec (box-2D / box-3D / disc) into `images/`
- **Disc-ID resolution**: the 6-char ID is taken from the library field first and falls back to reading the disc image header; games with no resolvable ID are skipped with a task-log warning (GX cannot index them without one)
- **WBFS output via `wit`**: Wii ISO can be delivered as `.iso` or converted to scrubbed `.wbfs` through Wiimms ISO Tools (`wit`), which ships preinstalled in the Docker image and is auto-detected on Windows/Linux
- **Optional WBFS FAT32 splitting**: a “WBFS split” export action splits oversized `.wbfs` into FAT32-safe chunks (`.wbfs` + `.wbf1`…, ~4 GB per file)
- **Export-time format conversion**: pick a target format at export time and the main file is converted on the fly (even when no pre-built variant exists), instead of only exporting what was already generated

### Export — declarative action engine

- **JSON-driven export actions**: new export behaviours (WBFS split, format conversion, …) are declared as an action catalog plus small Java blocks (copy / transcode / split / rewrite-path / cleanup), so the export pipeline extends without changing the core flow; a single-template variable dialog collects the options each action exposes

### Templates — v3 authoring capabilities

- **Action-bound variables**: a v3 template variable can now bind a built-in export action through an `action` field, rendering a checkbox / dropdown in the variable dialog — so WBFS split and export-time format conversion become per-export user choices declared entirely in the template JSON, with no `{placeholder}` hard-coding (dropdown candidates are computed from the system pipeline)
- **Image `resize` rules**: each media rule gains an optional `resize` block (fit / pad / stretch, upscale on/off, ÷N divisor, png/jpg) to enforce a frontend’s exact cover-art spec at export (e.g. USB Loader GX’s “÷4” rule); omitted by default, so existing templates copy media through unchanged
- **`discSerial` variable**: a new template variable exposing the disc / game ID (e.g. the Wii 6-char DiscID) for naming and matching — taken from the library field first and auto-read from the image header when empty
- **AI-authoring guide & worked example**: the v3 template docs add a “generate templates with AI” prompt section and a complete USB Loader GX (Wii) example exercising game-ID naming + image resize + action binding together

### External tools

- **External-tool health check**: the Tools → External Tools panel now actually launches `wit` / `chdman` / `ffmpeg` once to verify they run, instead of only checking that the file exists — so a `wit.exe` copied without its companion `cygwin1.dll` (or a `chdman.exe` missing `SDL2.dll`) is now clearly reported as unavailable with the reason, rather than showing a misleading green “available” dot
- **Per-platform acquisition guide**: the availability hints in the Tools panel are now split by operating system, telling Windows users to unpack the full Cygwin build (and where to put `wit.exe` / `chdman.exe` / `ffmpeg.exe`), Linux users to use the precompiled tarball or package manager (`mame-tools`, `ffmpeg`), and noting that the Docker image ships them preinstalled

## What's New in 1.4.0

- **Onboarding guide system**: pixel-RPG style guided tours built into 11 pages (home, game list, data import/export, platform management/merge, media download, task management, system settings, tools, about), fully localized in zh-CN / en-US / ja-JP
- **Zero-dependency engine**: self-contained JS sprite-guide engine (typewriter dialogue, spotlight highlighting, keyboard navigation), injected with a single script tag; per-page skip and replay via the bottom-right “Guide” button
- **First-run opt-in & persistence**: one-time prompt enables guides globally; state persisted in `system_settings` and localStorage

## What's New in 1.3.8

- **Column Operations tool**: batch copy, swap, overwrite, or replace game column data with preview and confirmation
- **Version mechanism refactoring**: “副本” renamed to “版本”, runtime `game.version` auto-derived from file extension, auto-detected on import
- **ScreenScraper scraping optimization**: unified OkHttpClient connection pool, manifest cache full coverage, FAILED task URL reuse

### Export — fixes & improvements

- **Path consistency**: the ROM file copied out and the path written into the list file are now derived from one pre-computed source, so metadata always points to the actual file — including after format conversion (ISO / CSO / CHD …)
- **No more “unscraped” pre-check**: exporting no longer interrupts with a warning dialog when some games have no scraped metadata
- **Flatter output layout**: genre sub-directories were dropped (except the games-media template) — games export directly into the platform folder
- **Multi-file games**: export templates now carry complete CUE / M3U blocks, so multi-disc games export with their tracklists intact
- **Template picker polish**: every v3 import/export template now has English / Chinese / Japanese descriptions; the dropdown lists short names while the description box shows the full text
- **Fixed**: path expressions evaluate before variable substitution, and unresolved `{placeholder}` segments are rejected instead of creating literal folder names when the output path is empty

### Platform separation — move semantics & filter overhaul

- **True move semantics**: separating games into a new platform now transfers them (copy + delete in one transaction) instead of leaving copies behind on the original platform
- **Game-subset separation**: snapshots, sync and copy-back to the main platform now cover every ScreenScraper media field, fixing media paths being lost when syncing back
- **Filter overhaul**: the separation dialog now mirrors the game-list search area — searchable multi-selects for publisher / developer / genre, plus game-name search, match status, folder path and language filters; dropdown panels no longer get clipped or unclickable inside the modal
- **Fixed**: the genre filter mixed up IDs and names (always returning 0 results), and a filter that matches 0 games now shows an explicit warning

### Import — multi-file matching fixes

- **Multi-file game expansion**: per-disc records created on import now carry the matching fields (ssGameId, CRC32, MD5, matched), so each disc keeps its own media folder

### Roadmap note

- **Stability first**: no new features are planned before 1.4.0 — upcoming releases will ship bug fixes only
- **Next — 1.4.0**: the planned feature set stays unchanged, and an onboarding / guided setup experience will be added on top

---

## What's New in 1.3.7

> **Early Access Release** — This version is a preview / early access build. The new Toolbox features may contain bugs. If you encounter any issues, please report them on [GitHub Issues](https://github.com/fansmall2008/Frontend-Killer/issues).

### Toolbox — New `/tools` Page

A new Toolbox page (🧰) with three offline utilities and quick links to Scraper System List and Database Manager.

#### 🌐 Batch Translation Tool
- Translate game names, descriptions, and `rom_db` entries into **10 languages** (English, Japanese, Chinese, French, Spanish, German, Italian, Korean, Portuguese, Russian)
- **Pluggable engine system**: built-in Google / Microsoft / DeepSeek presets + any OpenAI-compatible API (DeepSeek, DashScope, Moonshot, ZhiPu, Ollama, One-API, etc.) — just fill in Base URL + Model + API Key
- **Smart deduplication**: identical core text is translated only once, results reused across all matching entries, saving API quota
- **rom_db aware**: trailing annotations like `(USA) (Disc 1)` are preserved as-is; only the core name is translated
- **Engine management**: add / edit / delete / test connectivity / set default engine; advanced JSON editor for non-standard APIs
- **Real-time progress**: live progress bar, success/failure counts, and rolling log; stoppable at any time
- Translations stored in a dedicated `field_translation` table — never pollutes original data

#### 🗃️ DAT Generator
- Export `rom_db` or the imported game list as standard **ClrMamePro DAT** files
- **Pre-flight summary**: per-platform row counts, valid entry counts, and system resolution status before generating
- **Auto-import loop**: optionally feed generated DATs straight back into `rom_db` in one click
- Outputs to `data/rom-db/metadat/generated/`, auto-scanned by the DAT import pipeline
- Per-platform progress tracking with skip/fail counts; stoppable mid-run

#### 📚 ROM Variants (副本)
- Generate per-system ROM copies in multiple formats (**bare / ZIP / 7z / ISO / CSO / CHD**) once, then select preferred format per-system on the export page
- **Pure-Java codecs** for ECM ↔ BIN and ISO ↔ CSO (no external dependencies); **chdman** for CHD conversion (CUE+BIN, GDI, NRG, TOC); **ffmpeg** for APE/FLAC audio extraction
- **Shortest-path planner** (`PipelinePlanner`): finds the minimum-step conversion chain; distinguishes "unsupported" from "not yet implemented"
- **Five sub-pages**: capability matrix (per-system format toggles), batch generation (4-thread parallel), format health check (10-state diagnostics), pipeline overview (module catalog + system routes), and external tools (chdman / ffmpeg path, version and source)
- **External tool paths are configurable in the UI** — saved to `system_settings` and re-probed on save, no restart; leave empty to auto-discover from config → env var → `PATH` → program directory
- **Graceful fallback**: if a variant is missing, stale, or failed, export automatically falls back to the original ROM file
- **Media Download Architecture Fix** - Media tasks are now correctly written to and read from the `media_download_task` table, fixing the bug where the UI showed 0 progress despite tasks completing in the background
- **Dual-Listener Worker Pool** - Added a dedicated `media-download-listener` thread that picks tasks from `media_download_task` with optimistic locking, sharing the same worker pool with automatic slot coordination
- **SS Quota Sync** - ScreenScraper maxThreads quota is now correctly synced to the UI, showing the actual thread count (e.g. 6) instead of the hardcoded default (4)
- **Failed Task Modal Restored** - Clicking failed counts on the media-download page now opens the failed tasks modal again
- **Batch Scrape Filter Fix** - "Apply to all search results" now correctly passes nested filter objects to the scrape backend

---

## What's New in 1.3.0

- **Fast Local Matching** - Identify ROMs offline against a local `rom_db` before ever calling ScreenScraper. Whitelisted systems take the millisecond-level serial / cartridge-header path; everything else falls back to whole-file CRC32. Match local game data without scraping, or auto-carry the authoritative CRC/serial into scraping for a higher hit rate and fewer wasted API calls
- **rom_db Local Matching Database** - Import libretro-database (No-Intro + Redump DAT/RDB) and ClrMamePro data. A single unified table covers cartridge (CRC32) and disc (serial) platforms with multilang names and incremental merge import (same CRC only fills empty fields, never overwrites)
- **Multi-Tier Matching Pipeline** - L0 filename serial → L1 CRC32 → L2 disc serial (SYSTEM.CNF / PARAM.SFO / IP.BIN / GameCube ID) → L3 cartridge header → name fallback; ZIP/7z use the inner ROM entry CRC
- **Black/White-List Routing** - 16 whitelist systems fast-tracked to serial/header extraction, 5 disc systems with no reliable identifier blocked from local matching, all others on CRC32; fixed order serial → CRC → filename
- **Per-Operation Method Selection** - Serial / CRC / filename checkboxes on the match modals; unchecked methods are skipped entirely with no I/O
- **Fuzzy Match + Manual Confirmation** - Still-unmatched games get a candidate list the user confirms before write-back, so near-miss titles are never force-matched
- **Manual Data-Import UI** - Copy `.dat`/`.rdb` files under `data/rom-db/`, trigger import from system settings with a live progress bar, plus a confirm-guarded “clear match database” reset
- **About & Copyright Page** - New tri-lingual (中文 / English / 日本語) page covering the development story, acknowledgments, copyright notice and code-usage policy
- **Scraper Accuracy** - The scraping pipeline now queries rom_db first and substitutes the authoritative CRC/serial before hitting ScreenScraper
- **Fixed** - `SsNameNormalizer` regex hang; rich-text i18n flattening that wiped the libretro attribution (now rendered via `data-i18n-html`)

> Local matching needs the rom_db data, which is **not** bundled in any package - download libretro-database / ClrMamePro data yourself and import it from system settings.

---

## Local Matching — Supported Systems & Formats

Local matching identifies a ROM by an **in-ROM identifier** (disc serial or cartridge header ID) rather than hashing the whole file. `RomDbMatchingConfig` routes every system through a three-tier black/white list:

- **Whitelist** → millisecond-level serial / cartridge-header extraction (the 16 systems below)
- **Default** → whole-file **CRC32** (every other cartridge / arcade system)
- **Blacklist** → local matching **blocked** (disc systems with no reliable internal serial)

The blacklist is an absolute block, checked first (it hides the UI button and rejects the API call). Within an enabled run the fixed order is **serial → CRC → filename**.

### ✅ Whitelist — 16 systems (serial / header extraction)

| System (id) | Identifier source | Supported image formats |
|---|---|---|
| PlayStation (57) | SYSTEM.CNF boot line | `.iso` `.bin` `.img` `.cso` `.pbp` |
| PlayStation 2 (58) | SYSTEM.CNF boot2 line | `.iso` `.bin` `.img` `.cso` `.pbp` |
| PlayStation 3 (59) | PARAM.SFO `TITLE_ID` | `.iso` `.bin` `.img` |
| GameCube (13) | header 6-byte game ID | `.iso` `.gcm` `.bin` |
| Sega Saturn (22) | IP.BIN `SEGA SEGASATURN` → +0x20 | `.bin` `.cue` `.iso` |
| Sega Mega-CD (20) | IP.BIN `SEGA SEGAMEGADRIVE` → +0x20 | `.bin` `.cue` `.iso` |
| Sega Dreamcast (23) | IP.BIN `SEGA SEGAKATANA` → +0x40 | `.bin` `.cue` `.iso` `.cdi` `.gdi` |
| Game Boy (9) | header `0x0134` title | raw `.gb`/`.gbc` + `.zip` (inner entry) |
| Game Boy Color (10) | header `0x0134` title | raw `.gb`/`.gbc` + `.zip` |
| Game Boy Advance (12) | header `0xAC` game code | raw `.gba` + `.zip` |
| Nintendo 64 (14) | header `0x3C` cart ID | raw `.z64`/`.n64`/`.v64` + `.zip` |
| Genesis / Mega Drive (1) | header `0x180` domestic serial | raw `.bin`/`.md`/`.gen`/`.smd` + `.zip` |
| SNES / SFC (4) | LoROM `0x7FC0` / HiROM `0xFFC0` internal title | raw `.smc`/`.sfc` + `.zip` |
| Nintendo DS (15) | header `0x0C` game code (4 bytes) | raw `.nds` + `.zip` (inner entry) |
| Nintendo 3DS (17) | NCSD header product code (e.g. `CTR-P-A3RP`) | `.3ds` `.cci` |
| Nintendo Wii (16) | disc-header game ID → 4-byte code (`.iso` @0x00 / `.wbfs` @0x200) | `.iso` `.gcm` `.wbfs` |

> Cartridge platforms also read the header from **inside `.zip`** (inner ROM entry); the Sega disc platforms do not unwrap `.zip`.

### ⛔ Blacklist — 5 systems (local matching blocked)

| System (id) | Reason |
|---|---|
| PC-FX (72) | CD-ROM with no standard filesystem — serial cannot be extracted reliably |
| PC Engine CD-ROM (114) | disc-based, filename regex unreliable |
| Neo Geo CD (70) | disc-based, filename regex unreliable |
| 3DO Interactive Multiplayer (29) | disc-based, filename regex unreliable |
| Sony PSP (61) | UMD disc, filename regex unreliable (internal-file extraction still pending) |

> **Why block them?** A whole-file CRC32 on a disc image costs 30–60s per file over NAS, and a hacked / translated ROM's CRC never matches a standard dump anyway — its metadata stays empty, so ScreenScraper is still required. Blocking these avoids pointless full-file hashing.

### 🔁 Default — every other system

Any cartridge / arcade system not listed above falls back to **whole-file CRC32** against the imported `rom_db`.

> **Not yet supported:** `.chd` disc images (needs a Java CHD hunk reader — on the roadmap). The `rom_db` data itself is **not** bundled in any package: download libretro-database / ClrMamePro data and import it from system settings.

---

## English

### Features
- **Three working modes**: the root page `/` is a mode select page that splits the app into **Curator Mode** (`/curator`) for metadata management, **Game Mode** (`/gamemode`) for playing in the browser and **Big Screen Mode** (`/bigscreen`, v2.1, in testing — aimed at Steam Deck / handhelds / DIY devices; TVs most likely won't work)
- **Game Mode — play in the browser**: bundled EmulatorJS 4.2.3 runtime with 36 supported systems; **no emulator cores or BIOS files are bundled** — bring your own and FK recognizes, renames and archives them (multi-file / folder / ZIP, MD5-aware)
- **Game library & play page**: platform folders, search, pagination, **hover preview cards** (video → cover → system icon, with genre / players / developer / publisher / rating / description) and a fullscreen play page with launch diagnostics
- **Three-tier settings**: Game settings > Platform settings > System settings > Built-in defaults, with inheritance hints, merged core options preview and source labels
- Game list management (CRUD) with search and filtering
- Import from v3 templates (ES-DE, RetroArch, Pegasus, RetroBat, EmuELEC, Skraper-ES, WebGamelistOper) plus no-data-file scanning and Libretro Thumbnails import
- Export to v3 templates (ES-DE, RetroArch, Pegasus, RetroBat, EmuELEC, USB Loader GX for Wii, games + media) with a v3 expression engine, translated variants and external tools (`chdman` / `ffmpeg` / `wit`)
- Multi-source scraping (ScreenScraper + TheGamesDB) with per-source accounts, a unified media job queue (three-zone drag-and-drop) and source-first media layout
- AI translation of game names / descriptions (Google / Microsoft / DeepSeek or any OpenAI-compatible engine)
- Media file management (images, videos, manuals)
- Platform merge and data migration
- Background task management with progress tracking
- **Runtime & environment diagnostics**: automatic EXE / Docker / JAR form detection, real execution checks for external tools (`chdman` / `ffmpeg` / `wit`) and one-click environment pre-check
- Multi-language support (Chinese, English, Japanese)

### Game Mode — Supported Systems (36)

| Vendor / Lineage | Systems |
|---|---|
| Atari | Atari 2600, Atari 5200, Atari 7800, Atari Jaguar, Atari Lynx |
| Commodore | Commodore 64, Commodore 128, Commodore Amiga, Commodore PET, Commodore Plus/4, Commodore VIC-20 |
| Arcade | Arcade, MAME |
| Nintendo | NES / Famicom, SNES, Nintendo 64, Nintendo GameBoy, Nintendo GameBoy Advance, Nintendo DS, 3DS, Virtual Boy |
| Sega | Sega Master System, Sega Mega Drive, Sega Game Gear, Sega CD, Sega 32X, Sega Saturn |
| Sony | PlayStation, Playstation Portable (PSP) |
| NEC / Hudson Soft | PC Engine / TurboGrafx-16, PC-FX |
| SNK | Neo Geo Pocket / Neo Geo Pocket Color |
| Bandai | WonderSwan / WonderSwan Color |
| Microsoft | DOS |
| Other | 3DO, ColecoVision |

> Some systems need BIOS files to boot (e.g. NES, PlayStation, Sega CD, PC-FX; PC Engine CD games need a System Card while HuCard games do not); others need none at all (e.g. Arcade, Atari 2600, Nintendo 64, Sega 32X, Virtual Boy, Neo Geo Pocket, WonderSwan). Cores and BIOS are not bundled — import your own via Game Mode → System Settings. A platform becomes playable once its scraper system in Curator Mode is bound to one of these systems.

### Tech Stack
- Java 17 + Spring Boot 3.2.x
- H2 Database (embedded)
- MyBatis + H2 (schema managed by an idempotent init.sql; Flyway disabled)
- HTML5 + JavaScript (no frontend framework)
- Bundled EmulatorJS 4.2.3 runtime (GPL-3.0, see `THIRD-PARTY-NOTICES.md`)
- Docker support

### Deployment

#### Option 1: Docker (Recommended)
```bash
docker pull fansmall/frontendkiller:latest

mkdir -p ./data ./roms

docker run -d \
  --name frontend-killer \
  -p 8080:8080 \
  -v ./data:/data \
  -v ./roms:/data/roms \
  -e SPRING_PROFILES_ACTIVE=default \
  -e SERVER_TOMCAT_BASEDIR=/data \
  -e SPRING_RESOURCES_STATIC_LOCATIONS=classpath:/static/,file:/data,file:/data/roms,file:/data/output,file:/data/input \
  -e JAVA_OPTS="-Xmx2g -Xms512m -XX:+UseG1GC" \
  -e PUID=0 -e PGID=0 -e TZ=Asia/Shanghai \
  --restart unless-stopped \
  fansmall/frontendkiller:latest
```

> Optional extra ROM folders: mount `-v ./roms2:/data/roms2` / `-v ./roms3:/data/roms3` and add `file:/data/roms2,file:/data/roms3` to `SPRING_RESOURCES_STATIC_LOCATIONS` (the Compose sample below already includes them).

#### Option 2: Docker Compose
```yaml
services:
  frontend-killer:
    image: fansmall/frontendkiller:latest
    container_name: frontend-killer
    ports:
      - "8080:8080"
    volumes:
      - ./data:/data
      - ./roms:/data/roms
    environment:
      - SPRING_PROFILES_ACTIVE=default
      - SERVER_TOMCAT_BASEDIR=/data
      - SPRING_RESOURCES_STATIC_LOCATIONS=classpath:/static/,file:/data,file:/data/roms,file:/data/output,file:/data/input
      - JAVA_OPTS=-Xmx2g -Xms512m -XX:+UseG1GC
      - PUID=0
      - PGID=0
      - TZ=Asia/Shanghai
    restart: unless-stopped
```
Run: `docker compose up -d`

#### Option 3: JAR File
Requires Java 17+.
```bash
java -jar webGamelistOper-2.1.jar
```

#### Option 4: Windows EXE (No Java Required)
Download the EXE package from GitHub Releases, extract and run `Frontend-Killer.exe`.

#### NAS App Stores (unRAID & fnOS) — now live
Frontend-Killer is now **published to both the unRAID Community Applications and the fnOS (飞牛) app store** — just search for **Frontend-Killer** in either store and install to get the latest version, no manual setup required.

A manual unRAID template also ships at `unraid/frontend-killer.xml`: install it from Community Applications, or via Docker → Add Container with image `fansmall/frontendkiller:latest`, port `8080`, volumes `<appdata>:/data` and `<roms>:/data/roms`, and set `PUID=99` / `PGID=100` so files land with correct ownership on unRAID shares.

#### External tools

The image bundles `chdman` (from `mame-tools`), `ffmpeg` and `wit`, so CHD compression, APE/FLAC track extraction and Wii ISO → WBFS conversion work out of the box. For JAR / EXE builds, drop `chdman.exe`, `ffmpeg.exe` and `wit.exe` into `data/tools/` under the working directory (Docker: `./data/tools/`), or set the path in the toolbox (ROM variants → External tools). libretro-database data for local matching goes into `./data/rom-db/rdb` and `./data/rom-db/metadat`.

**Game Mode**: the EmulatorJS 4.2.3 runtime ships inside the app, but **emulator cores and BIOS files are not provided** — import your own from Game Mode → System Settings. In Docker, BIOS files go to `/data/bios` (override the directory with the `BIOS_PATH` environment variable) and cores to `/data/webplayer/cores`; backing up `/data` persists everything. See `INSTALL.md` and `THIRD-PARTY-NOTICES.md`.

### Access
http://localhost:8080 — opens the mode select page (Curator Mode / Game Mode)

---

## 中文

### 功能特性
- **三工作模式**：根页面 `/` 为模式选择页，把软件分为 **整理模式**（`/curator`，管理元数据）、**游戏模式**（`/gamemode`，在浏览器里玩游戏）与 **大屏幕模式**（`/bigscreen`，v2.1 测试阶段，主要面向 Steam Deck、Windows 掌机与 DIY 设备；电视/电视盒子大概率无法使用）
- **游戏模式——浏览器直接游玩**：内置 EmulatorJS 4.2.3 运行时，支持 36 个机种；**不随包分发任何核心（Core）与 BIOS 文件**——由你自备，软件负责识别、规范命名与归档（支持多文件 / 文件夹 / ZIP，带 MD5 校验）
- **游戏库与播放页**：平台目录、搜索、分页，**悬停预览卡片**（视频 → 封面 → 系统图标，附类型 / 人数 / 开发商 / 发行商 / 评分 / 描述），全屏播放页与启动诊断
- **三层设置**：游戏设置 > 平台设置 > 系统设置 > 内置默认，带继承提示、核心选项合并预览与来源标签
- 游戏列表管理（增删改查），支持搜索和过滤
- 支持 v3 模板导入（ES-DE、RetroArch、Pegasus、RetroBat、EmuELEC、Skraper-ES、WebGamelistOper），另有「无数据文件导入」与 Libretro Thumbnails 导入
- 支持 v3 模板导出（ES-DE、RetroArch、Pegasus、RetroBat、EmuELEC、USB Loader GX (Wii)、games + media 等），v3 表达式引擎、翻译变体模板与外部工具（`chdman` / `ffmpeg` / `wit`）
- 多数据源刮削（ScreenScraper + TheGamesDB），按数据源管理账号，统一媒体任务队列（三区拖拽）与源优先媒体目录布局
- 游戏名称/描述 AI 翻译（Google / Microsoft / DeepSeek 或任意 OpenAI 兼容引擎）
- 媒体文件管理（图片、视频、手册）
- 平台合并与数据迁移
- 后台任务管理与进度追踪
- **运行时与环境诊断**：自动识别 EXE / Docker / JAR 运行形态，实际执行验证外部工具（`chdman` / `ffmpeg` / `wit`），一键环境预检
- 多语言支持（中文、英文、日文）

### 游戏模式支持的机种（36 个）

| 厂商 / 系谱 | 机种 |
|---|---|
| Atari | Atari 2600、Atari 5200、Atari 7800、Atari Jaguar、Atari Lynx |
| Commodore | Commodore 64、Commodore 128、Commodore Amiga、Commodore PET、Commodore Plus/4、Commodore VIC-20 |
| 街机 | Arcade、MAME |
| 任天堂 | NES / Famicom、SNES、Nintendo 64、Nintendo GameBoy、Nintendo GameBoy Advance、Nintendo DS、3DS、Virtual Boy |
| 世嘉 | Sega Master System、Sega Mega Drive、Sega Game Gear、Sega CD、Sega 32X、Sega Saturn |
| 索尼 | PlayStation、Playstation Portable (PSP) |
| NEC / Hudson Soft | PC Engine / TurboGrafx-16、PC-FX |
| SNK | Neo Geo Pocket / Neo Geo Pocket Color |
| Bandai | WonderSwan / WonderSwan Color |
| Microsoft | DOS |
| 其他 | 3DO、ColecoVision |

> 部分机种（如 NES、PlayStation、Sega CD、PC-FX）需要 BIOS 才能启动（PC Engine CD 游戏需要 System Card，HuCard 游戏无需 BIOS）；另一些机种（如 Arcade、Atari 2600、Nintendo 64、Sega 32X、Virtual Boy、Neo Geo Pocket、WonderSwan）完全不需要 BIOS。核心与 BIOS 不随包提供，请在「游戏模式 → 系统设置」中自行导入；平台在整理模式绑定到上述刮削系统后即可在游戏模式中设为可游玩。

### 技术栈
- Java 17 + Spring Boot 3.2.x
- H2 数据库（嵌入式）
- MyBatis + H2（schema 由幂等 init.sql 管理；Flyway 已禁用）
- HTML5 + JavaScript（无前端框架）
- 内置 EmulatorJS 4.2.3 运行时（GPL-3.0，见 `THIRD-PARTY-NOTICES.md`）
- Docker 支持

### 部署方式

#### 方式一：Docker 部署（推荐）
```bash
docker pull fansmall/frontendkiller:latest

mkdir -p ./data ./roms

docker run -d \
  --name frontend-killer \
  -p 8080:8080 \
  -v ./data:/data \
  -v ./roms:/data/roms \
  -e SPRING_PROFILES_ACTIVE=default \
  -e SERVER_TOMCAT_BASEDIR=/data \
  -e SPRING_RESOURCES_STATIC_LOCATIONS=classpath:/static/,file:/data,file:/data/roms,file:/data/output,file:/data/input \
  -e JAVA_OPTS="-Xmx2g -Xms512m -XX:+UseG1GC" \
  -e PUID=0 -e PGID=0 -e TZ=Asia/Shanghai \
  --restart unless-stopped \
  fansmall/frontendkiller:latest
```

> 可选的额外 ROM 目录：挂载 `-v ./roms2:/data/roms2`、`-v ./roms3:/data/roms3`，并在 `SPRING_RESOURCES_STATIC_LOCATIONS` 中补上 `file:/data/roms2,file:/data/roms3`（下方 Compose 示例已包含）。

#### 方式二：Docker Compose 部署
```yaml
services:
  frontend-killer:
    image: fansmall/frontendkiller:latest
    container_name: frontend-killer
    ports:
      - "8080:8080"
    volumes:
      - ./data:/data
      - ./roms:/data/roms
    environment:
      - SPRING_PROFILES_ACTIVE=default
      - SERVER_TOMCAT_BASEDIR=/data
      - SPRING_RESOURCES_STATIC_LOCATIONS=classpath:/static/,file:/data,file:/data/roms,file:/data/output,file:/data/input
      - JAVA_OPTS=-Xmx2g -Xms512m -XX:+UseG1GC
      - PUID=0
      - PGID=0
      - TZ=Asia/Shanghai
    restart: unless-stopped
```
运行：`docker compose up -d`

#### 方式三：JAR 包运行
需要 Java 17+。
```bash
java -jar webGamelistOper-2.1.jar
```

#### 方式四：Windows EXE（无需 Java）
从 GitHub Releases 下载 EXE 安装包，解压后运行 `Frontend-Killer.exe`。

#### NAS 应用商店（unRAID 与 fnOS）—— 已上线
Frontend-Killer 现已**同时上架 unRAID 应用商店（Community Applications）与飞牛 fnOS 应用中心**——在任一商店中搜索 **Frontend-Killer** 即可安装使用最新版，无需手动配置。

项目也自带 unRAID 模板 `unraid/frontend-killer.xml`，可通过 Community Applications 安装，或手动：Docker → Add Container，镜像 `fansmall/frontendkiller:latest`，端口 `8080`，卷 `<appdata>:/data` 与 `<roms>:/data/roms`，并设置 `PUID=99` / `PGID=100` 以保证 unRAID 共享目录的文件归属正确。

#### 外部工具

镜像已内置 `chdman`（来自 `mame-tools`）、`ffmpeg` 与 `wit`，CHD 压缩、APE/FLAC 音轨还原与 Wii ISO → WBFS 转换开箱可用。JAR / EXE 版请把 `chdman.exe`、`ffmpeg.exe`、`wit.exe` 放进启动目录的 `data/tools/`（Docker 即 `./data/tools/`），或在「工具箱 → ROM 副本 → 外部工具」里填路径。本地匹配用的 libretro-database 放进 `./data/rom-db/rdb` 与 `./data/rom-db/metadat`。

**游戏模式**：EmulatorJS 4.2.3 运行时随程序内置，但**不提供任何核心（Core）与 BIOS 文件**——请自行准备并在「游戏模式 → 系统设置」中导入。Docker 下 BIOS 存放在 `/data/bios`（可用环境变量 `BIOS_PATH` 覆盖目录），核心存放在 `/data/webplayer/cores`；备份 `/data` 即可持久化。详见 `INSTALL_zh.md` 与 `THIRD-PARTY-NOTICES.md`。

### 访问地址
http://localhost:8080 —— 会先进入模式选择页（整理模式 / 游戏模式）

---

## 日本語

### 機能特徴
- **3つのワークモード**：ルート `/` はモード選択ページで、**整理モード**（`/curator`、メタデータ管理）、**ゲームモード**（`/gamemode`、ブラウザでプレイ）、**大画面モード**（`/bigscreen`、v2.1 テスト段階。Steam Deck・Windows ハンドヘルド・DIY 機器向けで、テレビ／TV ボックスではほぼ動作しません）に分かれています
- **ゲームモード——ブラウザで直接プレイ**：EmulatorJS 4.2.3 ランタイムを内蔵し、36 機種に対応。**コア（Core）と BIOS ファイルは一切同梱しません**——ご自身で用意したファイルを本ソフトが識別・正規命名・アーカイブします（複数ファイル / フォルダ / ZIP 対応、MD5 検証付き）
- **ライブラリとプレイページ**：プラットフォームフォルダ、検索、ページ送り、**ホバープレビューカード**（動画 → カバー → システムアイコン、ジャンル / 人数 / 開発元 / 発売元 / 評価 / 説明）、全画面プレイページと起動診断
- **3層設定**：ゲーム設定 > プラットフォーム設定 > システム設定 > 組み込みデフォルト、継承ヒント・コアオプションのマージプレビュー・出所ラベル付き
- ゲームリスト管理（追加、削除、更新、検索）、フィルタリング対応
- v3 テンプレートからのインポート（ES-DE、RetroArch、Pegasus、RetroBat、EmuELEC、Skraper-ES、WebGamelistOper）、データファイルなしのインポート、Libretro Thumbnails インポート
- v3 テンプレートへのエクスポート（ES-DE、RetroArch、Pegasus、RetroBat、EmuELEC、USB Loader GX (Wii)、games + media など）、v3 式エンジン、翻訳バリアントテンプレート、外部ツール（`chdman` / `ffmpeg` / `wit`）対応
- マルチデータソーススクレイピング（ScreenScraper + TheGamesDB）、データソースごとのアカウント管理、統一メディアジョブキュー（3 ゾーンのドラッグ＆ドロップ）、ソース優先メディアディレクトリ構成
- メディアファイル管理（画像、動画、マニュアル）
- プラットフォーム統合とデータ移行
- バックグラウンドタスク管理と進捗追跡
- **ランタイムと環境診断**：EXE / Docker / JAR 形態の自動検出、外部ツール（`chdman` / `ffmpeg` / `wit`）の実実行による検証、ワンクリック環境プリチェック
- 多言語サポート（中国語、英語、日本語）

### ゲームモード対応機種（36 機種）

| メーカー／系譜 | 機種 |
|---|---|
| Atari | Atari 2600、Atari 5200、Atari 7800、Atari Jaguar、Atari Lynx |
| Commodore | Commodore 64、Commodore 128、Commodore Amiga、Commodore PET、Commodore Plus/4、Commodore VIC-20 |
| アーケード | Arcade、MAME |
| 任天堂 | NES / Famicom、SNES、Nintendo 64、Nintendo GameBoy、Nintendo GameBoy Advance、Nintendo DS、3DS、Virtual Boy |
| セガ | Sega Master System、Sega Mega Drive、Sega Game Gear、Sega CD、Sega 32X、Sega Saturn |
| ソニー | PlayStation、Playstation Portable (PSP) |
| NEC / Hudson Soft | PC Engine / TurboGrafx-16、PC-FX |
| SNK | Neo Geo Pocket / Neo Geo Pocket Color |
| Bandai | WonderSwan / WonderSwan Color |
| Microsoft | DOS |
| その他 | 3DO、ColecoVision |

> 一部の機種（NES、PlayStation、Sega CD、PC-FX など）は BIOS が必要です（PC Engine CD のゲームは System Card が必要ですが、HuCard ゲームは不要です）；Arcade、Atari 2600、Nintendo 64、Sega 32X、Virtual Boy、Neo Geo Pocket、WonderSwan などは BIOS 不要です。コアと BIOS は同梱されていません——「ゲームモード → システム設定」からご自身でインポートしてください。整理モードでプラットフォームをこれらのスクレイピングシステムにバインドすると、ゲームモードでプレイ可能に設定できます。

### 技術スタック
- Java 17 + Spring Boot 3.2.x
- H2 データベース（組み込み）
- MyBatis + H2（スキーマは冪等な init.sql で管理、Flyway は無効）
- HTML5 + JavaScript（フロントエンドフレームワークなし）
- EmulatorJS 4.2.3 ランタイム内蔵（GPL-3.0、`THIRD-PARTY-NOTICES.md` 参照）
- Docker サポート

### デプロイ方法

#### オプション1：Docker（推奨）
```bash
docker pull fansmall/frontendkiller:latest

mkdir -p ./data ./roms

docker run -d \
  --name frontend-killer \
  -p 8080:8080 \
  -v ./data:/data \
  -v ./roms:/data/roms \
  -e SPRING_PROFILES_ACTIVE=default \
  -e SERVER_TOMCAT_BASEDIR=/data \
  -e SPRING_RESOURCES_STATIC_LOCATIONS=classpath:/static/,file:/data,file:/data/roms,file:/data/output,file:/data/input \
  -e JAVA_OPTS="-Xmx2g -Xms512m -XX:+UseG1GC" \
  -e PUID=0 -e PGID=0 -e TZ=Asia/Shanghai \
  --restart unless-stopped \
  fansmall/frontendkiller:latest
```

> 追加の ROM フォルダ（任意）：`-v ./roms2:/data/roms2` / `-v ./roms3:/data/roms3` をマウントし、`SPRING_RESOURCES_STATIC_LOCATIONS` に `file:/data/roms2,file:/data/roms3` を追加してください（下の Compose 例には既に含まれています）。

#### オプション2：Docker Compose
```yaml
services:
  frontend-killer:
    image: fansmall/frontendkiller:latest
    container_name: frontend-killer
    ports:
      - "8080:8080"
    volumes:
      - ./data:/data
      - ./roms:/data/roms
    environment:
      - SPRING_PROFILES_ACTIVE=default
      - SERVER_TOMCAT_BASEDIR=/data
      - SPRING_RESOURCES_STATIC_LOCATIONS=classpath:/static/,file:/data,file:/data/roms,file:/data/output,file:/data/input
      - JAVA_OPTS=-Xmx2g -Xms512m -XX:+UseG1GC
      - PUID=0
      - PGID=0
      - TZ=Asia/Shanghai
    restart: unless-stopped
```
実行：`docker compose up -d`

#### オプション3：JARファイル
Java 17+ が必要です。
```bash
java -jar webGamelistOper-2.1.jar
```

#### オプション4：Windows EXE（Java不要）
GitHub Releases から EXE パッケージをダウンロードし、解凍して `Frontend-Killer.exe` を実行してください。

#### NAS アプリストア（unRAID と fnOS）—— リリース済み
Frontend-Killer は現在 **unRAID の Community Applications と fnOS（飞牛）アプリストアの両方に公開**されています。いずれかのストアで **Frontend-Killer** を検索してインストールするだけで最新バージョンを利用でき、手動設定は不要です。

unRAID 用テンプレート `unraid/frontend-killer.xml` も同梱しています。Community Applications から導入するか、手動で Docker → Add Container にイメージ `fansmall/frontendkiller:latest`、ポート `8080`、ボリューム `<appdata>:/data` と `<roms>:/data/roms` を設定し、`PUID=99` / `PGID=100` で unRAID 共有のファイル所有権を合わせてください。

#### 外部ツール

イメージには `chdman`（`mame-tools` 由来）、`ffmpeg`、`wit` が同梱されており、CHD 圧縮、APE/FLAC 音声変換、Wii ISO → WBFS 変換はすぐに使えます。JAR / EXE 版では `chdman.exe`、`ffmpeg.exe`、`wit.exe` を作業ディレクトリの `data/tools/`（Docker では `./data/tools/`）に置くか、ツールボックス（ROM バリアント → 外部ツール）でパスを指定してください。ローカルマッチング用の libretro-database は `./data/rom-db/rdb` と `./data/rom-db/metadat` に置きます。

**ゲームモード**：EmulatorJS 4.2.3 ランタイムは同梱されていますが、**エミュレータのコア（Core）と BIOS ファイルは一切提供しません**——ご自身で用意し、「ゲームモード → システム設定」からインポートしてください。Docker では BIOS は `/data/bios`（環境変数 `BIOS_PATH` でディレクトリを上書き可能）、コアは `/data/webplayer/cores` に保存されます。`/data` をバックアップすれば永続化できます。詳細は `INSTALL.md` と `THIRD-PARTY-NOTICES.md` を参照してください。

### アクセスアドレス
http://localhost:8080 —— まずモード選択ページ（整理モード / ゲームモード）が開きます

---

## Roadmap

### Completed
- [x] Import/export templates: Pegasus, RetroBat, ES-DE, EmuELEC, Lakka, Skraper
- [x] ScreenScraper API integration for game scraping
- [x] v3 template system with expression engine
- [x] Native Windows EXE distribution (jpackage)
- [x] Multi-language support (Chinese, English, Japanese)
- [x] File existence verification
- [x] Background task recovery
- [x] Published to unRAID Community Applications & fnOS app stores
- [x] Game Mode — run games in the browser (bundled EmulatorJS runtime, player-supplied cores and BIOS)
- [x] Big Screen Mode (v2.1, in testing — Steam Deck / handhelds / DIY devices)
- [x] Multi-source scraping (ScreenScraper + TheGamesDB), source accounts and source-first media layout
- [x] Scrape pipeline rewrite — game identity / media asset index / unified media jobs
- [x] Game Service / Agent API v1 and Java SDK ([fkl-sdk](https://github.com/fansmall2008/fkl-sdk))

### Planned
- [ ] Folder export configuration with configurable parent directory levels
- [ ] Advanced game filtering options
- [ ] Statistics dashboard for game collection analytics
- [ ] Additional frontend templates: EmuDeck, Recalbox, Batocera

### Version roadmap (updated 2026-12-18)
- **1.5 (shipped in 2.0.0)** — Automatic runtime detection and external tool detection: check whether external tools such as chdman, ffmpeg and wit are usable, plus environment pre-checks
- **1.6–1.9 (shipped in 2.0.0)** — EmulatorJS integration with related settings and external file import (e.g. BIOS archives and emulator cores supplied by players, recognized and named automatically); **no emulator cores or BIOS are bundled** — players provide these files, FK only offers the auto-import service
- **2.0 (released)** — Game Mode: run games in the browser
- **2.1 (in testing)** — Big Screen mode, multi-source scraping (TheGamesDB), scrape pipeline rewrite, Agent API v1
- Note: the EXE and Docker editions may follow two separate implementation tracks in the future

---

## ✅ New in 1.3

- **🔍 Local ROM Matching (rom_db)** - Import libretro-database (DAT/RDB) and ClrMamePro data to identify ROMs offline before ever hitting ScreenScraper, with incremental merge import and a unified multi-tier matching pipeline
- **⚡ Fast Local Matching** - Whitelisted systems with a reliable in-ROM identifier take the millisecond-level serial / cartridge-header path; everything else falls back to whole-file CRC32, and blacklist systems are blocked to avoid pointless hashing
- **💿 Disc-Based Platform Scraping Overhaul** - Stable identifiers (SYSTEM.CNF, PARAM.SFO, IP.BIN, cartridge headers) instead of fragile whole-file CRC32 for PS1/PS2/PS3, GameCube, Saturn/Mega-CD/Dreamcast, GB/GBC/GBA/N64, NDS/3DS/Wii and more
- **🎯 Fuzzy Match + Manual Confirmation** - Near-miss titles get a candidate list the user confirms before write-back, so nothing is force-matched
- **🐛 Bug Fixes from 1.2** - Including the SsNameNormalizer hang and rich-text i18n flattening that wiped the libretro attribution

## ✅ New in 2.0 & Coming in 2.1

- **1.5 — 🩺 Automatic runtime & external tool detection** (shipped in 2.0.0): check at a glance whether external tools such as chdman, ffmpeg and wit are actually usable, alongside environment pre-checks
- **1.6–1.9 — 🎮 EmulatorJS integration** (shipped in 2.0.0): platform settings and external file import (e.g. BIOS archives); shipped together as 2.0
- **2.0 — 🕹️ Game Mode** (released): run games directly in the browser
- **2.1 — 📺 Big Screen mode** (in testing), multi-source scraping, Agent API v1
- Note: FK does not bundle any emulator cores or BIOS files — players provide their own files, and FK only provides the automatic import service
- Note: the EXE and Docker editions may follow two separate implementation tracks in the future

---

## Development Story

This story begins in 2023. It started as a small script just to quickly convert game collections between Pegasus and ES-DE; but conversion time and automation issues kept driving me crazy, so I turned it into a Java web project deployable on a NAS — a side benefit being a chance to practice Struts. That was the prototype of the software. All that remains today is the idea; the code has been rewritten from scratch many times over.

In 2024, AI became popular. With AI's help I built the second major version, and the software was officially named **webGamelistOper** — the original idea was modest: simply edit and convert game lists across platforms. Features at the time were limited to importing lists for editing and M3U merging.

In 2025, AI-assisted programming went mainstream. After evaluating the options, I used Trae to migrate the codebase entirely to Spring Boot, and the software slowly evolved into a retro game management platform: this period added extensive platform and game editing features, brought ScreenScraper API scraping onto the agenda, and introduced multilingual support with AI translation.

From late 2025 to early 2026, to give users full control over their own import/export needs, we modularized both the import and export pipelines and added customizable templates: we built our own template system supporting parameters, operations, and constants, iterating it all the way to v3 — every field mapping, expression, and output rule now lives in JSON templates while Java only executes them, covering data import/export needs across frontends, devices, and user setups such as Pegasus, ES-DE, RetroBat, EmuELEC, Lakka, and Skraper.

That same year, I kept polishing the ScreenScraper matching, but was never quite satisfied with its speed and hit rate — not a shortcoming of ScreenScraper, but of reality: ROMs are far too poorly standardized. So I added local matching, letting users import libretro-database and ClrMamePro data, and used every trick I could to raise the hit rate. Meanwhile, I switched my development tool to Qoder — no particular reason, it simply gave me the coolest UI proposals. The software therefore went through its second great migration and was renamed **Frontend-Killer**.

Then, in the second half of 2026, came the biggest leap yet: Frontend-Killer **2.0** introduced **Game Mode**. By bundling the EmulatorJS runtime, retro emulation moved into the browser itself — a three-tier settings chain (game > platform > system > built-in defaults), core and BIOS import, a library with hover previews and a fullscreen play page. The root page became a mode selector: Curator Mode for organizing, Game Mode for playing, and Big Screen Mode waiting in 2.1. After all these years of organizing other people's game lists, the software finally learned to play games itself.

I have always strived to improve readability and guidance, even though the features have grown truly convoluted; with the pixel-RPG onboarding guides added in 1.4 and the two-mode split in 2.0, I hope it has become a little easier to read and to get started with.

### Project Scale & Tech Stack

After three rewrites and migrations, as of version 2.0 the codebase looks roughly like this:

| Category | Files | Lines of Code (approx.) |
|---|---|---|
| Java backend sources | 287 | 70,700 |
| HTML / Thymeleaf pages | 25 | 20,300 |
| CSS stylesheets | 24 | 13,700 |
| SQL (schema / migrations / seed data) | 29 | 1,800 |
| Standalone JS scripts | 7 | 5,700 |
| Bundled EmulatorJS 4.2.3 runtime (third-party) | 13 | 8,000 |
| Built-in v3 import/export templates & rules (JSON) | 18 | — |

Core technologies and tools:

- **Backend**: Java 17, Spring Boot 3.2.x, MyBatis, Flyway, embedded H2 database
- **Frontend**: Thymeleaf server-side rendering + vanilla HTML/CSS/JavaScript (no frontend framework)
- **Integrations**: OkHttp (ScreenScraper API), commons-compress / xz (7z, LZMA media extraction), SSE real-time notifications, bundled EmulatorJS 4.2.3 runtime (GPL-3.0)
- **Build & Distribution**: Maven; five release forms — Docker image, executable JAR, jpackage native Windows EXE, fnOS fpk, and unRAID template
- **Development Tools**: Trae (2025 Spring Boot migration) → Qoder (2026 Frontend-Killer rewrite)

### Acknowledgments

Thanks for tolerating this clumsy, convoluted little piece of software. Thanks to ScreenScraper, still dedicated to collecting retro game information; to the libretro team, still curating and updating their database; to the frontend authors, building ever more user-friendly interfaces; and to the players who still love retro games.

Without your effort and support, this idea would never have existed, let alone come this far. One last thing — when am I ever going to find time to organize my own game collection?

---

## 开发故事

这个故事要从 2023 年讲起。最初只是想写个小脚本，快速转换 Pegasus 和 ES-DE 平台的游戏集合；但转换的耗时与自动化问题实在让人抓狂，干脆把它改成了一个可部署在 NAS 上的 Java Web 项目——顺便还能练练 Struts。这便是软件的雏形。虽然如今只剩下理念，代码早已全部重写。

2024 年，AI 开始流行。我借助 AI 建立了第二个大版本，软件正式命名为 **webGamelistOper**——最初的想法很朴素，只是编辑并转换各平台的游戏列表。当时的功能也仅限于导入列表进行编辑、合盘等。

2025 年，AI 编程逐渐普及。我评估后借助 Trae 将代码彻底迁移到 Spring Boot 架构，软件也慢慢演变成一个复古游戏管理平台：这一时期加入了大量平台与游戏的修改功能，ScreenScraper 接口刮削被正式列入议程，还新增了多语种支持与 AI 翻译。

2025 年末到 2026 年上半年，为了解决用户自定义导入导出的需求，我们把导入和导出功能全部模块化，加入了模板自定义功能：自建了一套支持参数、操作、常量的可定制模板系统，并一路迭代到 v3 版本——所有字段映射、表达式和落盘规则都写在 JSON 模板里，Java 只负责执行，如今已能覆盖 Pegasus、ES-DE、RetroBat、EmuELEC、Lakka、Skraper 等各种前端与设备的数据导入导出需求。

也是在这一年，我一方面持续打磨 ScreenScraper 接口的匹配，但对速度和命中率始终不太满意——这不是 ScreenScraper 的问题，而是 ROM 标准化程度过低等现实所致的——于是增加了本地匹配功能，允许用户导入 libretro-database 以及 ClrMamePro 数据，并用各种手段提升匹配命中率。另一方面，我把开发工具换成了 Qoder：没什么特别针对性的考量，只是它给出的 UI 方案最酷。软件也因此进行了第二次大迁移，名字改成了 **Frontend-Killer**。

2026 年下半年，软件迎来了最大的一次跨越：Frontend-Killer **2.0** 加入了**游戏模式**。我们把 EmulatorJS 运行时内置进来，将复古模拟器搬进了浏览器——三层设置链（游戏 > 平台 > 系统 > 内置默认）、核心与 BIOS 导入、悬停预览游戏库与全屏播放页。根地址变成了模式选择页：整理模式负责整理，游戏模式负责游玩，大屏幕模式则在 2.1 等待登场。折腾了这么多年别人的游戏列表，软件终于也学会自己玩游戏了。

我一直致力于增加软件的可读性和引导，但功能实在太过繁杂；借 1.4 版加入的像素 RPG 引导系统与 2.0 版的双模式拆分，希望它变得好读一点，也好上手一点。

### 项目规模与技术栈

历经三次重写与迁移，截至 2.0 版本，代码规模大致如下：

| 类别 | 文件数 | 代码行数（约） |
|---|---|---|
| Java 后端源码 | 287 | 70,700 |
| HTML / Thymeleaf 页面 | 25 | 20,300 |
| CSS 样式 | 24 | 13,700 |
| SQL（Schema / 迁移 / 种子数据） | 29 | 1,800 |
| 独立 JS 脚本 | 7 | 5,700 |
| 内置 EmulatorJS 4.2.3 运行时（第三方） | 13 | 8,000 |
| 内置 v3 导入导出模板与规则（JSON） | 18 | — |

核心技术与工具：

- **后端**：Java 17、Spring Boot 3.2.x、MyBatis、Flyway、H2 嵌入式数据库
- **前端**：Thymeleaf 服务端渲染 + 原生 HTML/CSS/JavaScript（无前端框架）
- **集成**：OkHttp（ScreenScraper API）、commons-compress / xz（7z、LZMA 媒体解压）、SSE 实时通知、内置 EmulatorJS 4.2.3 运行时（GPL-3.0）
- **构建与分发**：Maven；Docker 镜像、可执行 JAR、jpackage 原生 Windows EXE、飞牛 fnOS fpk、unRAID 模板五种形态
- **开发工具**：Trae（2025 Spring Boot 迁移期）→ Qoder（2026 Frontend-Killer 重构期）

### 致谢

感谢大家能容忍我这个蹩脚又繁杂的小软件。感谢仍然致力于复古游戏信息收集的 ScreenScraper，依然在做数据整合更新的 libretro 小组，致力于做出各种方便用户的前端的作者们，以及依然对复古游戏怀有热爱的玩家们。

没有你们的付出与支持，我们不会有这个想法，更走不到今天这一步。最后我就想问一句，我自己的游戏啥时候能整理一下啊。


---

## 開発ストーリー

この物語は2023年に始まりました。最初はPegasusとES-DEのゲームコレクションを素早く変換する小さなスクリプトを書くつもりでしたが、変換時間と自動化の問題に耐えかねて、NASにデプロイできるJava Webプロジェクトに作り替えました——ついでにStrutsの練習にもなりました。これがソフトウェアの雛形です。今日残っているのは理念だけで、コードはすでに完全に書き直されています。

2024年、AIが流行し始めました。AIの助けを借りて第二のメジャーバージョンを構築し、ソフトウェアは正式に**webGamelistOper**と名付けられました——当初のアイデアはシンプルで、各プラットフォームのゲームリストを編集・変換することだけでした。機能もリストのインポート編集やM3Uマージ程度のものでした。

2025年、AIプログラミングが普及し始めました。検討の末、Traeを使ってコードをSpring Bootアーキテクチャへ全面的に移行し、ソフトウェアは徐々にレトロゲーム管理プラットフォームへと進化していきました：この時期にプラットフォームとゲームの編集機能が大幅に追加され、ScreenScraper APIによるスクレイピングが正式に計画に組み込まれ、多言語対応とAI翻訳も追加されました。

2025年末から2026年前半にかけて、ユーザー自身のインポート・エクスポート需求に応えるため、インポートとエクスポートの両機能をモジュール化し、テンプレートのカスタマイズ機能を追加しました：パラメータ・演算・定数をサポートする独自のカスタマイズ可能なテンプレートシステムを構築し、v3まで進化させました——すべてのフィールドマッピング、式、出力ルールはJSONテンプレートに記述し、Javaは実行のみを担当します。現在ではPegasus、ES-DE、RetroBat、EmuELEC、Lakka、Skraperなど、さまざまなフロントエンド・デバイス・ユーザー環境のデータインポート・エクスポートをカバーしています。

同年、ScreenScraperのマッチングを継続して磨いていましたが、速度と命中率にはいま一つ納得できませんでした——これはScreenScraperの問題ではなく、ROMの標準化度が低すぎるという現実に起因するものです——そこでローカルマッチング機能を追加し、libretro-databaseやClrMameProのデータをインポートできるようにし、さまざまな手段で命中率を高めました。一方で、開発ツールをQoderに切り替えました：特に戦略的な理由はなく、提示されたUI案が一番かっこよかったからです。ソフトウェアはこれにより二度目の大移行を行い、名前は**Frontend-Killer**に変更されました。

2026年後半、ソフトウェアは最大の飛躍を遂げました：Frontend-Killer **2.0** で**ゲームモード**を追加。EmulatorJS ランタイムを内蔵し、レトロエミュレーションをブラウザへ持ち込みました——3層の設定チェーン（ゲーム > プラットフォーム > システム > 組み込みデフォルト）、コアと BIOS のインポート、ホバープレビュー付きライブラリ、全画面プレイページ。ルートはモード選択ページとなり、整理モードは整理を、ゲームモードはプレイを担当し、大画面モードは 2.1 で登場予定です。長年他人のゲームリストを整理してきたソフトウェアが、ついに自分でもゲームを遊べるようになりました。

可読性とガイドの向上にずっと努力してきましたが、機能は相変わらず入り組んでいます；1.4版で加わったピクセルRPG風ガイドツアーと 2.0版の2モード分割によって、少しは読みやすく、少しはとっつきやすくなったのではないかと思います。

### プロジェクト規模と技術スタック

三度の書き直しと移行を経て、2.0時点のコード規模はおよそ下の表のとおりです：

| 種別 | ファイル数 | コード行数（約） |
|---|---|---|
| Java バックエンドソース | 287 | 70,700 |
| HTML / Thymeleaf ページ | 25 | 20,300 |
| CSS スタイル | 24 | 13,700 |
| SQL（スキーマ / マイグレーション / シードデータ） | 29 | 1,800 |
| 単独JSスクリプト | 7 | 5,700 |
| 内蔵 EmulatorJS 4.2.3 ランタイム（サードパーティ） | 13 | 8,000 |
| 内蔵 v3 インポート・エクスポートテンプレートとルール（JSON） | 18 | — |

主要な技術とツール：

- **バックエンド**：Java 17、Spring Boot 3.2.x、MyBatis、Flyway、H2組み込みデータベース
- **フロントエンド**：Thymeleaf サーバーサイドレンダリング + ネイティブ HTML/CSS/JavaScript（フロントエンドフレームワークなし）
- **統合**：OkHttp（ScreenScraper API）、commons-compress / xz（7z、LZMAメディア展開）、SSEリアルタイム通知、内蔵 EmulatorJS 4.2.3 ランタイム（GPL-3.0）
- **ビルドと配布**：Maven。Dockerイメージ、実行可能JAR、jpackageネイティブWindows EXE、fnOS fpk、unRAIDテンプレートの5形態
- **開発ツール**：Trae（2025年 Spring Boot移行期）→ Qoder（2026年 Frontend-Killer再構築期）

### 謝辞

この不格好で入り組んだ小さなソフトウェアを容忍していただき、ありがとうございます。レトロゲーム情報の収集に今も取り組むScreenScraper、データの統合更新を続けるlibretroチーム、使いやすいフロントエンドを作り続ける作者たち、そしてレトロゲームを愛し続けるプレイヤーのみなさんに感謝します。

みなさんの尽力と支援がなければ、このアイデアは生まれず、今日までの道もありませんでした。最後にひとことだけ——自分のゲームコレクションはいつ整理できるのだろう？

---

**Version**: 2.1

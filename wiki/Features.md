# Features

Frontend-Killer is a self-hosted web application (Spring Boot + H2) with three working modes, entered from the mode select page at `/`:

- **Curator Mode** (`/curator`) — manage and process your game library
- **Game Mode** (`/gamemode`) — play games directly in the browser (EmulatorJS)
- **Big Screen Mode** (`/bigscreen`) — gamepad-driven full-screen experience for handhelds / DIY arcade / thin clients

## Game Library Management (Curator Mode)

- **Platforms**: create, edit, delete, merge platforms; platform-scoped scraping; platform statistics
- **Games**: browse, search, filter (platform, developer, genre, scrape status, …), edit single game, batch edit, batch delete, batch migrate
- **Game details**: name / translated name, description / translated description, developer, publisher, genre, players, rating, release date, language, region, sort name, parent ROM, CRC, disc serial, `gameId` (source ID), media paths
- **Scrape status**: per-game scrape state and media completeness, conflict markers

## Data Import

v3 JSON templates live in `data/rules/import/` (and `rules/import/` in the repository). Built-in import templates:

| Template | Data file | Notes |
|---|---|---|
| `esde-v3` | `gamelist.xml` | EmulationStation / ES-DE, media in `downloaded_media` layout |
| `retroarch-v3` | `gamelist.xml` + `.lpl` | RetroArch playlist / thumbnails layout |
| `pegasus-v3` | `metainfo.txt` (Pegasus) | Pegasus metadata |
| `retrobat-v3` | `gamelist.xml` | RetroBat / EmulationStation |
| `emuelec-v3` | `gamelist.xml` | EmuELEC |
| `skraper-es-v3` | `gamelist.xml` | Skraper-ES output |
| `webgamelistoper-v3` | JSON | Frontend-Killer native full export (lossless round-trip) |

Other import paths:

- **Scan without data file** — scan ROM folders and create games from filenames; media can be matched by template rules
- **Libretro Thumbnails import** — import `Named_Boxarts` / `Named_Snaps` / `Named_Titles` / `Named_Logos` packs into the media cache
- **Multi-file sets** — `.m3u` playlists expand into multiple game entries

See [Import](Import) and `docs/v3-templates-cn.md` / `docs/v3-import-template-guide-cn.md` for the template format reference.

## Data Export

v3 export templates live in `data/rules/export/`. Built-in export templates:

| Template | Notes |
|---|---|
| `esde-v3` | ES-DE `gamelist.xml` + `downloaded_media/` |
| `esde-v3-translated` | ES-DE using translated name/description |
| `retroarch-v3` | RetroArch `gamelist.xml` |
| `retroarch-folder-v3` | RetroArch folder layout |
| `pegasus-v3` | Pegasus `metainfo` |
| `pegasus-v3-translated` | Pegasus with translations |
| `retrobat-v3` | RetroBat / EmulationStation |
| `emuelec-v3` | EmuELEC |
| `usbloadergx-wii-v3` | USB Loader GX (Wii, DiscID naming, WBFS split) |
| `games-media-v3` | Bare ROM + media folder layout (no gamelist) |

Export options include: ROM copying (with `.m3u` / `.cue` handling, optional WBFS split), media copying with optional resize, game list generation, per-template actions (e.g. `format-convert`: chdman/ffmpeg/ciso/ECM, `wbfs-split`), language selection for `-translated` templates, and external tool availability checks (chdman / ffmpeg / wit).

## Multi-source Scraping (2.1)

- **Sources**: ScreenScraper (SS) and TheGamesDB (TGDB), registered through `MediaSourceProvider` SPI
- **Accounts** (`media_source_account`): multiple accounts per source, encrypted credentials, enable/disable, default per source, connection test, per-account concurrency (TGDB 1–10, default 5; SS uses server `maxThreads`)
- **Source options** driven by `SourceDescriptor.optionsSchema` — the scrape dialog renders source-specific options automatically
- **Three-zone media job queue** (`/curator/media-download`, `/api/media-jobs`): running / pending / stopped, drag-and-drop reorder, per-account parallelism (one RUNNING job per account), stop/resume/delete (optionally delete downloaded files), `pause-all` / `resume-all`
- **Game identity** (`game_identity` / `identity_key` = serial → crc32 → stem, `identity_source_id`) and media asset index (`media_asset`)
- **Media layout** — source-first: `data/scraper/games/ss/{sys}/{ssGameId}/`, `tgdb/{sys}/{tgdbId}/`, `local/{sys}/{stem}/`, `libretro/...`
- **Quota tracking** per account (SS daily / TGDB monthly) with reset time shown in the media page
- **Libretro Thumbnails import** and **relink media cache** (single game / batch / whole platform, choose source, overwrite or fill-missing only)
- **Quota-aware errors**: exhausted quota / invalid credentials force-stop the job with a clear message (failed URLs are preserved for retry)

## Media & Cache Tools

- Media path migration notice on the home page after upgrading to 2.1 (H2 backup → move folders → rewrite `media_asset.file_path` → marker `media_path_source_ns_v1`; one-time ack via `POST /api/system/media-path-migration/ack`)
- Cache cleanup (`/api/settings/cache`): remove downloaded media files / orphan cache with explicit scope; never deletes platform/game rows, text info, `field_translation` or rom-db
- ROM variants (`/api/variants`): generate derived ROM copies (e.g. patched/trimmed), CHD compression via chdman
- Tools: DAT generation (`/api/tools/dat`), column tools (`/api/tools/column`), file hashing, ROM DB import

## Data Translation

- **UI languages**: 简体中文 / English / 日本語 (`src/main/resources/static/locales/*.json`)
- **Game-field translation tool** (`/curator/tools` → Translation): batch-translate game `name` / `desc` and ROM-DB `game_name` into a target language using pluggable engines (any OpenAI-compatible endpoint, or raw JSON service definitions); results stored in `field_translation`
- Engines are configured at `data/rules/translation-config.json` (managed from the UI; API keys stored in `variables`)

See [Translation](Translation).

## Game Mode (2.0+)

- Browser-based play with **EmulatorJS** (GPL-3.0 runtime)
- **36 supported systems** (2.0.2 added NGP, PCE, PCFX, WS, DOS)
- **Bring-your-own cores** (`data/webplayer/cores`, env `WEBPLAYER_CORES_PATH`) and **BIOS** (`data/bios/{systemKey}/`, env `BIOS_PATH`); the software does not distribute cores or BIOS
- **BIOS & core options** — global BIOS batch import (files / folders / ZIP, MD5 + filename recognition, green/yellow/red status) and per-system BIOS groups / core-option dropdowns
- **Platform folders** — multi-level custom folders in the My Platforms / Choose Platform pages
- **Multi-threaded cores** (e.g. PSP) — playback pages send COOP/COEP headers so `SharedArrayBuffer` is available
- BIOS soft validation with warnings, force-launch option; 2.0.1 can fetch a core from the official CDN when forced
- **Three-tier settings**: game > platform > system > built-in default (inherited)
- Hover preview in the game list, save states, gamepad support

## Big Screen Mode (2.0.3+)

- TV / console-style full-screen UI driven by gamepad or keyboard (`bigscreen.html`, `bigscreen-gamepad.js`, `bigscreen-nav.js`)
- Optimized for Steam Deck / handhelds / DIY cabinets / thin clients; a regular TV browser may not be supported
- Shares the same game library, cores, BIOS and media as Game Mode

## Access Authentication & Security (2.0.3+)

- Password login for all pages and business APIs; `FK_AUTH` cookie (HttpOnly, SameSite=Lax, 30-day sliding); sessions revoked on restart
- Password stored in `data/config/access.properties` (auto-generated on first start or from `FK_ACCESS_PASSWORD`)
- **Localhost is no longer exempt by default** (`app.auth.localhost-bypass=false`); set `APP_AUTH_LOCALHOST_BYPASS=true` only if you explicitly want local bypass (not recommended)
- Mode select page displays a LAN-only warning; H2 console is disabled by default (`H2_CONSOLE_ENABLED=true` to enable temporarily)
- Local shutdown endpoint `/api/system/local-shutdown` protected by guardian token (`FK_GUARDIAN_TOKEN`), used by the guardian EXE

## Game Service / Agent API v1 (2.1)

- **Admin side** (`/curator/system-settings` → Game Service tab, `/api/agent-admin`): enable/disable the service, generate pair codes, view/manage devices (rename, rotate token, revoke), manual device creation
- **Endpoint side** (`/api/agent/v1`, `Authorization: Bearer fka_...`): register (anonymous pair-code flow), meta, heartbeat, platforms (+icon, BIOS), games, game detail, game files, file download (Range/ETag/304/416), media
- Java SDK 0.1.0 available at [fansmall2008/fkl-sdk](https://github.com/fansmall2008/fkl-sdk); contract in `docs/agent-api-v1.md`

## Auxiliary Pages

- **Dashboard** (`/curator`) — overall statistics, quick actions, media path migration notice
- **Task management** — background tasks list and progress
- **Log viewer** — tail application logs
- **Temporary subsets** — snapshot a filtered subset of games, edit inside the subset, sync back to the original platform
- **Platform merge** — merge duplicate platforms / migrate games between platforms
- **System tools / runtime instance** — detect runtime paths and external tools (chdman / ffmpeg / wit), environment preflight, diagnostics
- **Settings tabs** — General (runtime info, env preflight, language, theme, sound), Appearance, Scrape & Media (source accounts, Libretro import, field display, ROM DB import), Data & Maintenance (backup/restore, DB management, cache cleanup), Game Service (Agent)

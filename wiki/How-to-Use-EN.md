# How to Use: From Import to Export

This guide walks through the complete Frontend-Killer 2.1 data pipeline, from getting data in to exporting it for your frontend. The UI is available in 简体中文 / English / 日本語.

> After first start you must log in (see [Configuration](Configuration)). After login you land on the mode select page at `/`:
> - **Curator Mode** `/curator` — import, scrape, edit, export
> - **Game Mode** `/gamemode` — play in the browser (2.0+)
> - **Big Screen Mode** `/bigscreen` — full-screen gamepad UI for handhelds / DIY arcades / thin clients (2.0.3+)

---

## 📥 Stage 1: Getting Data

### 1.1 Importing Games

Open **Curator Mode → Data Import**. There are two import methods:

#### Method 1: Template (recommended)

Uses a **v3 JSON import template** (`data/rules/import/`, repository source `rules/import/`) to parse the data file and match media files by template rules.

**Built-in templates**: ES-DE (`esde-v3`), RetroArch (`retroarch-v3`), Pegasus (`pegasus-v3`), RetroBat (`retrobat-v3`), EmuELEC (`emuelec-v3`), Skraper-ES (`skraper-es-v3`), WebGamelistOper (`webgamelistoper-v3`, lossless round-trip).

**Features**: flexible, user-editable JSON, complex media matching, `.m3u` multi-disc expansion.

> Reference: `docs/v3-templates-cn.md`, `docs/v3-import-template-guide-cn.md`

#### Method 2: No data file

For plain ROM collections without a gamelist file. Games are created from filenames only; metadata can be filled later by scraping.

> Importing automatically creates (or reuses) the platform — no need to create it beforehand.

### 1.2 Scraping Metadata & Media (multi-source, 2.1)

**Entry points**: the **Scrape** button on the platform / game list pages (first choose **source + account**, then source-specific options), or the **Media Download** job page (`/curator/media-download`).

- **Sources**: ScreenScraper (SS) and TheGamesDB (TGDB). Add accounts in **Settings → Scrape & Media → Source accounts** (multiple accounts per source, encrypted credentials, default / enable / test).
- **Concurrency**: SS uses server `maxThreads`; TGDB account concurrency is 1–10 (default 5). One RUNNING job per account; different accounts run in parallel.
- **Job page**: three zones (Running / Pending / Stopped) with drag-and-drop; stop, resume, delete (optionally deleting downloaded files), pause-all / resume-all; each card shows source + account + quota (SS daily / TGDB monthly).
- **Media layout (source-first)**: `data/scraper/games/ss/{sys}/{ssGameId}/`, `tgdb/{sys}/{tgdbId}/`, `local/{sys}/{stem}/`, `libretro/...`. On the first 2.1 start the old layout is migrated automatically (H2 backed up to `data/backup/pre-media-path-*.zip` first); the dashboard shows a one-time migration notice that can be acknowledged via `POST /api/system/media-path-migration/ack`.

### 1.3 Media Cache Tools

- **Relink media cache**: single game / batch / whole platform, choose a source, fill missing by default (overwrite optional).
- **Libretro Thumbnails import**: import `Named_Boxarts` / `Named_Snaps` / `Named_Titles` / `Named_Logos` packs into the cache (does not change game fields; use relink afterwards).
- **Cache cleanup**: Settings → Data & Maintenance → Cache cleanup removes downloaded media / orphan cache by scope; it never deletes platform/game rows, text info, `field_translation` or rom-db.

---

## 🔧 Stage 2: Processing Data

### 2.1 Platforms

| Action | Description |
|--------|-------------|
| View | Platform details and game list |
| Edit | Name, paths, bound system, etc. |
| Delete | Delete platform and its games (media cache on disk is kept) |
| Scrape | Start scraping / media jobs for the platform (choose source + account in 2.1) |
| Split / Merge | Platform merge and create subsets by condition |

### 2.2 Editing Games

- The game list supports search, filters (platform, developer, genre, scrape status, …), batch edit, batch delete and batch migrate.
- The game edit page edits name / translated name, desc / translated desc, developer, publisher, genre, players, rating, release date, language, region, sort name, media paths, etc.
- **Temporary subsets** let you snapshot filtered games, edit inside the subset and sync back without touching the original data.

### 2.3 Data Cleaning

- Filter invalid games (e.g. missing files) and delete them.
- Search for duplicates or inconsistent names.

### 2.4 Translating Game Information

- **Toolbox → Translation** (`/curator/tools`): batch-translate game `name` / `desc` and ROM-DB `game_name` into a target language; results go to `field_translation`.
- Configure engines first (any OpenAI-compatible endpoint or raw JSON service); stored in `data/rules/translation-config.json`.
- Export templates `esde-v3-translated` / `pegasus-v3-translated` let you pick a language for translated fields.

---

## 📤 Stage 3: Exporting Data

### 3.1 Choose an Export Template

Built-in v3 templates (`data/rules/export/`):

| Template | Target | Notes |
|----------|--------|-------|
| ES-DE (`esde-v3` / `esde-v3-translated`) | PC / Linux / handhelds | `gamelist.xml` + `downloaded_media/`, translated variant |
| RetroArch (`retroarch-v3` / `retroarch-folder-v3`) | Multi-platform | `gamelist.xml` / folder layout |
| Pegasus (`pegasus-v3` / `pegasus-v3-translated`) | Multi-platform | Pegasus metainfo, translated variant |
| RetroBat (`retrobat-v3`) | Windows | RetroArch integration |
| EmuELEC (`emuelec-v3`) | Embedded | Multi-emulator |
| USB Loader GX (`usbloadergx-wii-v3`) | Wii | DiscID naming, WBFS split (needs wit) |
| `games-media-v3` | Generic | ROM + media folders only, no gamelist |

### 3.2 Export Options

1. Click **Export** in the sidebar
2. Select platforms / game scope
3. Select the template
4. Set the output directory (default `data/output`)
5. Choose content: game list file, media files, ROM files (as supported by the template)
6. Advanced: media resize rules, `.m3u` / `.cue` handling, template actions (`format-convert`: chdman / ffmpeg / ciso / ECM; `wbfs-split`), export language

### 3.3 Run the Export

1. Click **Start Export**
2. Watch progress and results
3. Check the output directory and logs

> External tools (chdman / ffmpeg / wit) are configured in **Settings → General → Environment preflight** or the toolbox. Missing tools make the related export actions unavailable with a clear warning.

---

## 🕹️ Stage 4: Other Working Modes

### 4.1 Game Mode (2.0+)

- Open `/gamemode`; a platform maps to a WebPlayer system via its bound scraper system (36 systems).
- Multi-level platform folders, global BIOS batch import (files / folders / ZIP) and per-system BIOS groups / core-option dropdowns.
- Bring your own cores (`data/webplayer/cores`) and BIOS (`data/bios/{systemKey}/`) — not provided by this software.
- Three-tier settings: game > platform > system > built-in default.

### 4.2 Big Screen Mode (2.0.3+)

- Open `/bigscreen`: full-screen gamepad/keyboard navigation for Steam Deck / handheld / DIY arcade / thin client setups.

### 4.3 Game Service / Agent (2.1)

- **Settings → Game Service**: enable the service, generate pair codes (a new code invalidates the old one), manage devices (rename / rotate token / revoke).
- Remote FK Agent devices pair with `POST /api/agent/v1/register` + pair code, then use a Bearer token for platforms, games, ROM files and media. Contract: `docs/agent-api-v1.md`; Java SDK: fkl-sdk repository.

---

## ⚙️ Stage 5: Application Settings

- **General**: runtime info, environment preflight (chdman / ffmpeg / wit), language, themes, sound.
- **Scrape & Media**: source accounts (add ScreenScraper / TheGamesDB), Libretro Thumbnails import, game list display, ROM identification DB (DAT) import.
- **Data & Maintenance**: backup / restore / initialize database, cache cleanup.
- **Game Service**: Agent service toggle and device management.
- **About**: version and third-party notices.

---

## 🔄 Pipeline Overview

```
Get data → Scrape metadata/media → Process → Export → Deploy
    ↓               ↓                 ↓         ↓
 Template       source+account     edit/      template
 No-data scan   three-zone jobs    translate  options
 Libretro       relink cache       subsets    run export
```

## 📚 Related Docs

- [Installation](Installation)
- [Configuration](Configuration)
- [Features](Features)
- [Import Templates](Import) / [Export Rules](Export)
- [Translation Config](Translation)
- [Troubleshooting](Troubleshooting)

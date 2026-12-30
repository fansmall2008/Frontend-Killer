# 17 · System Settings & Personalization

> System Settings is the software's "control panel": language, theme, sound effects, scraping account, caching strategy, list appearance, and most importantly — database backup / restore / initialize all live here. This chapter explains each block, flagging the irreversible dangerous operations.

**Entry**: sidebar **System Settings** ⚙️ (SYSTEM group)

---

## 17.1 Page Overview

The System Settings page is divided from top to bottom into blocks:

1. Runtime environment
2. Environment check
3. Language settings
4. 🎨 Theme pack settings
5. 🔊 Sound effect settings
6. ScreenScraper settings
7. Game info caching
8. Game list display settings
9. Database backup ⚠️ (includes the dangerous initialize operation)

Each block is explained below.

---

## 17.2 Runtime Environment

The **Runtime Environment** block at the top of the page confirms **which form the software is running as** and lets you correct auto-detection.

| Control | Description |
|---|---|
| **Current detection** | e.g. `DOCKER · Auto-detected · env FK_DEPLOYMENT=docker`, showing the effective form, source and evidence |
| **Runtime form** | `Auto-detect (recommended)` / `Windows EXE` / `Docker` / `JAR`; only needed when auto-detection is wrong |
| **Save settings** | Takes effect immediately; subsequent pages and feature gating use the new form |

Detection order:

1. `jpackage.app-path` system property → **EXE** (Windows installer)
2. `FK_DEPLOYMENT` environment variable → its value (the official image sets `docker`)
3. `/.dockerenv` or cgroup marker → **Docker**
4. None of the above → **JAR** (fallback)

> Manual override only affects UI hints and feature gating; it **does not change data directories or the database location**.
>
> The About page shows the same **read-only** runtime information and offers **Export diagnostics**; attach that JSON when reporting an issue (it contains no credentials).

---

## 17.3 Environment Check

**Environment Check** confirms that the **external tools and runtime directories** are ready before exporting/converting, so you don't discover a missing tool halfway through.

| Item | Description |
|---|---|
| **External tools** | chdman (CHD compression), ffmpeg (APE/FLAC audio restore), wit (Wii ISO→WBFS); shows availability, version and effective path |
| **Runtime directories** | data / rules / import templates / export rules / roms / output / variants (required); tools / data/tools (optional external tool locations) |

- Click **Run Check**; results are marked OK / Failed / Optional, with the reason for failures (directory not found, not readable/writable, less than 1 GB free, non-ASCII path).
- tools and data/tools are the two optional locations for external tools (use either one, or neither): the portable Windows build uses tools/ next to the program, Docker/NAS uses data/tools/; when missing they show as Optional, not as a failure.
- The check is **read-only**: no directories are created and no settings are changed.
- External tool paths are configured in **Tools → External Tools**; **Save & Verify** runs the tool first and **rejects the save if it cannot run**, showing the reason (clearing the input returns to auto-detect and is always allowed).
- Availability is based on **actually running the tool**: a present file missing its dependencies (e.g. wit without cygwin1.dll) is still reported as unavailable.

> Export destination directories are not part of this check (each export task validates its own).

---

## 17.4 Language Settings

- **Choose language**: Chinese / English / Japanese (three choices).
- After switching, **you must refresh the page for it to take effect** (the page hints at this).
- Site-wide text uses a unified i18n mechanism, covering all three languages.

> You can also quickly switch language from the top bar (see `03`).

---

## 17.5 Theme Pack Settings 🎨

- The page shows available theme packs as a **card grid**; click to switch.
- A theme pack changes the interface's **colors, fonts, and sound effects** together.
- Theme files live in the `data/themes/` directory (you can put custom themes there).

---

## 17.6 Sound Effect Settings 🔊

- **Enable UI sound effects**: master switch.
- **Master volume**: slider 0 ~ 100, default 50%.
- **Per-event sounds**: an on/off for each event; **click to preview**.
- Sound effects are synthesized by the **Web Audio API** by default — no audio files needed; custom themes can place mp3/wav in the theme directory.

---

## 17.7 Scraping & Media (scrape source accounts)

The **Source Accounts** section under "System Settings → Scraping & Media" is the **key prerequisite** for the scraping feature to work (see `11`):

| Control | Description |
|---|---|
| **+ Add Account** | Choose a source (ScreenScraper / TheGamesDB) and add an account; multiple accounts per source are supported |
| **Username / Password (or API key)** | ScreenScraper account credentials; for TheGamesDB enter your own API key |
| **Set default** | Pick the default account for that source |
| **Test** | Verify credentials and refresh quota |
| **Fetch system list** | Since 2.1 the scraper system dictionary is built in read-only — normally not needed |

> **Guest mode**: ScreenScraper works without an account, but there's a limit of about **20000** requests per day, easy to hit. For stable scraping and a higher limit, register a free account at [ScreenScraper.fr](https://www.screenscraper.fr/) and fill it in.
>
> A ScreenScraper config saved by older versions in System Settings is auto-migrated into the first SS account on the first start after upgrade.
>
> The home page has an environment self-check: when no scrape source account is configured, it pops a "scraper not ready" warning and guides you here to configure (see `05`).

---

## 17.8 Game Info Caching (arcade only)

- The **Auto-cache game info** checkbox is **off by default**.
- When enabled: successfully scraped **arcade** games cache the full info returned by ScreenScraper locally, so export can **automatically find parent ROMs** (clone dependencies) based on it.
- ⚠️ Cost: it **uses up part of your request quota**. Only recommended if you play arcade and need to handle parent/child ROM relationships.

> The first time the software runs it pops a dialog asking whether to enable this (see `03`, "Guidance Node Inventory" E3/N23); if you didn't think it through then, you can change it here later.

---

## 17.9 Game List Display Settings

- **Game list icon field**: decides which image each row in the game list shows. There are many options (~20); common ones:

  | Option | Meaning |
  |---|---|
  | Cover image (image) | Default cover |
  | Wheel icon (wheel / wheel-carbon / wheel-steel) | Game logo |
  | Box (box-2D / box-2D-back / box-3D / box-2D-side) | Box front/back/3D/side |
  | Screenshot (ss) / Title screen (sstitle) | Game screen |
  | Banner / poster / fanart | Promotional art |
  | Others | logo, thumbnail, bezel, panel, steam, steamgrid, etc. |

- After setting, **you must refresh the page for it to take effect**.
- ⚠️ Note: if a game **has no media of the selected type**, the icon slot will show **blank**. So if you pick wheel but never downloaded wheels, it'll be all empty.

---

## 17.10 Database Backup ⚠️ (key section, includes dangerous operations)

This block manages your data safety; the three buttons have very different consequences:

| Button | Function | Risk |
|---|---|---|
| **Back up database** | Package the current data as a backup (select/manage in the backup list below) | 🟢 safe, recommended often |
| **Restore database** | **Overwrite** the current data with a backup (deletes existing tables then imports) | 🟠 high — current data is replaced |
| **Run initialize** | **Rebuild the table structure and clear all data** | 🔴 very high — **irreversible**, all data gone |

The page states clearly:

> Running database initialization will rebuild the table structure and clear all data. **This operation is irreversible — proceed with caution!**

**Recommendations**:
- Before any risky big operation (platform merge, bulk delete, restore, initialize), **click "Back up database" first**.
- Think before **restoring**: it overwrites the current data with the backup; changes newer than the backup will be lost.
- **Initialize** is basically a "factory reset" — only use it when you truly want to clear and start over, and **always back up first**.

> These three operations (especially initialize/restore) are recorded high-priority guidance points ("Guidance Node Inventory" N20): in the future we may strengthen confirmation (e.g., typing a confirmation word) to prevent misclicks.

---

## 17.11 Typical Uses

- **First time**: System Settings → Scraping & Media → Source Accounts: add an account → test (scraping prerequisite; the system dictionary is built in).
- **Want a change of mood**: switch theme pack / adjust sounds / change the list icon field.
- **Before a big move**: back up the database first.
- **Messed up and want to roll back**: restore from the backup list (confirm the backup is the version you want first).
- **Multilingual users**: switch language → refresh.
- **Before exporting/converting**: run the check in System Settings to confirm tools and directories are ready.
- **Check the runtime form / report an issue**: see Runtime Environment on the About page, then click Export diagnostics.

---

## 17.12 Next Steps

- After configuring the scraping account, how to scrape → `11 Auto Scraping`
- How backup/restore pairs with merging → `13 Platform Merge`
- How to download the media types for list icons → `12 Media File Management`

# 03 · Interface & Navigation

> This chapter introduces the overall UI layout and where every page lives, so you "know where to click when you want a feature".

---

## 3.1 Overall Layout

Opening the root address (`http://localhost:8080`) first shows the **mode select page** (`/`) — not part of the three-area layout below, but three cards:

| Card | Takes you to | Notes |
|---|---|---|
| **Curator Mode** (`/curator`) | Manage your game library: import data, scrape metadata, organize media and export | The UI described in 3.2–3.6 of this chapter |
| **Game Mode** (`/gamemode`) | Play games directly in the browser | Independent UI, see `20 Game Mode` |
| **Big Screen Mode** (`/bigscreen`) | Fullscreen gamepad-driven UI (v2.1, in testing) | Aimed at Steam Deck / Windows handhelds / DIY devices; TVs and TV boxes most likely won't work |

After clicking **Curator Mode → Enter** on the mode select page, the UI is divided into three areas:

```
┌──────────┬───────────────────────────────────┐
│          │  Top bar (breadcrumb · theme · bell)│
│  Left     ├───────────────────────────────────┤
│  nav      │                                    │
│ (sidebar) │        Main content (feature pages)│
│          │                                    │
└──────────┴───────────────────────────────────┘
```

- **Left navigation bar (sidebar)**: entry points to all major features, arranged in groups — where you'll click most often. At the top is **Switch Mode** 🧭 to return to the mode select page at any time.
- **Top bar**: shows the current location (breadcrumb), a light/dark theme toggle, and the notification bell.
- **Main content area**: the current page's content and actions.

The sidebar bottom also has a status indicator (showing total game count), and the brand area in the lower-left shows the version number.

> Game Mode has its own sidebar and top bar (Library, System Settings, Select Platform, Back to Mode Select) — see `20 Game Mode`.

---

## 3.2 Sidebar Menu Map

The Curator Mode sidebar has **Switch Mode** 🧭 at the top (returning to the mode select page `/`), and below it 4 groups with 11 main entries total:

### ▸ OVERVIEW
| Menu | Icon | Purpose | Chapter |
|---|---|---|---|
| **Home** | 🏠 | Curator Mode dashboard: overall stats, system status, running tasks | `05` |

### ▸ DATA
| Menu | Icon | Purpose | Chapter |
|---|---|---|---|
| **Data Import** | 📥 | Import game data / ROMs | `09` |
| **Data Export** | 📤 | Export organized data to frontends | `10` |
| **Platform Management** | 🎮 | Manage all platforms; enter a platform to see its game list | `06` |

### ▸ TOOLS
| Menu | Icon | Purpose | Chapter |
|---|---|---|---|
| **Media Download** | 🖼️ | Download/manage game images, videos, and other media | `12` |
| **Data Merge** | 🔀 | Merge data from multiple platforms together | `13` |
| **Task Management** | 📋 | View and control background tasks (scrape, import, export, download) | `14` |
| **Log Viewer** | 📊 | View runtime logs in real time to troubleshoot | `16` |
| **Toolbox** | 🧰 | Offline and general-purpose utilities: Translation Tool, DAT Generator, ROM Variants, Column Operations; the "System Management" group below also holds Scraper Systems and Database | `11`, `17` |

### ▸ SYSTEM
| Menu | Icon | Purpose | Chapter |
|---|---|---|---|
| **System Settings** | ⚙️ | Language, scrape source accounts, theme, translation, database backup, etc. | `17` |
| **About & Copyright** | ℹ️ | Runtime environment, development story, acknowledgements, copyright notice | `17` |

> Note: The Platform Management menu may show a small numeric badge (total platforms) on its right, and Media Download may show a pending-download count badge. The old "Scraper Systems" menu now lives under **Toolbox → System Management → Scraper Systems**.

---

## 3.3 Sub-pages Not in the Sidebar but You'll Use

Some pages are reached by "clicking into" a main page and don't appear directly in the sidebar:

| Sub-page | Reached from | Purpose | Chapter |
|---|---|---|---|
| **Game List** | Platform Management → click a platform | View/manage all games under that platform | `07` |
| **Game Editing** | Game List → click a game | Edit a single game's details | `08` |
| **Platform Details** | Platform Management → platform stats/details | View detailed platform statistics | `06` |
| **Temp Subset Edit** | Platform Management related entry | Filter a temporary subset out of a large platform to handle separately | `15` |
| **Merge Conflicts / Merge Report** | Within the Merge flow | Handle merge conflicts, view the merge result report | `13` |
| **Scraper system list / edit** | Toolbox → System Management → Scraper Systems | View the built-in standard system dictionary and platform dialect mapping (read-only baseline) | `11` |
| **Database** | Toolbox → System Management → Database | Browse tables and fields, run read-only SQL queries | — |
| **Game Mode pages** | Mode select page → Game Mode | Select Platform, Library, System Settings, play page | `20` |

---

## 3.4 The Top Bar Trio

The right side of the top bar has three commonly used controls:

### 1) Breadcrumb (left)
Shows your current location, e.g. `🏠 › DASHBOARD`. Click 🏠 to return to the Curator Mode home page (`/curator`).

### 2) Light/Dark theme toggle ☀️ / 🌙
Click to switch between **dark/light** mode. Your choice is remembered for next time. (Richer theme-pack switching is in "System Settings", see `17`.)

### 3) Notification bell 🔔
- When background tasks (scrape, import, export, media download) **complete or fail**, notifications are pushed automatically and a red unread badge appears on the bell.
- Click the bell to open the notification panel to view all notifications and clear them.
- Notifications are pushed in real time (SSE-based); each expires after about 5 minutes, and the bell also does a fallback unread-count refresh every 30 seconds.

---

## 3.5 Two Windows That May Pop Up on First Open

On first use (or when the environment isn't configured), you may hit popups right on the home page. Don't panic — the software is reminding you:

### 1) "SCRAPER NOT READY" warning
If **no scrape source account is configured yet**, the home page shows this yellow warning, listing exactly what's missing, with a "Go to configuration" button.

- **What to do**: Click "Go to configuration" to jump to System Settings → "Scraping & Media" → "Source Accounts", then follow Step 3 of `02 Quick Start` to add and test an account (the 2.1 scraper system dictionary is built in, so there is no system list to fetch any more).
- Once configured, this popup won't appear again.

### 2) "Enable game info auto-cache?" prompt (first time only)
On the very first run, the software asks you once whether to enable **arcade game info auto-cache**.

- When enabled: info for successfully scraped arcade games is cached, so export can automatically find the "parent ROM" for you (this uses some ScreenScraper quota).
- It pops up only once; you can change it anytime later in System Settings.
- If unsure: enable it if you play arcade (MAME/FBA etc.); choose "not now" if you don't.

---

## 3.6 Where to Switch Language

The UI supports **Chinese / English / Japanese**. Switch via **System Settings → Select language**, then save and refresh the page. The whole UI (including popups and notifications) follows the switch.

---

## 3.7 Summary

- 90% of daily operations live in the **11 entries of the left sidebar** (the top "Switch Mode" returns to the mode select page).
- Check progress/results → **Tasks** and the top-right **notification bell**.
- Troubleshoot → **Log Viewer**.
- Configuration (language, account, theme, backup) → **Settings**.
- Want to play games directly in the browser? → Go back to the mode select page and enter **Game Mode** (see `20 Game Mode`).

Next: `04 End-to-End Workflow` strings these pages into one complete usage pipeline.

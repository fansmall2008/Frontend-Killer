# 20 · Game Mode

> Game Mode is the new working mode introduced in version 2.0: **play your games directly in the browser**, without installing RetroArch or any other local emulator on your PC or NAS.
>
> ⚠️ Important prerequisite: **this software does not bundle or distribute any emulator cores or BIOS files**. The EmulatorJS runtime is built in, but the emulator cores (Core) and BIOS files required to run games must be **supplied by you**; this software only recognizes, canonically names, archives and reports the status of those files. The ROMs are, of course, also your own game files.

**Entry**: opening the root address in a browser (default `http://localhost:8080`) takes you to the **mode select page** first — click the **Game Mode** 🕹️ card (path `/gamemode`). Inside Game Mode, click "Back to Mode Select" at the bottom-left or "Go to Curator Mode" in the top bar to switch back; Curator Mode also has a "Switch Mode" entry at the top of its sidebar that returns to the mode select page.

---

## 20.1 Game Mode UI at a Glance

Game Mode has its own independent UI, with a sidebar context isolated from Curator Mode:

- **Left sidebar**:
  - **Navigation** group: **Library** 🎮, **System Settings** ⚙️, **Select Platform** 🧩
  - **My Platforms**: lists the platforms enabled as playable (shown by folder hierarchy); the ＋ on the right jumps to "Select Platform"
  - Bottom: **← Back to Mode Select**
- **Top bar**: current view title, **Go to Curator Mode** link, light/dark theme toggle button

Game Mode contains only three main views:

| View | Entry | Purpose | Details |
|---|---|---|---|
| **Select Platform** | Sidebar "Select Platform" | Mark platforms from Curator Mode as playable or remove them | 20.2 |
| **Library** | Sidebar "Library" / click a platform under "My Platforms" | Browse the platform's games, hover preview, start games, game settings | 20.3 |
| **System Settings** | Sidebar "System Settings" | Configure per-system default core / BIOS / display mode, import cores and BIOS | 20.4, 20.5 |

> Launching a game opens the **play page**: the top bar has "Back to Library", the game name, platform and core chips, a fullscreen toggle and a theme toggle (details in 20.6).

---

## 20.2 Prerequisites & "Select Platform"

### First bind the platform to a supported system

Which platforms can be played in Game Mode depends on which EmulatorJS **system** the platform's **bound scraper system** in Curator Mode maps to. If a platform isn't bound to a system, or the bound system isn't supported by EmulatorJS yet, the "Select Platform" page shows **Unsupported**.

> For binding steps see `06 Platform Management`: Platform Management → edit platform → select scraper system → save.

The built-in catalog currently contains **36 systems**: 31 match the EmulatorJS official systems documentation, and 5 more (Neo Geo Pocket, PC Engine, PC-FX, WonderSwan, DOS) are based on cores bundled with the EmulatorJS runtime and their core docs (no official systems documentation page exists yet):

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

> Some systems (such as NES, PlayStation, Sega CD, PC-FX) need BIOS files to boot (PC Engine CD games need a System Card while HuCard games do not); others (such as Arcade, Atari 2600, Nintendo 64, Sega 32X, Virtual Boy, Neo Geo Pocket, WonderSwan, DOS) need no BIOS at all. System Settings marks this per system.

### Choosing playable platforms

1. Open **Select Platform**; the page lists the platforms you created in Curator Mode (platforms not bound to a system or unsupported ones show "Unsupported").
2. Click **Make Playable** on the platform you want to play. Once enabled, the platform appears under "My Platforms" on the left.
3. If the platform's system needs BIOS files that aren't ready yet, a **"BIOS Not Ready"** prompt appears:
   - **Cancel**: abandon this enable action;
   - **Enable anyway**: enable first and import BIOS later (you can still browse the game list, but BIOS must be imported before launching games);
   - **Go to Settings**: jump straight to BIOS import in System Settings.
4. To stop playing it, click **Remove from My Platforms** on the same page (this only removes it from Game Mode's "My Platforms" — the platform and its games are not deleted).

> When there is no selectable platform, the page tells you to add platforms in Curator Mode's Platform Management first.

---

## 20.3 Library

Click any platform under "My Platforms" on the left (or "Library") to enter the library view:

- **Title area**: platform name and game count (N games in total).
- **Toolbar**:
  - **Search box**: filter by game name in real time;
  - **Show at most**: limit how many games are shown per page (several presets or "Show all"; when there is more than one page, pagination appears at the bottom: Previous / Page X of Y / Next);
  - **Platform Settings** button: opens the platform settings dialog (enabled state, folder, core / display mode / BIOS / core options, etc. — see 20.5).
- **Game cards**: each card shows cover/icon and game name, with two buttons:
  - **Start Game**: open the play page and launch the game;
  - **Gear button**: opens that game's "Game Settings" dialog. If the game has its own settings, the card shows a **Customized** badge.
- When the platform has no games it shows "No games under this platform yet", with a "Go to Select Platform" button.

### Hover preview

Hovering over a game card for about 300 ms pops up a preview panel beside the card (it never blocks clicks; it closes on mouse leave, scroll, touch, window blur, click or ESC):

- **Media falls back by priority**: play the **game video** first (muted, looping; fall back on failure) → then the **game cover** (box2d / steamgrid / boxFront, etc.; falling back to the auto icon) → finally the **system icon** (or a 🎮 placeholder if that fails too).
- Below the media it shows: game name (translated title preferred, original title as subtitle), genre, release date, players, developer, publisher, rating (only when present) and the game description (up to 4 lines; "No description" when empty).

> Smooth scrubbing/seeking of preview videos relies on HTTP Range support (206 Partial Content) in the media endpoint — no extra configuration needed.

### Platform folders

Platforms can be grouped into multi-level folders you create yourself, making "My Platforms" and "Select Platform" easier to browse by hierarchy. In **Platform Settings → Folder** you can:

- Pick an existing folder or "Uncategorized (top level)";
- Create a folder / create a subfolder: enter a folder name and choose the parent folder (choose "Top level" to create a first-level folder);
- Rename / move a folder, or delete it. Deleting a folder moves its subfolders and grouped platforms to the parent folder (or makes them uncategorized for a top-level folder) — platforms themselves are not deleted.

> The "Select Platform" page also groups platforms by folder hierarchy.

---

## 20.4 Preparing Cores & BIOS

> ⚠️ Once again: **Frontend-Killer provides no core or BIOS files**. Obtain them yourself through legitimate channels (see the "EmulatorJS Docs" link offered in several places). This software recognizes canonically named files, archives them and checks their status.

### Global BIOS: batch import & status overview

The **Global BIOS (batch import & overview)** section at the top of "System Settings" is not tied to any specific system:

1. Click **Choose files** or **Choose folder** and select any number of BIOS files (multiple files, a whole folder, or a ZIP archive).
2. Click **Start global import**. The software walks every file and recognizes it in this order: **MD5 → canonical filename / alias → normalized name → regex name**; matches are archived under `data/bios/{system}/` using their canonical filename (shared BIOS files are written to multiple system folders).
3. The import result reports: scanned, recognized (MD5 matched / mismatched), unrecognized, skipped, errors, and newly written / replaced / already present unchanged. Invalid entries such as `__MACOSX`, `.DS_Store`, `Thumbs.db` and empty files are skipped automatically.
4. Below is the **BIOS status overview for every system**, which you can refresh anytime with **Refresh status**. Status lights mean:

| Light | Meaning |
|---|---|
| 🟢 Green | MD5 matches the EmulatorJS requirement (or no official MD5) |
| 🟡 Yellow | MD5 differs from official (likely custom / translated / another version — **still usable**, not blocked) |
| 🔴 Red | Missing / unrecognized |

> Verification is "soft": **a file that exists counts as installed**. Check results are informational only — a missing required BIOS blocks game launch with a prompt, while an MD5 mismatch only warns and never blocks launch.

### Per-system BIOS: automatic recognition import

1. Select a system in the "System list" on the left of System Settings.
2. In the **BIOS Settings** section of the right-hand form, review that system's BIOS requirements (Required / Optional / Conditional / Unspecified), the detection details and the installed usable BIOS files.
3. Click **Import BIOS files** to open the import dialog, choose files / folder / ZIP, and click **Start import**. The recognition rules are the same as the global import; files are archived under `data/bios/{system}/`.
4. Systems that need no BIOS are marked "No BIOS needed"; when BIOS is optional the page also says that skipping it doesn't affect launching.

### Manually assigned BIOS import

If automatic recognition misses (for example a system only accepts custom files, or a file was renamed beyond matching), click **Assign import** on a specific entry in the BIOS details:

- The dialog explains that the chosen file will be written under `data/bios/{system}/` as that entry;
- **Only the extension** is checked against the extensions allowed for that system's BIOS entry (e.g. PlayStation only accepts `.bin`); MD5 is not verified;
- After import the file is marked **Manual**, produces no "MD5 mismatch" warning and is never blocked;
- If the file is later replaced by the automatic import path, the manual mark is invalidated automatically.

### Importing cores (Core)

**Import cores (Core)** on the "System Settings" page imports the emulator core files you supply:

1. Click **Import cores (Core)** to open the dialog, choose multiple core files or a ZIP archive, and click **Start import**.
2. The software recognizes files named per the EmulatorJS convention and archives them under `data/webplayer/cores/` (flat, no subfolders):
   - `{core}[-thread][-legacy]-wasm.data`
   - `reports/{core}.json`
   - `ppsspp-assets.zip`
3. After import it shows scanned / recognized / newly written / replaced / unrecognized counts; each system's "Core" dropdown in System Settings shows whether a core is "Installed" or "Not installed".

> Core files must follow the **EmulatorJS naming convention** — do not rename them arbitrarily. Both the core and BIOS directories live inside the `/data` data directory (Docker: `/data/bios`, `/data/webplayer/cores`; the BIOS directory can be overridden with the `BIOS_PATH` environment variable) — **backing up `/data` persists everything**.

---

## 20.5 Three-Tier Settings: Game Settings > Platform Settings > System Settings > Built-in Defaults

Which core, BIOS, display mode and core options a game ultimately uses is resolved tier by tier:

```
Game Settings (a single game)
   ↓ inherit when not explicitly set
Platform Settings (the whole platform)
   ↓ inherit when not explicitly set
System Settings (global default for that system)
   ↓
Built-in Defaults (EmulatorJS defaults)
```

- Each tier stores only **its own explicit overrides**; unset fields show "Follow parent (current: …)" or "Default (…)", meaning inherit.
- Core options (JSON) are **merged key by key**: an upper tier only fills in the keys it wants to override, the rest keep inheriting; the form displays a "merged effective options preview" and the current "effective core".
- Source labels show where each value finally comes from: **Game Settings / Platform Settings / System Settings / Built-in Defaults**.
- The core must be in the allowed core list of that system; the core options form is shown per system and current core — some systems or cores have no available core options.

### System Settings (per-system defaults)

**Entry**: Game Mode → sidebar **System Settings** ⚙️

- The "System list" on the left lists all 36 supported systems; the right side is the unified form for the selected system;
- The form contains:
  - **Core**: choose from the system's allowed cores (shows "Default core" and "Installed / Not installed"), with an "effective core" hint below;
  - **Display mode**: Window / Fullscreen;
  - **BIOS selection mode**: Auto (use all installed BIOS files) / Manual (pick installed BIOS files, at least one);
  - **Emulator settings (core options)**: dropdown options shown per core / group (e.g. Sega Saturn's extended RAM cart, FBNeo's Neo-Geo mode, etc.);
  - **Advanced options**:
    - **EmulatorJS extra options (JSON)**: leave empty for none; when filled it must be a valid JSON object (e.g. `{ "shader": "crt-easymode.glslp" }`); see the EmulatorJS docs;
    - **Extra options overridden at this tier (JSON)** (on platform / game tiers): only fill the keys this tier overrides; leaving it empty and saving means fully inherit from the parent;
  - **Save settings** / **Reset to default** (system-tier reset restores built-in defaults, with confirmation).

> Choosing arcade cores: **FBA / FBNeo romsets use fbneo / fbalpha-family cores; MAME 0.78 / 2003 romsets use mame2003_plus / mame2003**. MAME-family cores can run most standard FBA games, but FBA / FBNeo / HBMAME hacked ROMs are usually only recognized by fbneo-family cores.

### Platform Settings

**Entry**: the **Platform Settings** button at the top-right of the library

- Contains **Enable this platform in Game Mode**, **Folder** (takes effect immediately), plus the same three-tier form (core / display mode / BIOS / core options / advanced options).
- Fields not explicitly set show as following System Settings; **Reset to default** clears this tier's overrides and restores inheritance from System Settings, while **keeping the enabled state and folder** (with confirmation).

### Game Settings

**Entry**: the **gear button** on a game card (or "Game Settings" on the card)

- Uses the same three-tier form, hinting "items not explicitly set will inherit Platform Settings (…)";
- After saving, the card shows a **Customized** badge; **Reset to default** clears this tier's overrides and restores inheritance from Platform Settings (with confirmation).

> Example of resolution: a game only sets "display mode" to Fullscreen and leaves everything else empty — it runs Fullscreen + the platform's core / BIOS / options; if the platform doesn't set a core either, it keeps inheriting System Settings; if System Settings doesn't set one either, the built-in default core is used.

---

## 20.6 Launching Games & the Play Page

Click **Start Game** in the library to enter the play page:

- **Top bar**: ← Back to Library, game name, platform chip, **core chip** (Core: `{core}`), **fullscreen toggle** ⛶, theme toggle;
- **Loading hint**: "Preparing to launch…" (EmulatorJS's own progress / messages are shown at the same time);
- **Game screen**: handled by the built-in EmulatorJS 4.2.3 runtime; if the chosen core is a multi-threaded core (such as PSP), the browser needs cross-origin isolation support (see the error hints below);
- **Launch warning bar**: non-blocking warnings such as optional BIOS missing or unverified BIOS appear at the top.

### What to do when launch fails

The play page shows an error panel explaining the cause, with buttons like **Retry**, **Go to Select Platform**, **Go to System Settings** and **Back to Library** (plus **Force Run** when the core isn't installed). Common errors:

| Prompt | Cause | Fix |
|---|---|---|
| **Required BIOS missing** | A required BIOS for this system isn't installed (the panel lists the missing file names) | Import the required BIOS in System Settings and retry |
| **Core not installed** | The selected core file isn't in `data/webplayer/cores/` | Import your own core via "Import cores (Core)" in System Settings; or click **Force Run** to skip the local check and let EmulatorJS try downloading the core from its official CDN (internet required; needs access to `cdn.emulatorjs.org`) |
| **Core download failed** | During a forced run, the core couldn't be fetched from the official EmulatorJS CDN (no internet access or the asset is unavailable for this version) | Import a local core file via "Import cores (Core)" in System Settings and retry |
| **This core cannot run the game** | The core failed to load the ROM — usually a romset mismatch between the ROM and the core | Switch to a matching core (FBA/FBNeo romsets → fbneo family; MAME 0.78/2003 romsets → mame2003_plus/mame2003), or use a standard romset |
| **ROM file missing** | The game file doesn't exist or was moved | Check the platform folder and game path |
| **Platform not enabled** | The platform isn't under "My Platforms" | Click **Make Playable** in "Select Platform" |
| **This access method does not support multi-threaded cores** | Multi-threaded cores require SharedArrayBuffer (cross-origin isolation) in the browser | Access the program via **localhost** or **HTTPS**; plain HTTP LAN IP addresses cannot enable it |
| **System not supported** | The platform's system isn't supported by EmulatorJS | Check the platform's bound system in Curator Mode |
| **No valid platform linked** | The game has no linked platform | Link a platform to the game in Curator Mode's Platform Management |
| **EmulatorJS runtime missing** | Built-in runtime `/emulatorjs/loader.js` not found | Make sure the program files are complete (re-download / redeploy) |
| **Network or server error** | Couldn't fetch launch info | Check that the service is running and retry |
| **Game not found / Launch failed, try again later** | The game may have been deleted, invalid ID, or another error | Go back to the library and retry |

---

## 20.7 Where Data Lives

| Item | Location (default / Docker) |
|---|---|
| BIOS files | `data/bios/{system}/{canonical name}` (override with `BIOS_PATH`; Docker: `/data/bios`) |
| Manual assignment marks | `data/bios/.manual-bios.properties` (invalidated when the file content changes or the file is replaced by auto import) |
| Core files | `data/webplayer/cores/` (Docker: `/data/webplayer/cores`) |
| Web-player settings | Stored in the database (system / platform / game tier tables), covered by database backups |

> For Docker deployments, simply mount `/data` and back up the data directory to preserve the library, BIOS and cores together.

---

## 20.8 First Time Using Game Mode: Recommended Flow

1. **Curator Mode**: import platforms and games, bind each platform to a supported scraper system (see `06`, `09`).
2. **Game Mode → Select Platform**: set the platforms you want as "playable".
3. **Game Mode → System Settings**: import your own cores and BIOS files (global batch import or per-system import).
4. Adjust **System Settings / Platform Settings / Game Settings** as needed (e.g. switch an arcade core, set fullscreen).
5. **Library**: click "Start Game" and play.

### FAQ

- **Why does my platform show "Unsupported"?** The platform isn't bound to a scraper system, or its system isn't among the 36 supported ones. Bind the right system in Curator Mode → Platform Management.
- **Can I enable a platform before installing BIOS?** Yes — choose "Enable anyway" in the prompt and import BIOS later; but BIOS must be in place before launching games that need it.
- **Can a yellow-light BIOS be used?** Yes. Yellow only means its MD5 differs from official (common for custom / translated versions); the software doesn't block it.
- **Why does a multi-threaded core fail to launch?** Access via `localhost` or HTTPS; plain HTTP LAN IP addresses cannot enable SharedArrayBuffer.
- **Why didn't my settings change take effect?** Check the tier you edited: Game Settings > Platform Settings > System Settings in descending priority; lower tiers only apply when the child tier leaves a field unset.
- **A core is selected but it says "Not installed"?** Core files must follow the EmulatorJS naming convention and live in `data/webplayer/cores/`; use "Import cores (Core)" in System Settings to recognize and import them automatically.

---

## 20.9 Next Steps

- Binding and managing platforms → `06 Platform Management`
- Runtime environment and environment pre-check → `17 System Settings & Personalization`
- More troubleshooting → `19 FAQ & Troubleshooting`
- Big Screen Mode (2.1): `/bigscreen` is available (in testing), aimed at Steam Deck / Windows handhelds / DIY devices; TVs and TV boxes most likely won't work. See `wiki/How-to-Use.md`.

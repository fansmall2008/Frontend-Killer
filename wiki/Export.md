# Export Rules

Frontend-Killer exports game collections with **v3 JSON templates**. Legacy v1/v2 rules (e.g. `pegasus.json` with `"frontend": "pegasus"`, `mediaDirectories`, `gameListFile`) are no longer used.

Full format reference: `docs/v3-templates-cn.md` / `docs/v3-templates-en.md` / `docs/v3-templates-ja.md` (expressions, functions, variables, resize rules, actions, full examples).

## Directory Structure

```
rules/export/          # Versioned in the repository (source of truth)
data/rules/export/     # Runtime folder loaded by the application
```

Edit or add templates in `rules/export/` and sync a copy to `data/rules/export/`.

## Built-in Export Templates

| Template (`rules/export/`) | Target | Notes |
|---|---|---|
| `esde-v3.json` | ES-DE / EmulationStation | `gamelist.xml` under `gamelists/{platform.system}/`, media under `downloaded_media/{platform.system}/`, relative `./` paths, ROMs not copied, M3U chain support |
| `esde-v3-translated.json` | ES-DE | Same as `esde-v3` but uses translated name/description (select language at export) |
| `retroarch-v3.json` | RetroArch | `gamelist.xml` layout |
| `retroarch-folder-v3.json` | RetroArch | Folder-based layout |
| `pegasus-v3.json` | Pegasus | Pegasus metainfo |
| `pegasus-v3-translated.json` | Pegasus | Pegasus with translated fields |
| `retrobat-v3.json` | RetroBat | EmulationStation-compatible gamelist |
| `emuelec-v3.json` | EmuELEC | `gamelist.xml` layout |
| `usbloadergx-wii-v3.json` | USB Loader GX (Wii) | ROMs as `wbfs/[{DiscID}]/{DiscID}.wbfs|.iso` using `discSerial` (fallback: read from image header 0x18), covers resized to GX spec under `images/2D|3D|disc` (fit, no upscale, multiples of 4, PNG); optional actions: WBFS split (FAT32 4GB) and export-time format conversion; no gamelist produced |
| `games-media-v3.json` | Generic | ROM + media folders only, no data file |

## Rule Structure (v3)

```json
{
  "templateInfo": {
    "version": 3,
    "direction": "export",
    "dataFileType": "data",
    "format": "xml",
    "dataFile": "gamelist.xml",
    "author": "Frontend-Killer",
    "description": "...",
    "notes": "..."
  },
  "variables": [
    {
      "name": "wbfsSplit",
      "label": "WBFS split (FAT32 4GB)",
      "type": "checkbox",
      "default": "false",
      "required": false,
      "action": "wbfs-split"
    }
  ],
  "system": {
    "systemTag": "provider",
    "header": ["<?xml version=\"1.0\" encoding=\"UTF-8\"?>", "<gameList>", "  <provider>"],
    "footer": ["</gameList>"],
    "fields": { "system": "platform.system" }
  },
  "game": {
    "gameStartMarker": "game",
    "gameInfo": {
      "path": "if(multiFile, m3uPath, path)",
      "name": "coalesce(name, translatedName)",
      "sortname": "sort-by",
      "desc": "coalesce(desc, translatedDesc)",
      "rating": "rating",
      "releasedate": "releasedate",
      "developer": "developer",
      "publisher": "publisher",
      "genre": "genre",
      "players": "players"
    },
    "mediaInfo": {
      "image": "box-2D",
      "video": "video",
      "marquee": "marquee",
      "screenshot": "ss"
    }
  },
  "output": {
    "exportOptions": { "gameFiles": false, "mediaFiles": true, "gameListFile": true, "showWarning": true },
    "roms": { "enabled": false, "directory": "{outputPath}/roms/{platform.system}", "filename": "{filename}{ext}", "m3u": { "enabled": true }, "cue": { "enabled": true, "onMissing": "warn" } },
    "media": { "directory": "{outputPath}/downloaded_media/{platform.system}", "rules": { } }
  }
}
```

## Export Options (`output`)

- `exportOptions` — which user-facing options the template exposes: `gameFiles` (copy ROMs), `mediaFiles` (copy media), `gameListFile` (generate data file), `showWarning`.
- `roms` — ROM output directory/filename templates, `.m3u` and `.cue` handling (`onMissing: warn|fail|ignore`).
- `media` — media directory and per-type `rules` (`source`, `target`, optional `resize`):
  ```json
  "resize": { "enabled": true, "width": 160, "height": 224, "mode": "fit|pad|stretch", "upscale": false, "divisor": 4, "format": "png|jpg" }
  ```
- `variables[].action` — bind user actions to built-in engine actions (`src/main/resources/rules/variants/export-actions.json`): e.g. `format-convert` (select: chdman / ffmpeg / ciso / ECM), `wbfs-split` (checkbox).

## Export-Time Actions & External Tools

- Format conversion (`format-convert`) and WBFS split (`wbfs-split`) require external tools:
  - `chdman` (CHD), `ffmpeg` (audio / track handling), `wit` (WBFS split)
- Tools are resolved from UI settings → config (`gamelist.chdman.path`, `gamelist.ffmpeg.path`, `gamelist.wit.path`) → environment variables → `PATH` → `tools/`, `data/tools/`, `bin/`.
- Missing tools make the related export actions unavailable and are shown in the environment preflight (`GET /api/system/tools/health`).
- `discSerial` (used for Wii DiscID naming) is taken from the library field; if empty, the engine falls back to reading the image header. Games with no resolvable ID are skipped with a warning.

## Supported Variables / Expressions

- Field access by `nomcourt` / DB column / Java field (e.g. `name`, `translatedName`, `desc`, `discSerial`, `platform.system`, `multiFile`, `m3uPath`, `filename`, `filepath`, `ext`, `path`).
- Common functions: `coalesce`, `concat`, `if`, `replace`, `stem`, `endsWith`, … plus operators (`or`, comparisons). See `docs/v3-templates-cn.md` §2 for the complete list.
- `-translated` templates use `coalesce(name, translatedName)` — the export dialog lets you choose which language fills `translatedName` / `translatedDesc` from `field_translation`.

## Creating Custom Export Rules

1. Determine ROM directory/filename layout and media layout for the target frontend.
2. Create `rules/export/<frontend>-v3.json` following the structure above; for AI-assisted authoring use the generator prompt embedded in `docs/v3-templates-cn.md` §1.3.
3. Copy to `data/rules/export/` and reload/restart.
4. Verify with a small platform; check the export log and output directory.

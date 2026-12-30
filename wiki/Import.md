# Import Templates

Frontend-Killer imports game collections with **v3 JSON templates**. Legacy v1/v2 templates (e.g. `pegasus.json`, `esde.json` with `"frontend"/"version": "1.0"`) are no longer used.

Full format reference:

- `docs/v3-templates-cn.md` / `docs/v3-templates-en.md` / `docs/v3-templates-ja.md` — template system reference (expressions, functions, variables, media discovery, examples)
- `docs/v3-import-template-guide-cn.md` — practical guide for writing import templates

## Directory Structure

```
rules/import/          # Versioned in the repository (source of truth)
data/rules/import/     # Runtime folder loaded by the application
```

Edit or add templates in `rules/import/` and sync a copy to `data/rules/import/` (templates are loaded from `data/rules`); reload/restart to pick up changes.

## Built-in Import Templates

| Template (`rules/import/`) | Data file | Notes |
|---|---|---|
| `esde-v3.json` | `gamelist.xml` | EmulationStation / ES-DE; system info in `<provider>`, games in `<game>`, media map (`box-2D`, `ss`, `video`, `wheel`, `marquee`, `fanart`, `sstitle`, `box-2D-back`, `box-3D`, `bezel-16-9`, `support-2D`, `steamgrid`, `manuel`), `.m3u` multi-file detection |
| `retroarch-v3.json` | `gamelist.xml` / `.lpl` | RetroArch playlist + thumbnails layout |
| `pegasus-v3.json` | Pegasus `metainfo` | Pegasus metadata files |
| `retrobat-v3.json` | `gamelist.xml` | RetroBat (EmulationStation-compatible) |
| `emuelec-v3.json` | `gamelist.xml` | EmuELEC |
| `skraper-es-v3.json` | `gamelist.xml` | Skraper-ES output |
| `webgamelistoper-v3.json` | JSON | Frontend-Killer native full export — lossless round-trip (all fields + media) |

## Template Structure (v3)

```json
{
  "templateInfo": {
    "version": 3,
    "direction": "import",
    "dataFileType": "data",
    "format": "xml",
    "dataFile": "gamelist.xml",
    "author": "Frontend-Killer",
    "description": "...",
    "notes": "..."
  },
  "system": {
    "systemTag": "provider",
    "fields": {
      "platform.system": ["system"],
      "platform.software": ["software"]
    }
  },
  "game": {
    "gameStartMarker": "game",
    "multiFileDetection": {
      "enabled": true,
      "source": "path",
      "trigger": "endsWith",
      "pattern": ".m3u",
      "content": "fileContent"
    },
    "computedVariables": {
      "filename": "stem(path)",
      "filepath": "replace(path or '', './', '')"
    },
    "gameInfo": {
      "name": ["name", "sortname"],
      "desc": ["desc", "description"],
      "releasedate": ["releasedate"],
      "developer": ["developer"],
      "publisher": ["publisher"],
      "genre": ["genre"],
      "players": ["players"],
      "rating": ["rating"],
      "path": ["path"],
      "lang": ["lang"],
      "region": ["region"],
      "gameId": ["attr_id"]
    },
    "mediaInfo": {
      "box-2D": ["boxart", "image"],
      "ss": ["screenshot"],
      "video": ["video"],
      "wheel": ["wheel"]
    }
  }
}
```

Key points:

- `templateInfo.version` must be `3` and `direction` `import`.
- `gameInfo` lists candidate field names in priority order (first non-empty wins).
- `mediaInfo` maps **media type nomcourt** (e.g. `box-2D`, `ss`, `sstitle`) to one or more candidate names in the data file.
- `mediaDiscovery` (see docs) lets the engine find media files on disk when the data file does not reference them.
- Expressions and `{placeholders}` use the v3 expression engine (functions like `stem`, `replace`, `coalesce`, `concat`, `if`, `endsWith`, …). Do **not** invent functions not described in `docs/v3-templates-cn.md`.
- `variables[]` declares user-input template variables when needed.

## Field Name Conventions

v3 accepts three interchangeable accessor styles for the same underlying data: API `nomcourt` (e.g. `box-2D`), DB column name, and Java field name. For media types prefer `nomcourt`. The Game field mapping is centralized in `GameMediaLinker` (see `docs/screenscraper-media-mapping.md`).

## Import Methods in the UI

1. **Template mode** — choose a template, scan root path and scan depth, start scan & import. Platforms are created/reused automatically.
2. **No data file** — scan ROM folders and create games from filenames only.
3. **Libretro Thumbnails import** — import `Named_Boxarts` / `Named_Snaps` / `Named_Titles` / `Named_Logos` packs into the media cache (does not modify game fields; relink afterwards).

## Creating Custom Templates

1. Analyze the target frontend's data file format (XML/JSON/text) and media layout.
2. Create `rules/import/<frontend>-v3.json` following the structure above.
3. Copy it to `data/rules/import/` and reload/restart.
4. Test with a small platform; you can let an AI generate the JSON directly from `docs/v3-templates-cn.md` (the doc includes a ready prompt).

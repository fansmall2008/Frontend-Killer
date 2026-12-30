# Translation

Frontend-Killer has two separate translation systems:

1. **UI languages** — the interface text of the application itself (简体中文 / English / 日本語)
2. **Game-field translation tool** — batch-translating game metadata (`name`, `desc`, ROM-DB `game_name`) into a target language and storing the result in the database

They are configured differently; do not confuse them with the legacy `translation-config.json` UI-string format used before 1.x.

## 1. UI Languages

- Files: `src/main/resources/static/locales/zh-CN.json`, `en-US.json`, `ja-JP.json`
- Loader: `src/main/resources/static/js/i18n.js`
  - fetches `/locales/{lang}.json`
  - current language stored in `localStorage.getItem('language')` (default `zh-CN`)
  - elements are translated via `data-i18n` (text), `data-i18n-html` (rich HTML), `data-i18n-placeholder` and `data-i18n-title`
- Users switch the language in **Settings → General → Language** (or the language selector where shown); the page applies the new language without a reload.

### Adding a UI language

1. Copy `zh-CN.json` to e.g. `ko-KR.json` in `static/locales/` and translate all values (keys stay identical).
2. Add the language option to the language selector(s) in the templates / locale settings JS (search for `zh-CN` in `templates/` and `static/js/`).
3. Rebuild and test: `localStorage.language = 'ko-KR'` should load `/locales/ko-KR.json`.

> Keys are flat strings grouped by prefix (e.g. `nav_*`, `mode_*`, `agent_*`). Keep all three locale files in sync when adding a key.

## 2. Game-Field Translation Tool

Located in **Toolbox → Translation** (`/curator/tools`). Backend: `ToolsController` (`/api/tools/translation`), `TranslationToolServiceImpl`, `ConfigManager`, `TranslationServiceManager`.

### Supported tables / fields

| `srcTable` | `srcField` | Label | Notes |
|---|---|---|---|
| `game` | `name` | 游戏名称 | |
| `game` | `desc` | 游戏描述 | |
| `rom_db` | `game_name` | ROM 游戏名 | trailing annotations such as `(USA) (Disc 1)` are kept and only the core name is translated |

Results are stored in the `field_translation` table (`src_table, src_id, src_field, lang, trans_value`). The game list/edit UI and `-translated` export templates (`esde-v3-translated`, `pegasus-v3-translated`) read from it; export lets you choose the language code.

### Language codes

`auto` (source only), `en`, `ja`, `zh`, `fr`, `es`, `de`, `it`, `ko`, `pt`, `ru` — defined in `TranslationLanguages` and passed to the engine as `{sourceLang}` / `{targetLang}`.

### API

| Method / Path | Description |
|---|---|
| `GET /api/tools/translation/meta` | Supported fields, language lists, valid engines |
| `POST /api/tools/translation/run` | Start a batch: `{srcTable, srcField, sourceLang, targetLang, serviceId, overwriteExisting?, platformId?, gameIds?, platforms?, all?}` → `{taskId}` |
| `GET /api/tools/translation/progress/{taskId}` | Progress / log lines |
| `POST /api/tools/translation/stop/{taskId}` | Stop a running batch |
| `GET /api/tools/translation/engines` | List all engines (with validity and credential state) and the default engine |
| `POST /api/tools/translation/engines` | Add / update an engine (`mode: "openai"` or `"raw"`) |
| `DELETE /api/tools/translation/engines/{id}` | Remove an engine |
| `POST /api/tools/translation/engines/{id}/test` | Send a probe text ("Hello world") and return the preview |
| `POST /api/tools/translation/engines/default` | Set the default engine `{id}` |

Batch runs skip rows already translated unless `overwriteExisting` is true; identical source texts are de-duplicated before calling the engine.

### Engine configuration — `data/rules/translation-config.json`

The file is created on demand in `data/rules/` (runtime; git-ignored) and managed by `ConfigManager`. Structure:

```json
{
  "variables": { "llm_deepseek_api_key": "sk-..." },
  "translation": {
    "defaultService": "llm_deepseek",
    "services": [
      {
        "id": "llm_deepseek",
        "name": "DeepSeek",
        "type": "openai-compatible",
        "url": "https://api.deepseek.com/chat/completions",
        "method": "POST",
        "headers": {
          "Content-Type": "application/json",
          "Authorization": "Bearer ${llm_deepseek_api_key}"
        },
        "requestBody": {
          "model": "deepseek-chat",
          "messages": [
            { "role": "system", "content": "You are a professional game localization translator..." },
            { "role": "user", "content": "Translate the following text to {targetLang}. Output ONLY the translation:\n{text}" }
          ],
          "temperature": 0.3,
          "stream": false
        },
        "responsePath": "choices[0].message.content",
        "validation": { "requiredVariables": ["llm_deepseek_api_key"] }
      }
    ]
  }
}
```

- `variables` holds secret values referenced as `${name}` inside `url` / `headers` / `requestBody`.
- `requestBody` / message text supports `{text}`, `{sourceLang}`, `{targetLang}` placeholders.
- `responsePath` is a dotted path (with `[n]` array indices) to the translated string in the response JSON.
- `validation.requiredVariables` lists variables that must be non-empty for the engine to be considered valid.
- The seed file (`rules/translation-config.json`) ships five built-in definitions: `google` (Google Translate), `microsoft`, `microsoft-both`, `deepseek` (default) and `deepseek-both` — the `-both` variants translate game name and description in one request. An engine stays invalid until its API key variable is filled.

#### Adding an engine from the UI

- **Quick form** (OpenAI-compatible): name, Base URL, model, API key, system prompt, temperature → saved as `type: "openai-compatible"`, id `llm_<slug>`, key stored in `variables.<id>_api_key`.
- **Raw JSON**: paste a full service JSON object plus values for its `requiredVariables`.

#### Adding an engine by hand

1. Edit `data/rules/translation-config.json` (or use the raw JSON mode in the UI).
2. Add a service object with a unique `id`, set `translation.defaultService` if needed.
3. Reload engines (or restart) — `GET /api/tools/translation/meta` should list it under `services`.

## Troubleshooting

- **Engine shows invalid**: a `requiredVariables` entry is empty — fill the API key variable and test the engine.
- **Batch stops immediately**: engine not available (invalid credentials / missing variable) or quota/rate-limit response from the provider.
- **UI language not changing**: hard refresh (Ctrl+Shift+R) and check that `/locales/<lang>.json` loads (browser dev tools → Network); verify the file is valid JSON.
- **Duplicate `translation-config.json` confusion**: UI strings are NOT in this file — only the translation engines are.

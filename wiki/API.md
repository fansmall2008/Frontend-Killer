# API Reference

Frontend-Killer exposes REST + JSON APIs used by its own web UI, plus the token-authenticated **Agent API v1** for remote FK Agent devices.

## Base URL

```
http://localhost:8080
```

(Default port `8080`. `start.bat` falls back to 8081–8085 if occupied.)

## Authentication

### Browser / management APIs

Since 2.0.3, all pages and APIs under `/api/**` require the login cookie (`FK_AUTH`). Localhost is **no longer exempt** by default (`app.auth.localhost-bypass=false`).

1. `POST /api/auth/login` with `{"password": "..."}` → sets `FK_AUTH` (HttpOnly, SameSite=Lax, 30 days sliding)
2. Send the cookie with every subsequent request
3. `POST /api/auth/logout` revokes the session; `GET /api/auth/status` returns `{authenticated, localhostBypass}`

Unauthenticated API calls get `401`. See [Configuration](Configuration#access-authentication).

Exceptions:

- `/api/agent/v1/**` — uses `Authorization: Bearer fka_<64hex>` device tokens (see below)
- `/api/system/local-shutdown` — uses the guardian token (`FK_GUARDIAN_TOKEN`), no cookie

### Agent API v1

- Base path: `/api/agent/v1`
- Header: `Authorization: Bearer fka_<64hex>`
- Envelope: success `{ "success": true, ...data }`; failure `{ "success": false, "code": "...", "message": "..." }`
- Full contract (request/response fields, error codes, Range/ETag rules): `docs/agent-api-v1.md`
- Java client: [fansmall2008/fkl-sdk](https://github.com/fansmall2008/fkl-sdk) (`com.fkl:fkl-sdk:0.1.0`)

| Endpoint | Description |
|---|---|
| `POST /register` | Anonymous device registration with a pair code (no retry on failure) |
| `GET /meta` | Server metadata (protocol version, server version, service status) |
| `POST /heartbeat` | Device keep-alive |
| `GET /platforms` | Platform list |
| `GET /platforms/{platformId}/icon` | Platform icon |
| `GET /platforms/{platformId}/bios` | BIOS requirements/files for the platform |
| `GET /games` | Games list (platform-scoped / paginated) |
| `GET /games/{gameId}` | Game detail (payload nested in `game`) |
| `GET /games/{gameId}/files?version=` | Files of a game (ROM / multi-file set) |
| `GET /files/{fileId}` | Download a file — supports `Range`, `ETag`/`If-None-Match` (304), `416` |
| `GET /media/{gameId}/{mediaType}` | Download game media |

## Management API Groups

All routes below live under `/api/` and require the login cookie.

| Prefix | Purpose |
|---|---|
| `/api/auth` | Login / logout / status |
| `/api/gamelist` | Game list: import (`POST /import`), scans (`/scan`, `/scan-pegasus`), platforms, games (`GET /games`, `GET /platforms/{platformId}/games`, `GET/PUT/DELETE /games/{gameId}`, batch `PUT /games`, batch `DELETE /games`), filter options, overall/platform statistics, by-status |
| `/api/platforms` | Platform CRUD, merge, migration between platforms |
| `/api/scan` | ROM folder scanning |
| `/api/export` | v3 export templates and export runs |
| `/api/media-jobs` | Three-zone scrape/media job queue: submit, list, detail, stop, resume, delete (`?deleteDownloaded=`), reorder, pause-all, resume-all |
| `/api/media-cache` | Cache relink (`POST /relink`), available sources (`GET /sources`), Libretro import (`POST /libretro/import`) |
| `/api/scrape-sources` | Registered scrape source descriptors (`SourceDescriptor`, options schema) |
| `/api/source-accounts` | Scrape source accounts: CRUD, set default, enable/disable, test |
| `/api/scraper` | Single-game search, candidate apply, legacy compatibility endpoints |
| `/api/scraper-systems` / `/api/screenscraper` | System dictionary (local baseline) and legacy ScreenScraper compatibility endpoints |
| `/api/media` | Media viewing/serving (`/api/media/view` supports Range) |
| `/api/tasks` | Background task management |
| `/api/variants` | ROM variants, external tool paths (`/api/variants/external-tools`), CHD / CISO / ECM / WBFS actions |
| `/api/tools/dat` | DAT file generation |
| `/api/tools/column` | Column tools (fill / translate columns) |
| `/api/tools/translation` | Translation tool: `/meta`, `/run`, `/progress/{taskId}`, `/stop/{taskId}`, engines `/engines`, `/engines/{id}/test`, `/engines/default` |
| `/api/temp-subsets` | Temporary subsets (create, edit, sync back) |
| `/api/gamemode` | Game Mode: `/systems`, `/bios/status`, `/bios/upload`, `/bios/assign`, `/bios/system-upload`, `/bios/inject/{systemKey}/{injectName}`, `/bios/bundle`, `/cores/status`, `/cores/upload`, `/games/{gameId}/launch`, `/rom/{gameId}`, settings (`/settings/platforms`, `/settings/systems`, `/settings/games/{gameId}`) and platform folders (`/settings/folders`, `/settings/platforms/{platformId}/folder`) |
| `/api/system` | Runtime instance (`/instance`, `/instance/override`, `/instance/diagnostics`), external tools (`/tools/validate`, `/tools/health`), media path migration (`/media-path-migration`, `/ack`), local shutdown (`/local-shutdown`, guardian token) |
| `/api/settings/scraper` | Legacy ScreenScraper credentials (`GET/POST/DELETE`, compatibility) |
| `/api/settings/cache` | Cache cleanup (scope-based; never deletes game/platform rows) |
| `/api/rom-db` | ROM matching database import and search |
| `/api/database` | Database maintenance (backup / restore / init) |
| `/api/logs` | Application log viewer |
| `/api/agent-admin` | Game Service admin (cookie auth): `GET/PUT /settings`, `GET /overview`, `POST /pair-codes`, `POST /devices`, `POST /devices/{id}/rename`, `/rotate-token`, `/revoke` |

## Error Handling

Business endpoints typically return `{ "success": true/false, "message": "..." }` with HTTP 200/4xx/5xx; Spring errors use the standard error body:

```json
{
  "timestamp": "2026-12-30T12:00:00",
  "status": 404,
  "error": "Not Found",
  "message": "Game not found",
  "path": "/api/gamelist/games/999"
}
```

### HTTP Status Codes
- **200 OK** - Success
- **400 Bad Request** - Invalid request (e.g. external tool path rejected)
- **401 Unauthorized** - Not logged in, or invalid/revoked Agent token
- **404 Not Found** - Resource not found
- **416 Range Not Satisfiable** - Invalid `Range` on file/download endpoints
- **500 Internal Server Error** - Server error

## Examples

### cURL Examples (with cookie)

```bash
# Login and store cookie
curl -c cookies.txt -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"password": "YOUR_PASSWORD"}'

# List games of a platform
curl -b cookies.txt "http://localhost:8080/api/gamelist/platforms/1/games"

# Submit a scrape job (ScreenScraper account 1)
curl -b cookies.txt -X POST http://localhost:8080/api/media-jobs \
  -H "Content-Type: application/json" \
  -d '{"source":"ss","accountId":1,"platformId":1,"mediaTypes":["box-2D","ss"],"overwrite":false}'
```

### Agent API example

```bash
# Register with a pair code (no auth header)
curl -X POST http://localhost:8080/api/agent/v1/register \
  -H "Content-Type: application/json" \
  -d '{"pairCode":"ABCD1234","deviceName":"living-room"}'

# Use the returned token
curl -H "Authorization: Bearer fka_..." http://localhost:8080/api/agent/v1/games
```

## Versioning

- Management APIs are unversioned (`/api/...`).
- The Agent API is versioned in the path: `/api/agent/v1`.

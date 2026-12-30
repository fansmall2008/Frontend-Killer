# Configuration

This guide explains how to configure Frontend-Killer (current version **2.1**).

## Configuration Files

### application.properties

Main application configuration file located at `src/main/resources/application.properties`.

#### Server Settings
```properties
server.port=8080
server.tomcat.basedir=./data
spring.servlet.multipart.max-file-size=512MB
spring.servlet.multipart.max-request-size=1GB
```

#### Database Settings (H2, embedded)

Since 1.x the database is embedded **H2** (file mode), not SQLite:

```properties
spring.datasource.url=jdbc:h2:file:./data/database/database.db;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000
spring.datasource.username=sa
spring.datasource.password=
spring.datasource.driver-class-name=org.h2.Driver
```

Schema is initialized idempotently at startup from `classpath:sql/init.sql` (`spring.sql.init.mode=always`); Flyway is disabled (`spring.flyway.enabled=false`).

#### H2 Console

Disabled by default as a security baseline. Only enable temporarily for troubleshooting:

```properties
spring.h2.console.enabled=${H2_CONSOLE_ENABLED:false}
spring.h2.console.path=/h2-console
spring.h2.console.settings.web-allow-others=false
```

#### Paths
```properties
app.rules.directory=./data/rules                 # runtime copy of import/export templates
app.import.templates.path=./data/rules/import
app.export.rules.path=./data/rules/export
app.input.directory=./data/input
app.output.directory=./data/output
app.variants.path=${VARIANT_PATH:./data/variants}
app.bios.path=${BIOS_PATH:./data/bios}
app.webplayer.cores.path=${WEBPLAYER_CORES_PATH:./data/webplayer/cores}
```

#### Static Resources
```properties
spring.web.resources.static-locations=classpath:/static/,file:./,file:./media/
```

#### Auth / Version / Guardian
```properties
app.auth.localhost-bypass=${APP_AUTH_LOCALHOST_BYPASS:false}
app.version=${APP_VERSION:2.1}
fk.guardian.token=${FK_GUARDIAN_TOKEN:}
```

## Environment Variables

| Variable | Description | Default Value |
|----------|-------------|---------------|
| `SERVER_PORT` | Service port (Spring Boot relaxed binding; JAR also accepts `--server.port`) | 8080 |
| `APP_AUTH_LOCALHOST_BYPASS` | Allow localhost requests without login | **false** (login required, incl. localhost) |
| `FK_ACCESS_PASSWORD` | Initial access password (used only on first start when no `access.properties` exists) | auto-generated |
| `H2_CONSOLE_ENABLED` | Enable `/h2-console` (troubleshooting only) | false |
| `APP_VERSION` | Version reported by Agent API `/meta` | 2.1 |
| `FK_GUARDIAN_TOKEN` | Token for local shutdown endpoint, injected by guardian | empty (endpoint disabled) |
| `SPRING_PROFILES_ACTIVE` | Active profile | default |
| `SERVER_TOMCAT_BASEDIR` | Tomcat base directory | /data (Docker) |
| `JAVA_OPTS` | Java VM options | -Xmx2g -Xms512m |
| `BIOS_PATH` | Game Mode BIOS directory | ./data/bios |
| `WEBPLAYER_CORES_PATH` | Game Mode EmulatorJS cores directory | ./data/webplayer/cores |
| `VARIANT_PATH` | ROM variant copies directory | ./data/variants |
| `CHDMAN_PATH` | chdman binary path (also `gamelist.chdman.path`) | auto-discovery |
| `GAMELIST_FFMPEG_PATH` / `gamelist.ffmpeg.path` | ffmpeg binary path | auto-discovery |
| `gamelist.wit.path` | wit binary path | auto-discovery |

## Access Authentication

Since 2.0.3, **all pages and business APIs require authentication** (LAN / WAN and, since 2.1, also localhost). This protects your game metadata, import/export operations and ROM files on NAS deployments.

### How it works

- The access password is stored in `data/config/access.properties` (plain text, visible and editable from your file manager). On first startup it is auto-generated; alternatively it can be provided via `FK_ACCESS_PASSWORD`.
- Logging in returns an `FK_AUTH` cookie (HttpOnly, SameSite=Lax) valid for 30 days (sliding); sessions are revoked on application restart.
- **Localhost is NOT exempt by default** (`app.auth.localhost-bypass=false`). If you explicitly want to skip login for `127.0.0.1` / `::1`, set `APP_AUTH_LOCALHOST_BYPASS=true` (not recommended on shared machines).
- Exceptions handled by dedicated filters:
  - `/api/agent/v1/**` — authenticated by `AgentAuthFilter` using `Authorization: Bearer fka_...` device tokens (see `docs/agent-api-v1.md`)
  - `/api/system/local-shutdown` — protected by `FK_GUARDIAN_TOKEN` (used by the guardian EXE)
  - `/api/agent-admin/**` — admin UI for the Game Service, still requires the normal login cookie

### Resetting the password

Delete `data/config/access.properties` and restart the application: a new password is generated automatically (or taken from `FK_ACCESS_PASSWORD` if set). You can also edit `password=` in the file directly.

### API

| Endpoint | Description |
|----------|-------------|
| `POST /api/auth/login` | Body `{"password": "..."}`; 200 + `FK_AUTH` cookie on success |
| `POST /api/auth/logout` | Revokes the current session |
| `GET /api/auth/status` | Returns `{authenticated, localhostBypass}` |

Unauthenticated API calls receive `401`; unauthenticated page requests are redirected to `/login`.

## Mode Select and Access Paths

| Path | Mode |
|------|------|
| `/` | Mode select page (`mode-select.html`) with LAN-only warning; links to the three modes |
| `/login` | Login page |
| `/curator`, `/curator/*` | Curator mode (import, export, platforms, media, tools, settings, …) |
| `/gamemode` | Game mode (EmulatorJS) |
| `/bigscreen` | Big screen mode |

## Rules Configuration (v3 templates)

The repository keeps the versioned templates under `rules/` (`rules/import/`, `rules/export/`, `rules/translation-config.json` seed); at runtime the application loads them from `data/rules/` (default `./data/rules`). Scraper helper data (e.g. `tgdb-platforms.json` seed, region/genre synonym maps) are bundled classpath resources under `src/main/resources/rules/scrape/` and related files.

### Directory Structure
```
rules/
├── import/                  # v3 import templates
│   ├── esde-v3.json
│   ├── retroarch-v3.json
│   ├── pegasus-v3.json
│   ├── retrobat-v3.json
│   ├── emuelec-v3.json
│   ├── skraper-es-v3.json
│   └── webgamelistoper-v3.json
├── export/                  # v3 export templates
│   ├── esde-v3.json
│   ├── esde-v3-translated.json
│   ├── retroarch-v3.json
│   ├── retroarch-folder-v3.json
│   ├── pegasus-v3.json
│   ├── pegasus-v3-translated.json
│   ├── retrobat-v3.json
│   ├── emuelec-v3.json
│   ├── usbloadergx-wii-v3.json
│   └── games-media-v3.json
└── translation-config.json  # translation engines (git-ignored at runtime)
```

### Template Format (v3)

All built-in templates are **v3** (v1/v2 legacy templates have been removed). A v3 template is a declarative JSON document:

```json
{
  "templateInfo": {
    "version": 3,
    "direction": "import",
    "dataFileType": "data",
    "format": "xml",
    "dataFile": "gamelist.xml",
    "author": "Frontend-Killer",
    "description": "…",
    "notes": "…"
  },
  "system": { "systemTag": "provider", "fields": { "platform.system": ["system"] } },
  "game": {
    "gameStartMarker": "game",
    "gameInfo": { "name": ["name", "sortname"], "desc": ["desc"] },
    "mediaInfo": { "box-2D": ["image"], "ss": ["screenshot"] }
  }
}
```

Export templates additionally contain `output` (export options, ROM/media directories, resize rules, actions). Full reference: `docs/v3-templates-cn.md` / `docs/v3-import-template-guide-cn.md`; per-template notes are also summarized in [Import](Import) and [Export](Export).

### Translation Configuration

`data/rules/translation-config.json` (created on demand, git-ignored) no longer holds UI strings — UI i18n lives in `src/main/resources/static/locales/{zh-CN,en-US,ja-JP}.json`. The runtime file stores **translation engines** for the game-field translation tool:

```json
{
  "variables": { "llm_deepseek_api_key": "..." },
  "translation": {
    "defaultService": "llm_deepseek",
    "services": [
      {
        "id": "llm_deepseek",
        "name": "DeepSeek",
        "type": "openai-compatible",
        "url": "https://api.deepseek.com/chat/completions",
        "headers": { "Authorization": "Bearer ${llm_deepseek_api_key}" },
        "requestBody": {
          "model": "deepseek-chat",
          "messages": [ { "role": "system", "content": "…" }, { "role": "user", "content": "…{text}…" } ]
        },
        "responsePath": "choices[0].message.content",
        "validation": { "requiredVariables": ["llm_deepseek_api_key"] }
      }
    ]
  }
}
```

Engines can be managed from the UI (Toolbox → Translation) or via `/api/tools/translation/engines`. See [Translation](Translation).

## Docker Specific Configuration

### Volume Mounts
- `/data` - Application data (database, config, rules, scraper, input, output, backup, rom-db, bios, webplayer, variants)
- `/data/roms` - Game ROMs directory

### Docker Compose Example

```yaml
services:
  frontend-killer:
    image: fansmall/frontendkiller:latest
    container_name: frontend-killer
    ports:
      - "8080:8080"
    volumes:
      - ./data:/data
      - /path/to/roms:/data/roms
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

## JAR File Configuration

### Command Line Arguments

```bash
java -jar webGamelistOper-2.1.jar \
  --server.port=8080 \
  --app.rules.directory=./data/rules
```

### System Properties

```bash
java -Dserver.port=8080 \
     -Dgamelist.ffmpeg.path=/opt/ffmpeg/bin/ffmpeg \
     -jar webGamelistOper-2.1.jar
```

## Logging Configuration

### Log Levels
- DEBUG
- INFO (default for `com.gamelist` and `org.mybatis`)
- WARN
- ERROR

### Log File Location
Logs are written to `logs/application.log` relative to the working directory (7 days history, UTF-8 encoding via `logback-spring.xml`); the Log Viewer page (`/curator/log-viewer`) can tail and download them.

### Log Format
```
[timestamp] [thread] [level] [class] - message
```

## External Tools (chdman / ffmpeg / wit)

External tools are located in this order: UI setting (`system_settings`) → config (`gamelist.chdman.path`, `gamelist.ffmpeg.path`, `gamelist.wit.path`) → environment variables (`CHDMAN`, `FFMPEG`, `WIT`) → system `PATH` → `tools/`, `data/tools/`, `bin/`. Search endpoints: `GET /api/system/tools/health`, `POST /api/system/tools/validate`. Saving an invalid path is refused with 400.

## Advanced Configuration

### Memory Settings
```bash
java -Xmx2g -Xms512m -jar webGamelistOper-2.1.jar
```

### G1GC Garbage Collector
```bash
java -XX:+UseG1GC -jar webGamelistOper-2.1.jar
```

### Remote Debugging
```bash
java -agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=5005 \
     -jar webGamelistOper-2.1.jar
```

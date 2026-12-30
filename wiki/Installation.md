# Installation Guide

This guide covers multiple ways to install and run Frontend-Killer (current version **2.1**).

## Prerequisites

- Docker (recommended) or Java 17+
- Minimum 2GB RAM recommended

## Option 1: Docker (Recommended)

### Quick Start

```bash
# Pull the latest image
docker pull fansmall/frontendkiller:latest

# Create necessary directories
mkdir -p ./data ./roms

# Run the container
docker run -d \
  --name frontend-killer \
  -p 8080:8080 \
  -v ./data:/data \
  -v /path/to/roms:/data/roms \
  -e SPRING_PROFILES_ACTIVE=default \
  -e SERVER_TOMCAT_BASEDIR=/data \
  -e SPRING_RESOURCES_STATIC_LOCATIONS=classpath:/static/,file:/data,file:/data/roms,file:/data/output,file:/data/input \
  -e JAVA_OPTS="-Xmx2g -Xms512m -XX:+UseG1GC" \
  -e PUID=0 -e PGID=0 -e TZ=Asia/Shanghai \
  --restart unless-stopped \
  fansmall/frontendkiller:latest
```

### Docker Compose

Create a `docker-compose.yml` file:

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

Run with:
```bash
docker-compose up -d
```

### unRAID (Community Applications)

Frontend-Killer ships an unRAID template at `unraid/frontend-killer.xml`. Install it from Community Applications, or add it manually via Docker → Add Container with image `fansmall/frontendkiller:latest`, port `8080`, volumes `<appdata>:/data` and `<roms>:/data/roms`, and set `PUID=99` / `PGID=100` for correct ownership on unRAID shares.

## Option 2: JAR File

### Requirements

- Java 17 or higher

### Running

```bash
# Create necessary directories
mkdir -p ./data/rules/export ./data/rules/import ./output ./logs

# Run the JAR file (2.1; version in pom.xml = 2.1)
java -jar webGamelistOper-2.1.jar
```

If you use the Windows `start.bat`, it starts on port `8080` and automatically tries `8081`–`8085` when the port is occupied; the JAR itself uses `server.port` (default `8080`).

### Configuration

You can override default settings using command line arguments or environment variables:

```bash
java -jar webGamelistOper-2.1.jar \
  --server.port=8080 \
  -Dapp.rules.directory=./data/rules
```

## Access

Once running, access the application at:
- **Local**: http://localhost:8080

**Login is required for every request, including localhost.** The access password is stored in `data/config/access.properties` (auto-generated on first start, or set `FK_ACCESS_PASSWORD`). See [Configuration](Configuration#access-authentication).

## Directory Structure

```
./
├── data/           # Application data (persisted volume, mounted at /data)
│   ├── database/   # H2 database (database.db)
│   ├── config/     # access.properties (login password)
│   ├── rules/      # Runtime copy of import/export templates (+ translation-config.json)
│   ├── scraper/    # Scraper media cache — source-first layout (2.1):
│   │               #   games/ss/{sys}/{ssGameId}/, games/tgdb/{sys}/{tgdbId}/,
│   │               #   games/local/{sys}/{stem}/, games/libretro/...
│   │               #   system/{systemId}/{logoRegion}/ (platform icons / system media)
│   ├── input/      # Import staging
│   ├── output/     # Export output
│   ├── backup/     # Backup files (including pre-migration H2 zip)
│   ├── logs/       # Application logs (if configured)
│   ├── rom-db/     # Local matching data (rdb/ + metadat/), created on start
│   ├── tools/      # Drop chdman / ffmpeg / wit here for auto-discovery
│   ├── variants/   # Generated ROM variant copies (VARIANT_PATH)
│   ├── bios/       # Game Mode BIOS files per system (BIOS_PATH)
│   └── webplayer/  # Game Mode EmulatorJS cores (WEBPLAYER_CORES_PATH)
└── roms/           # Game ROMs (mounted at /data/roms)
```

## External Tools and Local Matching Data

### chdman / ffmpeg / wit

The Docker image bundles `chdman` (from `mame-tools`), `ffmpeg` (from apt) and `wit` (Wiimms ISO Tool, used by the `usbloadergx-wii-v3` export template for WBFS split; installed as `/usr/local/bin/wit`).

JAR and EXE builds need `chdman` / `ffmpeg` / `wit` supplied by the user. They are resolved in this order (first hit wins):

1. Path set in the system settings / environment preflight (stored in `system_settings`)
2. `gamelist.chdman.path` / `gamelist.ffmpeg.path` (`CHDMAN_PATH` / `GAMELIST_FFMPEG_PATH`)
3. `CHDMAN` / `FFMPEG` environment variable
4. System `PATH`
5. `tools/`, `data/tools/`, `bin/` under the working directory

**Recommended**: put `chdman.exe` / `ffmpeg.exe` / `wit.exe` into `data/tools/` in the working directory (Docker: `./data/tools/` on the host). On Linux / NAS the file must be executable (`chmod +x ffmpeg`). An invalid path typed in the settings is rejected (saving is refused with 400) rather than silently falling back to another binary. Validate with `GET /api/system/tools/health`.

Downloads: `chdman.exe` from a MAME release (https://www.mamedev.org/release.html) or the `mame-tools` package on Linux; `ffmpeg` from a static build (https://github.com/BtbN/FFmpeg-Builds/releases, https://www.gyan.dev/ffmpeg/builds/) or `apt install ffmpeg` (version 4.x or newer works); `wit` from https://wit.wiimm.de/. Licenses and source links: `THIRD-PARTY-NOTICES.md`.

### Local matching database (rom-db)

libretro-database / DAT data is not shipped — download it and drop it in:

- `/data/rom-db/rdb/` - `.rdb` files
- `/data/rom-db/metadat/` - DAT files (scanned recursively)

Source: https://github.com/libretro/libretro-database (`rdb/` and `metadat/`). Both folders are created automatically at startup, even in an existing installation, so there is always somewhere to copy the files to. Import them on the system settings page afterwards.

## Environment Variables

| Variable | Description | Default |
|----------|-------------|---------|
| `PUID` / `PGID` | UID/GID the app runs as (use 99/100 on unRAID) | 0 / 0 |
| `TZ` | Container timezone | Asia/Shanghai |
| `JAVA_OPTS` | JVM options | -Xmx2g -Xms512m |
| `SPRING_PROFILES_ACTIVE` | Spring profile | default |
| `SERVER_TOMCAT_BASEDIR` | Tomcat base directory | /data |
| `SPRING_RESOURCES_STATIC_LOCATIONS` | Static & media resource locations | classpath:/static/,file:/data,... |
| `FK_ACCESS_PASSWORD` | Initial login password (when no `access.properties` exists) | auto-generated |
| `APP_AUTH_LOCALHOST_BYPASS` | Allow localhost without login | `false` (login required) |
| `H2_CONSOLE_ENABLED` | Enable `/h2-console` for troubleshooting | `false` |
| `APP_VERSION` | Version reported by Agent `/meta` | `2.1` |
| `FK_GUARDIAN_TOKEN` | Token for `/api/system/local-shutdown` (injected by guardian) | empty (disabled) |
| `BIOS_PATH` | Game Mode BIOS directory | `./data/bios` |
| `WEBPLAYER_CORES_PATH` | Game Mode cores directory | `./data/webplayer/cores` |
| `VARIANT_PATH` | ROM variant copies directory | `./data/variants` |
| `CHDMAN_PATH` / `GAMELIST_FFMPEG_PATH` | External tool paths | auto-discovery |

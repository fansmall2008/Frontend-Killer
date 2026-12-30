# Quick Start Guide

Get started with Frontend-Killer in a few minutes. Current version: **2.1**.

## Step 1: Start the Application

### Using Docker (Recommended)

First, create necessary directories:
```bash
mkdir -p ./data ./roms
```

Then run the container:
```bash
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

### Using JAR File

```bash
java -jar webGamelistOper-2.1.jar
```

## Step 2: Access and Log In

Open your browser and navigate to:
```
http://localhost:8080
```

Since 2.0.3 the application requires login, including from localhost. On first start the password is auto-generated into `data/config/access.properties` (or provided via `FK_ACCESS_PASSWORD`); open that file to read the password. After login you land on the **mode select page** (`/`).

> Note: `start.bat` starts on port 8080 and automatically tries 8081–8085 if the port is occupied.

## Step 3: Choose a Mode

- **Curator Mode** (`/curator`) — import, scrape, edit, export
- **Game Mode** (`/gamemode`) — play in the browser (bring your own cores/BIOS)
- **Big Screen Mode** (`/bigscreen`) — full-screen gamepad UI

## Step 4: Import Game Data

1. In Curator Mode, open **Data Import**
2. Select the import template (ES-DE, RetroArch, Pegasus, RetroBat, EmuELEC, WebGamelistOper v3, …) or choose a no-data scan
3. Choose the source file / ROM directory
4. Click **Start Import** — platforms are created automatically when needed

## Step 5: Manage Games

Once imported, you can:

- **View Games**: open a platform or the game list; filter and search
- **Edit Games**: click the edit button to modify game details
- **Scrape**: open **Media Download** (`/curator/media-download`) or click **Scrape** on a platform / game list — first choose **data source + account** (ScreenScraper / TheGamesDB), then options for that source
- **Translate**: use the translation tool in **Toolbox** (`/curator/tools`) or edit translated fields directly
- **Delete Games**: select games and click delete

## Step 6: Export Game Data

1. Click **Export** in the sidebar
2. Select the export template (ES-DE, RetroArch, Pegasus, RetroBat, EmuELEC, USB Loader GX (Wii), games-media, …)
3. Choose the platforms/games to export and options (ROM files, media, resize, actions such as CHD conversion or WBFS split)
4. Click **Start Export**
5. Find exported files in the chosen output directory (default `data/output`)

## Quick Tips

- **Language Switch**: Settings → General → Language (简体中文 / English / 日本語)
- **Search / Filters**: Use the search bar and filter panel in the game list
- **Media Files**: open Media Download to manage media jobs, relink cache and import Libretro Thumbnails
- **Source Accounts**: Settings → Scrape & Media → Source accounts — add ScreenScraper / TheGamesDB accounts (multiple per source supported)
- **Game Service (Agent)**: Settings → Game Service — enable the service, generate a pair code for the FK Agent

## Next Steps

- [Features](Features) - Learn about all features
- [Configuration](Configuration) - Customize settings
- [Troubleshooting](Troubleshooting) - Fix common issues

# Frontend-Killer

*(formerly known as Web GameList Oper)*

Welcome to the Frontend-Killer Wiki! Frontend-Killer is a self-hosted web application for curating game libraries for retro frontends — import, scrape, edit, export — and (since 2.0) for playing games directly in the browser. Current version: **2.1**.

## Features

- 🎮 **Game List Management** — Create, edit, merge, filter and manage game entries
- 📥 **Import** — v3 JSON templates for ES-DE, RetroArch, Pegasus, RetroBat, EmuELEC, Skraper-ES, WebGamelistOper and no-data scanning
- 📤 **Export** — v3 templates for ES-DE, RetroArch, Pegasus, RetroBat, EmuELEC, USB Loader GX (Wii) and generic media folder
- 🕷️ **Multi-source Scraping (2.1)** — ScreenScraper and TheGamesDB accounts, per-account concurrency, source-first media layout, resumable three-zone job queue
- 🖼️ **Media Management** — media job page, cache relink, Libretro Thumbnails import, cache cleanup
- 🌐 **Internationalization** — Chinese, English and Japanese UI; AI field-translation tool with pluggable engines
- 🕹️ **Game Mode (2.0)** — play games in the browser with EmulatorJS (36 systems, bring-your-own cores & BIOS)
- 📺 **Big Screen Mode (2.0.3)** — gamepad-driven TV/console-style UI for Steam Deck / handheld / DIY devices
- 🔌 **Game Service / Agent API v1 (2.1)** — pair a remote FK Agent device, serve platforms, games, ROM files and media over a Bearer-token API
- 🔐 **Access Authentication (2.0.3)** — password login for all pages/APIs, including localhost by default

## Quick Links

- [Installation](Installation) - How to install and run the application
- [Quick Start](Quick-Start) - Get started in minutes
- [How to Use](How-to-Use) - Complete usage guide (Chinese)
- [How to Use (EN)](How-to-Use-EN) - Complete usage guide (English)
- [Features](Features) - Detailed feature documentation
- [Configuration](Configuration) - Configuration options
- [Import Templates](Import) - v3 import templates
- [Export Rules](Export) - v3 export templates
- [Translation](Translation) - UI languages and the game-field translation tool
- [API Reference](API) - REST API overview
- [Troubleshooting](Troubleshooting) - Common issues and solutions

## Getting Started

1. **Install** - Follow the [Installation](Installation) guide
2. **Run** - Start the application using Docker or the JAR file (default port `8080`)
3. **Access** - Open http://localhost:8080 and log in (see [Configuration](Configuration#access-authentication))
4. **Choose a mode** - Curator mode (`/curator`) to manage your library, Game mode (`/gamemode`) to play, Big Screen mode (`/bigscreen`)
5. **Import/Export** - Begin managing your game library

## Project Links

- **GitHub**: [fansmall2008/Frontend-Killer](https://github.com/fansmall2008/Frontend-Killer)
- **Docker Hub**: [fansmall/frontendkiller](https://hub.docker.com/r/fansmall/frontendkiller) (legacy mirror: `fansmall/webgamelistoper`)
- **Changelog**: [CHANGELOG.md](https://github.com/fansmall2008/Frontend-Killer/blob/main/CHANGELOG.md)
- **User Manual (zh/en/ja)**: [docs/software-guide](https://github.com/fansmall2008/Frontend-Killer/tree/main/docs/software-guide)
- **Agent API v1 contract**: `docs/agent-api-v1.md` in the repository
- **Java SDK**: [fansmall2008/fkl-sdk](https://github.com/fansmall2008/fkl-sdk)
- **Agent (planned)**: [fansmall2008/fkl-agent](https://github.com/fansmall2008/fkl-agent)

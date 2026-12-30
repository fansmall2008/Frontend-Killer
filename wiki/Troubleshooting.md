# Troubleshooting

This guide helps you solve common issues with Frontend-Killer (current version **2.1**).

## Common Issues

### Issue: Application won't start

**Symptoms:**
- Container exits immediately
- Error messages in logs
- Cannot access http://localhost:8080

**Solutions:**
1. **Check port availability**
   ```bash
   netstat -tlnp | grep 8080
   ```
   Use a different port if 8080 is in use (`--server.port=...`; `start.bat` automatically tries 8080–8085).
2. **Check directory permissions**
   ```bash
   chmod -R 755 ./data ./logs
   ```
3. **Check logs**
   ```bash
   docker logs frontend-killer
   # or ./logs/application.log
   ```

### Issue: Locked out / login page keeps returning

- The access password is stored in plain text in `data/config/access.properties` (`password=...`). Read or edit it there and restart.
- Deleting the file and restarting regenerates the password (or uses `FK_ACCESS_PASSWORD` if set).
- Since 2.1 localhost also requires login (`APP_AUTH_LOCALHOST_BYPASS` defaults to `false`). Set `APP_AUTH_LOCALHOST_BYPASS=true` temporarily only if you understand the risk.
- API calls without a valid session return `401`; page requests redirect to `/login`. Check that cookies for the host are not blocked.

### Issue: Import templates not loading

**Symptoms:** "No templates available", empty template dropdown.

1. **Verify rules directory exists**: `ls -la ./data/rules/import/` (runtime templates are read from `data/rules`, not from the repository `rules/`).
2. **Check file permissions**: `chmod 644 ./data/rules/import/*.json`.
3. **Verify JSON format**: templates must be valid JSON with `templateInfo.version = 3` and `direction = "import"`. Old v1 templates (`pegasus.json` etc.) are ignored.

### Issue: Export templates not found

1. Check `./data/rules/export/` contains `*-v3.json` files.
2. Verify `templateInfo.version = 3` and `direction = "export"`.
3. If a template references `${...}` variables or actions, ensure external tools (chdman / ffmpeg / wit) are configured — missing tools disable those actions.

### Issue: Template import garbled characters

- Save the source file in UTF-8 (data files like `gamelist.xml` and templates are read as UTF-8).

### Issue: Database connection error

- Frontend-Killer uses embedded **H2** (no SQLite). Data file: `data/database/database.db`.
- Ensure `./data/database` exists and is writable. Schema is created/upgraded idempotently from `sql/init.sql` on startup.
- For troubleshooting only, enable the H2 console with `H2_CONSOLE_ENABLED=true` (`/h2-console`, disabled by default).

### Issue: Media files not showing

1. **Check media cache layout (2.1 source-first)**:
   ```
   data/scraper/games/ss/{sys}/{ssGameId}/{type}.{ext}
   data/scraper/games/tgdb/{sys}/{tgdbId}/{type}.{ext}
   data/scraper/games/local/{sys}/{stem}/{type}.{ext}
   data/scraper/games/libretro/...
   ```
   The authoritative index is the `media_asset` table; after the 2.1 upgrade the old layout is migrated automatically on first start.
2. **Check file permissions**.
3. **After re-import or DB rebuild**, media is not auto-linked (by design): use **Relink media cache** on the game list / platform page (choose source, fill-missing or overwrite).

### Issue: Media path migration notice on the dashboard

On the first 2.1 start the old media layout is moved to the source-first layout (H2 backed up first to `data/backup/pre-media-path-*.zip`). The dashboard shows a one-time notice with the migration report; acknowledge it with `POST /api/system/media-path-migration/ack`. Do **not** downgrade directly to an older version after migration (rollback steps are in `CHANGELOG.md` 2.1).

### Issue: Scrape job does not start / stops immediately

- **No account / invalid credentials**: check Settings → Scrape & Media → Source accounts → Test.
- **Quota exhausted**: SS daily quota or TGDB monthly quota (`remaining_monthly_allowance`). Media page shows remaining quota and reset time; exhausted quota forces the job to STOP (failed URLs are kept for retry).
- **SS `maxThreads = 0`**: account can't run concurrently (another task holds the account or server says 0) — the account runs one job at a time; different accounts run in parallel.
- **Not logged in**: job submission APIs require the login cookie.

### Issue: Export format conversion / WBFS split unavailable

- Requires external tools: `chdman` (CHD), `ffmpeg` (audio tracks), `wit` (WBFS split).
- Configure in Settings → General → Environment preflight (or drop binaries into `data/tools/`), then check `GET /api/system/tools/health`. Invalid paths are rejected when saving (400).

### Issue: Game Mode / Big Screen Mode

- Cores and BIOS are **not distributed**: put cores into `data/webplayer/cores` (env `WEBPLAYER_CORES_PATH`) and BIOS into `data/bios/{systemKey}/` (env `BIOS_PATH`).
- A platform maps to a WebPlayer system through its bound scraper system; check BIOS warnings in the launch dialog (soft validation with force-launch option).
- Big Screen Mode is intended for Steam Deck / handhelds / DIY devices; a regular TV browser may not work.

### Issue: Language not switching

- UI language files live in `src/main/resources/static/locales/{zh-CN,en-US,ja-JP}.json` (not `translation-config.json`).
- Hard refresh (Ctrl+Shift+R) and check DevTools → Network that `/locales/<lang>.json` loads without error.
- `translation-config.json` is only for the game-field translation tool engines.

### Issue: High memory usage

1. Increase heap:
   ```bash
   java -Xmx4g -Xms1g -jar webGamelistOper-2.1.jar
   ```
2. Use G1GC:
   ```bash
   java -XX:+UseG1GC -Xmx4g -jar webGamelistOper-2.1.jar
   ```
3. Limit concurrency in source accounts (TGDB concurrency 1–10) and avoid large parallel imports.

## Log Analysis

### Locating Logs
- Local (default): `./logs/application.log` (7 days history, UTF-8)
- Log Viewer page: `/curator/log-viewer`

### Common Log Patterns

```
INFO  c.g.s.impl.ExportRuleServiceImpl - Loading export rules from: .../data/rules/export
WARN  c.g.s.impl.ExportRuleServiceImpl - No export rules loaded from: .../data/rules/export
```

## Getting Help

1. **Check GitHub Issues**: [Frontend-Killer Issues](https://github.com/fansmall2008/Frontend-Killer/issues)
2. **Provide Information**: version (2.1), Docker/Java version, log files, steps to reproduce, screenshots.
3. **Agent API questions**: see `docs/agent-api-v1.md` and the [fkl-sdk](https://github.com/fansmall2008/fkl-sdk) repository.

## FAQ

### Q: Can I run multiple instances?
A: Yes, but each instance must have its own data directory and port.

### Q: How do I upgrade?
A: Pull the latest image and restart. Data persists in volumes. 2.1 performs a one-time automatic media layout migration with H2 backup.

### Q: Does it support Windows?
A: Yes — run the JAR directly, or use the Windows package / guardian EXE.

### Q: How do I backup my data?
A: Copy the `./data` directory, or use Settings → Data & Maintenance → Backup.

### Q: What browsers are supported?
A: Chrome, Firefox, Safari, and Edge (latest versions).

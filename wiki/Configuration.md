# Configuration

This guide explains how to configure Frontend-Killer.

## Configuration Files

### application.properties

Main application configuration file located at `src/main/resources/application.properties`.

#### Server Settings
```properties
server.port=8080
server.tomcat.basedir=/data
```

#### Data Paths
```properties
app.data.path=${DATA_PATH:/data}
app.output.path=${OUTPUT_PATH:/output}
app.roms.path=${ROMS_PATH:/data/roms}
```

#### Database Settings
```properties
spring.datasource.url=jdbc:sqlite:${app.data.path}/database/example_db.sqlite
spring.datasource.driver-class-name=org.sqlite.JDBC
spring.datasource.username=admin
spring.datasource.password=password
```

#### Static Resources
```properties
spring.resources.static-locations=classpath:/static/,file:${app.data.path},file:${app.roms.path},file:${app.output.path}
```

## Environment Variables

| Variable | Description | Default Value |
|----------|-------------|---------------|
| `APP_PORT` | Service port | 8080 |
| `DATA_PATH` | Data directory | /data |
| `OUTPUT_PATH` | Export output directory | /output |
| `ROMS_PATH` | Game ROMs directory | /data/roms |
| `SPRING_PROFILES_ACTIVE` | Active profile | default |
| `SERVER_TOMCAT_BASEDIR` | Tomcat base directory | /data |
| `JAVA_OPTS` | Java VM options | -Xmx2g -Xms512m |
| `FK_ACCESS_PASSWORD` | Initial access password (used only on first startup when no password file exists) | auto-generated |
| `APP_AUTH_LOCALHOST_BYPASS` | Allow localhost requests without login | true |

## Access Authentication

Since 2.0.3, all pages and business APIs require authentication when accessed
from outside the machine (LAN / WAN). This protects your game metadata,
import/export operations and ROM files on NAS deployments.

### How it works

- The access password is stored in `data/config/access.properties` (plain text,
  visible and editable from your file manager). On first startup it is
  auto-generated; alternatively it can be provided via `FK_ACCESS_PASSWORD`.
- Logging in returns an `FK_AUTH` cookie (HttpOnly, SameSite=Lax) valid for
  30 days; sessions are revoked on application restart.
- Requests from `127.0.0.1` / `::1` (local machine) are exempt by default so
  the JAR/EXE local experience is unchanged. Set `APP_AUTH_LOCALHOST_BYPASS=false`
  to require login for every request.

### Resetting the password

Delete `data/config/access.properties` and restart the application: a new
password is generated automatically (or taken from `FK_ACCESS_PASSWORD` if set).

### API

| Endpoint | Description |
|----------|-------------|
| `POST /api/auth/login` | Body `{"password": "..."}`; 200 + `FK_AUTH` cookie on success |
| `POST /api/auth/logout` | Revokes the current session |
| `GET /api/auth/status` | Returns `{authenticated, localhostBypass}` |

Unauthenticated API calls receive `401`; unauthenticated page requests are
redirected to `/login`.

## Rules Configuration

### Directory Structure
```
data/rules/
├── export/          # Export rules
│   ├── pegasus.json
│   └── retrobat.json
├── import/          # Import templates
│   ├── pegasus.json
│   └── retrobat.json
└── translation-config.json  # Translation configuration
```

### Export Rules Format

Example `pegasus.json`:
```json
{
  "frontend": "pegasus",
  "name": "Pegasus Frontend",
  "exportPath": "pegasus",
  "gameListFile": "game_list.xml",
  "mediaDirectories": {
    "boxFront": "media/boxfront",
    "boxBack": "media/boxback",
    "screenShot": "media/screenshots",
    "video": "media/videos"
  }
}
```

### Translation Configuration

The `translation-config.json` file contains language translations:

```json
{
  "zh": {
    "game-name": "游戏名称",
    "game-path": "游戏路径"
  },
  "en": {
    "game-name": "Game Name",
    "game-path": "Game Path"
  },
  "ja": {
    "game-name": "ゲーム名",
    "game-path": "ゲームパス"
  }
}
```

## Docker Specific Configuration

### Volume Mounts
- `/data` - Application data (database, rules, scraper, input, output, logs, backup)
- `/data/roms` - Game ROMs directory

### Docker Compose Example

```yaml
services:
  frontend-killer:
    image: fansmall/frontendkiller:latest
    container_name: frontend-killer
    ports:
      - "8081:8080"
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
java -jar webGamelistOper-1.2.jar \
  --server.port=8081 \
  --app.data.path=/custom/data \
  --app.output.path=/custom/output
```

### System Properties

```bash
java -Dserver.port=8081 \
     -Dapp.data.path=/custom/data \
     -jar webGamelistOper-1.2.jar
```

## Logging Configuration

### Log Levels
- DEBUG
- INFO
- WARN
- ERROR

### Log File Location
Logs are stored in:
- Docker: `/data/logs/`
- Local: `./logs/`

### Log Format
```
[timestamp] [thread] [level] [class] - message
```

## Advanced Configuration

### Memory Settings
```bash
java -Xmx2g -Xms512m -jar webGamelistOper-1.2.jar
```

### G1GC Garbage Collector
```bash
java -XX:+UseG1GC -jar webGamelistOper-1.2.jar
```

### Remote Debugging
```bash
java -agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=5005 \
     -jar webGamelistOper-1.2.jar
```
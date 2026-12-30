# Contributing

Welcome to Frontend-Killer! We welcome contributions from everyone.

## How to Contribute

### 1. Fork the Repository

Click "Fork" on GitHub: [fansmall2008/Frontend-Killer](https://github.com/fansmall2008/Frontend-Killer)

### 2. Clone Your Fork

```bash
git clone https://github.com/your-username/Frontend-Killer.git
cd Frontend-Killer
```

### 3. Create a Branch

```bash
git checkout -b feature/your-feature-name
```

### 4. Make Changes

Follow the existing code style and keep changes focused.

### 5. Test Your Changes

```bash
# Run Maven tests
mvn test

# Build the project (version is 2.1, artifact target/webGamelistOper-2.1.jar)
mvn clean package -DskipTests

# Run the application
java -jar target/webGamelistOper-2.1.jar
```

### 6. Commit, Push, and open a Pull Request

```bash
git add .
git commit -m "Add feature: ..."
git push origin feature/your-feature-name
```

Then open a Pull Request against the main repository.

## Code Guidelines

### Java Code Style
- 4 spaces indentation; standard Java naming
- Add Javadoc for public methods
- Spring Boot 3.2 + MyBatis + H2 (embedded, file mode; schema from `src/main/resources/sql/init.sql`)

### JavaScript / HTML Code Style
- 2 spaces indentation, camelCase
- UI i18n keys via `data-i18n` in `static/locales/{zh-CN,en-US,ja-JP}.json` — add keys to all three locale files

### Commit Message Guidelines
- Imperative mood: "Add feature" not "Added feature"
- Concise; reference issues when applicable ("Fix #123")

## Reporting Issues

### Bug Reports
Include steps to reproduce, expected vs actual behavior, logs (`logs/application.log`), screenshots, and environment (Docker/JAR, Java version, OS).

### Feature Requests
Describe the feature, use case, and expected behavior.

## Development Setup

### Prerequisites
- Java 17+
- Maven 3.8+
- Git

### Local Development

```bash
git clone https://github.com/fansmall2008/Frontend-Killer.git
cd Frontend-Killer
mvn clean package -DskipTests
java -jar target/webGamelistOper-2.1.jar
# Open http://localhost:8080 (login password in data/config/access.properties)
```

### Docker Development

```bash
docker build -t webgamelistoper:dev .
docker run -p 8080:8080 -v $(pwd)/data:/data webgamelistoper:dev
```

## Project Structure

```
webGamelistOper/
├── src/main/java/com/gamelist/
│   ├── agent/          # Agent API v1 (/api/agent/v1), admin API (/api/agent-admin), AgentAuthFilter
│   ├── auth/           # Access authentication (AuthFilter, AuthService, AuthController)
│   ├── config/         # Initializers & migrations (DB init, media path migration, source accounts, …)
│   ├── controller/     # REST controllers
│   ├── export/         # Export engine (v3 templates, actions)
│   ├── filter/         # Web filters
│   ├── mapper/         # MyBatis mappers (annotations + XML in resources/mappers)
│   ├── model/          # Entities / DTOs
│   ├── service/        # Business logic
│   │   ├── impl/       # Service implementations (gamemode, tools, translation, …)
│   │   └── media/      # Scrape/media pipeline: MediaSourceProvider SPI (SsProvider, TgdbProvider),
│   │                   # MediaJobService, UnifiedScheduler, GameMediaLinker, MediaAssetService, GameIdentityService
│   ├── util/           # Utilities
│   ├── variant/        # ROM variant modules (chdman / ffmpeg / wit / ciso / ECM)
│   └── xml/            # Legacy XML parsing helpers
├── src/main/resources/
│   ├── static/         # Frontend (templates pages' JS/CSS, locales/*.json, js/i18n.js, bigscreen*, gamemode*, agent-service*)
│   ├── templates/      # Thymeleaf pages (mode-select, index, game-list, media-download, system-settings, …)
│   ├── sql/init.sql    # Idempotent schema source of truth
│   ├── mappers/*.xml   # MyBatis XML
│   ├── rules/          # Bundled seeds (scrape/tgdb-platforms.json, variants/*)
│   ├── data/           # Bundled system baseline, disc-serial tables, webplayer-systems.json
│   └── application.properties
├── rules/              # Versioned v3 templates (import/, export/) + translation-config.json seed
├── docs/               # Design docs, v3 template docs, agent-api-v1.md, software-guide/ (zh/en/ja user manual)
├── wiki/               # GitHub wiki pages
├── distribution/       # Release packaging assets (jar-release/, docs/, exe/)
├── fnos/               # fnOS (飞牛) package assets
├── unraid/             # unRAID template
├── pom.xml             # version 2.1
└── README.md
```

### Related Repositories

- [fkl-sdk](https://github.com/fansmall2008/fkl-sdk) — Java SDK for the Agent API (0.1.0, developed inside this repo at `fkl-sdk/` and pushed separately)
- [fkl-agent](https://github.com/fansmall2008/fkl-agent) — remote Agent device (skeleton)

## Testing

```bash
mvn test
mvn test -Dtest=SomeTest
```

- JUnit 5 + Mockito; add unit tests for new features.
- Front-end sanity checks: start the app and verify the affected pages (login required, including localhost).

## Documentation

When changing behavior, update:
- `README.md` / `CHANGELOG.md`
- relevant `wiki/` pages and `docs/` (e.g. `docs/agent-api-v1.md` for Agent API changes, `docs/v3-templates-*.md` for template engine changes)
- `docs/software-guide/` chapters (zh/en/ja) for user-facing changes
- `THIRD-PARTY-NOTICES.md` when adding third-party dependencies or data sources

## Code Review Process

1. Pull Request submitted
2. Automated tests run
3. Reviewer assigned
4. Feedback and changes
5. Merge

## Community

- Issues: [Issue Tracker](https://github.com/fansmall2008/Frontend-Killer/issues)
- Discussions: [GitHub Discussions](https://github.com/fansmall2008/Frontend-Killer/discussions)

## License

By contributing to Frontend-Killer, you agree that your contributions will be licensed under the MIT License.

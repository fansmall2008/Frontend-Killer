# Agent API v1 契约

> 状态：定稿（v1 草案，随 2.1 实现）
> 适用组件：Frontend-Killer（FK）主程序 · 设备端 agent · 独立 SDK
> 契约先行说明：本文件是 FK 与 agent（以及未来独立发布的 SDK）之间的**唯一协议来源**。FK 服务端按本契约实现接口；SDK 作为独立版本发布的客户端库按本契约实现，不反向依赖 FK 内部代码。

---

## 1. 背景与职责边界

| 组件 | 职责 |
| --- | --- |
| **FK 主程序** | 游戏整理、页面游戏（EmulatorJS）、**游戏服务端**：设备接入鉴权、只读目录/清单/下载/BIOS/媒体接口、管理端设备与注册码管理 |
| **agent** | 运行在玩家设备上：本地模拟器配置与启动、游戏浏览、缓存（保留原文件名）、通过 SDK 访问 FK |
| **SDK** | 按本契约封装的客户端库（未来独立发版），供 agent 调用，不耦合 FK 内部实现 |

v1 **只读**：agent 只能读取游戏目录、版本清单、文件、BIOS、媒体，不能修改 FK 数据（不能写游戏、不能上传、不能改设置）。管理操作（开关、注册码、设备、令牌）只能通过 FK 网页登录后的管理接口 `/api/agent-admin/**` 完成。

---

## 2. 传输与通用约定

- 协议：HTTP/1.1，Base URL：`http://<fk-host>:<port>/api/agent/v1`
- 字符集：UTF-8；请求与响应均为 `application/json`（文件/媒体流除外）
- 时间：JSON 中时间字段统一为 ISO-8601 UTC 字符串（如 `2026-12-26T08:30:00Z`），同时附带毫秒时间戳的字段以 `AtMillis` 结尾；`serverTime` 为毫秒时间戳
- 幂等：所有 GET 接口幂等；`POST /register` 与 `POST /heartbeat` 不幂等
- 版本：路径中的 `v1` 为协议主版本；响应中的 `protocol: "v1"`

### 2.1 认证

除 `POST /register` 外，**全部接口**要求请求头：

```
Authorization: Bearer fka_<64位十六进制随机串>
```

- Token 由 FK 在注册设备或手动添加设备时生成，**明文只在生成时展示一次**，FK 数据库只保存 SHA-256 哈希与前缀
- 令牌无效 → `401 UNAUTHORIZED`；令牌已吊销/轮换 → `401 TOKEN_REVOKED`；设备已吊销 → `401 DEVICE_REVOKED`
- **不存在 localhost 豁免**：即使从本机访问也必须携带 Token
- FK 的 `agent.service.enabled` 开关关闭时，除 `/register` 外所有接口返回 `403 SERVICE_DISABLED`（`/register` 同样返回 `SERVICE_DISABLED`）

### 2.2 响应信封

JSON 成功响应（除二进制流）：

```json
{ "success": true, ...数据字段 }
```

失败响应（所有接口，包括二进制接口的错误分支）：

```json
{ "success": false, "code": "ERROR_CODE", "message": "可读说明" }
```

### 2.3 错误码

| HTTP | code | 含义 |
| --- | --- | --- |
| 400 | `BAD_REQUEST` | 参数缺失或格式错误 |
| 400 | `VERSION_UNAVAILABLE` | 指定版本不可用（文件缺失/主文件已变化） |
| 400 | `INVALID_FILE_ID` | fileId 无法解析 |
| 401 | `UNAUTHORIZED` | 缺少/无效 Token |
| 401 | `TOKEN_REVOKED` | 令牌已吊销或已轮换 |
| 401 | `DEVICE_REVOKED` | 设备已吊销 |
| 403 | `SERVICE_DISABLED` | FK 未开启游戏服务开关 |
| 404 | `GAME_NOT_FOUND` | 游戏不存在 |
| 404 | `PLATFORM_NOT_FOUND` | 平台不存在 |
| 404 | `VERSION_NOT_FOUND` | 该游戏未生成指定版本 |
| 404 | `GAME_FILE_MISSING` | ROM 文件不存在 |
| 404 | `FILE_NOT_FOUND` | fileId 指向的文件不存在 |
| 404 | `MEDIA_NOT_FOUND` | 媒体文件不存在 |
| 404 | `NOT_FOUND` | 其他资源不存在（含未知接口） |
| 410 | `PAIR_CODE_EXPIRED` | 注册码已过期 |
| 400 | `PAIR_CODE_INVALID` | 注册码不存在或已使用 |
| 416 | `RANGE_NOT_SATISFIABLE` | Range 请求越界 |
| 429 | `RATE_LIMITED` | 请求过于频繁（注册接口按 IP 限速） |
| 500 | `INTERNAL_ERROR` | 服务端内部错误 |

---

## 3. 设备接入模型（多设备 / 多令牌）

- 每个 FK 实例只有一个管理员（网页登录）；一个管理员可接入 **多台设备**，每台设备一个稳定身份；每台设备可拥有多个令牌，但同一时刻只有一个 `ACTIVE` 令牌（轮换后旧令牌立即失效）
- 接入流程：
  1. 管理员在 FK「系统设置 › 游戏服务」中开启总开关
  2. 管理员点击「生成注册码」，得到 8 位一次性注册码（有效期 10 分钟；重新生成会作废上一个未使用的注册码）
  3. agent 调用 `POST /register`，提交注册码与设备信息，获得设备 ID 与 Token（**Token 只返回这一次**）
  4. agent 保存 Token（建议加密/受限权限保存），后续所有请求携带 `Authorization: Bearer ...`
  5. agent 可选周期调用 `POST /heartbeat` 上报在线与版本
- 管理端可随时：设备改名、重新生成令牌（旧令牌失效）、吊销设备（设备与其全部令牌立即失效）、手动添加设备（不经注册码直接签发令牌，用于测试或离线登记）

### 3.1 服务端存储（供实现参考）

| 表 | 说明 |
| --- | --- |
| `agent_device` | 设备：`device_uid`、名称、OS、架构、主机名、agent 版本、状态（ACTIVE/REVOKED）、创建/最近访问时间、最近 IP |
| `agent_token` | 令牌：`device_id`、`token_prefix`、`token_hash`（SHA-256）、状态（ACTIVE/ROTATED/REVOKED）、创建/最近使用/吊销时间 |
| `agent_pair_code` | 注册码：`code_hash`（SHA-256）、状态（ACTIVE/USED/REVOKED/EXPIRED）、过期时间、使用时间、使用设备 |

服务开关保存在 `system_settings` 表，键为 `agent.service.enabled`（默认 `false`，即默认不对外提供游戏服务）。

---

## 4. Agent API 接口

### 4.1 `POST /register` — 设备注册（唯一匿名接口）

请求：

```json
{
  "pairCode": "ABCD2345",
  "name": "书房 Windows PC",
  "os": "windows",
  "arch": "x64",
  "hostname": "DESKTOP-001",
  "agentVersion": "0.1.0"
}
```

- `pairCode` 必填；其余字段可选（缺省：`name` 默认 `hostname` 或 `"Agent Device"`，`os`/`arch` 为空，`agentVersion` 为空）

成功响应 `200`：

```json
{
  "success": true,
  "protocol": "v1",
  "server": { "name": "Frontend-Killer", "version": "2.1" },
  "device": { "id": "dev_9f3a1c2b4d5e6f70", "name": "书房 Windows PC", "createdAt": "2026-12-26T08:30:00Z" },
  "token": "fka_<64位十六进制>"
}
```

失败：`403 SERVICE_DISABLED`、`400 PAIR_CODE_INVALID`、`410 PAIR_CODE_EXPIRED`、`429 RATE_LIMITED`（同一 IP 每分钟最多 10 次注册尝试）。

### 4.2 `GET /meta` — 服务端元信息与能力协商

响应：

```json
{
  "success": true,
  "protocol": "v1",
  "server": { "name": "Frontend-Killer", "version": "2.1" },
  "serviceEnabled": true,
  "capabilities": ["platforms", "games", "gameFiles", "bios", "files", "media", "heartbeat"],
  "libraryRevision": "2.1:g1234:5678:v200:300:p10",
  "counts": { "platforms": 10, "games": 1234, "variants": 200 },
  "serverTime": 1795681800000
}
```

- `libraryRevision`：不透明字符串，当平台/游戏/版本数量或最新 ID 变化时变化，供 agent 判断本地缓存是否需要刷新
- `capabilities`：后续版本只增不减；客户端应忽略未知能力

### 4.3 `POST /heartbeat` — 心跳（可选）

请求体可为空或：

```json
{ "agentVersion": "0.1.0" }
```

响应：`{ "success": true, "serverTime": 1795681800000, "protocol": "v1" }`。服务端刷新设备 `last_seen_at`、`last_ip`（如带 `agentVersion` 则更新版本）。

### 4.4 `GET /platforms` — 平台目录

仅返回**至少有一个游戏**的平台：

```json
{
  "success": true,
  "platforms": [
    {
      "id": 3,
      "name": "PlayStation",
      "system": "psx",
      "systemId": 57,
      "systemKey": "psx",
      "gameCount": 120,
      "iconUrl": "/api/agent/v1/platforms/3/icon"
    }
  ]
}
```

- `systemKey`：对应 FK 内置机种目录（`webplayer-systems.json`）的 key；无法映射时为 `null`
- `iconUrl`：平台图标存在时给出（相对 Base URL 的路径），否则为 `null`

### 4.5 `GET /platforms/{platformId}/icon` — 平台图标（二进制）

- 成功：`200`，图片字节流；`Content-Type` 按扩展名；带 `ETag`、`Cache-Control: private, max-age=86400`；支持 `HEAD` 与 `If-None-Match`（命中返回 `304`）
- 图标不存在：`404` JSON 错误 `NOT_FOUND`

### 4.6 `GET /platforms/{platformId}/bios` — 平台（机种）BIOS 需求与可用性

```json
{
  "success": true,
  "platformId": 3,
  "systemKey": "psx",
  "hasBiosTable": true,
  "biosRequiredSatisfied": true,
  "missingRequired": [],
  "entries": [
    {
      "file": "scph5501.bin",
      "desc": "BIOS (US)",
      "requirement": "required",
      "md5": "490f666e1afb15b7362b406ed1cea246",
      "region": "US",
      "coreOnly": null,
      "alias": null,
      "installed": true,
      "verification": "verified",
      "sizeBytes": 524288,
      "fileMd5": "490f666e1afb15b7362b406ed1cea246",
      "fileId": "eyJ0IjoiYiIsInMiOiJwc3giLCJmIjoic2NwaDU1MDEuYmluIn0"
    }
  ]
}
```

- `requirement`：`required` / `optional` / `conditional` / `unspecified`（与 FK BIOS 表一致）
- `installed=false` 时无 `sizeBytes`/`fileMd5`/`fileId`
- `fileId` 用于 `GET /files/{fileId}` 下载该 BIOS 文件；下载时 `Content-Disposition` 的文件名为 `file`（规范名），agent 按此名写入本地 BIOS 目录
- 平台未映射机种或无 BIOS 表时：`hasBiosTable: false`、`entries: []`、`biosRequiredSatisfied: true`
- FK 只分发用户自己已导入的 BIOS；不提供、不下载任何 BIOS 内容

### 4.7 `GET /games` — 游戏列表（分页）

查询参数：

| 参数 | 默认 | 说明 |
| --- | --- | --- |
| `platformId` | 无 | 仅返回该平台游戏 |
| `search` | 无 | 按游戏名/路径模糊搜索（不区分大小写） |
| `page` | 1 | 从 1 开始 |
| `pageSize` | 50 | 1–200，超出按边界截断 |

响应：

```json
{
  "success": true,
  "page": 1,
  "pageSize": 50,
  "total": 1234,
  "totalPages": 25,
  "games": [
    {
      "id": 101,
      "name": "Chrono Cross",
      "platformId": 3,
      "platformName": "PlayStation",
      "systemKey": "psx",
      "fileName": "Chrono Cross (USA).chd",
      "fileExists": true,
      "coverUrl": "/api/agent/v1/media/101/box2d"
    }
  ]
}
```

- `fileName`：默认格式主文件名（不含目录）；`coverUrl`：按 `box2d > steamgrid > image > thumbnail > ss > box3D > fanart > wheel` 选第一个存在的媒体，均为相对 Base URL 路径，无则 `null`

### 4.8 `GET /games/{gameId}` — 游戏详情

```json
{
  "success": true,
  "game": {
    "id": 101,
    "gameId": "psx-001",
    "name": "Chrono Cross",
    "translatedName": null,
    "desc": "...",
    "translatedDesc": null,
    "platformId": 3,
    "platformName": "PlayStation",
    "systemId": 57,
    "systemKey": "psx",
    "developer": "Square",
    "publisher": "Square",
    "genre": "RPG",
    "players": "1",
    "rating": 0.85,
    "releaseDate": "1999-11-18",
    "fileName": "Chrono Cross (USA).chd",
    "multiFile": false,
    "versions": [
      { "format": "", "label": "默认格式", "fileName": "Chrono Cross (USA).chd", "sizeBytes": 601234567, "isDefault": true, "exists": true },
      { "format": "chd", "label": "CHD", "fileName": "Chrono Cross (USA).chd", "sizeBytes": 412345678, "isDefault": false, "exists": true }
    ],
    "media": {
      "box2d": "/api/agent/v1/media/101/box2d",
      "wheel": "/api/agent/v1/media/101/wheel",
      "ss": "/api/agent/v1/media/101/ss"
    }
  }
}
```

- `versions`：第一项永远是默认格式（`format: ""`）；其余为已生成、有效且未过期的版本；`format` 取值即 `game_variant.format`（如 `chd`、`iso`、`cso`、`zip`、`7z`）
- `media`：只列出**实际存在**的媒体文件，键为媒体类型名（同 FK 媒体字段名，如 `box2d`、`steamgrid`、`image`、`thumbnail`、`ss`、`wheel`、`marquee`、`fanart`、`video`、`manual` 等），值为相对 Base URL 的下载路径

### 4.9 `GET /games/{gameId}/files` — 运行文件清单

查询参数：`version`（可选；空 / `default` / `original` 均表示默认格式；其他值为 `game_variant.format`）

响应：

```json
{
  "success": true,
  "gameId": 101,
  "version": "",
  "versionLabel": "默认格式",
  "multiFile": false,
  "files": [
    {
      "fileId": "eyJ0IjoiZyIsImciOjEwMSwidiI6IiIsImkiOjB9",
      "role": "main",
      "fileName": "Chrono Cross (USA).chd",
      "relativePath": "Chrono Cross (USA).chd",
      "sizeBytes": 601234567,
      "modifiedAt": 1795000000000,
      "md5": null,
      "crc32": null
    }
  ]
}
```

- `role`：
  - `main`：本次选中版本的主文件（默认格式为原始主文件；指定版本时为该变体的文件）
  - `disc`：多盘/多文件游戏（`multiFile=true` 且存在 `multiFileContent`）的其余盘文件，按清单顺序；仅默认格式支持
- `fileName`：agent 保存到本地缓存时使用的**原文件名**（多盘条目为其 basename；BIOS 为规范名）
- `relativePath`：相对路径（普通游戏即文件名本身；多盘游戏为相对平台目录的路径，可能含 `\` 或 `/` 分隔，统一使用 `/`）
- `md5` / `crc32`：FK 数据库已知的校验值（仅默认格式主文件可能非空）；可能为 `null`，agent 不得依赖其必存在
- `modifiedAt`：文件最后修改时间（毫秒）；配合 `sizeBytes` 作为缓存校验依据
- 版本不可用/不存在/主文件缺失：分别返回 `400 VERSION_UNAVAILABLE`、`404 VERSION_NOT_FOUND`、`404 GAME_FILE_MISSING`

### 4.10 `GET /files/{fileId}` — 下载文件（ROM / 多盘文件 / BIOS）

- 支持 `HEAD`；支持单段 HTTP Range（`bytes=start-end`、`bytes=start-`、`bytes=-suffix`），越界返回 `416` 并带 `Content-Range: bytes */总大小`
- 响应头：
  - `Content-Type: application/octet-stream`
  - `Content-Length`（206 时为区间长度）
  - `Content-Disposition: attachment; filename="<ASCII 回退名>"; filename*=UTF-8''<URL 编码原名>`
  - `Accept-Ranges: bytes`
  - `ETag: "<size>-<modifiedAt>"`（带引号）
  - `Last-Modified`
  - `Cache-Control: private, no-cache`
- 条件请求：`If-None-Match` 命中 `ETag` 返回 `304`
- `fileId` 为不透明字符串（URL 安全 Base64 JSON），agent 不得解析其内部结构，只能从接口响应中获取后原样使用
- 文件在 FK 端已被移动/删除 → `404 FILE_NOT_FOUND`

### 4.11 `GET /media/{gameId}/{mediaType}` — 游戏媒体（图片/视频/文档）

- `mediaType`：FK 媒体字段名（`box2d`、`steamgrid`、`ss`、`wheel`、`marquee`、`fanart`、`video`、`manual`、`image`、`thumbnail` 等，见游戏详情 `media` 键）
- 支持 `HEAD`、`If-None-Match` / `ETag`；`Cache-Control: private, max-age=86400`
- 响应 `Content-Type` 按扩展名（png/jpg/jpeg/gif/svg/webp/mp4/avi/mkv/webm/pdf，其余 `application/octet-stream`）
- 不存在 → `404 MEDIA_NOT_FOUND`

---

## 5. 管理端接口（FK 网页使用，Cookie 登录鉴权）

路径前缀 `/api/agent-admin`，仅接受 FK 网页登录会话（Cookie `FK_AUTH`），**不接受 agent Token**。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/overview` | 服务开关、设备列表、当前有效注册码过期时间 |
| PUT | `/settings` | `{ "enabled": true/false }` 开关游戏服务 |
| POST | `/pair-codes` | 生成注册码（作废旧注册码），返回 `{ code, expiresAt, ttlSeconds }`（明文只返回这次） |
| POST | `/devices` | 手动添加设备 `{ "name": "..." }`，返回 `{ device, token }`（Token 明文只返回这次） |
| POST | `/devices/{id}/rename` | `{ "name": "..." }` |
| POST | `/devices/{id}/rotate-token` | 轮换令牌：旧令牌失效，返回新 `{ token, prefix }` |
| POST | `/devices/{id}/revoke` | 吊销设备及其全部令牌 |

---

## 6. 版本与兼容性

- 主版本 `v1` 内：只增字段、只增接口、只增能力标识；不删除、不改名、不改语义
- 客户端必须忽略未知字段与未知能力；服务端遇到未知查询参数时忽略（不报错）
- 破坏性变更（删除/改语义）必须升级路径为 `/api/agent/v2`，并在过渡期与 v1 并行
- 服务端版本通过 `GET /meta` 的 `server.version` 暴露；SDK 版本独立于 FK 版本，SDK 对应协议版本 `protocol: "v1"`

## 7. SDK 定位（契约先行）

- SDK 是**按本契约实现的客户端库**（推荐先做 Java 版本，与 FK 同语言但零共享代码；后续可增加其它语言）
- SDK 负责：Token 保存建议、Bearer 注入、429/5xx 退避重试、Range 断点续传下载（`.part` 临时文件 + 校验 `sizeBytes`/`modifiedAt`）、`If-None-Match` 条件请求、媒体/图标缓存
- SDK **不得**依赖 FK 内部 Java 类、数据库或配置；只能依赖本契约文档
- SDK 发版从 `0.x` 起步，随 agent 迭代稳定到 `1.0`；FK 与 SDK 按契约版本（`protocol: v1`）配对，不要求版本号一致

## 8. 安全基线（随本契约实施）

1. 关闭 `app.auth.localhost-bypass` 默认值（由 `true` 改为 `false`），本机浏览器首次访问也需要登录口令
2. H2 控制台默认关闭（`spring.h2.console.enabled=false`）
3. `/api/agent/v1/**` 永不豁免 Token；`/register` 为唯一匿名入口，带 IP 限速与一次性注册码
4. Token 与注册码在数据库中只存 SHA-256 哈希；明文仅创建时返回一次
5. 不传输 TLS/HTTPS 要求（用户确认“鉴权即加密语义”），但 Token 不应出现在 URL 查询串中，避免日志泄露

## 9. v1 非目标（后续版本可选）

- agent 写操作（收藏、游玩记录上传、存档同步）
- 游戏核心（Core）分发、启动配置下发（映射由 agent 端自管）
- 局域网自动发现（由守护程序/agent 后续设计）
- 远端启动控制、多人会话

---

## 10. 变更记录

| 日期 | 版本 | 变更 |
| --- | --- | --- |
| 2026-12-26 | v1 草案 | 初版：设备/令牌/注册码模型、只读目录/详情/清单/下载/BIOS/媒体/心跳接口、管理端接口、兼容性与 SDK 定位 |

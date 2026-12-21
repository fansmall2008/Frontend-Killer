# 前端杀手 - 软件说明文档

## 1. 软件简介

### 1.1 软件概述

**前端杀手**是一款专业的模拟游戏元数据管理平台，旨在帮助用户轻松管理、导入、导出和整理各种模拟器游戏的数据信息。该软件支持多种前端格式的数据导入和导出，包括Pegasus、EmulationStation DE (ES-DE)、RetroBat等主流模拟器前端。

### 1.2 主要特性

- 🕹️ **多格式支持**：支持导入导出Pegasus、ES-DE、RetroBat等多种前端格式（v3 统一模板）
- 📡 **在线刮削**：集成 ScreenScraper 刮削功能，支持 50 种媒体类型，自动 CRC32 匹配
- 📁 **批量处理**：支持批量导入导出游戏数据和媒体文件
- 🔄 **平台合并**：支持将多个游戏平台合并为一个统一管理
- 🌐 **多语言界面**：支持中文、英文、日文三种语言界面
- 📊 **数据统计**：提供详细的数据统计和报告功能
- 🎨 **媒体管理**：自动管理和匹配游戏媒体文件（封面、截图、视频等）
- ⚙️ **灵活配置**：支持自定义规则配置，适应不同的前端需求
- 💾 **数据库管理**：内置H2数据库，方便用户直接查看和管理数据

## 2. 页面结构概览

### 2.1 首页 (index.html)

首页是用户进入系统的入口页面，采用游戏风格的赛博朋克设计，提供清晰的功能导航。

**主要功能入口：**

- **导入模块**：快速进入数据导入功能
- **数据处理**：进入平台管理和数据统计
- **数据合并**：进入平台合并工具
- **导出模块**：进入数据导出功能
- **系统设置**：访问系统配置、H2数据库控制台、任务管理等

**顶部功能：**

- 🌍 **语言选择器**：支持在中文、英文、日文之间切换界面语言
- 🔔 **通知铃铛**：显示系统任务消息和通知

### 2.2 导入页面 (data-import.html)

导入功能允许用户将外部前端的数据文件导入到系统数据库中。

**核心功能：**

- **多格式数据文件导入**
  - 支持XML格式（如ES-DE的gamelist.xml）
  - 支持文本格式（如Pegasus的metadata.pegasus.txt）
  - 自动识别文件编码和格式

- **智能字段映射**
  - 自动匹配外部字段与系统字段
  - 支持多值字段处理
  - 灵活的字段映射配置

- **媒体文件导入**
  - 自动扫描和导入游戏媒体文件
  - 支持多种媒体类型（封面、截图、视频等）
  - 智能媒体文件匹配规则

- **导入模板管理**
  - 预设多种导入模板（ES-DE、Pegasus等）
  - 支持自定义导入模板
  - 模板在线编辑和配置

**使用流程：**

1. 选择导入数据源（目录或文件）
2. 选择导入模板
3. 配置导入参数
4. 执行导入并查看结果

### 2.3 平台管理页面 (platform-management.html)

平台管理是系统的核心数据管理模块，提供平台的增删改查和详细的统计数据。

**核心功能：**

- **平台信息管理**
  - 添加、编辑、删除游戏平台
  - 设置平台基本信息（名称、描述、图标等）
  - 配置平台特定参数

- **游戏列表查看**
  - 查看平台上所有游戏列表
  - 支持游戏搜索和筛选
  - 查看游戏详细信息和媒体文件

- **数据统计面板**
  - 平台游戏总数统计
  - 媒体文件覆盖率统计
  - 数据完整性分析
  - 可视化数据展示

- **游戏数据编辑**
  - 编辑游戏基本信息
  - 更新游戏元数据
  - 管理游戏媒体文件关联

### 2.4 平台详情页面 (platform-details.html)

展示单个平台的详细信息和游戏内容。

**主要内容：**

- 平台基本信息展示
- 平台统计数据
- 游戏列表和快速操作
- 平台配置选项

### 2.5 游戏列表页面 (game-list.html)

显示平台上所有游戏的列表视图。

**功能特点：**

- 游戏列表展示（卡片/列表视图切换）
- 游戏搜索和筛选
- 游戏快速操作（编辑、删除、导出等）
- 批量选择和操作

### 2.6 平台合并页面 (platform-merge.html)

强大的平台合并工具，用于将多个平台的数据整合到一起。

**核心功能：**

- **合并源选择**
  - 选择两个或多个源平台
  - 预览各平台的游戏数据
  - 查看平台统计信息

- **合并配置**
  - 设置目标平台名称
  - 选择合并策略（跳过/覆盖/合并）
  - 配置冲突处理规则

- **冲突检测与解决**
  - 自动检测重复游戏
  - 显示冲突详情
  - 提供冲突解决选项

- **合并报告**
  - 生成详细的合并报告
  - 记录合并过程中的操作
  - 支持合并回滚（如果需要）

### 2.7 合并冲突页面 (merge-conflicts.html)

显示合并过程中发现的冲突信息。

**冲突类型：**

- 游戏重复冲突
- 字段值冲突
- 媒体文件冲突

**解决选项：**

- 保留源平台数据
- 使用目标平台数据
- 手动合并数据
- 跳过冲突项

### 2.8 合并报告页面 (merge-reports.html)

查看历史合并操作的详细报告。

**报告内容：**

- 合并操作摘要
- 处理的游戏数量
- 冲突解决记录
- 合并时间线

### 2.9 合并报告详情页面 (merge-report-details.html)

查看单个合并报告的完整详细信息。

### 2.10 导出页面 (export.html)

将系统中的游戏数据导出为各种前端格式。

**核心功能：**

- **多前端格式支持**
  - Pegasus格式导出
  - EmulationStation DE (ES-DE) 格式导出
  - RetroBat格式导出
  - 自定义格式模板

- **导出内容选择**
  - 游戏数据文件导出
  - 游戏ROM文件复制
  - 媒体文件导出（封面、截图、视频等）

- **导出规则配置**
  - 自定义导出规则
  - 路径模板配置
  - 字段映射设置

- **实时导出进度**
  - 导出进度条显示
  - 详细日志输出
  - 错误提示和重试

**导出流程：**

1. 选择源平台
2. 选择目标前端格式
3. 配置导出选项
4. 设置导出路径
5. 执行导出并查看结果

### 2.11 系统设置页面 (system-settings.html)

配置和管理系统的各项参数。

**配置项：**

- **数据库配置**
  - 数据库连接设置
  - 数据备份和恢复
  - 数据库初始化

- **系统参数**
  - 系统基础路径设置
  - 备份路径配置
  - 临时文件管理

- **高级设置**
  - 调试模式开关
  - 日志级别配置
  - 性能参数调整

**数据库操作：**

- 备份当前数据库
- 恢复数据库到指定版本
- 初始化数据库结构
- 查看数据库状态

### 2.12 H2 数据库控制台

提供直接的数据库访问和管理界面。

**功能：**

- 查看所有数据表
- 执行SQL查询
- 管理和修改数据
- 表结构查看

**访问地址：** `/h2-console`

**默认配置：**

- JDBC URL: `jdbc:h2:file:/data/database`
- 用户名: `sa`
- 密码: (默认空)

### 2.13 任务管理页面 (task-management.html)

管理和监控系统的后台任务执行。

**任务类型：**

- 📥 **导入任务**：数据导入操作
- 📤 **导出任务**：数据导出操作
- 🌐 **翻译任务**：游戏信息翻译任务
- 🔄 **合并任务**：平台合并操作

**功能特点：**

- 任务列表展示
- 任务状态监控
- 任务进度追踪
- 任务日志查看
- 任务取消和重试

### 2.14 日志查看页面 (log-viewer.html)

查看系统的运行日志。

**功能：**

- 实时日志查看
- 日志级别筛选
- 日志搜索
- 日志导出

### 2.15 临时子集编辑页面 (temp-subset-edit.html)

用于编辑临时的游戏子集数据。

**用途：**

- 批量编辑选中游戏
- 临时保存编辑结果
- 预览修改效果

## 3. 功能模块详解

### 3.1 数据导入模块

#### 3.1.1 支持的格式

| 格式类型 | 文件格式 | 适用前端 |
|---------|---------|---------|
| XML格式 | gamelist.xml | ES-DE, RetroBat |
| 文本格式 | metadata.pegasus.txt | Pegasus |
| JSON格式 | 自定义 | 自定义模板 |

#### 3.1.2 导入流程

```
数据源选择 → 模板匹配 → 字段映射 → 数据验证 → 导入执行 → 结果反馈
```

#### 3.1.3 媒体文件处理

- 自动扫描媒体目录
- 智能媒体文件匹配
- 支持多种图片和视频格式
- 媒体文件去重和优化

### 3.2 数据处理模块

#### 3.2.1 平台管理

- 平台增删改查
- 平台配置管理
- 平台统计信息

#### 3.2.2 游戏管理

- 游戏信息编辑
- 批量操作支持
- 媒体文件关联
- 游戏数据验证

#### 3.2.3 数据统计

- 游戏总数统计
- 平台对比分析
- 媒体覆盖率分析
- 数据完整性检查

### 3.3 数据合并模块

#### 3.3.1 合并策略

- **智能合并**：自动处理重复数据
- **完全覆盖**：用新数据完全替换旧数据
- **选择性合并**：手动选择保留哪些数据
- **仅合并新增**：只添加不存在的游戏

#### 3.3.2 冲突处理

- 自动检测重复游戏
- 显示冲突详情
- 提供解决建议
- 支持手动解决

### 3.4 数据导出模块

#### 3.4.1 导出选项

- ✅ 游戏数据文件
- ✅ 游戏ROM文件
- ✅ 媒体文件
- ✅ 平台配置文件

#### 3.4.2 路径模板变量

- `{platform}` - 平台名称
- `{gameName}` - 游戏名称
- `{outputPath}` - 导出根路径
- `{mediaPath}` - 媒体文件路径
- `{romsPath}` - ROM文件路径

#### 3.4.3 数据文件格式

支持生成符合各前端要求的标准格式文件，包括XML和纯文本格式。

### 3.5 刮削（Scraper）模块

刮削模块是系统的核心数据来源功能，通过连接 ScreenScraper 在线数据库，自动为游戏抓取元数据和媒体文件。

#### 3.5.1 刮削流程

```
选择平台 → 扫描 ROM 文件 → 计算 CRC32 校验 → 向 ScreenScraper 发起查询 → 解析响应数据 → 下载媒体文件 → 写入数据库
```

#### 3.5.2 CRC32 匹配策略

系统使用 CRC32 校验值在 ScreenScraper 数据库中匹配游戏。针对不同平台和文件格式采用不同的匹配策略：

**单文件 ROM**：
- 直接计算文件的 CRC32 校验值

**压缩包 ROM（ZIP / 7z）— 主机/掌机平台**：
- 读取压缩包内部 ROM 文件的 CRC32（非压缩包自身的 CRC）
- 如果包含多个 ROM 文件，优先选择与 ROM 同名的文件，否则选择最大的文件
- ZIP 格式直接从文件头读取 CRC32，无需解压
- 7z 格式需要解压后计算 CRC32（7z 不在文件头存储 CRC）

**压缩包 ROM（ZIP）— 街机平台**：
- 使用压缩包自身的 CRC32 校验值
- 街机游戏通常以 ZIP 包形式分发，ScreenScraper 按整个 ZIP 包进行匹配

**中文编码兼容**：
- 对于 GBK 编码的中文 ZIP 文件，系统自动使用 Apache Commons Compress 进行兼容处理
- 避免因编码问题导致 `invalid CEN header` 错误

#### 3.5.3 支持抓取的媒体类型

系统支持 ScreenScraper 全部 50 种官方媒体类型，按分类如下：

| 分类 | 数量 | 主要类型 |
|------|------|----------|
| Bezels（边框） | 6 | bezel-16-9, bezel-4-3 等 |
| Boitiers（包装盒） | 2 | box-3D, box-texture |
| Elements Boitiers（包装盒元素） | 3 | box-2D, box-2D-back, box-2D-side |
| Logos/Wheels（标志） | 4 | wheel, wheel-carbon, wheel-steel, wheel-hd |
| Marquee（霓虹灯） | 3 | marquee, screenmarquee 等 |
| Médias（通用媒体） | 7 | ss, sstitle, fanart, video, steamgrid 等 |
| Médias Pincab（弹球台） | 13 | ssdmd, sstable, videotable 等 |
| Médias Secondaires（次要媒体） | 4 | flyer, manuel, maps, figurine |
| Images Secondaires（补充图片） | 4 | background, pictoliste 等 |
| Mixes（混合） | 2 | mixrbv1, mixrbv2 |
| Sources（源） | 2 | box-scan, support-scan |
| Supports（支撑） | 2 | support-2D, support-texture |
| Themes（主题） | 2 | themehb, themehs |

详细的媒体类型名称对照表请参考 [v3 模板系统文档](v3-templates-cn.md)。

#### 3.5.4 刮削配置

- **线程控制**：系统通过 ThreadResourceManager 统一管理并发线程数，遵循 ScreenScraper API 限制
- **媒体下载**：可选择下载全部或部分媒体类型
- **线程配额**：从 ScreenScraper API 响应中动态刷新可用线程数

#### 3.5.5 刮削数据来源

- **ScreenScraper.fr**：主要的元数据数据来源，提供游戏信息、封面、截图、视频等
- **匹配方式**：主要通过 CRC32 校验匹配，支持文件名匹配作为备选

## 4. 使用流程指南

### 4.1 首次使用流程

1. **访问系统**：打开浏览器访问系统地址
2. **语言设置**：根据需要切换界面语言
3. **配置系统**：在系统设置中配置数据库和路径
4. **开始使用**：导入或手动创建平台数据

### 4.2 日常使用流程

#### 导入新游戏数据

1. 进入"导入"页面
2. 选择数据源目录
3. 选择合适的导入模板
4. 配置导入参数
5. 执行导入并查看结果

#### 管理和编辑游戏

1. 进入"数据处理"页面
2. 选择要管理的平台
3. 查看游戏列表
4. 编辑游戏信息
5. 保存修改

#### 导出游戏数据

1. 进入"导出"页面
2. 选择源平台
3. 选择目标前端格式
4. 配置导出选项
5. 执行导出

### 4.3 高级操作流程

#### 合并平台

1. 进入"数据合并"页面
2. 选择源平台（可多选）
3. 配置合并选项
4. 处理合并冲突
5. 执行合并并查看报告

#### 自定义导入/导出模板

1. 参考模板配置文档
2. 创建新的模板JSON文件
3. 配置字段映射规则
4. 设置媒体文件匹配规则
5. 保存并测试模板

## 5. 配置文件说明

### 5.1 导入模板配置

导入模板存储在 `/data/rules/import/` 目录，采用 v3 统一模板格式，主要包括：

- **ES-DE模板** (`esde-v3.json`)：适用于EmulationStation DE格式
- **Pegasus模板** (`pegasus-v3.json`)：适用于Pegasus前端格式
- **RetroBat模板** (`retrobat-v3.json`)：适用于RetroBat格式
- **EmuELEC模板** (`emuelec-v3.json`)：适用于EmuELEC格式
- **Skraper-ES模板** (`skraper-es-v3.json`)：适用于Skraper-ES格式

### 5.2 导出规则配置

导出规则存储在 `/data/rules/export/` 目录，采用 v3 统一模板格式，主要包括：

- **esde-v3.json**：ES-DE导出规则
- **pegasus-v3.json**：Pegasus导出规则
- **retrobat-v3.json**：RetroBat导出规则
- **emuelec-v3.json**：EmuELEC导出规则

### 5.3 翻译配置

翻译API配置存储在 `/data/rules/translation-config.json`，用于配置机器翻译服务。

### 5.4 访问鉴权配置

自 2.0.3 起，除本机（localhost）访问外，所有页面与业务接口均需登录访问，防止部署在 NAS 上时被局域网/公网匿名访问读取游戏数据或执行导入/导出操作。

- **访问口令**：首次启动自动生成，保存在 `data/config/access.properties`（明文，可用文件管理器直接查看或修改）；也可在首次启动前通过环境变量 `FK_ACCESS_PASSWORD` 指定。
- **登录方式**：从局域网/公网打开页面会自动跳转登录页，输入口令后签发 30 天有效的 `FK_AUTH` Cookie（重启应用后需重新登录）。
- **本机免登录**：`127.0.0.1` / `::1` 的请求默认免登录，不影响本地使用体验；若希望所有来源都需登录，设置环境变量 `APP_AUTH_LOCALHOST_BYPASS=false`。
- **重置口令**：删除 `data/config/access.properties` 后重启应用，会自动生成新口令（或采用 `FK_ACCESS_PASSWORD` 环境变量）。

## 6. 目录结构说明

### 6.1 Docker部署目录结构

```
/app/
├── app.jar                 # 应用程序JAR包
├── default-rules/         # 默认规则文件
│   ├── export/            # 导出模板（v3）
│   ├── import/            # 导入模板（v3）
│   └── translation-config.json  # 翻译配置
└── logs/                  # 日志目录

/data/
├── backup/               # 数据库备份目录
├── database/            # H2数据库文件
├── input/               # 输入文件目录
├── logs/                # 应用日志
├── output/              # 导出输出目录
├── roms/                # 游戏ROM目录
└── rules/               # 规则文件目录（挂载点）
    ├── export/
    ├── import/
    └── translation-config.json
```

## 7. 技术架构

### 7.1 技术栈

- **后端**：Java + Spring Boot
- **前端**：HTML5 + CSS3 + JavaScript
- **数据库**：H2 Database
- **服务器**：Apache Tomcat
- **容器化**：Docker + Docker Compose

### 7.2 系统要求

- JDK 17+
- 2GB+ RAM
- 10GB+ 可用磁盘空间
- Docker (可选)

## 8. 常见问题解答

### 8.1 导入相关

**Q: 导入时提示文件格式不支持怎么办？**
A: 请检查文件格式是否为支持的格式（XML、文本等），并确保文件编码为UTF-8。

**Q: 媒体文件没有正确匹配怎么办？**
A: 检查导入模板中的mediaRules配置，确保路径模板与实际媒体文件结构匹配。

### 8.2 导出相关

**Q: 导出的文件不符合前端要求怎么办？**
A: 可以自定义导出规则配置文件，调整字段映射和数据格式。具体请参考导出功能文档。

**Q: 媒体文件没有导出怎么办？**
A: 检查导出配置中的媒体规则设置，确保媒体文件存在且路径配置正确。

### 8.3 系统相关

**Q: 如何备份数据库？**
A: 在系统设置页面点击"备份数据库"按钮，系统会将数据库备份到 `/data/backup` 目录。

**Q: 如何恢复数据库？**
A: 在系统设置页面选择要恢复的备份文件，点击"恢复数据库"按钮。

**Q: H2数据库控制台无法连接怎么办？**
A: 检查H2控制台的JDBC URL配置是否正确，默认应为 `jdbc:h2:file:/data/database`。

## 9. 获取帮助

### 9.1 文档资源

- 📘 **v3 模板系统文档**：`v3-templates-cn.md`（中文）/ `v3-templates-en.md`（English）/ `v3-templates-ja.md`（日本語）
- 📗 **v3 导入模板编写指南**：`v3-import-template-guide-cn.md`（中文）
- 📕 **安装部署文档**：`INSTALL.md` / `INSTALL_zh.md`
- 📔 **ScreenScraper 媒体映射文档**：`screenscraper-media-mapping.md`

### 9.2 技术支持

- 提交GitHub Issue
- 查看项目Wiki
- 联系开发团队

## 10. 版本信息

**当前版本**：1.2
**最后更新**：2026-09-13

## 11. Docker 部署指南

### 11.1 使用 docker-compose 部署（推荐）

```bash
# 创建数据目录
mkdir -p data roms

# 启动服务
docker-compose up -d

# 查看日志
docker-compose logs -f

# 停止服务
docker-compose down
```

### 11.2 使用 docker run 部署

```bash
# 创建数据目录
mkdir -p data roms

# 运行容器
docker run -d \
  --name frontend-killer \
  -p 8080:8080 \
  -v $(pwd)/data:/data \
  -v /path/to/roms:/data/roms \
  -e SPRING_PROFILES_ACTIVE=default \
  -e SERVER_TOMCAT_BASEDIR=/data \
  -e JAVA_OPTS="-Xmx2g -Xms512m -XX:+UseG1GC" \
  -e SPRING_RESOURCES_STATIC_LOCATIONS=classpath:/static/,file:/data,file:/data/roms,file:/data/output,file:/data/input \
  -e PUID=0 -e PGID=0 -e TZ=Asia/Shanghai \
  --restart unless-stopped \
  fansmall/frontendkiller:latest
```

### 11.3 常用 Docker 命令

```bash
# 查看容器状态
docker ps -a | grep frontend-killer

# 查看日志
docker logs -f frontend-killer

# 进入容器
docker exec -it frontend-killer bash

# 停止容器
docker stop frontend-killer

# 删除容器
docker rm frontend-killer

# 重新启动
docker restart frontend-killer
```

### 11.4 Docker Hub 镜像地址

- **镜像仓库**：https://hub.docker.com/r/fansmall/frontendkiller
- **版本标签**：`fansmall/frontendkiller:latest`
- **兼容镜像**：`fansmall/webgamelistoper`（同内容旧仓库名，保留兼容）

---

**© 2024 前端杀手 | 模拟游戏元数据管理平台**
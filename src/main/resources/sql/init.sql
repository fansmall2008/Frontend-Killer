-- 创建平台表
CREATE TABLE IF NOT EXISTS platform (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    `system` VARCHAR(100) NOT NULL,
    software VARCHAR(100) NOT NULL,
    `database` VARCHAR(100) NOT NULL,
    web VARCHAR(200) NOT NULL,
    name VARCHAR(255) NOT NULL,
    sort_by VARCHAR(50),
    launch TEXT,
    folder_path VARCHAR(1024),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- 为平台表添加刮削系统关联字段（兼容旧数据库）
ALTER TABLE platform ADD COLUMN IF NOT EXISTS system_id INT DEFAULT NULL;
ALTER TABLE platform ADD COLUMN IF NOT EXISTS system_region VARCHAR(10) DEFAULT NULL;
ALTER TABLE platform ADD COLUMN IF NOT EXISTS logo_region VARCHAR(10) DEFAULT NULL;
ALTER TABLE platform ADD COLUMN IF NOT EXISTS logo_type VARCHAR(50) DEFAULT NULL;

-- 为平台表添加 Pegasus 表头字段（扩展名 / 忽略文件，兼容旧数据库）
ALTER TABLE platform ADD COLUMN IF NOT EXISTS extensions VARCHAR(200) DEFAULT NULL;
ALTER TABLE platform ADD COLUMN IF NOT EXISTS ignore_files TEXT DEFAULT NULL;

-- 创建游戏表
CREATE TABLE IF NOT EXISTS game (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    game_id VARCHAR(100) NOT NULL,
    source VARCHAR(100),
    `path` VARCHAR(1024) NOT NULL,
    `name` VARCHAR(255) NOT NULL,
    `desc` TEXT,
    image VARCHAR(255),
    video VARCHAR(255),
    marquee VARCHAR(255),
    thumbnail VARCHAR(255),
    manual VARCHAR(255),
    rating DOUBLE,
    releasedate VARCHAR(50),
    developer VARCHAR(100),
    publisher VARCHAR(100),
    genre VARCHAR(100),
    players VARCHAR(20),
    crc32 VARCHAR(20),
    md5 VARCHAR(32),
    lang VARCHAR(20),
    genreid VARCHAR(20),
    sort_by VARCHAR(50),
    platform_id BIGINT,
    scraped BOOLEAN DEFAULT false,
    edited BOOLEAN DEFAULT false,
    `exists` BOOLEAN DEFAULT false,
    absolute_path VARCHAR(2048),
    platform_path VARCHAR(2048),
    ss_game_id BIGINT,
    multi_file BOOLEAN DEFAULT false,
    multi_file_content CLOB,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (platform_id) REFERENCES platform(id),
    -- 媒体类型字段
    box_front VARCHAR(255),
    box_back VARCHAR(255),
    box_spine VARCHAR(255),
    box_full VARCHAR(255),
    cartridge VARCHAR(255),
    logo VARCHAR(255),
    bezel VARCHAR(255),
    panel VARCHAR(255),
    cabinet_left VARCHAR(255),
    cabinet_right VARCHAR(255),
    tile VARCHAR(255),
    banner VARCHAR(255),
    steam VARCHAR(255),
    poster VARCHAR(255),
    background VARCHAR(255),
    music VARCHAR(255),
    screenshot VARCHAR(255),
    titlescreen VARCHAR(255),
    box3d VARCHAR(255),
    steamgrid VARCHAR(255),
    fanart VARCHAR(255),
    boxtexture VARCHAR(255),
    supporttexture VARCHAR(255),
    videonormalized VARCHAR(255),
    wheelcarbon VARCHAR(255),
    wheelsteel VARCHAR(255),
    screenmarqueesmall VARCHAR(255),
    boxside VARCHAR(255),
    figurine VARCHAR(255),
    -- V1.0.5/V1.0.8 新增媒体类型
    pictoliste VARCHAR(255),
    pictomonochrome VARCHAR(255),
    pictomonochromesvg VARCHAR(255),
    pictocouleur VARCHAR(255),
    wallpaper VARCHAR(255),
    -- 平台类型和哈希
    platform_type VARCHAR(50),
    hash VARCHAR(50),
    -- V1.0.11 ScreenScraper 标准媒体字段
    box_2d VARCHAR(255),
    box_2d_back VARCHAR(255),
    box_2d_side VARCHAR(255),
    box_texture VARCHAR(255),
    box_scan VARCHAR(255),
    support_2d VARCHAR(255),
    support_texture VARCHAR(255),
    support_scan VARCHAR(255),
    wheel VARCHAR(255),
    wheel_hd VARCHAR(255),
    wheel_carbon VARCHAR(255),
    wheel_steel VARCHAR(255),
    screenmarquee VARCHAR(255),
    ss VARCHAR(255),
    sstitle VARCHAR(255),
    overlay VARCHAR(255),
    video_normalized VARCHAR(255),
    flyer VARCHAR(255),
    manuel VARCHAR(255),
    maps VARCHAR(255),
    bezel_4_3 VARCHAR(255),
    bezel_4_3_v VARCHAR(255),
    bezel_4_3_cocktail VARCHAR(255),
    bezel_16_9 VARCHAR(255),
    bezel_16_9_v VARCHAR(255),
    bezel_16_9_cocktail VARCHAR(255),
    mixrbv1 VARCHAR(255),
    mixrbv2 VARCHAR(255),
    themehb VARCHAR(255),
    themehs VARCHAR(255),
    ssdmd VARCHAR(255),
    ssfronton16_9 VARCHAR(255),
    ssfronton1_1 VARCHAR(255),
    ssfronton4_3 VARCHAR(255),
    sstable VARCHAR(255),
    sstopper VARCHAR(255),
    videodmd VARCHAR(255),
    videofronton4_3 VARCHAR(255),
    videofronton16_9 VARCHAR(255),
    videotable VARCHAR(255),
    videotable4k VARCHAR(255),
    videotopper VARCHAR(255),
    wheel_tarcisios VARCHAR(255)
);

-- 创建系统设置表
CREATE TABLE IF NOT EXISTS system_settings (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    setting_key VARCHAR(100) NOT NULL UNIQUE,
    setting_value VARCHAR(2048) NOT NULL,
    description VARCHAR(255),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- 补充默认设置（只补缺、不覆盖：升级时新键自动出现，用户已修改的值保留）
INSERT INTO system_settings (setting_key, setting_value, description)
SELECT 'backup_root_directory', '.backup', 'Backup root directory' WHERE NOT EXISTS (SELECT 1 FROM system_settings WHERE setting_key = 'backup_root_directory');
INSERT INTO system_settings (setting_key, setting_value, description)
SELECT 'game_path', '', 'Game path' WHERE NOT EXISTS (SELECT 1 FROM system_settings WHERE setting_key = 'game_path');
INSERT INTO system_settings (setting_key, setting_value, description)
SELECT 'backup_path', '.backup', 'Backup path' WHERE NOT EXISTS (SELECT 1 FROM system_settings WHERE setting_key = 'backup_path');
INSERT INTO system_settings (setting_key, setting_value, description)
SELECT 'google_api_key', '', 'Google Translation API Key' WHERE NOT EXISTS (SELECT 1 FROM system_settings WHERE setting_key = 'google_api_key');
INSERT INTO system_settings (setting_key, setting_value, description)
SELECT 'baidu_app_id', '', 'Baidu Translation APP ID' WHERE NOT EXISTS (SELECT 1 FROM system_settings WHERE setting_key = 'baidu_app_id');
INSERT INTO system_settings (setting_key, setting_value, description)
SELECT 'baidu_app_key', '', 'Baidu Translation APP Key' WHERE NOT EXISTS (SELECT 1 FROM system_settings WHERE setting_key = 'baidu_app_key');
INSERT INTO system_settings (setting_key, setting_value, description)
SELECT 'youdao_app_key', '', 'Youdao Translation APP Key' WHERE NOT EXISTS (SELECT 1 FROM system_settings WHERE setting_key = 'youdao_app_key');
INSERT INTO system_settings (setting_key, setting_value, description)
SELECT 'youdao_app_secret', '', 'Youdao Translation APP Secret' WHERE NOT EXISTS (SELECT 1 FROM system_settings WHERE setting_key = 'youdao_app_secret');
INSERT INTO system_settings (setting_key, setting_value, description)
SELECT 'deepseek_api_key', '', 'DeepSeek API Key' WHERE NOT EXISTS (SELECT 1 FROM system_settings WHERE setting_key = 'deepseek_api_key');
INSERT INTO system_settings (setting_key, setting_value, description)
SELECT 'ss_fuzzy_name_fallback', 'true', 'v1.3: 当 jeuInfos 严格匹配未命中时，回退到 jeuRecherche + 归一化精确相等挑候选，命中后元数据落库但 matched=false (疑似)。关闭可省配额，代价：命中率回退到 v1.2 水平。' WHERE NOT EXISTS (SELECT 1 FROM system_settings WHERE setting_key = 'ss_fuzzy_name_fallback');

-- 创建临时子集表
CREATE TABLE IF NOT EXISTS temp_subset (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    creator_id BIGINT DEFAULT 1,
    status VARCHAR(50) DEFAULT 'ACTIVE',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- 创建临时子集游戏表
CREATE TABLE IF NOT EXISTS temp_subset_game (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    subset_id BIGINT NOT NULL,
    original_game_id BIGINT NOT NULL,
    game_id VARCHAR(100) NOT NULL,
    source VARCHAR(100),
    `path` VARCHAR(1024) NOT NULL,
    `name` VARCHAR(255) NOT NULL,
    `desc` TEXT,
    translated_name VARCHAR(255),
    translated_desc TEXT,
    image VARCHAR(255),
    video VARCHAR(255),
    marquee VARCHAR(255),
    thumbnail VARCHAR(255),
    manual VARCHAR(255),
    rating DOUBLE,
    releasedate VARCHAR(50),
    developer VARCHAR(100),
    publisher VARCHAR(100),
    genre VARCHAR(100),
    players VARCHAR(20),
    crc32 VARCHAR(20),
    md5 VARCHAR(32),
    lang VARCHAR(20),
    genreid VARCHAR(20),
    sort_by VARCHAR(50),
    platform_id BIGINT,
    scraped BOOLEAN DEFAULT false,
    edited BOOLEAN DEFAULT false,
    `exists` BOOLEAN DEFAULT false,
    absolute_path VARCHAR(2048),
    platform_path VARCHAR(2048),
    ss_game_id BIGINT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (subset_id) REFERENCES temp_subset(id),
    FOREIGN KEY (original_game_id) REFERENCES game(id),
    FOREIGN KEY (platform_id) REFERENCES platform(id),
    -- 媒体类型字段
    box_front VARCHAR(255),
    box_back VARCHAR(255),
    box_spine VARCHAR(255),
    box_full VARCHAR(255),
    cartridge VARCHAR(255),
    logo VARCHAR(255),
    bezel VARCHAR(255),
    panel VARCHAR(255),
    cabinet_left VARCHAR(255),
    cabinet_right VARCHAR(255),
    tile VARCHAR(255),
    banner VARCHAR(255),
    steam VARCHAR(255),
    poster VARCHAR(255),
    background VARCHAR(255),
    music VARCHAR(255),
    screenshot VARCHAR(255),
    titlescreen VARCHAR(255),
    box3d VARCHAR(255),
    steamgrid VARCHAR(255),
    fanart VARCHAR(255),
    boxtexture VARCHAR(255),
    supporttexture VARCHAR(255),
    videonormalized VARCHAR(255),
    wheelcarbon VARCHAR(255),
    wheelsteel VARCHAR(255),
    screenmarqueesmall VARCHAR(255),
    boxside VARCHAR(255),
    figurine VARCHAR(255),
    -- V1.0.5/V1.0.8 新增媒体类型
    pictoliste VARCHAR(255),
    pictomonochrome VARCHAR(255),
    pictomonochromesvg VARCHAR(255),
    pictocouleur VARCHAR(255),
    wallpaper VARCHAR(255),
    -- 平台类型和哈希
    platform_type VARCHAR(50),
    hash VARCHAR(50),
    -- V1.0.11 ScreenScraper 标准媒体字段
    box_2d VARCHAR(255),
    box_2d_back VARCHAR(255),
    box_2d_side VARCHAR(255),
    box_texture VARCHAR(255),
    box_scan VARCHAR(255),
    support_2d VARCHAR(255),
    support_texture VARCHAR(255),
    support_scan VARCHAR(255),
    wheel VARCHAR(255),
    wheel_hd VARCHAR(255),
    wheel_carbon VARCHAR(255),
    wheel_steel VARCHAR(255),
    screenmarquee VARCHAR(255),
    ss VARCHAR(255),
    sstitle VARCHAR(255),
    overlay VARCHAR(255),
    video_normalized VARCHAR(255),
    flyer VARCHAR(255),
    manuel VARCHAR(255),
    maps VARCHAR(255),
    bezel_4_3 VARCHAR(255),
    bezel_4_3_v VARCHAR(255),
    bezel_4_3_cocktail VARCHAR(255),
    bezel_16_9 VARCHAR(255),
    bezel_16_9_v VARCHAR(255),
    bezel_16_9_cocktail VARCHAR(255),
    mixrbv1 VARCHAR(255),
    mixrbv2 VARCHAR(255),
    themehb VARCHAR(255),
    themehs VARCHAR(255),
    ssdmd VARCHAR(255),
    ssfronton16_9 VARCHAR(255),
    ssfronton1_1 VARCHAR(255),
    ssfronton4_3 VARCHAR(255),
    sstable VARCHAR(255),
    sstopper VARCHAR(255),
    videodmd VARCHAR(255),
    videofronton4_3 VARCHAR(255),
    videofronton16_9 VARCHAR(255),
    videotable VARCHAR(255),
    videotable4k VARCHAR(255),
    videotopper VARCHAR(255),
    wheel_tarcisios VARCHAR(255)
);

-- 创建合并报告表
CREATE TABLE IF NOT EXISTS merge_report (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    report_name VARCHAR(255) NOT NULL,
    new_platform_id BIGINT NOT NULL,
    source_platforms VARCHAR(1024) NOT NULL,
    total_games INT DEFAULT 0,
    added_games INT DEFAULT 0,
    conflict_games INT DEFAULT 0,
    status VARCHAR(50) DEFAULT 'pending',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    completed_at TIMESTAMP NULL,
    FOREIGN KEY (new_platform_id) REFERENCES platform(id)
);

-- 创建合并冲突表
CREATE TABLE IF NOT EXISTS merge_conflict (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    report_id BIGINT NOT NULL,
    source_game_id BIGINT NULL,
    existing_game_id BIGINT NULL,
    source_game_name VARCHAR(255) NOT NULL,
    existing_game_name VARCHAR(255) NOT NULL,
    source_file_name VARCHAR(1024) NOT NULL,
    existing_file_name VARCHAR(1024) NOT NULL,
    conflict_type VARCHAR(50) NOT NULL,
    status VARCHAR(50) DEFAULT 'pending',
    FOREIGN KEY (report_id) REFERENCES merge_report(id),
    FOREIGN KEY (source_game_id) REFERENCES game(id),
    FOREIGN KEY (existing_game_id) REFERENCES game(id)
);

-- 创建刮削系统表
CREATE TABLE IF NOT EXISTS scraper_system (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    system_id INT UNIQUE NOT NULL,
    parent_id INT,
    name VARCHAR(255) NOT NULL,
    name_en VARCHAR(255),
    name_fr VARCHAR(255),
    name_jp VARCHAR(255),
    name_cn VARCHAR(255),
    nom_eu VARCHAR(255),
    nom_us VARCHAR(255),
    nom_launchbox VARCHAR(255),
    nom_hyperspin VARCHAR(255),
    nom_recalbox VARCHAR(255),
    nom_retropie VARCHAR(255),
    noms_commun TEXT,
    company VARCHAR(255),
    type VARCHAR(50),
    release_year INT,
    end_year INT,
    rom_type VARCHAR(50),
    support_type VARCHAR(50),
    extensions VARCHAR(200),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- 刮削重写 P5：scraper_system 为本地系统字典，移除 SS 拉取相关列（兼容旧数据库）
ALTER TABLE scraper_system DROP COLUMN IF EXISTS icon_url;
ALTER TABLE scraper_system DROP COLUMN IF EXISTS media_scraped;

-- 创建后台任务表
CREATE TABLE IF NOT EXISTS background_task (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    type VARCHAR(50) NOT NULL,
    status VARCHAR(50) NOT NULL,
    progress INT DEFAULT 0,
    message VARCHAR(500),
    total_items BIGINT DEFAULT 0,
    processed_items BIGINT DEFAULT 0,
    start_time TIMESTAMP NULL,
    end_time TIMESTAMP NULL,
    error_message TEXT,
    description VARCHAR(500),
    result TEXT,
    `log` TEXT,
    cancellable BOOLEAN DEFAULT FALSE,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);



-- ============================================================
-- 增量补全已有数据库缺失的列（ALTER TABLE IF NOT EXISTS）
-- 对于已存在的表，CREATE TABLE IF NOT EXISTS 不会添加新列，
-- 因此通过 ALTER TABLE ADD COLUMN IF NOT EXISTS 确保升级兼容。
-- ============================================================

-- V1.0.5/V1.0.8 新增媒体类型
ALTER TABLE game ADD COLUMN IF NOT EXISTS pictoliste VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS pictomonochrome VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS pictomonochromesvg VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS pictocouleur VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS wallpaper VARCHAR(255);

-- V1.0.11 ScreenScraper 标准媒体字段
ALTER TABLE game ADD COLUMN IF NOT EXISTS box_2d VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS box_2d_back VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS box_2d_side VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS box_texture VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS box_scan VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS support_2d VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS support_texture VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS support_scan VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS wheel VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS wheel_hd VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS wheel_carbon VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS wheel_steel VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS screenmarquee VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS ss VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS sstitle VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS overlay VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS video_normalized VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS flyer VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS manuel VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS maps VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS bezel_4_3 VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS bezel_4_3_v VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS bezel_4_3_cocktail VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS bezel_16_9 VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS bezel_16_9_v VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS bezel_16_9_cocktail VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS mixrbv1 VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS mixrbv2 VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS themehb VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS themehs VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS ssdmd VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS ssfronton16_9 VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS ssfronton1_1 VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS ssfronton4_3 VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS sstable VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS sstopper VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS videodmd VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS videofronton4_3 VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS videofronton16_9 VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS videotable VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS videotable4k VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS videotopper VARCHAR(255);
ALTER TABLE game ADD COLUMN IF NOT EXISTS wheel_tarcisios VARCHAR(255);

-- temp_subset_game 表同步补全
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS pictoliste VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS pictomonochrome VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS pictomonochromesvg VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS pictocouleur VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS wallpaper VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS box_2d VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS box_2d_back VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS box_2d_side VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS box_texture VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS box_scan VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS support_2d VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS support_texture VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS support_scan VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS wheel VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS wheel_hd VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS wheel_carbon VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS wheel_steel VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS screenmarquee VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS ss VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS sstitle VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS overlay VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS video_normalized VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS flyer VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS manuel VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS maps VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS bezel_4_3 VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS bezel_4_3_v VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS bezel_4_3_cocktail VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS bezel_16_9 VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS bezel_16_9_v VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS bezel_16_9_cocktail VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS mixrbv1 VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS mixrbv2 VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS themehb VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS themehs VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS ssdmd VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS ssfronton16_9 VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS ssfronton1_1 VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS ssfronton4_3 VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS sstable VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS sstopper VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS videodmd VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS videofronton4_3 VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS videofronton16_9 VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS videotable VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS videotable4k VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS videotopper VARCHAR(255);
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS wheel_tarcisios VARCHAR(255);

-- V1.0.14 game 多文件游戏字段（多盘/合盘）
ALTER TABLE game ADD COLUMN IF NOT EXISTS multi_file BOOLEAN DEFAULT false;
ALTER TABLE game ADD COLUMN IF NOT EXISTS multi_file_content CLOB;

-- V1.0.15 ScreenScraper 游戏ID（媒体目录稳定键，跨平台复用）
ALTER TABLE game ADD COLUMN IF NOT EXISTS ss_game_id BIGINT DEFAULT NULL;
ALTER TABLE temp_subset_game ADD COLUMN IF NOT EXISTS ss_game_id BIGINT DEFAULT NULL;

-- V1.0.16 游戏信息缓存（SS manifest）+ 导出找齐第一步
--   game 新增 cached / parent_rom 两列（scraped 列已存在，复用之）
ALTER TABLE game ADD COLUMN IF NOT EXISTS cached BOOLEAN DEFAULT false;
ALTER TABLE game ADD COLUMN IF NOT EXISTS parent_rom VARCHAR(512) DEFAULT NULL;

-- game_manifest：按 SS gameId 缓存完整 jeuInfos 响应，导出找齐的离线权威源
--   · 同一条 jeu 的多个 clone 共享一份（按 ss_game_id 去重）
--   · 内部不透明存储：不进导出包/备份、不被任何接口列举
CREATE TABLE IF NOT EXISTS game_manifest (
    ss_game_id  BIGINT    PRIMARY KEY,
    manifest    CLOB,
    fetched_at  TIMESTAMP  DEFAULT CURRENT_TIMESTAMP,
    created_at  TIMESTAMP  DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP  DEFAULT CURRENT_TIMESTAMP
);

-- ============================================================
-- V1.0.13 平台体量统计缓存表
-- 用于导出前预估数据量（ROM/媒体文件数量与占用空间）
-- 由 PlatformStatsScanner 服务按需扫描后写入，纯查询快照，不参与业务逻辑
-- ============================================================
CREATE TABLE IF NOT EXISTS platform_stats_cache (
    platform_id           BIGINT PRIMARY KEY,
    total_games           INT           DEFAULT 0,
    total_rom_count       INT           DEFAULT 0,
    rom_missing_count     INT           DEFAULT 0,
    total_rom_size        BIGINT        DEFAULT 0,
    total_media_count     INT           DEFAULT 0,
    media_missing_count   INT           DEFAULT 0,
    total_media_size      BIGINT        DEFAULT 0,
    media_count_by_type   VARCHAR(4000),
    media_size_by_type    VARCHAR(4000),
    last_scanned_at       TIMESTAMP,
    scan_duration_ms      BIGINT        DEFAULT 0,
    last_task_id          BIGINT,
    created_at            TIMESTAMP     DEFAULT CURRENT_TIMESTAMP,
    updated_at            TIMESTAMP     DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (platform_id) REFERENCES platform(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_psc_last_scanned ON platform_stats_cache(last_scanned_at);

-- ============================================================
-- V1.1 通知中心表
-- 持久化所有后台事件（任务创建/完成/失败、刮削、媒体下载、配额警告等）
-- 铃铛角标与通知面板读取本表，SSE 实时推送新事件
-- ============================================================
CREATE TABLE IF NOT EXISTS notification (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    title         VARCHAR(255)  NOT NULL,
    message       VARCHAR(2000),
    type          VARCHAR(20)   DEFAULT 'info',
    source        VARCHAR(50)   DEFAULT NULL,
    is_read       BOOLEAN       DEFAULT FALSE,
    created_at    TIMESTAMP     DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_notification_created ON notification(created_at);
CREATE INDEX IF NOT EXISTS idx_notification_read ON notification(is_read);

-- ============================================================
-- game 表索引：平台详情页与列表页高频使用 platform_id + scraped 过滤，
-- 及 ORDER BY name 排序；没索引时每页都会全表扫描 + filesort，在大库下会
-- 直接导致平台详情页卡死。另外 path 列在导入去重时频繁命中。
-- ============================================================
CREATE INDEX IF NOT EXISTS idx_game_platform_id      ON game(platform_id);
CREATE INDEX IF NOT EXISTS idx_game_platform_scraped ON game(platform_id, scraped);
CREATE INDEX IF NOT EXISTS idx_game_name             ON game(name);
CREATE INDEX IF NOT EXISTS idx_game_path             ON game(path);

-- ============================================================
-- term_mapping 方言映射表（TODO #10/#9）：多对一 source_term -> target_term
-- category 区分用途：system_alias（系统别名）/ genre（类型归类，预留）
-- 种子数据由 TermMappingInitializer 负责（表空时插入）
-- ============================================================
CREATE TABLE IF NOT EXISTS term_mapping (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    source_term VARCHAR(255) NOT NULL,
    target_term VARCHAR(255) NOT NULL,
    category    VARCHAR(50)  NOT NULL DEFAULT 'system_alias',
    created_at  TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_term_mapping_source_category ON term_mapping(source_term, category);

-- ============================================================
-- V1.0.21 游戏光盘编号字段 + 后台任务可取消标记
-- ============================================================
ALTER TABLE game ADD COLUMN IF NOT EXISTS disc_serial VARCHAR(100);
ALTER TABLE background_task ADD COLUMN IF NOT EXISTS cancellable BOOLEAN DEFAULT FALSE;

-- ============================================================
-- ROM 识别数据库（统一匹配库，替代已废弃的 disc_serial_cache）
-- 数据来源：libretro-database (No-Intro + Redump 合并)
-- ============================================================
CREATE TABLE IF NOT EXISTS rom_db (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    system_id    INT NOT NULL DEFAULT 0,
    platform     VARCHAR(100) NOT NULL,
    crc32        VARCHAR(8),
    serial       VARCHAR(50),
    md5          VARCHAR(32),
    sha1         VARCHAR(40),
    game_name    VARCHAR(500) NOT NULL,
    game_name_jp VARCHAR(500),
    game_name_cn VARCHAR(500),
    region       VARCHAR(50),
    source       VARCHAR(20),
    developer    VARCHAR(200),
    publisher    VARCHAR(200),
    releaseyear  VARCHAR(10),
    genre        VARCHAR(100),
    created_at   TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_rom_db_crc ON rom_db(system_id, crc32);
CREATE INDEX IF NOT EXISTS idx_rom_db_serial ON rom_db(system_id, serial);
CREATE INDEX IF NOT EXISTS idx_rom_db_platform ON rom_db(platform);
CREATE INDEX IF NOT EXISTS idx_rom_db_name ON rom_db(game_name);
CREATE INDEX IF NOT EXISTS idx_rom_db_source ON rom_db(source);
-- 兼容旧数据库：补充 V1.0.24 新增的元数据列
ALTER TABLE rom_db ADD COLUMN IF NOT EXISTS developer VARCHAR(200);
ALTER TABLE rom_db ADD COLUMN IF NOT EXISTS publisher VARCHAR(200);
ALTER TABLE rom_db ADD COLUMN IF NOT EXISTS releaseyear VARCHAR(10);
ALTER TABLE rom_db ADD COLUMN IF NOT EXISTS genre VARCHAR(100);
-- 兼容旧数据库：补充 V1.0.25 新增的哈希列
ALTER TABLE rom_db ADD COLUMN IF NOT EXISTS md5 VARCHAR(32);
ALTER TABLE rom_db ADD COLUMN IF NOT EXISTS sha1 VARCHAR(40);
-- 兼容旧数据库：补充 V1.0.26 新增的多语言名称列
ALTER TABLE rom_db ADD COLUMN IF NOT EXISTS game_name_jp VARCHAR(500);
ALTER TABLE rom_db ADD COLUMN IF NOT EXISTS game_name_cn VARCHAR(500);

-- ============================================================
-- V1.0.23 游戏匹配状态字段
-- ============================================================
ALTER TABLE game ADD COLUMN IF NOT EXISTS matched BOOLEAN DEFAULT FALSE;
CREATE INDEX IF NOT EXISTS idx_game_matched ON game(matched);

-- ============================================================
-- V1.0.28 街机文件名精准匹配 + 存疑状态
--   rom_db.rom_file     : 原始 ROM 文件名（DAT 中 rom ( name ... ) 的真名，带扩展名），供生成器/备份还原
--   rom_db.rom_file_norm: rom_file 归一化（去扩展名、小写），供按文件名精准匹配（建索引）
--   game.match_suspect  : 名字级命中（文件名/标题推断，未校验内容）标记，与 matched 正交
--   game.match_method   : 命中来源（crc/serial/filename_exact/name_serial/name_fuzzy）
-- ============================================================
ALTER TABLE rom_db ADD COLUMN IF NOT EXISTS rom_file VARCHAR(255);
ALTER TABLE rom_db ADD COLUMN IF NOT EXISTS rom_file_norm VARCHAR(255);
CREATE INDEX IF NOT EXISTS idx_rom_db_romfile ON rom_db(system_id, rom_file);
CREATE INDEX IF NOT EXISTS idx_rom_db_romfile_norm ON rom_db(system_id, rom_file_norm);
ALTER TABLE game ADD COLUMN IF NOT EXISTS match_suspect BOOLEAN DEFAULT FALSE;
ALTER TABLE game ADD COLUMN IF NOT EXISTS match_method VARCHAR(20);

-- ============================================================
-- 通用字段译文表（game.name / game.desc / rom_db.game_name 多语种译文）
-- ============================================================
CREATE TABLE IF NOT EXISTS field_translation (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    src_table   VARCHAR(20)  NOT NULL,
    src_id      BIGINT       NOT NULL,
    src_field   VARCHAR(30)  NOT NULL,
    lang        VARCHAR(10)  NOT NULL,
    trans_value VARCHAR(2000),
    UNIQUE (src_table, src_id, src_field, lang)
);
CREATE INDEX IF NOT EXISTS idx_ft_lookup ON field_translation (src_table, src_field, lang);

-- ============================================================
-- ROM 副本机制（Variant）
--   game_variant              : 已落盘的副本记录（bare / zip / 7z）
--   system_variant_capability : 系统支持哪些副本格式（能力矩阵）
--   system_variant_preference : 每个系统上次选择的导出格式
-- ============================================================
CREATE TABLE IF NOT EXISTS game_variant (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    game_id         BIGINT       NOT NULL,
    format          VARCHAR(16)  NOT NULL,
    rel_path        VARCHAR(1000) NOT NULL,
    size_bytes      BIGINT,
    source_size     BIGINT,
    source_mtime    BIGINT,
    status          VARCHAR(16)  NOT NULL DEFAULT 'READY',
    recipe          VARCHAR(32),
    error_message   VARCHAR(1000),
    created_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_game_variant UNIQUE (game_id, format)
);
CREATE INDEX IF NOT EXISTS idx_game_variant_game ON game_variant(game_id);

CREATE TABLE IF NOT EXISTS system_variant_capability (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    system_id       INT          NOT NULL,
    format          VARCHAR(16)  NOT NULL,
    supported       BOOLEAN      NOT NULL DEFAULT TRUE,
    source          VARCHAR(16)  DEFAULT 'auto',
    note            VARCHAR(255),
    updated_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_system_variant UNIQUE (system_id, format)
);
CREATE INDEX IF NOT EXISTS idx_system_variant_system ON system_variant_capability(system_id);

CREATE TABLE IF NOT EXISTS system_variant_preference (
    system_id         INT PRIMARY KEY,
    preferred_format  VARCHAR(16) NOT NULL,
    updated_at        TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- ============================================================
-- 游戏模式（EmulatorJS 网页运行）平台配置表
-- 每个平台最多一条记录：是否启用、核心、BIOS 选择、显示模式、预留选项
-- ============================================================
CREATE TABLE IF NOT EXISTS platform_web_player (
    platform_id     BIGINT       PRIMARY KEY,
    enabled         BOOLEAN      NOT NULL DEFAULT FALSE,
    core            VARCHAR(64),
    bios_mode       VARCHAR(16),
    bios_files      TEXT,
    display_mode    VARCHAR(16),
    options         TEXT,
    created_at      TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP    DEFAULT CURRENT_TIMESTAMP
);

-- 三层设置链路（系统 → 平台 → 游戏）：bios_mode / display_mode 为空表示继承上级。
-- 旧库中这两列为 NOT NULL + DEFAULT，需升级为可空（幂等执行）。
ALTER TABLE platform_web_player ALTER COLUMN bios_mode SET NULL;
ALTER TABLE platform_web_player ALTER COLUMN bios_mode SET DEFAULT NULL;
ALTER TABLE platform_web_player ALTER COLUMN display_mode SET NULL;
ALTER TABLE platform_web_player ALTER COLUMN display_mode SET DEFAULT NULL;

-- 系统级网页运行默认设置（systemKey 对应 webplayer-systems.json 的 key；空字段表示使用内置默认）
CREATE TABLE IF NOT EXISTS system_web_player (
    system_key      VARCHAR(64)  PRIMARY KEY,
    core            VARCHAR(64),
    bios_mode       VARCHAR(16),
    bios_files      TEXT,
    display_mode    VARCHAR(16),
    options         TEXT,
    created_at      TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP    DEFAULT CURRENT_TIMESTAMP
);

-- 游戏级网页运行设置（gameId 对应 game.id；空字段表示继承平台设置）
CREATE TABLE IF NOT EXISTS game_web_player (
    game_id         BIGINT       PRIMARY KEY,
    core            VARCHAR(64),
    bios_mode       VARCHAR(16),
    bios_files      TEXT,
    display_mode    VARCHAR(16),
    options         TEXT,
    created_at      TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP    DEFAULT CURRENT_TIMESTAMP
);

-- 一次性数据迁移标记（sql/init.sql 每次启动都会执行，用于幂等保护）
CREATE TABLE IF NOT EXISTS app_schema_migration (
    id              VARCHAR(100) PRIMARY KEY,
    applied_at      TIMESTAMP    DEFAULT CURRENT_TIMESTAMP
);

-- ============================================================
-- 游戏模式平台目录层次
--   platform_web_player_folder        : 用户自定义目录（多级层次，parent_id 为空表示顶层）
--   platform_web_player_folder_assign : 平台所属目录（未归类时无记录，独立于设置行避免重置默认误清）
-- ============================================================
CREATE TABLE IF NOT EXISTS platform_web_player_folder (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    name        VARCHAR(100) NOT NULL,
    parent_id   BIGINT,
    sort_order  INT          NOT NULL DEFAULT 0,
    created_at  TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP    DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_pwp_folder_parent ON platform_web_player_folder(parent_id);

CREATE TABLE IF NOT EXISTS platform_web_player_folder_assign (
    platform_id BIGINT       PRIMARY KEY,
    folder_id   BIGINT       NOT NULL,
    updated_at  TIMESTAMP    DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_pwp_folder_assign_folder ON platform_web_player_folder_assign(folder_id);

-- ============================================================
-- 刮削重写 P1：游戏身份层（R11/C1）
--   game_identity      : 概念游戏身份（1:N 多个 key / 多个源 ID）
--   identity_key       : 精确标识值（serial | crc32 | stem），UNIQUE(key_type, key_value)
--   identity_source_id : 源侧游戏 ID 挂接（source='ss'|'libretro'|...）
-- ============================================================
CREATE TABLE IF NOT EXISTS game_identity (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    name        VARCHAR(255),
    created_at  TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS identity_key (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    identity_id BIGINT NOT NULL,
    key_type    VARCHAR(16) NOT NULL,
    key_value   VARCHAR(255) NOT NULL,
    created_at  TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_identity_key UNIQUE (key_type, key_value)
);
CREATE INDEX IF NOT EXISTS idx_identity_key_identity ON identity_key(identity_id);

-- 同一源侧 ID 可挂多个本地身份（如共享 SS 元数据的不同区域版本），按 (identity_id, source, source_game_id) 去重
-- 存量库迁移：去掉旧的 (source, source_game_id) 唯一约束 uk_identity_source_id，改由下方唯一索引兜底
CREATE TABLE IF NOT EXISTS identity_source_id (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    identity_id    BIGINT NOT NULL,
    source         VARCHAR(32) NOT NULL,
    source_game_id VARCHAR(64) NOT NULL,
    extra          VARCHAR(512),
    created_at     TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
ALTER TABLE identity_source_id DROP CONSTRAINT IF EXISTS uk_identity_source_id;
CREATE UNIQUE INDEX IF NOT EXISTS uk_identity_source_identity ON identity_source_id(identity_id, source, source_game_id);
CREATE INDEX IF NOT EXISTS idx_identity_source_identity ON identity_source_id(identity_id);

-- R12：CRC 懒算缓存的文件指纹（大小 + 修改时间毫秒）
ALTER TABLE game ADD COLUMN IF NOT EXISTS crc_file_size  BIGINT DEFAULT NULL;
ALTER TABLE game ADD COLUMN IF NOT EXISTS crc_file_mtime BIGINT DEFAULT NULL;

-- ============================================================
-- 刮削重写 P2：统一媒体任务（media_job / media_job_item）
--   media_job      : 一次提交的刮削任务（三区：RUNNING/PENDING/STOPPED，终态 COMPLETED/FAILED）
--   media_job_item : 任务内单个游戏（item 内媒体按类型串行）
-- ============================================================
CREATE TABLE IF NOT EXISTS media_job (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    source        VARCHAR(32) NOT NULL,
    params_json   CLOB,
    status        VARCHAR(16) NOT NULL,
    sort_order    INT DEFAULT 0,
    total_games   INT DEFAULT 0,
    done_games    INT DEFAULT 0,
    failed_games  INT DEFAULT 0,
    error_message VARCHAR(1000),
    created_at    TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    started_at    TIMESTAMP,
    finished_at   TIMESTAMP,
    updated_at    TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS media_job_item (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    job_id        BIGINT NOT NULL,
    game_id       BIGINT NOT NULL,
    platform_id   BIGINT,
    status        VARCHAR(16) NOT NULL,
    failed_urls   CLOB,
    error_message VARCHAR(1000),
    order_index   INT DEFAULT 0,
    created_at    TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_media_job_status_sort ON media_job(status, sort_order);
CREATE INDEX IF NOT EXISTS idx_media_job_item_job ON media_job_item(job_id, status);
CREATE INDEX IF NOT EXISTS idx_media_job_item_game ON media_job_item(game_id, status);

-- ============================================================
-- 刮削重写 P3：媒体资产索引（R5/R11/E1）
--   media_asset : 媒体缓存文件权威索引，挂 identity（可空=未识别，仅入缓存）
--                 UNIQUE(source, file_path)；删游戏/平台不删（C4）
-- ============================================================
CREATE TABLE IF NOT EXISTS media_asset (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    identity_id BIGINT,
    source      VARCHAR(32) NOT NULL,
    media_type  VARCHAR(64) NOT NULL,
    region      VARCHAR(16),
    file_path   VARCHAR(1024) NOT NULL,
    file_size   BIGINT DEFAULT 0,
    created_at  TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_media_asset_source_path UNIQUE (source, file_path)
);
CREATE INDEX IF NOT EXISTS idx_media_asset_identity ON media_asset(identity_id, source, media_type);

-- ============================================================
-- 刮削重写 P5：清理旧任务表（统一由 media_job / media_job_item 承接）
-- ============================================================
DROP TABLE IF EXISTS media_download_task;
DROP TABLE IF EXISTS scrape_task;

-- ============================================================
-- 多源刮削 P1：数据源账号（media_source_account）
--   同一源可多账号；凭据为按字段加密后的 JSON；同源至多一个默认账号（服务层保证）
-- ============================================================
CREATE TABLE IF NOT EXISTS media_source_account (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    source      VARCHAR(32)  NOT NULL,
    label       VARCHAR(100) NOT NULL,
    credentials CLOB         NOT NULL,
    enabled     BOOLEAN      NOT NULL DEFAULT TRUE,
    is_default  BOOLEAN      NOT NULL DEFAULT FALSE,
    concurrency INT,
    sort_order  INT          DEFAULT 0,
    created_at  TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_source_account_label UNIQUE (source, label)
);
CREATE INDEX IF NOT EXISTS idx_source_account_source ON media_source_account(source);

-- ============================================================
-- 多源刮削 P6：平台映射（media_source_platform_map）
--   system_id = 本地平台 system_id（与 SS systemid 编号体系一致）
--   source_platform_id = 源侧平台 id（如 TGDB platform id 字符串）
-- ============================================================
CREATE TABLE IF NOT EXISTS media_source_platform_map (
    source               VARCHAR(32) NOT NULL,
    system_id            INT         NOT NULL,
    source_platform_id   VARCHAR(32) NOT NULL,
    source_platform_name VARCHAR(100),
    updated_at           TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (source, system_id)
);

-- ============================================================
-- Agent 游戏服务：设备 / 令牌 / 一次性注册码（契约见 docs/agent-api-v1.md）
--   agent_device    : 接入设备（一台设备一条，状态 ACTIVE/REVOKED）
--   agent_token     : 设备令牌（同设备可多令牌，同一时刻仅一个 ACTIVE；库中只存 SHA-256 哈希与前缀）
--   agent_pair_code : 一次性注册码（8 位、10 分钟有效；库中只存 SHA-256 哈希）
--   服务开关保存在 system_settings: agent.service.enabled（默认 false，即默认不对外提供服务）
-- ============================================================
CREATE TABLE IF NOT EXISTS agent_device (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    device_uid      VARCHAR(64)  NOT NULL,
    name            VARCHAR(128) NOT NULL,
    os              VARCHAR(64),
    arch            VARCHAR(32),
    hostname        VARCHAR(128),
    agent_version   VARCHAR(64),
    status          VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
    created_at      TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    last_seen_at    TIMESTAMP,
    last_ip         VARCHAR(64),
    last_user_agent VARCHAR(255),
    CONSTRAINT uk_agent_device_uid UNIQUE (device_uid)
);

CREATE TABLE IF NOT EXISTS agent_token (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    device_id    BIGINT      NOT NULL,
    token_prefix VARCHAR(16) NOT NULL,
    token_hash   VARCHAR(64) NOT NULL,
    status       VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    created_at   TIMESTAMP   DEFAULT CURRENT_TIMESTAMP,
    last_used_at TIMESTAMP,
    revoked_at   TIMESTAMP,
    CONSTRAINT uk_agent_token_hash UNIQUE (token_hash)
);
CREATE INDEX IF NOT EXISTS idx_agent_token_device ON agent_token(device_id);

CREATE TABLE IF NOT EXISTS agent_pair_code (
    id                BIGINT AUTO_INCREMENT PRIMARY KEY,
    code_hash         VARCHAR(64) NOT NULL,
    status            VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    expires_at        TIMESTAMP   NOT NULL,
    used_at           TIMESTAMP,
    used_by_device_id BIGINT,
    created_at        TIMESTAMP   DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_agent_pair_code_hash UNIQUE (code_hash)
);
CREATE INDEX IF NOT EXISTS idx_agent_pair_code_status ON agent_pair_code(status);

-- v1 增量：控制通道（契约 §4.12 / §4.13）
--   agent_device 追加 playable_systems（逗号分隔的 systemKey 列表；空串表示已上报空数组）与 running_game_id
--   agent_command：控制指令（id 为 cmd_ 前缀主键；状态 PENDING/SENT/ACCEPTED/RUNNING/COMPLETED/FAILED/REJECTED/EXPIRED）
ALTER TABLE agent_device ADD COLUMN IF NOT EXISTS playable_systems VARCHAR(4096);
ALTER TABLE agent_device ADD COLUMN IF NOT EXISTS running_game_id BIGINT;

CREATE TABLE IF NOT EXISTS agent_command (
    id           VARCHAR(64)  NOT NULL PRIMARY KEY,
    device_id    BIGINT       NOT NULL,
    type         VARCHAR(32)  NOT NULL,
    game_id      BIGINT,
    game_name    VARCHAR(255),
    platform_id  BIGINT,
    system_key   VARCHAR(32),
    version      VARCHAR(32),
    status       VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
    message      VARCHAR(512),
    issued_at    TIMESTAMP    NOT NULL,
    expires_at   TIMESTAMP    NOT NULL,
    updated_at   TIMESTAMP    DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_agent_command_device ON agent_command(device_id);
CREATE INDEX IF NOT EXISTS idx_agent_command_status ON agent_command(status);

-- 退役：FK 本地模拟器（EXE 专属）由 agent 接管，清理历史表
DROP TABLE IF EXISTS game_local_emulator;
DROP TABLE IF EXISTS platform_local_emulator;
DROP TABLE IF EXISTS system_local_emulator;
DROP TABLE IF EXISTS local_emulator_config;

-- ============================================================
-- 本地 ROM 匹配索引（ss_rom_index）：从 game_manifest.roms[] 展开
--   供 identify 本地优先匹配（system_id + crc32/md5/sha1 → ss_game_id），零 SS 请求。
--   crc32 存归一化值（去前导零/大写，与 GameCrcService.normalizeCrc 一致）；md5/sha1 存大写。
--   清缓存时与 game_manifest 同步清空；可随时从 manifest 零请求重建。
-- ============================================================
CREATE TABLE IF NOT EXISTS ss_rom_index (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    ss_game_id   BIGINT       NOT NULL,
    system_id    INTEGER      NOT NULL,
    rom_id       BIGINT,
    crc32        VARCHAR(16),
    md5          VARCHAR(40),
    sha1         VARCHAR(64),
    rom_size     BIGINT,
    rom_filename VARCHAR(512),
    regions      VARCHAR(128),
    rom_type     VARCHAR(32),
    rom_flags    VARCHAR(128),
    created_at   TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_ss_rom_index_sys_crc ON ss_rom_index(system_id, crc32);
CREATE INDEX IF NOT EXISTS idx_ss_rom_index_sys_md5 ON ss_rom_index(system_id, md5);
CREATE INDEX IF NOT EXISTS idx_ss_rom_index_sys_sha1 ON ss_rom_index(system_id, sha1);
CREATE INDEX IF NOT EXISTS idx_ss_rom_index_game ON ss_rom_index(ss_game_id);
CREATE INDEX IF NOT EXISTS idx_ss_rom_index_sys_filename ON ss_rom_index(system_id, rom_filename);

-- EXE 专属：本地模拟器配置与三级绑定（系统 > 平台 > 游戏）。
-- 注意：本项目 spring.flyway.enabled=false，实际 schema 由 sql/init.sql 管理；
-- 此文件仅作为版本记录，若未来启用 Flyway 可直接执行。

CREATE TABLE IF NOT EXISTS local_emulator_config (
    emulator_id   VARCHAR(64)   PRIMARY KEY,
    exe_path      VARCHAR(1000),
    cores_dir     VARCHAR(1000),
    args_template TEXT,
    created_at    TIMESTAMP     DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP     DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS system_local_emulator (
    system_key    VARCHAR(64)   PRIMARY KEY,
    emulator_id   VARCHAR(64),
    core          VARCHAR(255),
    fullscreen    BOOLEAN,
    args_template TEXT,
    created_at    TIMESTAMP     DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP     DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS platform_local_emulator (
    platform_id   BIGINT        PRIMARY KEY,
    emulator_id   VARCHAR(64),
    core          VARCHAR(255),
    fullscreen    BOOLEAN,
    args_template TEXT,
    created_at    TIMESTAMP     DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP     DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS game_local_emulator (
    game_id       BIGINT        PRIMARY KEY,
    emulator_id   VARCHAR(64),
    core          VARCHAR(255),
    fullscreen    BOOLEAN,
    args_template TEXT,
    created_at    TIMESTAMP     DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP     DEFAULT CURRENT_TIMESTAMP
);

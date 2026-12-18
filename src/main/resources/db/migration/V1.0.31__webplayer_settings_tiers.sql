-- 三层网页运行设置链路（游戏设置 > 平台设置 > 系统设置）。
-- 注意：本项目 spring.flyway.enabled=false，实际 schema 由 sql/init.sql 管理；
-- 此文件仅作为版本记录，若未来启用 Flyway 可直接执行。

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

CREATE TABLE IF NOT EXISTS app_schema_migration (
    id              VARCHAR(100) PRIMARY KEY,
    applied_at      TIMESTAMP    DEFAULT CURRENT_TIMESTAMP
);

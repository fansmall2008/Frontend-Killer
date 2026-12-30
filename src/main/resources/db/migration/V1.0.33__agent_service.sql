-- ============================================================
-- V1.0.33: Agent 游戏服务（设备 / 令牌 / 注册码）+ 退役 FK 本地模拟器表
-- 说明：本项目 spring.flyway.enabled=false，实际 schema 由 sql/init.sql 幂等执行；
--       本文件仅作版本记录，DDL 与 init.sql 末尾保持一致。
--       契约文档：docs/agent-api-v1.md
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

-- 退役：FK 本地模拟器（EXE 专属）由 agent 接管，清理历史表
DROP TABLE IF EXISTS game_local_emulator;
DROP TABLE IF EXISTS platform_local_emulator;
DROP TABLE IF EXISTS system_local_emulator;
DROP TABLE IF EXISTS local_emulator_config;

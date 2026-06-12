-- ============================================================
-- 用户权限、登录鉴权模块 - 扩展表结构
-- 在 create_base.sql 执行后运行本脚本
-- ============================================================

\encoding UTF8
SET client_encoding = 'UTF8';

-- 扩展 sys_user：支持双角色、强制改密、下次登录生效的待分配角色
ALTER TABLE sys_user
    ALTER COLUMN user_pwd TYPE VARCHAR(128);

ALTER TABLE sys_user
    ADD COLUMN IF NOT EXISTS must_change_pwd BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE sys_user
    ADD COLUMN IF NOT EXISTS pending_role SMALLINT;

ALTER TABLE sys_user DROP CONSTRAINT IF EXISTS chk_sys_user_role;
ALTER TABLE sys_user ADD CONSTRAINT chk_sys_user_role CHECK (user_role IN (0, 1));
ALTER TABLE sys_user ADD CONSTRAINT chk_sys_user_pending_role CHECK (pending_role IS NULL OR pending_role IN (0, 1));

-- 角色表（RBAC）
CREATE TABLE IF NOT EXISTS sys_role (
    role_id         SMALLINT        PRIMARY KEY,
    role_code       VARCHAR(32)     NOT NULL,
    role_name       VARCHAR(48)     NOT NULL,
    parent_role_id  SMALLINT,
    role_remark     VARCHAR(128),
    is_delete       BOOLEAN         NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_sys_role_code UNIQUE (role_code),
    CONSTRAINT fk_sys_role_parent FOREIGN KEY (parent_role_id) REFERENCES sys_role (role_id)
        ON UPDATE CASCADE ON DELETE RESTRICT
);

COMMENT ON TABLE sys_role IS '系统角色表';
COMMENT ON COLUMN sys_role.parent_role_id IS '父角色ID，用于角色权限继承';

-- 权限表（菜单/按钮/接口/数据）
CREATE TABLE IF NOT EXISTS sys_permission (
    permission_id     SERIAL          PRIMARY KEY,
    permission_code   VARCHAR(64)     NOT NULL,
    permission_name   VARCHAR(64)     NOT NULL,
    permission_type   SMALLINT        NOT NULL,
    parent_id         INTEGER,
    route_path        VARCHAR(128),
    api_path          VARCHAR(128),
    sort_order        INTEGER         NOT NULL DEFAULT 0,
    is_delete         BOOLEAN         NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_sys_permission_code UNIQUE (permission_code),
    CONSTRAINT chk_sys_permission_type CHECK (permission_type IN (1, 2, 3, 4))
);

COMMENT ON TABLE sys_permission IS '系统权限表';
COMMENT ON COLUMN sys_permission.permission_type IS '1=菜单 2=按钮 3=接口 4=数据';

-- 角色-权限关联
CREATE TABLE IF NOT EXISTS sys_role_permission (
    role_id         SMALLINT        NOT NULL,
    permission_id   INTEGER         NOT NULL,

    PRIMARY KEY (role_id, permission_id),
    CONSTRAINT fk_role_perm_role FOREIGN KEY (role_id) REFERENCES sys_role (role_id)
        ON UPDATE CASCADE ON DELETE RESTRICT,
    CONSTRAINT fk_role_perm_perm FOREIGN KEY (permission_id) REFERENCES sys_permission (permission_id)
        ON UPDATE CASCADE ON DELETE RESTRICT
);

-- 用户登录会话（Refresh Token + 单设备登录管控）
CREATE TABLE IF NOT EXISTS sys_user_session (
    session_id          UUID            PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id             INTEGER         NOT NULL,
    refresh_token_hash  VARCHAR(128)    NOT NULL,
    access_jti          VARCHAR(64)     NOT NULL,
    device_id           VARCHAR(64),
    login_ip            VARCHAR(45),
    login_time          TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expire_time         TIMESTAMP       NOT NULL,
    is_active           BOOLEAN         NOT NULL DEFAULT TRUE,

    CONSTRAINT fk_user_session_user FOREIGN KEY (user_id) REFERENCES sys_user (user_id)
        ON UPDATE CASCADE ON DELETE RESTRICT
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_sys_user_session_user ON sys_user_session (user_id) WHERE is_active = TRUE;

COMMENT ON TABLE sys_user_session IS '用户登录会话，单用户仅保留一条活跃会话实现单设备登录';

-- Token 黑名单（登出后销毁 Access Token）
CREATE TABLE IF NOT EXISTS sys_token_blacklist (
    jti             VARCHAR(64)     PRIMARY KEY,
    user_id         INTEGER         NOT NULL,
    expire_time     TIMESTAMP       NOT NULL,
    create_time     TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_token_blacklist_expire ON sys_token_blacklist (expire_time);

-- 登录日志
CREATE TABLE IF NOT EXISTS sys_login_log (
    log_id          BIGSERIAL       PRIMARY KEY,
    user_id         INTEGER,
    user_name       VARCHAR(32)     NOT NULL,
    login_ip        VARCHAR(45),
    login_time      TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    success         BOOLEAN         NOT NULL,
    fail_reason     VARCHAR(128)
);

CREATE INDEX IF NOT EXISTS idx_login_log_user_time ON sys_login_log (user_name, login_time);

-- 角色变更审计日志
CREATE TABLE IF NOT EXISTS sys_role_change_log (
    log_id          BIGSERIAL       PRIMARY KEY,
    user_id         INTEGER         NOT NULL,
    old_role        SMALLINT        NOT NULL,
    new_role        SMALLINT        NOT NULL,
    operator_id     INTEGER         NOT NULL,
    effect_mode     SMALLINT        NOT NULL,
    change_time     TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT chk_role_change_effect CHECK (effect_mode IN (1, 2))
);

COMMENT ON COLUMN sys_role_change_log.effect_mode IS '1=即时生效 2=下次登录生效';

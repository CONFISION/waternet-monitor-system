-- ============================================================
-- Smart Water Supply Network - Base Schema Script
-- PostgreSQL + PostGIS + TimescaleDB
-- Ref: database design doc (3-tier architecture)
--
-- Encoding note:
--   MySQL utf8mb4 == PostgreSQL UTF8 (full 4-byte Unicode).
--   This file MUST be saved as UTF-8. Run with psql -f or \encoding UTF8.
-- ============================================================

\encoding UTF8
SET client_encoding = 'UTF8';

-- Ensure database uses UTF8 (MySQL utf8mb4 equivalent)
DO $$
DECLARE
    db_encoding TEXT;
BEGIN
    SELECT pg_encoding_to_char(d.encoding)
      INTO db_encoding
      FROM pg_database AS d
     WHERE d.datname = current_database();

    IF db_encoding IS DISTINCT FROM 'UTF8' THEN
        RAISE EXCEPTION 'Current database encoding is %, required UTF8 (utf8mb4 equivalent). Recreate with: CREATE DATABASE ... ENCODING ''UTF8'' TEMPLATE template0;', db_encoding
            USING HINT = 'Connect to postgres DB and create a UTF8 database first.';
    END IF;
END $$;

-- Extensions
CREATE EXTENSION IF NOT EXISTS postgis;
CREATE EXTENSION IF NOT EXISTS timescaledb;

-- ============================================================
-- Application layer (top)
-- ============================================================

CREATE TABLE IF NOT EXISTS sys_user (
    user_id             SERIAL          PRIMARY KEY,
    user_name           VARCHAR(32)     NOT NULL,
    user_pwd            VARCHAR(64)     NOT NULL,
    user_role           SMALLINT        NOT NULL DEFAULT 0,
    phone               VARCHAR(11),
    create_time         TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    user_status         BOOLEAN         NOT NULL DEFAULT TRUE,
    is_delete           BOOLEAN         NOT NULL DEFAULT FALSE,
    login_error_count   SMALLINT        NOT NULL DEFAULT 0,
    lock_end_time       TIMESTAMP,

    CONSTRAINT uq_sys_user_user_name UNIQUE (user_name),
    CONSTRAINT chk_sys_user_role CHECK (user_role = 0),
    CONSTRAINT chk_sys_user_login_error_count CHECK (login_error_count >= 0 AND login_error_count <= 5)
);

COMMENT ON TABLE  sys_user IS E'\u7cfb\u7edf\u7528\u6237\u8868\uff08\u4e1a\u52a1\u5e94\u7528\u5c42\uff09';
COMMENT ON COLUMN sys_user.user_pwd IS E'\u5bc6\u7801\u52a0\u5bc6\u5b58\u50a8\uff08BCrypt/Argon2\uff09';
COMMENT ON COLUMN sys_user.user_role IS E'\u56fa\u5b9a\u4e3a0\uff0c\u4ec5\u7ba1\u7406\u5458';
COMMENT ON COLUMN sys_user.login_error_count IS E'\u8fde\u7eed\u8f93\u95195\u6b21\u81ea\u52a8\u9501\u5b9a\u8d26\u53f7';

CREATE TABLE IF NOT EXISTS repair_order (
    order_id            UUID            PRIMARY KEY DEFAULT gen_random_uuid(),
    device_id           VARCHAR(36)     NOT NULL,
    leak_level          SMALLINT        NOT NULL,
    leak_location       TEXT,
    order_status        SMALLINT        NOT NULL DEFAULT 0,
    assign_user_id      INTEGER,
    create_time         TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    finish_time         TIMESTAMP,
    is_delete           BOOLEAN         NOT NULL DEFAULT FALSE,

    CONSTRAINT chk_repair_order_status CHECK (order_status IN (0, 1, 2)),
    CONSTRAINT chk_repair_order_finish_time CHECK (
        finish_time IS NULL OR finish_time > create_time
    )
);

CREATE INDEX IF NOT EXISTS idx_repair_order_status ON repair_order (order_status);

COMMENT ON TABLE  repair_order IS E'\u6f0f\u635f\u62a2\u4fee\u5de5\u5355\u8868\uff08\u4e1a\u52a1\u5e94\u7528\u5c42\uff09';
COMMENT ON COLUMN repair_order.order_status IS E'0=\u5f85\u5904\u7406 1=\u5904\u7406\u4e2d 2=\u5df2\u5b8c\u6210';

-- ============================================================
-- Analysis layer (middle)
-- ============================================================

CREATE TABLE IF NOT EXISTS dma_zone (
    zone_id             SERIAL          PRIMARY KEY,
    zone_name           VARCHAR(48)     NOT NULL,
    zone_code           VARCHAR(20)     NOT NULL,
    admin_user_id       INTEGER,
    zone_remark         TEXT,
    is_delete           BOOLEAN         NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_dma_zone_zone_code UNIQUE (zone_code)
);

COMMENT ON TABLE  dma_zone IS E'DMA\u5206\u533a\u8868\uff08\u8ba1\u7b97\u5206\u6790\u5c42\uff09';
COMMENT ON COLUMN dma_zone.zone_code IS E'\u6c34\u52a1\u56fd\u6807\u7f16\u7801\uff0c\u5168\u5c40\u552f\u4e00';

CREATE TABLE IF NOT EXISTS pipe_device (
    device_id           VARCHAR(36)     PRIMARY KEY,
    device_type         SMALLINT        NOT NULL,
    zone_id             INTEGER         NOT NULL,
    install_time        TIMESTAMP,
    device_status       BOOLEAN         NOT NULL DEFAULT FALSE,
    mqtt_clientid       VARCHAR(64)     NOT NULL,
    is_delete           BOOLEAN         NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_pipe_device_mqtt_clientid UNIQUE (mqtt_clientid),
    CONSTRAINT chk_pipe_device_type CHECK (device_type BETWEEN 1 AND 4)
);

COMMENT ON TABLE  pipe_device IS E'\u7ba1\u7f51\u8d44\u4ea7\u8bbe\u5907\u8868\uff08\u8ba1\u7b97\u5206\u6790\u5c42\uff09';
COMMENT ON COLUMN pipe_device.device_id IS E'UUID \u683c\u5f0f\u4e3b\u952e';
COMMENT ON COLUMN pipe_device.device_type IS E'\u8bbe\u5907\u7c7b\u578b\u503c\u57df 1-4';

CREATE TABLE IF NOT EXISTS pipe_topology (
    pipe_id             SERIAL          PRIMARY KEY,
    pipe_no             VARCHAR(30)     NOT NULL,
    pipe_diameter       INTEGER,
    pipe_material       VARCHAR(20),
    zone_id             INTEGER         NOT NULL,
    pipe_geom           geometry(LineString, 4326),
    node_start          VARCHAR(36),
    node_end            VARCHAR(36)
);

CREATE INDEX IF NOT EXISTS idx_pipe_topology_geom ON pipe_topology USING GIST (pipe_geom);

COMMENT ON TABLE  pipe_topology IS E'\u7ba1\u7f51\u62d3\u6251\u7a7a\u95f4\u8868\uff08\u8ba1\u7b97\u5206\u6790\u5c42\uff09';
COMMENT ON COLUMN pipe_topology.pipe_geom IS E'WGS84 \u5750\u6807\u7cfb LineString';

-- ============================================================
-- Collection layer (bottom)
-- ============================================================

CREATE TABLE IF NOT EXISTS device_flow_press (
    device_id           VARCHAR(36)     NOT NULL,
    collect_time        TIMESTAMP       NOT NULL,
    flow_value          NUMERIC(8, 2),
    press_value         NUMERIC(6, 2),
    data_source         SMALLINT,

    CONSTRAINT pk_device_flow_press PRIMARY KEY (device_id, collect_time),
    CONSTRAINT chk_device_flow_press_flow CHECK (
        flow_value IS NULL OR (flow_value >= 0 AND flow_value <= 500)
    ),
    CONSTRAINT chk_device_flow_press_press CHECK (
        press_value IS NULL OR (press_value >= 0 AND press_value <= 1.6)
    )
);

CREATE INDEX IF NOT EXISTS idx_device_flow_press_time ON device_flow_press (collect_time);

COMMENT ON TABLE  device_flow_press IS E'\u538b\u529b\u6d41\u91cf\u65f6\u5e8f\u8868\uff08\u539f\u59cb\u91c7\u96c6\u5c42\uff09';
COMMENT ON COLUMN device_flow_press.flow_value IS E'\u6d41\u91cf\u503c\u57df 0-500 m3/h';
COMMENT ON COLUMN device_flow_press.press_value IS E'\u538b\u529b\u503c\u57df 0-1.6 MPa';

CREATE TABLE IF NOT EXISTS device_noise_data (
    device_id           VARCHAR(36)     NOT NULL,
    collect_time        TIMESTAMP       NOT NULL,
    noise_freq          NUMERIC(5, 1),
    noise_db            NUMERIC(4, 1),
    raw_binary          BYTEA,

    CONSTRAINT pk_device_noise_data PRIMARY KEY (device_id, collect_time),
    CONSTRAINT chk_device_noise_freq CHECK (
        noise_freq IS NULL OR (noise_freq >= 20 AND noise_freq <= 2000)
    )
);

CREATE INDEX IF NOT EXISTS idx_device_noise_data_time ON device_noise_data (collect_time);

COMMENT ON TABLE  device_noise_data IS E'\u58f0\u6ce2\u566a\u58f0\u65f6\u5e8f\u8868\uff08\u539f\u59cb\u91c7\u96c6\u5c42\uff09';
COMMENT ON COLUMN device_noise_data.noise_freq IS E'\u58f0\u6ce2\u9891\u7387\u503c\u57df 20-2000 Hz';
COMMENT ON COLUMN device_noise_data.raw_binary IS E'\u539f\u59cb\u4e8c\u8fdb\u5236\u88f8\u6570\u636e\uff0c\u4e0d\u5efa\u7d22\u5f15';

-- ============================================================
-- Foreign keys (no cascade delete)
-- ============================================================

ALTER TABLE dma_zone
    DROP CONSTRAINT IF EXISTS fk_dma_zone_admin_user,
    ADD CONSTRAINT fk_dma_zone_admin_user
        FOREIGN KEY (admin_user_id) REFERENCES sys_user (user_id)
        ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE pipe_device
    DROP CONSTRAINT IF EXISTS fk_pipe_device_zone,
    ADD CONSTRAINT fk_pipe_device_zone
        FOREIGN KEY (zone_id) REFERENCES dma_zone (zone_id)
        ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE pipe_topology
    DROP CONSTRAINT IF EXISTS fk_pipe_topology_zone,
    ADD CONSTRAINT fk_pipe_topology_zone
        FOREIGN KEY (zone_id) REFERENCES dma_zone (zone_id)
        ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE pipe_topology
    DROP CONSTRAINT IF EXISTS fk_pipe_topology_node_start,
    ADD CONSTRAINT fk_pipe_topology_node_start
        FOREIGN KEY (node_start) REFERENCES pipe_device (device_id)
        ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE pipe_topology
    DROP CONSTRAINT IF EXISTS fk_pipe_topology_node_end,
    ADD CONSTRAINT fk_pipe_topology_node_end
        FOREIGN KEY (node_end) REFERENCES pipe_device (device_id)
        ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE repair_order
    DROP CONSTRAINT IF EXISTS fk_repair_order_assign_user,
    ADD CONSTRAINT fk_repair_order_assign_user
        FOREIGN KEY (assign_user_id) REFERENCES sys_user (user_id)
        ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE repair_order
    DROP CONSTRAINT IF EXISTS fk_repair_order_device,
    ADD CONSTRAINT fk_repair_order_device
        FOREIGN KEY (device_id) REFERENCES pipe_device (device_id)
        ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE device_flow_press
    DROP CONSTRAINT IF EXISTS fk_device_flow_press_device,
    ADD CONSTRAINT fk_device_flow_press_device
        FOREIGN KEY (device_id) REFERENCES pipe_device (device_id)
        ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE device_noise_data
    DROP CONSTRAINT IF EXISTS fk_device_noise_data_device,
    ADD CONSTRAINT fk_device_noise_data_device
        FOREIGN KEY (device_id) REFERENCES pipe_device (device_id)
        ON UPDATE CASCADE ON DELETE RESTRICT;

-- ============================================================
-- TimescaleDB hypertable and retention policies
-- ============================================================

SELECT create_hypertable(
    'device_flow_press',
    'collect_time',
    chunk_time_interval => INTERVAL '1 day',
    if_not_exists => TRUE
);

SELECT create_hypertable(
    'device_noise_data',
    'collect_time',
    chunk_time_interval => INTERVAL '1 day',
    if_not_exists => TRUE
);

SELECT add_retention_policy(
    'device_flow_press',
    INTERVAL '90 days',
    if_not_exists => TRUE
);

SELECT add_retention_policy(
    'device_noise_data',
    INTERVAL '30 days',
    if_not_exists => TRUE
);

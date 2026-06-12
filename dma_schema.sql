-- ============================================================
-- DMA 统计分析模块 — 数据库扩展脚本
-- 第一阶段3：夜间最小流量统计、产销差计算
--
-- 依赖：create_base.sql 已执行完毕（dma_zone / pipe_device 表已存在）
-- 执行方式：psql -d <dbname> -f dma_schema.sql
-- ============================================================
\encoding UTF8
SET client_encoding = 'UTF8';

-- ============================================================
-- 1. pipe_device 新增 device_use 字段
--    标记设备在产销差计算中的角色：进水监测 / 用水终端
-- ============================================================
ALTER TABLE pipe_device
    ADD COLUMN IF NOT EXISTS device_use SMALLINT NOT NULL DEFAULT 0;

COMMENT ON COLUMN pipe_device.device_use
    IS '设备用途: 0=通用/未分类, 1=分区进水监测(inlet), 2=用水终端计量(terminal)';

ALTER TABLE pipe_device
    DROP CONSTRAINT IF EXISTS chk_pipe_device_use,
    ADD CONSTRAINT chk_pipe_device_use
        CHECK (device_use IN (0, 1, 2));

-- ============================================================
-- 2. 统计参数配置表（全局单行配置，系统启动时自动写入默认值）
-- ============================================================
CREATE TABLE IF NOT EXISTS dma_stat_config (
    config_id              SERIAL         PRIMARY KEY,
    stat_hour_start        SMALLINT       NOT NULL DEFAULT 2,
    stat_hour_end          SMALLINT       NOT NULL DEFAULT 4,
    flow_risk_threshold    NUMERIC(8, 2)  NOT NULL DEFAULT 50.00,
    balance_rate_threshold NUMERIC(5, 2)  NOT NULL DEFAULT 10.00,
    update_time            TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT chk_dma_stat_config_hour
        CHECK (stat_hour_start >= 0
               AND stat_hour_end <= 23
               AND stat_hour_start < stat_hour_end),
    CONSTRAINT chk_dma_stat_config_flow_risk
        CHECK (flow_risk_threshold > 0),
    CONSTRAINT chk_dma_stat_config_balance_rate
        CHECK (balance_rate_threshold > 0 AND balance_rate_threshold <= 100)
);

COMMENT ON TABLE  dma_stat_config                        IS 'DMA统计参数配置表（全局单行配置）';
COMMENT ON COLUMN dma_stat_config.stat_hour_start        IS '夜间统计起始小时，默认 2（02:00）';
COMMENT ON COLUMN dma_stat_config.stat_hour_end          IS '夜间统计结束小时，默认 4（04:00）';
COMMENT ON COLUMN dma_stat_config.flow_risk_threshold    IS '夜间最小流量风险阈值（m³/h），超出则标记为疑似漏损';
COMMENT ON COLUMN dma_stat_config.balance_rate_threshold IS '产销差率超标阈值（%），默认 10.00';

-- ============================================================
-- 3. 夜间最小流量统计结果表
--    每个分区每天唯一一条记录，重跑时执行 UPSERT
-- ============================================================
CREATE TABLE IF NOT EXISTS dma_night_flow_stat (
    stat_id            BIGSERIAL      PRIMARY KEY,
    zone_id            INTEGER        NOT NULL,
    stat_date          DATE           NOT NULL,
    min_night_flow     NUMERIC(8, 2),
    avg_night_flow     NUMERIC(8, 2),
    sample_count       INTEGER        NOT NULL DEFAULT 0,
    valid_count        INTEGER        NOT NULL DEFAULT 0,
    data_validity_rate NUMERIC(5, 2),
    is_valid           BOOLEAN        NOT NULL DEFAULT TRUE,
    is_risk            BOOLEAN        NOT NULL DEFAULT FALSE,
    create_time        TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uq_dma_night_flow_stat  UNIQUE (zone_id, stat_date),
    CONSTRAINT fk_dma_night_flow_stat_zone
        FOREIGN KEY (zone_id) REFERENCES dma_zone (zone_id)
        ON UPDATE CASCADE ON DELETE RESTRICT
);

CREATE INDEX IF NOT EXISTS idx_dma_night_flow_stat_zone_date
    ON dma_night_flow_stat (zone_id, stat_date DESC);

COMMENT ON TABLE  dma_night_flow_stat                       IS 'DMA分区夜间最小流量统计结果表';
COMMENT ON COLUMN dma_night_flow_stat.min_night_flow        IS '时段内最小瞬时流量（m³/h）';
COMMENT ON COLUMN dma_night_flow_stat.avg_night_flow        IS '时段内平均流量（m³/h）';
COMMENT ON COLUMN dma_night_flow_stat.sample_count          IS '时段总采样条数（含 NULL 行）';
COMMENT ON COLUMN dma_night_flow_stat.valid_count           IS '有效流量数据条数（非 NULL 行）';
COMMENT ON COLUMN dma_night_flow_stat.data_validity_rate    IS '数据有效率（%）= valid_count / sample_count × 100';
COMMENT ON COLUMN dma_night_flow_stat.is_valid              IS '统计结果是否有效（有效率 ≥ 30%）';
COMMENT ON COLUMN dma_night_flow_stat.is_risk               IS '是否疑似漏损（最小流量超过风险阈值且数据有效）';

-- ============================================================
-- 4. 产销差统计结果表
--    支持日、周、月三种周期，同一分区可存储多条历史记录
-- ============================================================
CREATE TABLE IF NOT EXISTS dma_balance_stat (
    stat_id        BIGSERIAL       PRIMARY KEY,
    zone_id        INTEGER         NOT NULL,
    period_type    SMALLINT        NOT NULL,
    start_time     TIMESTAMP       NOT NULL,
    end_time       TIMESTAMP       NOT NULL,
    total_inflow   NUMERIC(14, 2)  NOT NULL DEFAULT 0.00,
    total_terminal NUMERIC(14, 2)  NOT NULL DEFAULT 0.00,
    balance_amount NUMERIC(14, 2),
    balance_rate   NUMERIC(7, 4),
    is_over_limit  BOOLEAN         NOT NULL DEFAULT FALSE,
    create_time    TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_dma_balance_stat_zone
        FOREIGN KEY (zone_id) REFERENCES dma_zone (zone_id)
        ON UPDATE CASCADE ON DELETE RESTRICT,
    CONSTRAINT chk_dma_balance_stat_period
        CHECK (period_type IN (1, 2, 3)),
    CONSTRAINT chk_dma_balance_stat_time
        CHECK (end_time > start_time)
);

CREATE INDEX IF NOT EXISTS idx_dma_balance_stat_zone_period_time
    ON dma_balance_stat (zone_id, period_type, start_time DESC);

COMMENT ON TABLE  dma_balance_stat              IS 'DMA分区产销差统计结果表';
COMMENT ON COLUMN dma_balance_stat.period_type  IS '统计周期类型: 1=日, 2=周, 3=月';
COMMENT ON COLUMN dma_balance_stat.total_inflow IS '统计周期内总进水量（m³），来自进水监测设备';
COMMENT ON COLUMN dma_balance_stat.total_terminal IS '统计周期内总售水量（m³），来自用水终端计量设备';
COMMENT ON COLUMN dma_balance_stat.balance_amount IS '产销差 = 总进水量 - 总售水量（m³）';
COMMENT ON COLUMN dma_balance_stat.balance_rate   IS '产销差率（%）= 产销差 / 总进水量 × 100';
COMMENT ON COLUMN dma_balance_stat.is_over_limit  IS '是否超标（产销差率 > 配置阈值）';

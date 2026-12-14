-- =============================================================================
-- IoT 时序数据表（PostgreSQL）：设备消息、设备属性历史
--
-- 对应配置 mlr.iot.timeseries.type = postgresql（默认值）。
-- 使用 TDengine 存储时（type = tdengine）不需要执行本脚本。
--
-- 执行要求：
--   1. 可重复执行：只用 IF NOT EXISTS / if_not_exists，不含任何 DROP；
--   2. 在 IoT 主库（与业务表同库同 schema）执行，建表位置取当前 search_path；
--   3. 库里可用 TimescaleDB 插件时，自动把两张表转成时序表（hypertable）；
--      插件不可用、未预加载或无权限时，只打印 NOTICE，表按普通表照常使用；
--   4. 如需强制使用普通表（不转时序表），执行前先在同一会话里：
--        SET mlr.iot_timescaledb = 'off';
--
-- 时间列统一为 timestamptz(3)（毫秒精度），Java 侧仍用毫秒时间戳 Long，
-- 由 Mapper SQL 负责毫秒与 timestamptz 之间的转换。
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. 设备消息表：一行一条上下行消息，字段对齐 IotDeviceMessageDO
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS iot_device_message (
    id          text           NOT NULL,
    device_id   bigint         NOT NULL,
    tenant_id   bigint         NOT NULL DEFAULT 0,
    server_id   text           NULL,
    upstream    boolean        NULL,
    reply       boolean        NULL,
    identifier  text           NULL,
    request_id  text           NULL,
    method      text           NULL,
    params      text           NULL,
    data        text           NULL,
    code        integer        NULL,
    msg         text           NULL,
    ts          timestamptz(3) NOT NULL,
    report_time timestamptz(3) NULL,
    -- 转时序表时主键必须包含时间列，因此主键为（消息编号，存储时间）
    CONSTRAINT pk_iot_device_message PRIMARY KEY (id, ts)
);

COMMENT ON TABLE iot_device_message IS 'IoT 设备消息（时序数据，一行一条上下行消息）';
COMMENT ON COLUMN iot_device_message.id IS '消息编号';
COMMENT ON COLUMN iot_device_message.device_id IS '设备编号，关联 iot_device.id';
COMMENT ON COLUMN iot_device_message.tenant_id IS '租户编号';
COMMENT ON COLUMN iot_device_message.server_id IS '服务编号，该消息由哪个网关服务发送';
COMMENT ON COLUMN iot_device_message.upstream IS '是否上行消息：true 上行，false 下行';
COMMENT ON COLUMN iot_device_message.reply IS '是否回复消息：true 回复，false 请求';
COMMENT ON COLUMN iot_device_message.identifier IS '标识符，事件上报、服务调用时为物模型标识符';
COMMENT ON COLUMN iot_device_message.request_id IS '请求编号，由设备生成，用于关联请求与回复';
COMMENT ON COLUMN iot_device_message.method IS '请求方法，例如 thing.property.post';
COMMENT ON COLUMN iot_device_message.params IS '请求参数，JSON 字符串';
COMMENT ON COLUMN iot_device_message.data IS '响应结果，JSON 字符串';
COMMENT ON COLUMN iot_device_message.code IS '响应错误码';
COMMENT ON COLUMN iot_device_message.msg IS '响应提示';
COMMENT ON COLUMN iot_device_message.ts IS '存储时间（毫秒精度），时序分区列';
COMMENT ON COLUMN iot_device_message.report_time IS '上报时间（毫秒精度）';

-- 按设备分页查询：WHERE device_id = ? ORDER BY ts DESC
CREATE INDEX IF NOT EXISTS idx_iot_device_message_device_ts
    ON iot_device_message (device_id, ts DESC);
-- 按请求编号查询回复：WHERE device_id = ? AND reply = ? AND request_id IN (...)
CREATE INDEX IF NOT EXISTS idx_iot_device_message_device_request
    ON iot_device_message (device_id, request_id);
-- 按租户统计：WHERE tenant_id = ? AND ts >= ?
CREATE INDEX IF NOT EXISTS idx_iot_device_message_tenant_ts
    ON iot_device_message (tenant_id, ts DESC);
-- 全量统计与时序分区裁剪：WHERE ts >= ?
CREATE INDEX IF NOT EXISTS idx_iot_device_message_ts
    ON iot_device_message (ts DESC);

-- -----------------------------------------------------------------------------
-- 2. 设备属性历史表：窄表，一行一个属性值；物模型变化无需改表结构
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS iot_device_property (
    device_id   bigint         NOT NULL,
    product_id  bigint         NOT NULL,
    tenant_id   bigint         NOT NULL DEFAULT 0,
    identifier  text           NOT NULL,
    ts          timestamptz(3) NOT NULL,
    report_time timestamptz(3) NULL,
    value       text           NULL,
    -- 同一设备、同一属性、同一毫秒只保留一条（后写覆盖先写），与 TDengine 同时间戳覆盖一致；
    -- 同时满足“转时序表时主键必须包含时间列”
    CONSTRAINT pk_iot_device_property PRIMARY KEY (device_id, identifier, ts)
);

COMMENT ON TABLE iot_device_property IS 'IoT 设备属性历史（时序数据，一行一个属性值）';
COMMENT ON COLUMN iot_device_property.device_id IS '设备编号，关联 iot_device.id';
COMMENT ON COLUMN iot_device_property.product_id IS '产品编号，关联 iot_product.id';
COMMENT ON COLUMN iot_device_property.tenant_id IS '租户编号';
COMMENT ON COLUMN iot_device_property.identifier IS '属性标识符，取物模型 identifier 原值';
COMMENT ON COLUMN iot_device_property.ts IS '存储时间（毫秒精度），时序分区列';
COMMENT ON COLUMN iot_device_property.report_time IS '上报时间（毫秒精度）';
COMMENT ON COLUMN iot_device_property.value IS '属性值，JSON 序列化后存储以保留数值、布尔、字符串等类型';

-- 历史查询：WHERE device_id = ? AND identifier = ? AND ts BETWEEN ? AND ? ORDER BY ts DESC
-- 由主键 (device_id, identifier, ts) 覆盖；另建设备+时间索引，供按设备查看全部属性
CREATE INDEX IF NOT EXISTS idx_iot_device_property_device_ts
    ON iot_device_property (device_id, ts DESC);

-- -----------------------------------------------------------------------------
-- 3. TimescaleDB：插件可用时把两张表转为时序表；不可用时保持普通表
-- -----------------------------------------------------------------------------
DO $$
BEGIN
    IF coalesce(current_setting('mlr.iot_timescaledb', true), '') = 'off' THEN
        RAISE NOTICE '[iot] 已设置 mlr.iot_timescaledb = off，时序表保持普通表';
        RETURN;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_available_extensions WHERE name = 'timescaledb') THEN
        RAISE NOTICE '[iot] 数据库未提供 TimescaleDB 插件，时序表保持普通表';
        RETURN;
    END IF;
    BEGIN
        CREATE EXTENSION IF NOT EXISTS timescaledb;
        PERFORM create_hypertable('iot_device_message', 'ts',
                                  chunk_time_interval => INTERVAL '1 day',
                                  create_default_indexes => false,
                                  if_not_exists => true,
                                  migrate_data => true);
        PERFORM create_hypertable('iot_device_property', 'ts',
                                  chunk_time_interval => INTERVAL '1 day',
                                  create_default_indexes => false,
                                  if_not_exists => true,
                                  migrate_data => true);
        RAISE NOTICE '[iot] iot_device_message、iot_device_property 已是 TimescaleDB 时序表';
    EXCEPTION WHEN OTHERS THEN
        -- 常见原因：插件未加入 shared_preload_libraries、当前账号无权安装插件
        RAISE NOTICE '[iot] TimescaleDB 启用失败（%），时序表保持普通表', SQLERRM;
    END;
END
$$;

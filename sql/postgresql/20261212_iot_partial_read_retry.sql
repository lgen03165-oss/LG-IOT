-- 接入网关的显式开关，已有配置和已发布快照均保持原有只读行为。
ALTER TABLE iot_access_gateway ADD COLUMN IF NOT EXISTS partial_read_retry boolean NOT NULL DEFAULT false;
COMMENT ON COLUMN iot_access_gateway.partial_read_retry IS '同站只读半帧允许在原截止时间内补读一次，默认关闭';

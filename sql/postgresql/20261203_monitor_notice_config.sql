-- 同一租户中三类对象独立编号。关闭全部通知即删除配置，存量设备默认未启用。
CREATE TABLE IF NOT EXISTS iot_monitor_notice_config (
    tenant_id bigint NOT NULL,
    target_type varchar(20) NOT NULL CHECK (target_type IN ('DEVICE','VIDEO_DEVICE','VIDEO_CHANNEL')),
    target_id bigint NOT NULL,
    recipient_ids bigint[] NOT NULL CHECK (cardinality(recipient_ids) > 0),
    online_channels text[] NOT NULL DEFAULT '{}',
    offline_channels text[] NOT NULL DEFAULT '{}',
    data_channels text[] NOT NULL DEFAULT '{}',
    property_keys text[] NOT NULL DEFAULT '{}',
    PRIMARY KEY (tenant_id, target_type, target_id),
    CHECK (cardinality(online_channels) + cardinality(offline_channels) + cardinality(data_channels) > 0),
    CHECK (cardinality(data_channels) = 0 OR (target_type = 'DEVICE' AND cardinality(property_keys) > 0))
);
COMMENT ON TABLE iot_monitor_notice_config IS '用户按设备设置的平台监管通知，仅保存启用配置';

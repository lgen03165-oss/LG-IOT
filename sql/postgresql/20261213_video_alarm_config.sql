-- 平台与租户共用一组配置。未配置时沿用部署默认值，不回填或改动已有告警。
CREATE TABLE IF NOT EXISTS iot_video_alarm_config (
    scope_id bigint PRIMARY KEY CHECK (scope_id >= 0),
    enabled boolean NOT NULL,
    snapshot_enabled boolean NOT NULL,
    keep_days integer CHECK (keep_days BETWEEN 0 AND 36500),
    revision bigint NOT NULL DEFAULT 1 CHECK (revision > 0),
    creator varchar(64) NOT NULL,
    updater varchar(64) NOT NULL,
    create_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted smallint NOT NULL DEFAULT 0,
    CHECK (scope_id > 0 OR keep_days IS NOT NULL)
);
COMMENT ON TABLE iot_video_alarm_config IS '视频告警入库、抓图及记录保留策略';
COMMENT ON COLUMN iot_video_alarm_config.scope_id IS '0 为平台，正数为当前租户编号';
COMMENT ON COLUMN iot_video_alarm_config.keep_days IS '空继承平台，0 长期保留，其余为天数';

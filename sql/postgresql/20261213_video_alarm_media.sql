-- 媒体动作按租户显式启用，旧配置升级不会触发额外拉流或录像。
ALTER TABLE iot_video_alarm_config
    ADD COLUMN IF NOT EXISTS pull_on_alarm boolean NOT NULL DEFAULT false,
    ADD COLUMN IF NOT EXISTS alarm_recording boolean NOT NULL DEFAULT false,
    ADD COLUMN IF NOT EXISTS before_seconds integer NOT NULL DEFAULT 10 CHECK (before_seconds BETWEEN 0 AND 300),
    ADD COLUMN IF NOT EXISTS after_seconds integer NOT NULL DEFAULT 10 CHECK (after_seconds BETWEEN 1 AND 300),
    ADD COLUMN IF NOT EXISTS source_priority varchar(16) NOT NULL DEFAULT 'CLOUD_FIRST'
        CHECK (source_priority IN ('CLOUD_FIRST', 'DEVICE_FIRST'));
COMMENT ON COLUMN iot_video_alarm_config.pull_on_alarm IS '无可用画面时允许为抓图拉流';
COMMENT ON COLUMN iot_video_alarm_config.alarm_recording IS '触发后按后置秒数持有云录像';
COMMENT ON COLUMN iot_video_alarm_config.before_seconds IS '事前回放秒数，仅已有录像可提供';
COMMENT ON COLUMN iot_video_alarm_config.after_seconds IS '事后回放秒数及补录时长';
COMMENT ON COLUMN iot_video_alarm_config.source_priority IS '回放来源优先级';

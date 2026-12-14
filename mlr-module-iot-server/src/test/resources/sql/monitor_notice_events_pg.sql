-- 在完成 IoT 初始化与监管通知迁移的临时 PostgreSQL 数据库执行，所有样本随事务回滚。
BEGIN;
INSERT INTO iot_device(id,tenant_id,product_id,device_name,state) VALUES(9881001,991,100,'温控一号',0);
INSERT INTO iot_video_device(id,tenant_id,gb_device_id,name) VALUES(9881001,991,'34020000002000000001','录像机');
INSERT INTO iot_video_channel(id,tenant_id,device_id,source_channel_id,name)
VALUES(9881001,991,9881001,'34020000001320000001','东门');
INSERT INTO iot_monitor_notice_config
    (tenant_id,target_type,target_id,recipient_ids,online_channels,offline_channels,data_channels,property_keys)
VALUES (991,'DEVICE',9881001,'{23}','{APP}','{INBOX,SMS}','{INBOX}','{temperature,power}'),
       (991,'VIDEO_DEVICE',9881001,'{23}','{APP}','{SMS}','{}','{}'),
       (991,'VIDEO_CHANNEL',9881001,'{41}','{INBOX}','{INBOX}','{}','{}'),
       (992,'DEVICE',9881001,'{42}','{APP}','{SMS}','{}','{}');

UPDATE iot_device SET state=1 WHERE id=9881001;
UPDATE iot_device SET state=1 WHERE id=9881001;
UPDATE iot_device SET state=2 WHERE id=9881001;
UPDATE iot_video_device SET online=true WHERE id=9881001;
UPDATE iot_video_channel SET online=true WHERE id=9881001;
UPDATE iot_video_device SET online=false WHERE id=9881001;
UPDATE iot_video_channel SET online=false WHERE device_id=9881001;

-- 一次上报多个字段合并；新的数值表示法、重复消费、迟到消息均不能误报。
SELECT iot_monitor_capture_properties(991,9881001,'a','2026-12-03 10:00','{"temperature":10,"power":false}','{}');
SELECT iot_monitor_capture_properties(991,9881001,'b','2026-12-03 10:01','{"temperature":10.0}','{}');
SELECT iot_monitor_capture_properties(991,9881001,'c','2026-12-03 10:02','{"temperature":12,"power":true}','{}');
SELECT iot_monitor_capture_properties(991,9881001,'a','2026-12-03 10:00','{"temperature":10,"power":false}','{}');
SELECT iot_monitor_capture_properties(991,9881001,'d','2026-12-03 10:01','{"temperature":15}','{}');
DO $$
BEGIN
    IF (SELECT count(*) FROM iot_monitor_notice_event WHERE tenant_id=991 AND target_id=9881001) <> 7
       OR (SELECT count(*) FROM iot_monitor_notice_event WHERE tenant_id=991 AND target_id=9881001
           AND event_type='DATA' AND content LIKE '%temperature%' AND content LIKE '%power%') <> 1
       OR EXISTS(SELECT 1 FROM iot_monitor_notice_event WHERE tenant_id=992 AND target_id=9881001)
       OR (SELECT count(*) FROM iot_monitor_notice_delivery d JOIN iot_monitor_notice_event e ON e.id=d.event_id
           WHERE e.tenant_id=991 AND e.target_id=9881001) <> 8 THEN
       RAISE EXCEPTION '事件、收件渠道或租户隔离结果不符';
    END IF;
END $$;

-- 重新启用时从上次已接受的历史属性接续，配置只在生效期间影响通知。
UPDATE iot_monitor_notice_config SET data_channels='{}' WHERE tenant_id=991 AND target_type='DEVICE' AND target_id=9881001;
INSERT INTO iot_device_property(device_id,product_id,tenant_id,identifier,ts,report_time,value)
VALUES(9881001,100,991,'temperature','2026-12-03 11:00+08','2026-12-03 11:00+08','30');
UPDATE iot_monitor_notice_config SET data_channels='{APP}' WHERE tenant_id=991 AND target_type='DEVICE' AND target_id=9881001;
SELECT iot_monitor_capture_properties(991,9881001,'e','2026-12-03 11:01','{"temperature":32}','{}');
DO $$ BEGIN
    IF NOT EXISTS(SELECT 1 FROM iot_monitor_notice_event WHERE tenant_id=991 AND target_id=9881001
        AND event_type='DATA' AND content LIKE '%30 → 32%') THEN RAISE EXCEPTION '存量属性基准未接续'; END IF;
END $$;
ROLLBACK;

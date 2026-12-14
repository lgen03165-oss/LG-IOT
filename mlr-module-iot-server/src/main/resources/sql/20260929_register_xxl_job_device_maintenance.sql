-- IoT 设备离线检查与已有 OTA 待推送记录的调度登记。
-- 部署前确认 iot-server 执行器已注册、通讯令牌一致，并复核待推送 OTA 记录。
-- 执行本脚本将启用新登记任务；设备真实升级须走对应发布授权，不随门禁修复自动执行。
-- 每分钟检查一次；FIRST + SERIAL_EXECUTION 避免同一任务广播至多个执行器。
-- 仅补缺失项，已有任务的启停、周期、参数与路由配置全部保留。
-- 执行器组重名时报错，不用 LIMIT 1 隐藏配置冲突；迁移由单一执行者串行运行。
-- 回退时仅停用本次新增任务并保留日志，不能删除已有组或已有任务。
USE `xxl_job`;

INSERT INTO `xxl_job_group` (app_name, title, address_type, address_list, update_time)
SELECT 'iot-server', '设备接入与升级', 0, NULL, NOW()
FROM dual
WHERE NOT EXISTS (SELECT 1 FROM `xxl_job_group` WHERE app_name = 'iot-server');

SET @g := (SELECT id FROM `xxl_job_group` WHERE app_name = 'iot-server');

INSERT INTO `xxl_job_info`
  (job_group, job_desc, add_time, update_time, author, alarm_email, schedule_type, schedule_conf,
   misfire_strategy, executor_route_strategy, executor_handler, executor_param, executor_block_strategy,
   executor_timeout, executor_fail_retry_count, glue_type, glue_source, glue_remark, glue_updatetime,
   child_jobid, trigger_status, trigger_last_time, trigger_next_time)
SELECT @g, d.job_desc, NOW(), NOW(), 'hucl1025', '', 'CRON', d.cron,
       'DO_NOTHING', 'FIRST', d.handler, '', 'SERIAL_EXECUTION',
       0, 0, 'BEAN', '', 'BEAN模式', NOW(), '', 1, 0, 0
FROM (
  SELECT '设备离线检查' job_desc, '0 * * * * ?' cron, 'deviceOfflineCheckJob' handler
  UNION ALL
  SELECT '设备升级待办推送', '0 * * * * ?', 'deviceUpgradeJob'
) d
WHERE NOT EXISTS (
  SELECT 1 FROM `xxl_job_info` x WHERE x.job_group = @g AND x.executor_handler = d.handler
);

-- 上线验收需回查执行器地址、两项任务的触发与处理日志，以及设备状态/升级实际结果。
-- 调度返回 200 不能替代真实设备结果；已有任务停用时不得以迁移重复执行来强制启用。

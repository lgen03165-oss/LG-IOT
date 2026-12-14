-- 仅使用同租户有效录像设备已登记的部门，补齐活动通道的空白归属。
-- 已登记通道即使与设备部门不同也保留，且可安全重复执行。
UPDATE iot_video_channel AS channel
SET dept_id = device.dept_id, update_time = CURRENT_TIMESTAMP
FROM iot_video_device AS device
WHERE channel.tenant_id = device.tenant_id
  AND channel.device_id = device.id
  AND channel.deleted = 0
  AND device.deleted = 0
  AND channel.dept_id IS NULL
  AND device.dept_id IS NOT NULL;

package com.mlr.module.iot.service.video.snapshot;

import com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO;
import java.util.LinkedHashMap;
import java.util.Map;

/** 快照事实写入既有扩展字段，接收时间用于排队年龄，设备时间单独保留。 */
public final class VideoAlarmSnapshotMetadata {
    private VideoAlarmSnapshotMetadata() {}

    public static Map<String, Object> pending(VideoAlarmDO alarm, long receivedAt) {
        Map<String, Object> extra = alarm.getExtra() == null ? new LinkedHashMap<>() : new LinkedHashMap<>(alarm.getExtra());
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("status", "PENDING");
        snapshot.put("receivedAt", receivedAt);
        // 此处保留设备原始时间；异常发生时间的数据库兼容迁移另行落实。
        snapshot.put("alarmOccurredAt", extra.get("AlarmTime"));
        extra.put("snapshot", snapshot);
        return extra;
    }

    public static Map<String, Object> snapshot(VideoAlarmDO alarm) {
        Object value = alarm.getExtra() == null ? null : alarm.getExtra().get("snapshot");
        Map<String, Object> result = new LinkedHashMap<>();
        if (value instanceof Map<?, ?> fields) fields.forEach((key, item) -> result.put(String.valueOf(key), item));
        return result;
    }

    public static long receivedAt(VideoAlarmDO alarm) {
        Object value = snapshot(alarm).get("receivedAt");
        return value instanceof Number number ? number.longValue() : 0;
    }

    public static Map<String, Object> result(VideoAlarmDO alarm, String status, String reason, Long capturedAt) {
        Map<String, Object> extra = alarm.getExtra() == null ? new LinkedHashMap<>() : new LinkedHashMap<>(alarm.getExtra());
        Map<String, Object> snapshot = snapshot(alarm);
        snapshot.put("status", status);
        snapshot.put("reason", reason);
        if (capturedAt != null) {
            snapshot.put("capturedAt", capturedAt);
            snapshot.put("delayMs", Math.max(0, capturedAt - receivedAt(alarm)));
        }
        extra.put("snapshot", snapshot);
        return extra;
    }
}

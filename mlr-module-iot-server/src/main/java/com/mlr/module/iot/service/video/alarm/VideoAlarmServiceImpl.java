package com.mlr.module.iot.service.video.alarm;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception0;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmPlaybackRespVO;
import com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmPageReqVO;
import com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.dal.mysql.video.alarm.VideoAlarmMapper;

import jakarta.annotation.Resource;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 视频告警服务。
 *
 * <p>告警来自可信接入侧，写入时租户由调用方的可信上下文决定，不读请求参数；
 * 坐标按国标原值解析；告警时间仍受数据库非空约束兼容，原文保留在 extra。
 */
@Service
@lombok.extern.slf4j.Slf4j
public class VideoAlarmServiceImpl implements VideoAlarmService {

    @Resource private com.mlr.framework.security.core.service.SecurityFrameworkService security;
    @Resource private VideoChannelMapper channelMapper;
    @Resource private VideoAlarmConfigService configs;
    @Resource private VideoAlarmMapper alarmMapper;
    @Resource private com.mlr.module.iot.service.video.snapshot.VideoSnapshotService snapshots;
    @Resource private com.mlr.module.iot.service.video.platform.VideoPlatformRuntimeService platformRuntime;
    @Resource private com.mlr.module.iot.service.video.position.VideoMobilePositionService positions;
    @Resource private com.mlr.module.iot.service.video.runtime.VideoEventPublisher events;
    @Resource private com.mlr.module.iot.dal.mysql.video.record.VideoRecordMapper recordMapper;

    /** 告警抓图专用：单线程、有界队列；告警风暴时跳过多余的抓图，不阻塞告警入库。 */
    private java.util.concurrent.Executor snapshotExecutor =
            new java.util.concurrent.ThreadPoolExecutor(
                    1, 1, 0L, java.util.concurrent.TimeUnit.MILLISECONDS,
                    new java.util.concurrent.LinkedBlockingQueue<>(64),
                    runnable -> {
                        Thread thread = new Thread(runnable, "iot-alarm-snapshot");
                        thread.setDaemon(true);
                        return thread;
                    },
                    new java.util.concurrent.ThreadPoolExecutor.AbortPolicy());

    /** 上级外发独立有界队列，不能占用告警事务或挤占现场图。 */
    private java.util.concurrent.Executor notificationExecutor =
            new java.util.concurrent.ThreadPoolExecutor(1, 1, 0L, java.util.concurrent.TimeUnit.MILLISECONDS,
                    new java.util.concurrent.LinkedBlockingQueue<>(64), runnable -> {
                        Thread thread = new Thread(runnable, "iot-alarm-notify");
                        thread.setDaemon(true);
                        return thread;
                    }, new java.util.concurrent.ThreadPoolExecutor.AbortPolicy());

    private void afterCommit(Runnable action) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override public void afterCommit() { action.run(); }
                    });
        } else action.run();
    }

    private void inTenant(VideoAlarmDO value, Runnable action) {
        if (value.getTenantId() == null) throw new IllegalStateException(ErrorCodeConstants.VIDEO_ALARM_SERVICE_IMPL_IN_TENANT_MESSAGE);
        com.mlr.module.iot.service.video.runtime.VideoRuntimeActor.run(value.getTenantId(), () -> {
            action.run();
            return null;
        });
    }

    private void captureAfterCommit(VideoAlarmDO value, boolean capture, boolean pull, int seconds) {
        afterCommit(() -> {
            try {
                snapshotExecutor.execute(() -> {
                    try {
                        inTenant(value, () -> {
                            if (pull || seconds > 0) snapshots.captureAlarmMedia(value, capture, pull, seconds);
                            else snapshots.captureAlarm(value);
                        });
                    }
                    catch (RuntimeException ex) { log.warn("[captureAlarm][告警{}抓图失败，告警已保留]", value.getId()); }
                });
            } catch (java.util.concurrent.RejectedExecutionException ex) {
                try {
                    if (capture) inTenant(value, () -> snapshots.rejectAlarmCapture(value));
                } catch (RuntimeException failed) {
                    log.warn("[captureAlarm][告警{}拒绝结果暂未写入，待限时对账]", value.getId());
                }
                log.warn("[captureAlarm][告警{}现场图任务被拒绝，告警已保留]", value.getId());
            }
        });
    }

    private void notifyAfterCommit(VideoAlarmDO value, Map<String, String> fields) {
        Map<String, String> notification = new LinkedHashMap<>(fields);
        notification.put("alarmId", String.valueOf(value.getId()));
        afterCommit(() -> {
            try {
                notificationExecutor.execute(() -> inTenant(value, () -> {
                    try { platformRuntime.notifyAlarm(value.getChannelId(), fields); }
                    catch (RuntimeException ex) { log.warn("[notifyAlarm][告警{}提交上级通知失败，本地记录已保留]", value.getId()); }
                    events.alarm(value.getTenantId(), value.getDeviceId(), value.getChannelId(), notification);
                }));
            } catch (java.util.concurrent.RejectedExecutionException ex) {
                log.warn("[notifyAlarm][告警{}通知队列已满或服务正在退出，未提交通知]", value.getId());
            }
        });
    }

    @jakarta.annotation.PreDestroy
    public void shutdownExecutors() {
        if (snapshotExecutor instanceof java.util.concurrent.ExecutorService executor) executor.shutdownNow();
        if (notificationExecutor instanceof java.util.concurrent.ExecutorService executor) executor.shutdownNow();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long recordDeviceAlarm(
            Long deviceId, Long channelId, String sourceChannelCode, Map<String, String> payload) {
        // 关闭任一层都只确认设备信令，不生成记录、通知或抓图任务。
        var policy = configs.currentPolicy();
        if (!policy.getPlatform().getEnabled() || !policy.getTenant().getEnabled()) return null;
        boolean capture = policy.getPlatform().getSnapshotEnabled() && policy.getTenant().getSnapshotEnabled();
        Map<String, String> fields = payload == null ? Map.of() : payload;
        VideoAlarmDO value = new VideoAlarmDO();
        value.setTenantId(com.mlr.framework.tenant.core.context.TenantContextHolder.getRequiredTenantId());
        // 归属只能来自当前租户的通道档案，不信任报文中的部门或关联编号。
        var channel = channelId == null ? null : channelMapper.selectById(channelId);
        if (channel == null || !value.getTenantId().equals(channel.getTenantId())
                || !java.util.Objects.equals(deviceId, channel.getDeviceId())
                || !java.util.Objects.equals(sourceChannelCode, channel.getSourceChannelId())) {
            throw exception(CHANNEL_NOT_EXISTS);
        }
        value.setDeptId(channel.getDeptId());
        value.setDeviceId(deviceId);
        value.setChannelId(channelId);
        value.setSourceDeviceCode(text(fields.get("DeviceID"), 20));
        value.setSourceChannelCode(text(sourceChannelCode, 20));
        value.setAlarmPriority(integer(fields.get("AlarmPriority"), 1, 4));
        value.setAlarmMethod(integer(fields.get("AlarmMethod"), 1, 7));
        value.setAlarmType(text(fields.get("AlarmType"), 32));
        value.setAlarmTypeParam(text(fields.get("AlarmTypeParam"), 64));
        value.setAlarmTime(time(fields.get("AlarmTime")));
        // 国标事件外层持有设备行锁，串行复核同一通道、警情时间及序号，重送不重复抓图或通知。
        String sequence = fields.get("SN");
        if (sequence != null && sequence.matches("[0-9]{1,10}") && fields.get("AlarmTime") != null) {
            Long previous = alarmMapper.selectReportedAlarm(value, sequence);
            if (previous != null) {
                return previous;
            }
        }
        value.setAlarmDescription(text(fields.get("AlarmDescription"), 512));
        value.setLongitude(coordinate(fields.get("Longitude"), 180));
        value.setLatitude(coordinate(fields.get("Latitude"), 90));
        value.setSource("DEVICE");
        value.setHandled(false);
        Map<String, Object> extra = new LinkedHashMap<>(fields);
        value.setExtra(extra);
        value.setExtra(com.mlr.module.iot.service.video.snapshot.VideoAlarmSnapshotMetadata.pending(
                value, System.currentTimeMillis()));
        // 关闭时显式写终态，避免维护任务把策略跳过误判为超时。
        if (!capture) {
            value.setExtra(com.mlr.module.iot.service.video.snapshot.VideoAlarmSnapshotMetadata.result(
                    value, "DISABLED", "告警配置已关闭现场抓图", null));
        }
        alarmMapper.insert(value);
        // 媒体动作只取受信配置，提交后异步执行。关闭抓图不影响独立的告警补录。
        var tenant = policy.getTenant();
        int seconds = Boolean.TRUE.equals(tenant.getAlarmRecording()) ? tenant.getAfterSeconds() : 0;
        if (capture || seconds > 0) {
            captureAfterCommit(value, capture, capture && Boolean.TRUE.equals(tenant.getPullOnAlarm()), seconds);
        }
        notifyAfterCommit(value, fields);
        // GPS 类报警自带经纬度，同时落一条位置：车载设备的轨迹常常只有这一个来源。
        if (value.getLongitude() != null
                && value.getLatitude() != null
                && Integer.valueOf(4).equals(value.getAlarmMethod())) {
            try {
                positions.recordDevicePosition(deviceId, channelId, sourceChannelCode, fields);
            } catch (RuntimeException ex) {
                log.warn("[recordDeviceAlarm][告警{}转位置失败，告警已保留]", value.getId());
            }
        }
        return value.getId();
    }

    @Override
    public PageResult<VideoAlarmDO> page(VideoAlarmPageReqVO req) {
        // 指定不可见通道与通道不存在使用相同错误，避免泄露通道信息。
        if (req.getChannelId() != null && channelMapper.selectById(req.getChannelId()) == null) {
            throw exception(CHANNEL_NOT_EXISTS);
        }
        return alarmMapper.selectPage(req);
    }

    @Override
    public VideoAlarmDO get(Long id) {
        VideoAlarmDO value = id == null ? null : alarmMapper.selectById(id);
        if (value == null) throw exception(VIDEO_ALARM_NOT_EXISTS);
        return value;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void handle(Long id, String remark) {
        // 明确列出更新字段，避开 snapshotUrl 的 ALWAYS 更新策略。
        int affected = alarmMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<VideoAlarmDO>()
                .eq(VideoAlarmDO::getId, id)
                .eq(VideoAlarmDO::getHandled, false)
                .set(VideoAlarmDO::getHandled, true)
                .set(VideoAlarmDO::getHandleTime, LocalDateTime.now())
                .set(VideoAlarmDO::getHandler, String.valueOf(SecurityFrameworkUtils.getLoginUserId()))
                .set(VideoAlarmDO::getHandleRemark, text(remark, 512)));
        if (affected == 0) {
            get(id);
            // 记录仍在当前数据范围内时，沿用原接口的 409 业务码表达重复处置。
            throw exception0(HttpStatus.CONFLICT.value(), "视频告警已处置，请刷新后查看处置结果");
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        get(id);
        alarmMapper.deleteById(id);
    }

    @Override
    @com.mlr.framework.datapermission.core.annotation.DataPermission(
            excludeRules = com.mlr.framework.datapermission.core.rule.dept.DeptDataPermissionRule.class)
    public int cleanup(int defaultDays, int limit) {
        // 仅定时入口跨租户执行，SQL 在同一快照内逐行匹配所属租户的配置。
        return com.mlr.module.iot.framework.tenant.IotTenantUtils.executeIgnoreAndUnwrap(
                () -> alarmMapper.deleteExpired(Math.max(0, defaultDays), Math.min(10000, Math.max(1, limit))));
    }

    /** 现有非空列要求缺失或异常时间兼容为接收时间；未知发生时间语义待结构迁移解决。 */
    private LocalDateTime time(String value) {
        String text = value == null ? null : value.trim();
        if (text == null || text.isEmpty()) return LocalDateTime.now();
        try {
            return LocalDateTime.parse(text.replace(' ', 'T'));
        } catch (RuntimeException ex) {
            try {
                return LocalDateTime.ofInstant(Instant.parse(text), ZoneId.systemDefault());
            } catch (RuntimeException inner) {
                return LocalDateTime.now();
            }
        }
    }

    private String text(String value, int max) {
        if (value == null) return null;
        String trimmed = value.trim();
        if (trimmed.isEmpty()) return null;
        return trimmed.length() > max ? trimmed.substring(0, max) : trimmed;
    }

    private Integer integer(String value, int min, int max) {
        String text = text(value, 16);
        if (text == null) return null;
        try {
            int number = Integer.parseInt(text);
            return number < min || number > max ? null : number;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private BigDecimal coordinate(String value, int maximum) {
        String text = text(value, 32);
        if (text == null) return null;
        try {
            BigDecimal number = new BigDecimal(text);
            return number.abs().compareTo(BigDecimal.valueOf(maximum)) > 0 ? null : number;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    @Override
    public VideoAlarmPlaybackRespVO playback(Long id) {
        var alarm = get(id);
        var channel = alarm.getChannelId() == null ? null : channelMapper.selectById(alarm.getChannelId());
        // 历史告警不能在重新绑定后跳到新设备的录像。
        if (channel == null || alarm.getAlarmTime() == null
                || !java.util.Objects.equals(alarm.getTenantId(), channel.getTenantId())
                || !java.util.Objects.equals(alarm.getDeviceId(), channel.getDeviceId())
                || !java.util.Objects.equals(alarm.getSourceChannelCode(), channel.getSourceChannelId())) {
            throw exception(CHANNEL_NOT_EXISTS);
        }
        var policy = configs.currentPolicy().getTenant();
        var result = new VideoAlarmPlaybackRespVO();
        result.setChannelId(channel.getId());
        result.setAlarmTime(alarm.getAlarmTime());
        result.setStartTime(alarm.getAlarmTime().minusSeconds(policy.getBeforeSeconds()));
        result.setEndTime(alarm.getAlarmTime().plusSeconds(policy.getAfterSeconds()));
        result.setSourcePriority(policy.getSourcePriority());
        result.setRecords(java.util.List.of());
        if (security.hasPermission("iot:video-record:query")) {
            result.setRecords(recordMapper.selectForExactWindow(channel.getId(), result.getStartTime(),
                    result.getEndTime(), 601).stream()
                    .map(row -> new com.mlr.module.iot.controller.admin.video.record.vo.VideoTimelineClipRespVO(
                            row.getId(), row.getStartTime(), row.getEndTime())).toList());
        }
        return result;
    }
}

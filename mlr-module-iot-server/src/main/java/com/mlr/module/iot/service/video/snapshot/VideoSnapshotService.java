package com.mlr.module.iot.service.video.snapshot;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;

import com.mlr.framework.datapermission.core.annotation.DataPermission;
import com.mlr.framework.datapermission.core.rule.dept.DeptDataPermissionRule;
import com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.dal.mysql.video.alarm.VideoAlarmMapper;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;
import com.mlr.module.iot.service.video.runtime.VideoOperation;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeService;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeStore;
import com.mlr.module.iot.service.video.runtime.VideoZlmClient;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 通道截图：封面与报警快照。
 *
 * <p>封面沿正在播放的流截图；告警无实时流时可读取已核验设备的直接抓图接口，
 * 不为抓图启动视频流或申请观看权。未接入直接抓图的通道保留无图原因。
 *
 * <p>图片交给平台文件服务保存，库里只存访问地址；Hub 自己不落盘、不做图片服务。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class VideoSnapshotService {

    /** 截图等待秒数：刚起流时要等一个关键帧。 */
    private static final int WAIT_SECONDS = 5;

    private final VideoRuntimeStore store;
    private final VideoChannelMapper channelMapper;
    private final VideoAlarmMapper alarmMapper;
    private final VideoMediaServerService nodes;
    private final VideoZlmClient media;
    private final VideoSnapshotFiles files;
    private final VideoRuntimeProperties properties;
    @jakarta.annotation.Resource private org.springframework.transaction.PlatformTransactionManager transactionManager;
    @jakarta.annotation.Resource private com.mlr.module.iot.service.video.runtime.VideoEventPublisher events;
    @jakarta.annotation.Resource private com.mlr.module.iot.service.video.camera.VideoCameraClient camera;
    @jakarta.annotation.Resource @org.springframework.context.annotation.Lazy
    private VideoRuntimeService runtime;
    private long pendingCursor;

    private <T> T shortTransaction(java.util.function.Supplier<T> action) {
        var template = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        // 提交后回调中不能复用已提交的事务；这里显式新开仅做状态复核与更新的短事务。
        template.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return template.execute(status -> action.get());
    }

    private boolean pending(VideoAlarmDO current, Long tenantId) {
        return current != null && !Boolean.TRUE.equals(current.getDeleted())
                && Objects.equals(tenantId, current.getTenantId())
                && "PENDING".equals(VideoAlarmSnapshotMetadata.snapshot(current).get("status"));
    }

    private boolean expired(VideoAlarmDO alarm) {
        var metadata = VideoAlarmSnapshotMetadata.snapshot(alarm);
        Object startedAt = metadata.get("startedAt");
        long base = startedAt instanceof Number number ? number.longValue() : VideoAlarmSnapshotMetadata.receivedAt(alarm);
        long seconds = startedAt instanceof Number ? properties.getOperationTimeoutSeconds() : properties.getAlarmSnapshotQueueSeconds();
        return base <= 0 || System.currentTimeMillis() - base > Math.max(1, seconds) * 1000L;
    }

    private String claimCapture(VideoAlarmDO alarm, VideoOperation playing) {
        return shortTransaction(() -> {
            var current = alarmMapper.selectSnapshotForUpdate(alarm.getId(), alarm.getTenantId());
            if (!pending(current, alarm.getTenantId())) return null;
            var metadata = VideoAlarmSnapshotMetadata.snapshot(current);
            if (metadata.get("captureId") != null || expired(current)) return null;
            String captureId = java.util.UUID.randomUUID().toString().replace("-", "");
            metadata.put("captureId", captureId);
            metadata.put("fileName", "video-alarm-" + alarm.getTenantId() + "-" + alarm.getId() + "-" + captureId + ".jpg");
            metadata.put("startedAt", System.currentTimeMillis());
            metadata.put("captureSource", playing == null ? "DEVICE" : "LIVE_STREAM");
            if (playing != null) {
                metadata.put("streamGeneration", playing.getId());
                metadata.put("mediaServerId", playing.getMediaServerId());
            }
            var extra = new java.util.LinkedHashMap<String, Object>(current.getExtra());
            extra.put("snapshot", metadata);
            var update = new VideoAlarmDO();
            update.setId(current.getId());
            update.setExtra(extra);
            return alarmMapper.updateById(update) == 1 ? captureId : null;
        });
    }

    /**
     * 给通道截一张封面。
     *
     * @return 封面访问地址
     */
    public String captureChannel(Long channelId) {
        VideoChannelDO channel = channelMapper.selectById(channelId);
        if (channel == null || Boolean.TRUE.equals(channel.getDeleted()))
            throw exception(CHANNEL_NOT_EXISTS);
        CapturedImage image = capture(channel);
        if (image == null || image.url() == null || image.url().isBlank()) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        // 上传在锁外；最终发布与停止会话、更新注册绑定共用锁，锁顺序与设备事件一致。
        java.util.function.Supplier<String> publish = () -> store.locked(image.source().id(), () -> {
            if (!validSource(image.source())) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
            Long user = com.mlr.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId();
            if (channelMapper.updateSnapshot(channelId, channel.getTenantId(), image.url(), LocalDateTime.now(),
                    String.valueOf(user == null ? 0 : user)) != 1) throw exception(CHANNEL_NOT_EXISTS);
            return image.url();
        });
        return image.source().registrationId() == null ? publish.get()
                : store.locked("device:" + image.source().deviceId(), publish);
    }

    /**
     * 给报警补一张现场快照。
     *
     * <p>无实时流时仅对已核验的设备直接抓图；失败仍保留告警，不补抓历史事发图。
     */
    // 异步抓图没有操作员部门，仅凭已入库的租户、告警与通道关联执行；手工抓图仍校验用户范围。
    @DataPermission(excludeRules = DeptDataPermissionRule.class)
    public void captureAlarm(VideoAlarmDO alarm) {
        if (alarm == null || alarm.getId() == null || alarm.getTenantId() == null) return;
        String captureId = null;
        try {
            VideoAlarmDO current = alarmMapper.selectById(alarm.getId());
            if (current == null || Boolean.TRUE.equals(current.getDeleted())
                    || !Objects.equals(alarm.getTenantId(), current.getTenantId())
                    || !"PENDING".equals(VideoAlarmSnapshotMetadata.snapshot(current).get("status"))) return;
            long receivedAt = VideoAlarmSnapshotMetadata.receivedAt(current);
            if (receivedAt <= 0) {
                finishAlarm(current, com.mlr.module.iot.constants.ErrorCodeConstants.FAILED, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_SNAPSHOT_SERVICE_CAPTURE_ALARM_MESSAGE_2, null, null);
                return;
            }
            if (System.currentTimeMillis() - receivedAt > Math.max(1, properties.getAlarmSnapshotQueueSeconds()) * 1000L) {
                finishAlarm(current, com.mlr.module.iot.constants.ErrorCodeConstants.EXPIRED, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_SNAPSHOT_SERVICE_CAPTURE_ALARM_MESSAGE_3, null, null);
                return;
            }
            VideoChannelDO channel = current.getChannelId() == null ? null : channelMapper.selectById(current.getChannelId());
            if (channel == null || Boolean.TRUE.equals(channel.getDeleted())
                    || !Objects.equals(current.getTenantId(), channel.getTenantId())
                    || !Objects.equals(current.getDeviceId(), channel.getDeviceId())
                    || !Objects.equals(current.getSourceChannelCode(), channel.getSourceChannelId())) {
                finishAlarm(current, com.mlr.module.iot.constants.ErrorCodeConstants.NO_LIVE_STREAM, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_SNAPSHOT_SERVICE_CAPTURE_ALARM_MESSAGE_4, null, null);
                return;
            }
            VideoOperation playing = playing(channel.getId(), channel.getTenantId());
            var connection = deviceSnapshotConnection(channel);
            if (playing == null && connection == null) {
                finishAlarm(current, com.mlr.module.iot.constants.ErrorCodeConstants.NO_LIVE_STREAM, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_SNAPSHOT_SERVICE_CAPTURE_ALARM_MESSAGE_4, null, null);
                return;
            }
            captureId = claimCapture(current, playing);
            if (captureId == null) return;
            SnapshotSource source = playing == null ? null : new SnapshotSource(playing);
            byte[] image;
            if (playing == null) {
                image = camera.snapshot(connection);
            } else {
                VideoMediaServerDO node = nodes.getMediaServer(playing.getMediaServerId());
                String token = playing.getSourceApp() == null ? VideoRuntimeService.snapshotPlayToken(playing, properties) : null;
                image = media.snapshot(node, app(playing), playing.getStream(), WAIT_SECONDS, token);
            }
            long capturedAt = System.currentTimeMillis();
            if (image == null || image.length == 0) {
                finishAlarm(current, com.mlr.module.iot.constants.ErrorCodeConstants.FAILED, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_SNAPSHOT_SERVICE_CAPTURE_ALARM_MESSAGE_5, null, null, captureId);
                return;
            }
            if (source == null ? !validDeviceSource(channel, connection) : !validSource(source)) {
                finishAlarm(current, com.mlr.module.iot.constants.ErrorCodeConstants.FAILED, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_SNAPSHOT_SERVICE_CAPTURE_ALARM_MESSAGE_6, null, null, captureId);
                return;
            }
            // 文件调用在事务外；先确认本claim仍有效，再上传已登记原始名称的对象。
            var beforeUpload = alarmMapper.selectById(current.getId());
            if (!pending(beforeUpload, current.getTenantId()) || expired(beforeUpload)
                    || !captureId.equals(VideoAlarmSnapshotMetadata.snapshot(beforeUpload).get("captureId"))) return;
            String fileName = String.valueOf(VideoAlarmSnapshotMetadata.snapshot(beforeUpload).get("fileName"));
            String url = files.createFile(image, fileName);
            if (url == null || url.isBlank()) throw new IllegalStateException(ErrorCodeConstants.VIDEO_SNAPSHOT_SERVICE_CAPTURE_ALARM_MESSAGE);
            finishAlarm(current, com.mlr.module.iot.constants.ErrorCodeConstants.SUCCESS, null, url, capturedAt, captureId);
        } catch (RuntimeException ex) {
            finishAlarm(alarm, com.mlr.module.iot.constants.ErrorCodeConstants.FAILED, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_SNAPSHOT_SERVICE_CAPTURE_ALARM_MESSAGE_7, null, null, captureId);
            log.warn("[captureAlarm][报警{}快照失败，报警记录保留]", alarm.getId());
        }
    }

    /** 仅在租户显式开启时使用，队列积压的历史告警不能触发新的设备取流。 */
    @DataPermission(excludeRules = DeptDataPermissionRule.class)
    public void captureAlarmMedia(VideoAlarmDO alarm, boolean capture, boolean pull, int seconds) {
        String session = null;
        try {
            var current = alarmMapper.selectById(alarm.getId());
            if (current == null || !Objects.equals(current.getTenantId(), alarm.getTenantId())
                    || Boolean.TRUE.equals(current.getDeleted())) return;
            var channel = channelMapper.selectById(current.getChannelId());
            long age = System.currentTimeMillis() - VideoAlarmSnapshotMetadata.receivedAt(current);
            if (channel == null || !Objects.equals(current.getTenantId(), channel.getTenantId())
                    || !Objects.equals(current.getDeviceId(), channel.getDeviceId())
                    || !Objects.equals(current.getSourceChannelCode(), channel.getSourceChannelId())) return;
            boolean needImage = capture && pull && playing(channel.getId(), channel.getTenantId()) == null
                    && deviceSnapshotConnection(channel) == null;
            if ((needImage || seconds > 0) && age >= 0
                    && age <= Math.max(1, properties.getAlarmSnapshotQueueSeconds()) * 1000L) {
                session = runtime.openAlarmStream(channel, seconds);
                // 就绪回调需要拿会话锁，等待期间不持锁、不重复下发取流。
                if (needImage) {
                    long deadline = System.nanoTime() + WAIT_SECONDS * 1_000_000_000L;
                    while (System.nanoTime() < deadline) {
                        var op = store.get(session);
                        if (op == null || op.terminal() || op.getState() == VideoOperation.State.READY) break;
                        Thread.sleep(150);
                    }
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException ex) {
            log.warn("[captureAlarmMedia][告警{}取流失败，继续尝试已有画面]", alarm.getId());
        } finally {
            try {
                if (capture) captureAlarm(alarm);
            } finally {
                if (session != null) runtime.releaseSystemUse(session);
            }
        }
    }

    /** 提交后的队列拒绝也必须独立提交，不复用已经提交的告警事务。 */
    @DataPermission(excludeRules = DeptDataPermissionRule.class)
    public void rejectAlarmCapture(VideoAlarmDO alarm) {
        if (alarm == null || alarm.getId() == null || alarm.getTenantId() == null) return;
        finishAlarm(alarm, com.mlr.module.iot.constants.ErrorCodeConstants.REJECTED, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_SNAPSHOT_SERVICE_REJECT_ALARM_CAPTURE_MESSAGE, null, null);
    }

    /** 无claim的排队任务收口，不得覆盖另一实例已认领的抓图。 */
    private void finishAlarm(VideoAlarmDO alarm, String status, String reason, String url, Long capturedAt) {
        finishAlarm(alarm, status, reason, url, capturedAt, null);
    }

    /** 行锁内只复核与落状态，不执行任何媒体或文件网络调用。 */
    private boolean finishAlarm(VideoAlarmDO alarm, String status, String reason, String url, Long capturedAt, String captureId) {
        VideoAlarmDO updated = shortTransaction(() -> {
            var current = alarmMapper.selectSnapshotForUpdate(alarm.getId(), alarm.getTenantId());
            if (!pending(current, alarm.getTenantId())
                    || !Objects.equals(captureId, VideoAlarmSnapshotMetadata.snapshot(current).get("captureId"))) return null;
            String finalStatus = status;
            String finalReason = reason;
            String finalUrl = url;
            Long finalCapturedAt = capturedAt;
            if ("SUCCESS".equals(status) && expired(current)) {
                finalStatus = "EXPIRED";
                finalReason = "现场图处理超过期限，未发布图片";
                finalUrl = null;
                finalCapturedAt = null;
            }
            var update = new VideoAlarmDO();
            update.setId(current.getId());
            update.setExtra(VideoAlarmSnapshotMetadata.result(current, finalStatus, finalReason, finalCapturedAt));
            update.setSnapshotUrl(finalUrl);
            if (alarmMapper.updateById(update) != 1) return null;
            current.setExtra(update.getExtra());
            current.setSnapshotUrl(finalUrl);
            return current;
        });
        if (updated != null) {
            // 这里只发送最小状态更新，不带地址、令牌或配置，不承诺送达。
            events.alarm(updated.getTenantId(), updated.getDeviceId(), updated.getChannelId(), java.util.Map.of(
                    "alarmId", String.valueOf(updated.getId()), "eventType", "SNAPSHOT_UPDATED",
                    "snapshotStatus", String.valueOf(VideoAlarmSnapshotMetadata.snapshot(updated).get("status"))));
        }
        return updated != null;
    }

    /** 重启遗留和过期任务只收口结果，不重新抓图、上传或发送新增告警。 */
    @DataPermission(excludeRules = DeptDataPermissionRule.class)
    public synchronized int expirePendingAlarms(int limit) {
        long afterId = pendingCursor;
        var candidates = com.mlr.module.iot.framework.tenant.IotTenantUtils.executeIgnoreAndUnwrap(
                () -> alarmMapper.selectSnapshotPendingCandidates(afterId, limit));
        if (candidates.isEmpty()) { pendingCursor = 0; return 0; }
        int expired = 0;
        for (var alarm : candidates) {
            pendingCursor = alarm.getId();
            if (alarm.getTenantId() == null || !pending(alarm, alarm.getTenantId()) || !expired(alarm)) continue;
            boolean completed = com.mlr.module.iot.service.video.runtime.VideoRuntimeActor.run(alarm.getTenantId(), () -> {
                Object captureId = VideoAlarmSnapshotMetadata.snapshot(alarm).get("captureId");
                return finishAlarm(alarm, com.mlr.module.iot.constants.ErrorCodeConstants.EXPIRED, com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_SNAPSHOT_SERVICE_EXPIRE_PENDING_ALARMS_MESSAGE,
                        null, null, captureId == null ? null : String.valueOf(captureId));
            });
            if (completed) expired++;
        }
        if (candidates.size() < Math.max(1, Math.min(128, limit))) pendingCursor = 0;
        return expired;
    }

    /**
     * 对通道当前的流截图。
     *
     * @return 访问地址；通道当前没有在播的流时返回空
     */
    private CapturedImage capture(VideoChannelDO channel) {
        VideoOperation playing = playing(channel.getId(), channel.getTenantId());
        if (playing == null) return null;
        VideoMediaServerDO node = nodes.getMediaServer(playing.getMediaServerId());
        SnapshotSource source = new SnapshotSource(playing);
        // 节点内部拉流使用明确截图用途；来源流的凭据尚未接入，暂不带。
        String token = playing.getSourceApp() == null ? VideoRuntimeService.snapshotPlayToken(playing, properties) : null;
        byte[] image = media.snapshot(node, app(playing), playing.getStream(), WAIT_SECONDS, token);
        if (image == null || image.length == 0 || !validSource(source)) return null;
        return new CapturedImage(files.createFile(image, "video-snapshot-" + channel.getId() + "-"
                + System.currentTimeMillis() + ".jpg"), source);
    }

    private record CapturedImage(String url, SnapshotSource source) {}

    private VideoRuntimeProperties.CameraConnection deviceSnapshotConnection(VideoChannelDO channel) {
        var connection = properties.getCameraConnections().get(channel.getId());
        return properties.isEnabled() && !properties.getDisabledTenants().contains(channel.getTenantId())
                && connection != null && connection.isSnapshotVerified()
                && Objects.equals(channel.getTenantId(), connection.getTenantId()) ? connection : null;
    }

    private boolean validDeviceSource(VideoChannelDO original, VideoRuntimeProperties.CameraConnection connection) {
        var current = channelMapper.selectById(original.getId());
        return current != null && !Boolean.TRUE.equals(current.getDeleted())
                && Objects.equals(current.getTenantId(), original.getTenantId())
                && Objects.equals(current.getDeviceId(), original.getDeviceId())
                && deviceSnapshotConnection(current) == connection;
    }

    private boolean validSource(SnapshotSource source) {
        if (!source.matches(store.get(source.id()))) return false;
        if (source.registrationId() == null) return true;
        var binding = store.binding(source.deviceId());
        return binding != null && binding.expiresAt() > System.currentTimeMillis()
                && Objects.equals(binding.deviceId(), source.deviceId())
                && Objects.equals(binding.tenantId(), source.tenantId())
                && Objects.equals(binding.gatewayId(), source.gatewayId())
                && Objects.equals(binding.registrationId(), source.registrationId());
    }

    /** 抓图前固定来源身份，避免等待期间可变会话被替换后仍发布旧图片。 */
    private record SnapshotSource(String id, Long tenantId, Long deviceId, Long channelId,
                                  Long mediaServerId, String gatewayId, String registrationId,
                                  String stream, String sourceApp) {
        SnapshotSource(VideoOperation operation) {
            this(operation.getId(), operation.getTenantId(), operation.getDeviceId(), operation.getChannelId(),
                    operation.getMediaServerId(), operation.getGatewayId(), operation.getRegistrationId(),
                    operation.getStream(), operation.getSourceApp());
        }

        boolean matches(VideoOperation latest) {
            return latest != null && latest.getState() == VideoOperation.State.READY
                    && latest.getKind() == VideoOperation.Kind.PREVIEW
                    && equals(new SnapshotSource(latest));
        }
    }

    /** 该通道当前就绪的媒体会话；没有就说明没在播。 */
    private VideoOperation playing(Long channelId, Long tenantId) {
        return store.operations().stream()
                .filter(item -> item.getState() == VideoOperation.State.READY)
                .filter(item -> item.getKind() == VideoOperation.Kind.PREVIEW)
                .filter(item -> Objects.equals(item.getChannelId(), channelId))
                .filter(item -> Objects.equals(item.getTenantId(), tenantId))
                .filter(item -> item.getStream() != null && item.getMediaServerId() != null)
                .findFirst()
                .orElse(null);
    }

    /** 国标流固定在 rtp 应用下；来源流各自带应用名。 */
    private String app(VideoOperation operation) {
        return operation.getSourceApp() == null ? "rtp" : operation.getSourceApp();
    }
}

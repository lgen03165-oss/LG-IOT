package com.mlr.module.iot.service.video.runtime;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;

import cn.hutool.crypto.digest.DigestUtil;
import com.mlr.framework.common.util.json.JsonUtils;
import com.mlr.framework.datapermission.core.annotation.DataPermission;
import com.mlr.framework.datapermission.core.rule.dept.DeptDataPermissionRule;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.framework.tenant.IotTenantUtils;
import com.mlr.module.iot.core.video.*;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.dal.mysql.video.device.VideoDeviceMapper;
import com.mlr.module.iot.service.video.alarm.VideoAlarmService;
import com.mlr.module.iot.service.video.position.VideoMobilePositionService;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * 可信网关入口：摘要鉴权、设备准入、租户归属复核及目录幂等入库。
 *
 * <p>设备准入沿用 WVP 口径（2026-09-20 用户裁定）：设备自身密码优先，其次平台公共密码；
 * 两者都未配置时不做摘要校验；未登记设备在配置了公共密码且允许自动建档时按国标编码推导租户建档。
 */
@Service
public class VideoGatewayRuntimeService {

    /** 心跳与注册时刻保留的条数：够看出间隔分布，又不至于在 Redis 里堆太多。 */
    private static final int MOMENT_KEEP = 200;

    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger(VideoGatewayRuntimeService.class);

    /** 国标编码第 11~13 位为设备类型编码：215 业务分组、216 虚拟组织，其余按通道处理。 */
    private static final int TYPE_CODE_BEGIN = 10;
    private static final int TYPE_CODE_END = 13;

    private final VideoRuntimeProperties properties;
    private final VideoRuntimeService runtime;
    private final VideoRuntimeStore store;
    private final VideoDeviceMapper devices;
    private final VideoChannelMapper channels;
    private final VideoAlarmService alarms;
    private final VideoMobilePositionService positions;
    private final com.mlr.module.iot.service.video.broadcast.VideoBroadcastService broadcasts;
    private final VideoEventPublisher events;
    private final VideoOfflineEventService offlineEvents;
    private final TransactionTemplate transactions;

    public VideoGatewayRuntimeService(
            VideoRuntimeProperties properties,
            VideoRuntimeService runtime,
            VideoRuntimeStore store,
            VideoDeviceMapper devices,
            VideoChannelMapper channels,
            VideoAlarmService alarms,
            VideoMobilePositionService positions,
            com.mlr.module.iot.service.video.broadcast.VideoBroadcastService broadcasts,
            VideoEventPublisher events,
            VideoOfflineEventService offlineEvents,
            PlatformTransactionManager manager) {
        this.properties = properties;
        this.runtime = runtime;
        this.store = store;
        this.devices = devices;
        this.channels = channels;
        this.alarms = alarms;
        this.positions = positions;
        this.broadcasts = broadcasts;
        this.events = events;
        this.offlineEvents = offlineEvents;
        transactions = new TransactionTemplate(manager);
    }

    public void authorize(String authorization, String gatewayId) {
        runtime.enabled();
        try {
            if (authorization == null || !authorization.startsWith("Bearer "))
                throw new IllegalArgumentException();
            VideoGatewayTokenUtils.verify(
                    authorization.substring(7), gatewayId, properties.getGatewaySecret());
        } catch (RuntimeException ex) {
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        }
    }

    /** 设备注册鉴权：校验摘要、按需自动建档，并登记本次注册代次与来源地址。 */
    public VideoDeviceCredentials authenticate(String authorization, VideoSipAuthenticate req) {
        authorize(authorization, req.getGatewayId());
        validateRequest(req);
        VideoDeviceDO device = findDevice(req.getGbDeviceId());
        String password =
                device != null && device.getSipPassword() != null && !device.getSipPassword().isBlank()
                        ? device.getSipPassword()
                        : blankToNull(properties.getPublicSipPassword());
        if (device == null) {
            // 未登记设备：必须配置公共密码且允许自动建档，与 WVP 一致。
            if (!properties.isAutoRegisterEnabled() || password == null)
                throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
            verifyDigest(req, password);
            device = autoRegister(req);
        } else if (password != null) {
            verifyDigest(req, password);
        }
        // password 为空表示平台与设备都未设置密码，沿用 WVP 的免密注册，此时不校验摘要。
        VideoDeviceDO registered = device;
        String registrationId = UUID.randomUUID().toString();
        store.locked(
                "device:" + registered.getId(),
                () -> {
                    store.bind(
                            new VideoRuntimeStore.Binding(
                                    registered.getId(),
                                    registered.getTenantId(),
                                    req.getGatewayId(),
                                    System.currentTimeMillis() + 60000,
                                    registrationId,
                                    normalizeTransport(req.getTransport()),
                                    req.getRemoteHost(),
                                    req.getRemotePort()));
                    return null;
                });
        return credentials(registered, registrationId);
    }

    /** 网关重启后恢复：返回该网关仍在有效期内的注册登记。 */
    public List<VideoDeviceCredentials> registrations(String authorization, String gatewayId) {
        authorize(authorization, gatewayId);
        VideoGatewayTokenUtils.validateGatewayId(gatewayId);
        List<VideoDeviceCredentials> result = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (VideoRuntimeStore.Binding binding : store.bindings()) {
            if (!Objects.equals(binding.gatewayId(), gatewayId)
                    || binding.expiresAt() <= now
                    || binding.remoteHost() == null
                    || binding.remotePort() == null
                    || binding.transport() == null) continue;
            VideoDeviceDO device =
                    IotTenantUtils.executeIgnoreAndUnwrap(() -> devices.selectById(binding.deviceId()));
            if (device == null
                    || Boolean.TRUE.equals(device.getDeleted())
                    || !Objects.equals(device.getTenantId(), binding.tenantId())) continue;
            boolean confirmed = binding.registrationId() != null
                    && binding.registrationId().equals(device.getHeartbeatRegistrationId())
                    && device.getHeartbeatSipExpiresAt() != null;
            if (confirmed && device.getHeartbeatSipExpiresAt() <= now) continue;
            result.add(
                    credentials(device, binding.registrationId())
                            .setTransport(binding.transport())
                            .setRemoteHost(binding.remoteHost())
                            .setRemotePort(binding.remotePort())
                            .setExpiresAt(confirmed ? device.getHeartbeatSipExpiresAt() : binding.expiresAt())
                            .setHeartbeatExpiresAt(confirmed ? binding.expiresAt() : null));
        }
        return result;
    }

    /**
     * 接收网关上报。设备事件按认证后的注册绑定确定租户和设备，会话事件按操作绑定复核。
     * 系统审计身份没有部门角色，本入口的数据库读写沿用绑定的数据范围。
     */
    @DataPermission(excludeRules = DeptDataPermissionRule.class)
    public void event(String authorization, VideoGatewayEvent event) {
        authorize(authorization, event.getGatewayId());
        if (event.getType() == null
                || event.getDeviceId() == null
                || event.getTenantId() == null
                || event.getTimestamp() == null
                || Math.abs(System.currentTimeMillis() - event.getTimestamp()) > 60000)
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        // 语音广播是设备反向发起的会话，按广播登记匹配，和点播会话的标识体系不同。
        if (event.getType() == VideoGatewayEvent.Type.SESSION_ENDED && event.getInviteId() != null) {
            VideoRuntimeActor.run(
                    event.getTenantId(),
                    () -> {
                        broadcasts.deviceEnded(event);
                        return null;
                    });
            return;
        }
        // 已结束注册的 BYE 响应仍可收敛旧会话，由不可变操作绑定复核网关、租户与登记代次。
        if (event.getType() == VideoGatewayEvent.Type.SIP_ACCEPTED
                || (event.getType() == VideoGatewayEvent.Type.SIP_FAILED
                    && VideoRuntimeService.subscribeTypeOf(event.getRequestId()) == null)
                || event.getType() == VideoGatewayEvent.Type.SESSION_ENDED) {
            VideoRuntimeActor.run(
                    event.getTenantId(),
                    () -> {
                        runtime.sipResult(event);
                        return null;
                    });
            return;
        }
        store.locked(
                "device:" + event.getDeviceId(),
                () -> {
                    var binding = store.binding(event.getDeviceId());
                    if (binding == null
                            || !Objects.equals(binding.gatewayId(), event.getGatewayId())
                            || !Objects.equals(binding.tenantId(), event.getTenantId())
                            || !Objects.equals(binding.registrationId(), event.getRegistrationId()))
                        throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
                    VideoRuntimeActor.run(
                            binding.tenantId(),
                            () ->
                                    transactions.execute(
                                            status -> {
                                                handle(event, binding);
                                                return null;
                                            }));
                    return null;
                });
    }

    /** 在设备行锁内处理一条上行事件。 */
    private void handle(VideoGatewayEvent event, VideoRuntimeStore.Binding binding) {
        VideoDeviceDO device = devices.selectForUpdate(binding.deviceId());
        if (device == null || !Objects.equals(device.getGbDeviceId(), event.getGbDeviceId()))
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        switch (event.getType()) {
            case REGISTERED, HEARTBEAT -> {
                online(event, binding, device);
                events.online(device.getTenantId(), device.getId(), null, true);
            }
            case UNREGISTERED, OFFLINE -> deactivate(device);
            case HEARTBEAT_TIMEOUT -> expireHeartbeat(device, binding, System.currentTimeMillis());
            case CATALOG, RECORD_INFO, ALARM_LIST -> resultItems(event, device);
            case CATALOG_NOTIFY -> {
                catalogNotify(event, device);
                events.catalog(device.getTenantId(), device.getId(), null, "NOTIFY");
            }
            case DEVICE_INFO -> {
                applyDeviceInfo(event, device);
                completeTask(event);
            }
            case DEVICE_STATUS, CONFIG, CONTROL_RESULT, PRESET_LIST -> completeTask(event);
            case ALARM -> {
                // 只认当前租户的绑定通道。两级入库与抓图策略在告警服务中统一判定。
                VideoChannelDO channel = alarmChannel(device, event);
                if (channel != null) {
                    alarms.recordDeviceAlarm(device.getId(), channel.getId(), channel.getSourceChannelId(),
                            event.getPayload());
                }
            }
            case MOBILE_POSITION -> {
                if (event.getRequestId() == null) positions.recordDevicePosition(device.getId(),
                        channelIdOf(device, event.getChannelGbId()), event.getChannelGbId(), event.getPayload());
                else completePositionQuery(event, device);
            }
            case MEDIA_STATUS -> runtime.mediaStatus(event);
            case DEVICE_INVITE -> broadcasts.deviceInvite(event, device);
            case DEVICE_INVITE_ACK -> broadcasts.deviceAcknowledged(event, device);
            case SUBSCRIBE_RESULT, SIP_FAILED -> applySubscribeResult(event, device);
            default -> runtime.sipResult(event);
        }
    }

    /** 设备主动上报的目录变化：按每条的 Event 决定新增、更新、删除或改在线状态。 */
    private void catalogNotify(VideoGatewayEvent event, VideoDeviceDO device) {
        if (event.getItems() == null) return;
        for (Map<String, String> item : event.getItems()) {
            String code = item.get("DeviceID");
            if (code == null || !code.matches("[0-9]{2,20}")) continue;
            String action = item.get("Event") == null ? "UPDATE" : item.get("Event").trim().toUpperCase(Locale.ROOT);
            switch (action) {
                case "DEL" -> {
                    VideoChannelDO channel = findChannel(device, code);
                    if (channel != null) channels.deleteById(channel.getId());
                }
                case "ON", "OFF", "VLOST", "DEFECT" -> {
                    VideoChannelDO channel = findChannel(device, code);
                    if (channel == null) break;
                    channels.update(
                            null,
                            new LambdaUpdateWrapper<VideoChannelDO>()
                                    .eq(VideoChannelDO::getId, channel.getId())
                                    .set(VideoChannelDO::getOnline, "ON".equals(action))
                                    .set(VideoChannelDO::getLastCatalogTime, LocalDateTime.now())
                                    .set(
                                            VideoChannelDO::getUpdater,
                                            String.valueOf(VideoRuntimeActor.SYSTEM_ACTOR_ID))
                                    .set(VideoChannelDO::getUpdateTime, LocalDateTime.now()));
                }
                default -> upsertChannel(device, item);
            }
        }
    }

    /** 设备信息查询结果回填档案：自定义名称与人工填写的信息不被覆盖。 */
    private void applyDeviceInfo(VideoGatewayEvent event, VideoDeviceDO device) {
        Map<String, String> payload = event.getPayload();
        if (payload == null || payload.isEmpty()) return;
        LambdaUpdateWrapper<VideoDeviceDO> update =
                new LambdaUpdateWrapper<VideoDeviceDO>()
                        .eq(VideoDeviceDO::getId, device.getId())
                        .set(VideoDeviceDO::getUpdater, String.valueOf(VideoRuntimeActor.SYSTEM_ACTOR_ID))
                        .set(VideoDeviceDO::getUpdateTime, LocalDateTime.now());
        boolean changed = false;
        String manufacturer = limited(trim(payload.get("Manufacturer")), 255);
        if (manufacturer != null) {
            update.set(VideoDeviceDO::getManufacturer, manufacturer);
            changed = true;
        }
        String model = limited(trim(payload.get("Model")), 255);
        if (model != null) {
            update.set(VideoDeviceDO::getModel, model);
            changed = true;
        }
        String firmware = limited(trim(payload.get("Firmware")), 255);
        if (firmware != null) {
            update.set(VideoDeviceDO::getFirmware, firmware);
            changed = true;
        }
        String name = limited(trim(payload.get("DeviceName")), 255);
        if (name != null
                && device.getCustomName() == null
                && Objects.equals(device.getName(), device.getGbDeviceId())) {
            update.set(VideoDeviceDO::getName, name);
            changed = true;
        }
        if (changed) devices.update(null, update);
    }

    /** 订阅结果：按请求标识里的订阅类型回填到期时间，供续订任务判断。 */
    private void applySubscribeResult(VideoGatewayEvent event, VideoDeviceDO device) {
        var type = VideoRuntimeService.subscribeTypeOf(event.getRequestId());
        if (type == null) return;
        var pending = store.subscriptionStatus(device.getId(), type.name());
        if (pending == null || !Objects.equals(pending.requestId(), event.getRequestId())) return;
        boolean failed = event.getType() == VideoGatewayEvent.Type.SIP_FAILED;
        store.saveSubscriptionStatus(device.getId(), type.name(),
                new VideoRuntimeStore.SubscriptionStatus(pending.requestId(), pending.enabled(),
                        failed ? "FAILED" : "CONFIRMED", event.getStatusCode(), System.currentTimeMillis()));
        if (failed) return;
        Integer expires = event.getExpires();
        LocalDateTime expireTime =
                expires == null || expires <= 0 ? null : LocalDateTime.now().plusSeconds(expires);
        LambdaUpdateWrapper<VideoDeviceDO> update =
                new LambdaUpdateWrapper<VideoDeviceDO>()
                        .eq(VideoDeviceDO::getId, device.getId())
                        .set(VideoDeviceDO::getUpdater, String.valueOf(VideoRuntimeActor.SYSTEM_ACTOR_ID))
                        .set(VideoDeviceDO::getUpdateTime, LocalDateTime.now());
        switch (type) {
            case SUBSCRIBE_CATALOG -> update.set(
                    VideoDeviceDO::getCatalogSubscribeExpireTime, expireTime);
            case SUBSCRIBE_ALARM -> update.set(
                    VideoDeviceDO::getAlarmSubscribeExpireTime, expireTime);
            case SUBSCRIBE_POSITION -> update.set(
                    VideoDeviceDO::getMobilePositionSubscribeExpireTime, expireTime);
            default -> {
                return;
            }
        }
        devices.update(null, update);
    }

    /** 单对象查询结果落到对应任务上，页面据此展示设备信息、状态或配置。 */
    private void completeTask(VideoGatewayEvent event) {
        if (event.getRequestId() == null) return;
        store.locked(
                event.getRequestId(),
                () -> {
                    var current = store.get(event.getRequestId());
                    if (current == null || current.terminal()) return null;
                    var op =
                            JsonUtils.parseObject(
                                    JsonUtils.toJsonString(current), VideoOperation.class);
                    if (op == null
                            || !Objects.equals(op.getTenantId(), event.getTenantId())
                            || !Objects.equals(op.getDeviceId(), event.getDeviceId())
                            || !Objects.equals(op.getGatewayId(), event.getGatewayId()))
                        throw exception(VIDEO_OPERATION_NOT_EXISTS);
                    op.setPayload(
                            event.getPayload() == null
                                    ? new LinkedHashMap<>()
                                    : new LinkedHashMap<>(event.getPayload()));
                    // 预置位列表等条目型结果一并回填，页面直接展示，不必再查一次。
                    if (event.getItems() != null)
                        for (Map<String, String> item : event.getItems())
                            op.getRecords().add(new LinkedHashMap<>(item));
                    op.setState(VideoOperation.State.SUCCEEDED);
                    store.save(op);
                    return null;
                });
    }

    /** 查询应答须匹配原任务和注册代次，数据库提交后才对页面宣告结果。 */
    private void completePositionQuery(VideoGatewayEvent event, VideoDeviceDO device) {
        store.locked(event.getRequestId(), () -> {
            var current = store.get(event.getRequestId());
            if (current == null || current.terminal() || current.getDeadline() <= System.currentTimeMillis())
                return null;
            if (!positionQueryMatches(current, event)) throw exception(VIDEO_OPERATION_NOT_EXISTS);
            Long channelId = channelIdOf(device, event.getChannelGbId());
            if (!Objects.equals(current.getChannelId(), channelId) || channelId == null
                    || event.getPayload() == null
                    || !Objects.equals(event.getChannelGbId(), event.getPayload().get("DeviceID")))
                throw exception(VIDEO_OPERATION_NOT_EXISTS);
            Long positionId = positions.recordQueryPosition(device.getId(), channelId,
                    event.getChannelGbId(), event.getPayload());
            var payload = new LinkedHashMap<>(event.getPayload());
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    VideoRuntimeActor.run(event.getTenantId(), () -> store.locked(event.getRequestId(), () -> {
                        var live = store.get(event.getRequestId());
                        if (live == null || live.terminal() || !positionQueryMatches(live, event)
                                || live.getDeadline() <= System.currentTimeMillis()) return null;
                        var update = JsonUtils.parseObject(JsonUtils.toJsonString(live), VideoOperation.class);
                        update.setState(positionId == null ? VideoOperation.State.FAILED : VideoOperation.State.SUCCEEDED);
                        update.setPayload(payload);
                        if (positionId == null) update.setMessage("设备位置应答不含有效坐标");
                        store.save(update);
                        return null;
                    }));
                }
            });
            return null;
        });
    }

    private boolean positionQueryMatches(VideoOperation op, VideoGatewayEvent event) {
        return op.getKind() == VideoOperation.Kind.POSITION_QUERY
                && Objects.equals(op.getTenantId(), event.getTenantId())
                && Objects.equals(op.getDeviceId(), event.getDeviceId())
                && Objects.equals(op.getGatewayId(), event.getGatewayId())
                && Objects.equals(op.getRegistrationId(), event.getRegistrationId())
                && Objects.equals(op.getGbChannelId(), event.getChannelGbId());
    }

    /** 单路摄像头可能用父设备编码上报；仅在当前设备唯一可录通道明确时补全，不能猜测多路录像机的来源。 */
    private VideoChannelDO alarmChannel(VideoDeviceDO device, VideoGatewayEvent event) {
        String code = event.getChannelGbId();
        if (code != null && !code.isBlank()) {
            return findChannel(device, code);
        }
        if (event.getPayload() == null || !device.getGbDeviceId().equals(event.getPayload().get("DeviceID"))) {
            return null;
        }
        return channels.selectOnlyVideoChannel(device.getId());
    }

    /** 按上报的通道编码定位本设备下的通道；编码为空或不存在时返回空。 */
    private Long channelIdOf(VideoDeviceDO device, String channelCode) {
        if (channelCode == null || channelCode.isBlank()) return null;
        VideoChannelDO channel = findChannel(device, channelCode);
        return channel == null ? null : channel.getId();
    }

    private VideoChannelDO findChannel(VideoDeviceDO device, String code) {
        return channels.selectOne(
                new LambdaQueryWrapperX<VideoChannelDO>()
                        .eq(VideoChannelDO::getDeviceId, device.getId())
                        .eq(VideoChannelDO::getSourceChannelId, code));
    }

    /** 注册与心跳：续租绑定、刷新在线状态与来源地址。 */
    private void online(
            VideoGatewayEvent event, VideoRuntimeStore.Binding binding, VideoDeviceDO device) {
        if (binding.expiresAt() < System.currentTimeMillis())
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        boolean wasOffline = !Boolean.TRUE.equals(device.getOnline());
        long ttl =
                Math.max(1, device.getHeartbeatInterval())
                        * (long) Math.max(1, device.getHeartbeatCount())
                        * 1000;
        VideoRuntimeStore.Binding renewed = binding.renew(System.currentTimeMillis() + ttl);
        if (event.getRemoteHost() != null && event.getRemotePort() != null)
            renewed =
                    renewed.withSource(
                            normalizeTransport(event.getTransport()),
                            event.getRemoteHost(),
                            event.getRemotePort());
        store.bind(renewed);
        LambdaUpdateWrapper<VideoDeviceDO> update =
                new LambdaUpdateWrapper<VideoDeviceDO>()
                        .eq(VideoDeviceDO::getId, device.getId())
                        .set(VideoDeviceDO::getOnline, true)
                        .set(VideoDeviceDO::getLastKeepaliveTime, LocalDateTime.now())
                        .set(VideoDeviceDO::getHeartbeatRegistrationId, binding.registrationId())
                        .set(VideoDeviceDO::getUpdater, String.valueOf(VideoRuntimeActor.SYSTEM_ACTOR_ID))
                        .set(VideoDeviceDO::getUpdateTime, LocalDateTime.now());
        if (event.getRemoteHost() != null && event.getRemotePort() != null) {
            if (event.getRemotePort() < 1
                    || event.getRemotePort() > 65535
                    || event.getRemoteHost().length() > 64) throw exception(INVALID_ARGUMENT);
            update.set(VideoDeviceDO::getIp, event.getRemoteHost())
                    .set(VideoDeviceDO::getPort, event.getRemotePort());
        }
        if (event.getType() == VideoGatewayEvent.Type.REGISTERED) {
            update.set(VideoDeviceDO::getLastRegisterTime, LocalDateTime.now())
                    .set(VideoDeviceDO::getHeartbeatSipExpiresAt, event.getSipRegistrationExpiresAt());
            String transport = normalizeTransport(event.getTransport());
            if (transport != null && !transport.equals(device.getTransport()))
                update.set(VideoDeviceDO::getTransport, transport);
        }
        devices.update(null, update);
        // 记下这一次的时刻：只有「最后一次心跳时间」看不出设备稳不稳，要看间隔的分布。
        store.recordMoment("keepalive", device.getId(), System.currentTimeMillis(), MOMENT_KEEP);
        if (event.getType() == VideoGatewayEvent.Type.REGISTERED)
            store.recordMoment("register", device.getId(), System.currentTimeMillis(), MOMENT_KEEP);
        if (event.getType() == VideoGatewayEvent.Type.REGISTERED) {
            if (wasOffline || trim(device.getManufacturer()) == null || trim(device.getModel()) == null) {
                scheduleRegisterQuery(device, "DeviceInfo", () -> runtime.deviceInfo(device.getId()));
            }
            if (wasOffline && Boolean.TRUE.equals(device.getSyncChannelOnOnline())) {
                scheduleRegisterQuery(device, "Catalog", () -> runtime.catalog(device.getId()));
            }
        }
    }

    /** 注册提交后独立请求设备信息与目录，确保能读到已提交的档案，查询失败不影响注册。 */
    private void scheduleRegisterQuery(VideoDeviceDO device, String command, Runnable query) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    VideoRuntimeActor.run(device.getTenantId(), () -> {
                        query.run();
                        return null;
                    });
                } catch (RuntimeException ex) {
                    LOGGER.warn("[scheduleRegisterQuery][设备{}注册后未发起{}查询]", device.getId(), command, ex);
                }
            }
        });
    }

    /** 注销与离线：设备下线，并把其通道一并置为离线，避免页面显示可播实则不可播。 */
    private void offline(VideoDeviceDO device) {
        devices.update(
                null,
                new LambdaUpdateWrapper<VideoDeviceDO>()
                        .eq(VideoDeviceDO::getId, device.getId())
                        .set(VideoDeviceDO::getOnline, false)
                        .set(VideoDeviceDO::getLastOfflineTime, LocalDateTime.now())
                        .set(VideoDeviceDO::getHeartbeatRegistrationId, null)
                        .set(VideoDeviceDO::getHeartbeatSipExpiresAt, null)
                        .set(VideoDeviceDO::getCatalogSubscribeExpireTime, null)
                        .set(VideoDeviceDO::getMobilePositionSubscribeExpireTime, null)
                        .set(VideoDeviceDO::getAlarmSubscribeExpireTime, null)
                        .set(VideoDeviceDO::getUpdater, String.valueOf(VideoRuntimeActor.SYSTEM_ACTOR_ID))
                        .set(VideoDeviceDO::getUpdateTime, LocalDateTime.now()));
        channels.update(
                null,
                new LambdaUpdateWrapper<VideoChannelDO>()
                        .eq(VideoChannelDO::getDeviceId, device.getId())
                        .eq(VideoChannelDO::getOnline, true)
                        .set(VideoChannelDO::getOnline, false)
                        .set(VideoChannelDO::getUpdater, String.valueOf(VideoRuntimeActor.SYSTEM_ACTOR_ID))
                        .set(VideoChannelDO::getUpdateTime, LocalDateTime.now()));
        // 离线和事件归档成功提交后才移除会话，事务失败时留给调度再次核验。
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                store.unbind(device.getId());
            }
        });
    }

    private void expireHeartbeat(VideoDeviceDO device, VideoRuntimeStore.Binding binding, long now) {
        if (binding.expiresAt() > now) return;
        // 预登记也有 Redis 绑定。只有已确认心跳续期的当前注册代次具备离线证据。
        if (Boolean.TRUE.equals(device.getOnline()) && binding.registrationId() != null
                && binding.registrationId().equals(device.getHeartbeatRegistrationId())
                && device.getHeartbeatSipExpiresAt() != null && binding.expiresAt() < device.getHeartbeatSipExpiresAt()) {
            offlineEvents.archive(device, binding.registrationId(), Instant.ofEpochMilli(binding.expiresAt()));
        }
        deactivate(device);
    }

    private void deactivate(VideoDeviceDO device) {
        offline(device);
        // 归档失败时已确认的设备状态和播放会话仍保持原样。
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                runtime.releaseByDevice(device.getId());
                events.online(device.getTenantId(), device.getId(), null, false);
            }
        });
    }

    /** 目录与设备录像查询的分片结果汇总；目录分片同时落库通道。 */
    private void resultItems(VideoGatewayEvent event, VideoDeviceDO device) {
        if (event.getRequestId() == null) throw exception(INVALID_ARGUMENT);
        store.locked(
                event.getRequestId(),
                () -> {
                    var original = store.get(event.getRequestId());
                    var op =
                            original == null
                                    ? null
                                    : JsonUtils.parseObject(
                                            JsonUtils.toJsonString(original), VideoOperation.class);
                    if (op == null
                            || !Objects.equals(op.getDeviceId(), device.getId())
                            || !Objects.equals(op.getTenantId(), device.getTenantId())
                            || !Objects.equals(op.getGatewayId(), event.getGatewayId()))
                        throw exception(VIDEO_OPERATION_NOT_EXISTS);
                    boolean catalog = event.getType() == VideoGatewayEvent.Type.CATALOG;
                    boolean alarms = event.getType() == VideoGatewayEvent.Type.ALARM_LIST;
                    if (op.terminal()) return null;
                    // 三类分片结果各有对应的操作类型，事件与操作对不上一律拒绝。
                    VideoOperation.Kind expected =
                            catalog
                                    ? VideoOperation.Kind.CATALOG
                                    : alarms
                                            ? VideoOperation.Kind.ALARM_QUERY
                                            : VideoOperation.Kind.RECORD_QUERY;
                    if (op.getKind() != expected) throw exception(INVALID_ARGUMENT);
                    if (event.getTotal() == null
                            || event.getTotal() < 0
                            || event.getTotal() > 10000
                            || event.getItems() == null
                            || event.getItems().size() > 1000) throw exception(INVALID_ARGUMENT);
                    if (op.getTotal() != null && !Objects.equals(op.getTotal(), event.getTotal()))
                        throw exception(INVALID_ARGUMENT);
                    op.setTotal(event.getTotal());
                    for (var item : event.getItems()) {
                        String code = item.get("DeviceID");
                        if (code == null || !code.matches("[0-9]{2,20}"))
                            throw exception(INVALID_ARGUMENT);
                        if (catalog) upsertChannel(device, item);
                        Map<String, Object> record = new LinkedHashMap<>();
                        record.put("deviceId", code);
                        record.put("name", limited(item.get("Name"), 255));
                        if (alarms) {
                            // 查询回来的是设备里的历史报警，只回给页面，不写入平台告警表：
                            // 平台表记的是订阅与主动通知收到的那一份，两者重复入库会让同一次报警出现两条。
                            record.put("alarmTime", parseTime(item.get("AlarmTime")).toString());
                            record.put("alarmPriority", limited(item.get("AlarmPriority"), 8));
                            record.put("alarmMethod", limited(item.get("AlarmMethod"), 8));
                            record.put("alarmType", limited(item.get("AlarmType"), 32));
                            record.put("description", limited(item.get("AlarmDescription"), 512));
                            record.put("longitude", limited(item.get("Longitude"), 32));
                            record.put("latitude", limited(item.get("Latitude"), 32));
                        } else if (!catalog) {
                            if (!Objects.equals(code, op.getGbChannelId()))
                                throw exception(INVALID_ARGUMENT);
                            record.put("startTime", parseTime(item.get("StartTime")).toString());
                            record.put("endTime", parseTime(item.get("EndTime")).toString());
                            record.put("filePath", limited(item.get("FilePath"), 1024));
                            record.put("type", limited(item.get("Type"), 32));
                        }
                        String key = recordKey(record, expected);
                        if (op.getRecords().stream()
                                .noneMatch(old -> recordKey(old, expected).equals(key)))
                            op.getRecords().add(record);
                        if (op.getRecords().size() > event.getTotal())
                            throw exception(INVALID_ARGUMENT);
                    }
                    boolean completed = op.getRecords().size() >= event.getTotal();
                    if (completed) {
                        op.setState(VideoOperation.State.SUCCEEDED);
                        if (catalog) removeMissingChannels(device, op);
                    }
                    TransactionSynchronizationManager.registerSynchronization(
                            new TransactionSynchronization() {
                                @Override
                                public void afterCommit() {
                                    store.locked(
                                            op.getId(),
                                            () -> {
                                                var latest = store.get(op.getId());
                                                if (latest != null && !latest.terminal())
                                                    store.save(op);
                                                return null;
                                            });
                                }
                            });
                    return null;
                });
    }

    /**
     * 全量目录同步完成后删除设备侧已不存在的通道。
     *
     * <p>只在本次同步真实收到了条目（总数大于 0）时执行，避免设备异常回 0 条时清空整台设备的通道；
     * 删除为逻辑删除，历史录像索引仍可按通道主键追溯。
     */
    private void removeMissingChannels(VideoDeviceDO device, VideoOperation op) {
        if (!properties.isCatalogRemoveMissing()) return;
        if (op.getTotal() == null || op.getTotal() <= 0) return;
        Set<String> reported = new HashSet<>();
        for (Map<String, Object> record : op.getRecords())
            reported.add(String.valueOf(record.get("deviceId")));
        List<VideoChannelDO> existing =
                channels.selectList(
                        new LambdaQueryWrapperX<VideoChannelDO>()
                                .eq(VideoChannelDO::getDeviceId, device.getId()));
        for (VideoChannelDO channel : existing) {
            if (reported.contains(channel.getSourceChannelId())) continue;
            channels.deleteById(channel.getId());
        }
    }

    /** 目录条目落库：新增或更新通道，不覆盖管理员自定义名称与对外共享覆盖值。 */
    private void upsertChannel(VideoDeviceDO device, Map<String, String> item) {
        String code = item.get("DeviceID");
        var channel =
                channels.selectOne(
                        new LambdaQueryWrapperX<VideoChannelDO>()
                                .eq(VideoChannelDO::getDeviceId, device.getId())
                                .eq(VideoChannelDO::getSourceChannelId, code));
        String name = limited(item.get("Name"), 255);
        if (name == null || name.isBlank()) name = code;
        boolean insert = channel == null;
        if (insert) {
            channel =
                    new VideoChannelDO()
                            .setDeviceId(device.getId())
                            .setSourceType("GB28181")
                            .setSourceChannelId(code)
                            .setHasAudio(false)
                            .setEnableBroadcast(false)
                            .setSubCount(0)
                            .setMapLevel(0)
                            .setPtzType(0);
            channel.setTenantId(device.getTenantId());
            // 国标目录来源无后台登录态，新通道继承已经登记的父设备部门。
            channel.setDeptId(device.getDeptId());
        } else if (!Objects.equals(channel.getDeviceId(), device.getId())
                || !Objects.equals(channel.getTenantId(), device.getTenantId())) {
            throw exception(CHANNEL_INVALID_PARENT);
        }
        channel.setName(name)
                .setChannelType(channelType(code, item.get("Parental")))
                .setParental("1".equals(trim(item.get("Parental"))))
                .setOnline(isOnline(item.get("Status")))
                .setLastCatalogTime(LocalDateTime.now());
        if (item.containsKey("Manufacturer"))
            channel.setManufacturer(limited(item.get("Manufacturer"), 255));
        if (item.containsKey("Model")) channel.setModel(limited(item.get("Model"), 255));
        if (item.containsKey("Owner")) channel.setOwner(limited(item.get("Owner"), 255));
        if (item.containsKey("CivilCode")) channel.setCivilCode(limited(item.get("CivilCode"), 32));
        if (item.containsKey("Block")) channel.setBlock(limited(item.get("Block"), 32));
        if (item.containsKey("Address")) channel.setAddress(limited(item.get("Address"), 512));
        if (item.containsKey("ParentID"))
            channel.setParentChannelCode(limited(lastSegment(item.get("ParentID")), 20));
        if (item.containsKey("BusinessGroupID"))
            channel.setBusinessGroupId(limited(item.get("BusinessGroupID"), 20));
        if (item.containsKey("StreamIdentification"))
            channel.setStreamIdentification(limited(item.get("StreamIdentification"), 16));
        if (item.containsKey("Longitude"))
            channel.setLongitude(coordinate(item.get("Longitude"), 180));
        if (item.containsKey("Latitude")) channel.setLatitude(coordinate(item.get("Latitude"), 90));
        if (item.containsKey("SubCount")) channel.setSubCount(integer(item.get("SubCount"), 0, 100000));
        if (item.containsKey("MapLevel")) channel.setMapLevel(integer(item.get("MapLevel"), 0, 100));
        if (item.containsKey("PTZType")) {
            Integer ptz = integer(item.get("PTZType"), 0, 255);
            if (ptz != null) channel.setPtzType(ptz);
        }
        Map<String, Object> metadata = new LinkedHashMap<>();
        if (channel.getSourceMetadata() != null) metadata.putAll(channel.getSourceMetadata());
        if (item.size() > 128) throw exception(INVALID_ARGUMENT);
        item.forEach(
                (key, value) -> {
                    if (key == null || key.length() > 128) throw exception(INVALID_ARGUMENT);
                    String normalized = key.toLowerCase(Locale.ROOT);
                    if (!normalized.matches(
                            ".*(password|secret|token|authorization|digest|nonce).*"))
                        metadata.put(key, limited(value, 4096));
                });
        channel.setSourceMetadata(metadata);
        if (insert) channels.insert(channel);
        else channels.updateById(channel);
    }

    /** 设备离线等运行态判定使用：Status 为 ON/OK/ONLINE 视为在线。 */
    private boolean isOnline(String status) {
        String value = trim(status);
        return value != null
                && (value.equalsIgnoreCase("ON")
                        || value.equalsIgnoreCase("OK")
                        || value.equalsIgnoreCase("ONLINE"));
    }

    /** 目录节点类型：短编码为行政区划，215 业务分组，216 虚拟组织，其余为通道。 */
    private String channelType(String code, String parental) {
        if (code.length() < 20) return "CIVIL_CODE";
        String type = code.substring(TYPE_CODE_BEGIN, TYPE_CODE_END);
        if ("215".equals(type)) return "BUSINESS_GROUP";
        if ("216".equals(type)) return "VIRTUAL_GROUP";
        return "CHANNEL";
    }

    /** 未登记设备自动建档；租户由国标编码推导，失败落默认租户。 */
    private VideoDeviceDO autoRegister(VideoSipAuthenticate req) {
        Long tenantId = resolveTenant(req.getGbDeviceId());
        VideoDeviceDO created =
                VideoRuntimeActor.run(
                        tenantId,
                        () -> {
                            VideoDeviceDO value = new VideoDeviceDO();
                            value.setTenantId(tenantId);
                            value.setGbDeviceId(req.getGbDeviceId());
                            value.setName(req.getGbDeviceId());
                            value.setTransport(normalizeTransport(req.getTransport()));
                            value.setStreamMode("UDP");
                            value.setCharset("GB2312");
                            value.setExpires(
                                    req.getExpires() == null || req.getExpires() <= 0
                                            ? 3600
                                            : Math.min(req.getExpires(), 86400));
                            value.setSsrcCheck(false);
                            value.setHeartbeatInterval(60);
                            value.setHeartbeatCount(3);
                            value.setCatalogSubscribeInterval(0);
                            value.setAlarmSubscribeInterval(0);
                            value.setMobilePositionSubscribeInterval(0);
                            value.setMobilePositionInterval(5);
                            value.setPositionCapability(false);
                            value.setAsMessageChannel(false);
                            value.setBroadcastPushAfterAck(false);
                            value.setSyncChannelOnOnline(true);
                            value.setRegisteredSource("AUTO");
                            value.setOnline(false);
                            value.setIp(req.getRemoteHost());
                            value.setPort(req.getRemotePort());
                            value.setLocalIp(req.getLocalHost());
                            try {
                                devices.insert(value);
                            } catch (DuplicateKeyException ex) {
                                return null;
                            }
                            return value;
                        });
        if (created != null) return created;
        VideoDeviceDO existing = findDevice(req.getGbDeviceId());
        if (existing == null) throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        return existing;
    }

    /** 国标编码第 14~17 位为租户位，与 WVP GbDeviceIdUtils 口径一致。 */
    private Long resolveTenant(String gbDeviceId) {
        Long fallback = Objects.requireNonNullElse(properties.getDefaultTenantId(), 1L);
        if (!properties.isTenantFromGbCode() || gbDeviceId == null || gbDeviceId.length() < 17)
            return fallback;
        try {
            long value = Long.parseLong(gbDeviceId.substring(13, 17));
            return value <= 0 ? fallback : value;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private VideoDeviceDO findDevice(String gbDeviceId) {
        return IotTenantUtils.executeIgnoreAndUnwrap(
                () ->
                        devices.selectOne(
                                new LambdaQueryWrapperX<VideoDeviceDO>()
                                        .eq(VideoDeviceDO::getGbDeviceId, gbDeviceId)));
    }

    private VideoDeviceCredentials credentials(VideoDeviceDO device, String registrationId) {
        return new VideoDeviceCredentials()
                .setRegistrationId(registrationId)
                .setTenantId(device.getTenantId())
                .setDeviceId(device.getId())
                .setGbDeviceId(device.getGbDeviceId())
                .setCharset(device.getCharset())
                .setExpires(device.getExpires())
                .setHeartbeatInterval(device.getHeartbeatInterval())
                .setHeartbeatCount(device.getHeartbeatCount());
    }

    private void validateRequest(VideoSipAuthenticate req) {
        if (req.getGbDeviceId() == null
                || !req.getGbDeviceId().matches("[0-9]{20}")
                || !Objects.equals(req.getUsername(), req.getGbDeviceId())
                || !Objects.equals(properties.getRealm(), req.getRealm())
                || !"REGISTER".equals(req.getMethod())
                || (req.getAlgorithm() != null && !"MD5".equalsIgnoreCase(req.getAlgorithm()))
                || req.getNonce() == null
                || req.getNonce().length() > 256
                || req.getUri() == null
                || req.getUri().length() > 1024
                || req.getResponse() == null
                || !req.getResponse().matches("[0-9a-fA-F]{32}"))
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
    }

    private void verifyDigest(VideoSipAuthenticate req, String password) {
        String a1 = DigestUtil.md5Hex(req.getUsername() + ":" + req.getRealm() + ":" + password);
        String a2 = DigestUtil.md5Hex(req.getMethod() + ":" + req.getUri());
        String input = a1 + ":" + req.getNonce() + ":";
        if (req.getQop() != null && !req.getQop().isBlank()) {
            if (!"auth".equals(req.getQop())
                    || req.getNc() == null
                    || !req.getNc().matches("[0-9a-fA-F]{8}")
                    || req.getCnonce() == null
                    || req.getCnonce().isBlank()
                    || req.getCnonce().length() > 256) throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
            input += req.getNc() + ":" + req.getCnonce() + ":auth:";
        }
        String expected = DigestUtil.md5Hex(input + a2);
        if (!MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.US_ASCII),
                req.getResponse().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII)))
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
    }

    private String normalizeTransport(String transport) {
        return "TCP".equalsIgnoreCase(transport) ? "TCP" : "UDP";
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private String trim(String value) {
        return value == null ? null : value.trim();
    }

    /** 目录里的 ParentID 可能是“业务分组/虚拟组织”的组合值，取最后一段作为父节点编码。 */
    private String lastSegment(String value) {
        String text = trim(value);
        if (text == null || text.isEmpty()) return text;
        int index = text.lastIndexOf('/');
        return index < 0 ? text : text.substring(index + 1);
    }

    /** 设备上报时间：兼容 ISO 与国标常见的空格分隔格式。 */
    private LocalDateTime parseTime(String value) {
        String text = trim(value);
        if (text == null || text.isEmpty()) throw exception(INVALID_ARGUMENT);
        try {
            return LocalDateTime.parse(text.replace(' ', 'T'));
        } catch (RuntimeException ex) {
            try {
                return LocalDateTime.ofInstant(Instant.parse(text), ZoneId.systemDefault());
            } catch (RuntimeException inner) {
                throw exception(INVALID_ARGUMENT);
            }
        }
    }

    private Integer integer(String value, int min, int max) {
        String text = trim(value);
        if (text == null || text.isEmpty()) return null;
        try {
            int number = Integer.parseInt(text);
            if (number < min || number > max) throw exception(INVALID_ARGUMENT);
            return number;
        } catch (NumberFormatException ex) {
            throw exception(INVALID_ARGUMENT);
        }
    }

    private BigDecimal coordinate(String value, int maximum) {
        String text = trim(value);
        if (text == null || text.isEmpty()) return null;
        try {
            var number = new BigDecimal(text);
            if (number.abs().compareTo(BigDecimal.valueOf(maximum)) > 0)
                throw exception(INVALID_ARGUMENT);
            return number;
        } catch (NumberFormatException ex) {
            throw exception(INVALID_ARGUMENT);
        }
    }

    /** 分片条目的去重键：目录按通道编码，录像按通道加时间加文件，报警按通道加时间加类型。 */
    private String recordKey(Map<String, Object> item, VideoOperation.Kind kind) {
        return switch (kind) {
            case CATALOG -> String.valueOf(item.get("deviceId"));
            case ALARM_QUERY -> item.get("deviceId")
                    + "|"
                    + item.get("alarmTime")
                    + "|"
                    + item.get("alarmType")
                    + "|"
                    + item.get("description");
            default -> item.get("deviceId")
                    + "|"
                    + item.get("startTime")
                    + "|"
                    + item.get("endTime")
                    + "|"
                    + item.get("filePath");
        };
    }

    /**
     * 反向校正：库里写着在线、但运行登记里已经没有这台设备的绑定。
     *
     * <p>这种不一致会在 Redis 清空、服务迁移之后出现；只按注册绑定这一个事实来源修正，
     * 不去问设备——设备真在线的话，下一次心跳会把它改回来。
     */
    @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 300_000)
    public void reconcileOnline() {
        if (!properties.isEnabled()) return;
        java.util.Set<Long> bound = new java.util.HashSet<>();
        // 现存的过期会话由超时调度归档，校正只处理 Redis 已缺失会话的状态。
        for (var binding : store.bindings()) bound.add(binding.deviceId());
        java.util.List<VideoDeviceDO> online =
                IotTenantUtils.executeIgnoreAndUnwrap(
                        () -> devices.selectList(
                                new LambdaQueryWrapperX<VideoDeviceDO>()
                                        .eq(VideoDeviceDO::getOnline, true)));
        for (VideoDeviceDO device : online) {
            if (bound.contains(device.getId())) continue;
            store.locked("device:" + device.getId(), () -> {
                if (store.binding(device.getId()) == null) {
                    VideoRuntimeActor.run(device.getTenantId(), () -> transactions.execute(status -> {
                        var current = devices.selectForUpdate(device.getId());
                        if (current != null && Boolean.TRUE.equals(current.getOnline())) {
                            offline(current);
                            LOGGER.info("[reconcileOnline][设备{}无注册绑定，已校正为离线]", device.getGbDeviceId());
                        }
                        return null;
                    }));
                }
                return null;
            });
        }
    }

    /** 绑定到期即置离线，避免 Redis 绑定消失后库里长期停留在线。 */
    @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 5000)
    public void expireRegistrations() {
        if (!properties.isEnabled()) return;
        for (var candidate : store.bindings())
            if (candidate.expiresAt() <= System.currentTimeMillis()) {
                store.locked(
                        "device:" + candidate.deviceId(),
                        () -> {
                            var current = store.binding(candidate.deviceId());
                            if (current != null
                                    && current.expiresAt() <= System.currentTimeMillis()) {
                                VideoRuntimeActor.run(
                                        current.tenantId(),
                                        () -> transactions.execute(status -> {
                                            VideoDeviceDO device =
                                                    devices.selectForUpdate(current.deviceId());
                                            if (device != null) {
                                                expireHeartbeat(device, current, System.currentTimeMillis());
                                            }
                                            return null;
                                        }));
                            }
                            return null;
                        });
            }
    }

    private String limited(String value, int max) {
        if (value != null && value.length() > max) throw exception(INVALID_ARGUMENT);
        return value;
    }
}

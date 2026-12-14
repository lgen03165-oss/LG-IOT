package com.mlr.module.iot.service.video.platform;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;

import cn.hutool.crypto.digest.DigestUtil;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.framework.tenant.IotTenantUtils;
import com.mlr.module.iot.core.messagebus.core.IotMessageBus;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoRuntimeReqVO;
import com.mlr.module.iot.core.video.*;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.dal.dataobject.video.platform.VideoPlatformChannelDO;
import com.mlr.module.iot.dal.dataobject.video.platform.VideoPlatformDO;
import com.mlr.module.iot.dal.mysql.video.platform.VideoPlatformChannelMapper;
import com.mlr.module.iot.dal.mysql.video.platform.VideoPlatformMapper;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;
import com.mlr.module.iot.service.video.runtime.VideoOperation;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeActor;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeService;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeStore;
import com.mlr.module.iot.service.video.runtime.VideoZlmClient;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * 级联运行链路：向上级注册与保活、应答上级查询、把目录变化推给上级。
 *
 * <p>上级平台发来的请求只按本平台登记的级联配置处理：配置里共享了哪些通道，就只应答哪些通道，
 * 上级在报文里自报的编码只用于定位，不构成授权。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class VideoPlatformRuntimeService {

    private final VideoRuntimeProperties properties;
    private final VideoRuntimeStore store;
    private final VideoPlatformMapper platformMapper;
    private final VideoPlatformChannelMapper platformChannelMapper;
    private final VideoPlatformService platforms;
    private final VideoRuntimeService runtime;
    private final com.mlr.module.iot.service.video.source.VideoStreamSourceService sources;
    private final com.mlr.module.iot.service.video.broadcast.VideoBroadcastService broadcasts;
    private final com.mlr.module.iot.service.video.organization.VideoOrganizationService organizations;
    private final VideoZlmClient media;
    private final VideoMediaServerService nodes;
    private final IotMessageBus bus;

    /** 网关标识：级联命令按网关下发，单网关部署时取配置中的默认网关。 */
    private String gatewayId() {
        String value = properties.getPlatformGatewayId();
        if (value == null || value.isBlank()) throw exception(VIDEO_RUNTIME_DISABLED);
        return value;
    }

    /** 向上级平台注册。 */
    public void register(VideoPlatformDO platform) {
        publish(command(platform, VideoPlatformCommand.Type.REGISTER).setExpires(platform.getExpires()));
    }

    /** 向上级平台注销。 */
    public void unregister(VideoPlatformDO platform) {
        publish(command(platform, VideoPlatformCommand.Type.UNREGISTER).setExpires(0));
    }

    /** 向上级平台保活。 */
    public void keepalive(VideoPlatformDO platform) {
        publish(command(platform, VideoPlatformCommand.Type.KEEPALIVE));
    }

    /**
     * 计算向上级注册的摘要。
     *
     * <p>密码在服务端解密后参与计算，计算结果回给网关；网关全程不接触密码。
     */
    public VideoPlatformDigest digest(String authorization, VideoPlatformDigest request) {
        if (request == null || request.getPlatformId() == null || request.getNonce() == null)
            throw exception(INVALID_ARGUMENT);
        VideoPlatformDO platform =
                IotTenantUtils.executeIgnoreAndUnwrap(
                        () -> platformMapper.selectById(request.getPlatformId()));
        if (platform == null || Boolean.TRUE.equals(platform.getDeleted()))
            throw exception(PLATFORM_NOT_EXISTS);
        String username =
                platform.getUsername() == null || platform.getUsername().isBlank()
                        ? platform.getLocalGbId()
                        : platform.getUsername();
        String password = platform.getPassword() == null ? "" : platform.getPassword();
        String a1 = DigestUtil.md5Hex(username + ":" + request.getRealm() + ":" + password);
        String a2 = DigestUtil.md5Hex(request.getMethod() + ":" + request.getUri());
        String input = a1 + ":" + request.getNonce() + ":";
        if (request.getQop() != null && !request.getQop().isBlank())
            input += request.getNc() + ":" + request.getCnonce() + ":" + request.getQop() + ":";
        request.setResponse(DigestUtil.md5Hex(input + a2));
        request.setUsername(username);
        return request;
    }

    /** 处理网关上报的级联事件。 */
    public void event(VideoPlatformEvent event) {
        if (event == null || event.getType() == null || event.getPlatformId() == null)
            throw exception(INVALID_ARGUMENT);
        VideoPlatformDO platform =
                IotTenantUtils.executeIgnoreAndUnwrap(
                        () -> platformMapper.selectById(event.getPlatformId()));
        if (platform == null || Boolean.TRUE.equals(platform.getDeleted()))
            throw exception(PLATFORM_NOT_EXISTS);
        VideoRuntimeActor.run(
                platform.getTenantId(),
                () -> {
                    switch (event.getType()) {
                        case REGISTER_RESULT -> updateRegisterState(platform, event);
                        case KEEPALIVE_RESULT -> updateKeepaliveState(platform, event);
                        case OFFLINE -> markOffline(platform);
                        case QUERY -> answerQuery(platform, event);
                        case SUBSCRIBE -> acceptSubscribe(platform, event);
                        case INVITE -> acceptInvite(platform, event);
                        case BYE, CANCEL -> stopSend(platform, event.getInviteId());
                        case CONTROL -> forwardControl(platform, event);
                        case INFO, ACK -> log.info(
                                "[event][上级平台{}下发{}]", platform.getServerGbId(), event.getType());
                    }
                    return null;
                });
    }

    /** 注册结果：成功置为在线并记录时间，失败置为离线。 */
    private void updateRegisterState(VideoPlatformDO platform, VideoPlatformEvent event) {
        boolean success = event.getStatusCode() != null && event.getStatusCode() < 300;
        LambdaUpdateWrapper<VideoPlatformDO> update =
                new LambdaUpdateWrapper<VideoPlatformDO>()
                        .eq(VideoPlatformDO::getId, platform.getId())
                        .set(VideoPlatformDO::getOnline, success)
                        .set(VideoPlatformDO::getUpdater, String.valueOf(VideoRuntimeActor.SYSTEM_ACTOR_ID))
                        .set(VideoPlatformDO::getUpdateTime, LocalDateTime.now());
        if (success) update.set(VideoPlatformDO::getLastRegisterTime, LocalDateTime.now());
        platformMapper.update(null, update);
    }

    /** 保活结果：成功刷新保活时间；失败不立即判离线，由保活任务按失败次数判定。 */
    private void updateKeepaliveState(VideoPlatformDO platform, VideoPlatformEvent event) {
        if (event.getStatusCode() == null || event.getStatusCode() >= 300) return;
        platformMapper.update(
                null,
                new LambdaUpdateWrapper<VideoPlatformDO>()
                        .eq(VideoPlatformDO::getId, platform.getId())
                        .set(VideoPlatformDO::getLastKeepaliveTime, LocalDateTime.now())
                        .set(VideoPlatformDO::getOnline, true)
                        .set(VideoPlatformDO::getUpdater, String.valueOf(VideoRuntimeActor.SYSTEM_ACTOR_ID))
                        .set(VideoPlatformDO::getUpdateTime, LocalDateTime.now()));
    }

    private void markOffline(VideoPlatformDO platform) {
        platformMapper.update(
                null,
                new LambdaUpdateWrapper<VideoPlatformDO>()
                        .eq(VideoPlatformDO::getId, platform.getId())
                        .set(VideoPlatformDO::getOnline, false)
                        .set(VideoPlatformDO::getUpdater, String.valueOf(VideoRuntimeActor.SYSTEM_ACTOR_ID))
                        .set(VideoPlatformDO::getUpdateTime, LocalDateTime.now()));
    }

    /** 应答上级的查询：目前支持目录查询与设备信息查询，其余按未实现明确回复。 */
    private void answerQuery(VideoPlatformDO platform, VideoPlatformEvent event) {
        String cmdType = event.getCmdType() == null ? "" : event.getCmdType();
        switch (cmdType) {
            case "Catalog" -> sendCatalog(platform, event.getSn());
            case "DeviceInfo" -> sendDeviceInfo(platform, event.getSn());
            case "DeviceStatus" -> sendDeviceStatus(platform, event.getSn());
            default -> log.info("[answerQuery][上级平台{}查询{}暂未应答]", platform.getServerGbId(), cmdType);
        }
    }

    /**
     * 目录应答：按配置的每包条数分包发送。
     *
     * <p>只应答已共享给该上级的通道；通道的对外编码与名称优先取共享关系上的覆盖值，
     * 其次取通道自身的对外覆盖值，最后才是设备上报的原始值。
     */
    public void sendCatalog(VideoPlatformDO platform, String sn) {
        List<VideoChannelDO> channels = platforms.listSharedChannelDetails(platform.getId());
        Map<Long, VideoPlatformChannelDO> overrides = overrides(platform.getId());
        // 共享的分组与区划也要进目录：上级是按目录树展示的，只给通道不给节点，树就是平的。
        List<String> organizations = organizationItems(platform);
        int total = channels.size() + organizations.size();
        int groupSize = platform.getCatalogGroupSize() == null ? 1 : Math.max(1, platform.getCatalogGroupSize());
        String serial = sn == null || sn.isBlank() ? String.valueOf(System.currentTimeMillis() % 1000000) : sn;
        if (total == 0) {
            publish(
                    command(platform, VideoPlatformCommand.Type.MESSAGE)
                            .setBody(catalogBody(platform, serial, 0, List.of(), overrides, List.of())));
            return;
        }
        // 组织节点排在前面：上级先拿到树的骨架，再收通道才挂得上去。
        for (int index = 0; index < organizations.size(); index += groupSize) {
            List<String> page =
                    organizations.subList(index, Math.min(organizations.size(), index + groupSize));
            publish(
                    command(platform, VideoPlatformCommand.Type.MESSAGE)
                            .setBody(catalogBody(platform, serial, total, List.of(), overrides, page)));
        }
        for (int index = 0; index < channels.size(); index += groupSize) {
            List<VideoChannelDO> page =
                    channels.subList(index, Math.min(channels.size(), index + groupSize));
            publish(
                    command(platform, VideoPlatformCommand.Type.MESSAGE)
                            .setBody(catalogBody(platform, serial, total, page, overrides, List.of())));
        }
    }

    /** 共享给该上级的分组与区划，按国标目录条目拼好。 */
    private List<String> organizationItems(VideoPlatformDO platform) {
        List<String> items = new java.util.ArrayList<>();
        for (var relation : platforms.listSharedOrganizations(platform.getId())) {
            var organization = organizations.get(relation.getOrganizationId());
            if (organization == null) continue;
            String parent =
                    organization.getParentId() == null
                            ? platform.getLocalGbId()
                            : parentCode(organization.getParentId(), platform);
            items.add(
                    "<Item><DeviceID>"
                            + escape(organization.getCode())
                            + "</DeviceID><Name>"
                            + escape(organization.getName())
                            + "</Name><Parental>1</Parental><ParentID>"
                            + escape(parent)
                            + "</ParentID><Status>ON</Status></Item>");
        }
        return items;
    }

    /** 上级节点的编码；查不到就挂在本平台下，不留一个指向不存在节点的父编码。 */
    private String parentCode(Long parentId, VideoPlatformDO platform) {
        var parent = organizations.get(parentId);
        return parent == null ? platform.getLocalGbId() : parent.getCode();
    }

    /** 目录变化时主动通知上级：只通知共享给它的通道。 */
    public void notifyCatalogChange(Long channelId, String event) {
        List<VideoPlatformChannelDO> relations =
                platformChannelMapper.selectList(
                        new LambdaQueryWrapperX<VideoPlatformChannelDO>()
                                .eq(VideoPlatformChannelDO::getChannelId, channelId));
        for (VideoPlatformChannelDO relation : relations) {
            VideoPlatformDO platform = platformMapper.selectById(relation.getPlatformId());
            if (platform == null
                    || !Boolean.TRUE.equals(platform.getEnabled())
                    || !Boolean.TRUE.equals(platform.getAutoPushCatalog())) continue;
            List<VideoChannelDO> channels =
                    platforms.listSharedChannelDetails(platform.getId()).stream()
                            .filter(item -> Objects.equals(item.getId(), channelId))
                            .toList();
            if (channels.isEmpty()) continue;
            publish(
                    command(platform, VideoPlatformCommand.Type.MESSAGE)
                            .setBody(
                                    notifyBody(
                                            platform,
                                            channels.get(0),
                                            overrides(platform.getId()),
                                            event)));
        }
    }

    private Map<Long, VideoPlatformChannelDO> overrides(Long platformId) {
        return platformChannelMapper.selectByPlatformId(platformId).stream()
                .collect(
                        java.util.stream.Collectors.toMap(
                                VideoPlatformChannelDO::getChannelId, item -> item, (a, b) -> a));
    }

    /** 设备信息应答：以本平台身份回答，不泄露下级设备的接入参数。 */
    private void sendDeviceInfo(VideoPlatformDO platform, String sn) {
        long channelCount = platformChannelMapper.countByPlatformId(platform.getId());
        String body =
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Response><CmdType>DeviceInfo</CmdType><SN>"
                        + escape(sn)
                        + "</SN><DeviceID>"
                        + escape(platform.getLocalGbId())
                        + "</DeviceID><DeviceName>"
                        + escape(platform.getName())
                        + "</DeviceName><Result>OK</Result><Manufacturer>"
                        + escape(platform.getManufacturer())
                        + "</Manufacturer><Model>"
                        + escape(platform.getModel())
                        + "</Model><Channel>"
                        + channelCount
                        + "</Channel></Response>";
        publish(command(platform, VideoPlatformCommand.Type.MESSAGE).setBody(body));
    }

    /** 设备状态应答：本平台在线即回 ON。 */
    private void sendDeviceStatus(VideoPlatformDO platform, String sn) {
        String body =
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Response><CmdType>DeviceStatus</CmdType><SN>"
                        + escape(sn)
                        + "</SN><DeviceID>"
                        + escape(platform.getLocalGbId())
                        + "</DeviceID><Result>OK</Result><Online>ONLINE</Online><Status>OK</Status></Response>";
        publish(command(platform, VideoPlatformCommand.Type.MESSAGE).setBody(body));
    }

    /**
     * 受理上级点播：先在本地把通道的流拉起来，再把这路流发往上级。
     *
     * <p>只受理已共享给该上级的通道；上级在报文里自报的编码只用于定位，找不到共享关系一律回 404。
     * 实时点播复用本地已有的流，多个上级看同一通道不会让设备多拉几路。
     * 媒体未就绪时先登记待发任务，由级联推流任务在流就绪后再发送并应答，不先给上级一个空的 200。
     */
    private void acceptInvite(VideoPlatformDO platform, VideoPlatformEvent event) {
        if (event.getInviteId() == null) return;
        VideoChannelDO channel = resolveSharedChannel(platform, event.getTargetGbId());
        if (channel == null
                || event.getRtpHost() == null
                || event.getRtpPort() == null
                || event.getSsrc() == null) {
            answer(platform, event.getInviteId(), 404, null);
            log.warn(
                    "[acceptInvite][上级平台{}点播通道{}未共享或地址缺失]",
                    platform.getServerGbId(),
                    event.getTargetGbId());
            return;
        }
        String sessionType = event.getSessionType() == null ? "Play" : event.getSessionType();
        boolean history = "Playback".equalsIgnoreCase(sessionType) || "Download".equalsIgnoreCase(sessionType);
        // 上级要对本平台的设备喊话：先把上级的音频收下来，再转给设备。
        if ("Broadcast".equalsIgnoreCase(sessionType) || "Talk".equalsIgnoreCase(sessionType)) {
            receiveBroadcast(platform, event, channel);
            return;
        }
        if (!"Play".equalsIgnoreCase(sessionType) && !history) {
            answer(platform, event.getInviteId(), 488, null);
            log.warn(
                    "[acceptInvite][上级平台{}请求{}不支持]",
                    platform.getServerGbId(),
                    sessionType);
            return;
        }
        // 回放与下载要按时间段向设备取流，来源流没有历史可放。
        if (history && !"GB28181".equals(channel.getSourceType())) {
            answer(platform, event.getInviteId(), 488, null);
            return;
        }
        VideoOperation operation = new VideoOperation();
        operation.setId(UUID.randomUUID().toString().replace("-", ""));
        operation.setTenantId(platform.getTenantId());
        operation.setKind(VideoOperation.Kind.CASCADE_SEND);
        operation.setState(VideoOperation.State.PENDING);
        operation.setPlatformId(platform.getId());
        operation.setInviteId(event.getInviteId());
        operation.setChannelId(channel.getId());
        operation.setRemoteHost(event.getRtpHost());
        operation.setRemotePort(event.getRtpPort());
        operation.setRemoteSsrc(event.getSsrc());
        operation.setRemoteUdp(
                event.getStreamMode() == null
                        || event.getStreamMode().toUpperCase().startsWith("UDP"));
        operation.setDeadline(
                System.currentTimeMillis() + properties.getOperationTimeoutSeconds() * 1000L);
        operation.setRetainUntil(
                System.currentTimeMillis() + properties.getRetentionSeconds() * 1000L);
        try {
            if (history) {
                // 上级给的是国标时间串，转成平台内部的本地时间参数再向设备取流。
                VideoRuntimeReqVO req = new VideoRuntimeReqVO().setChannelId(channel.getId());
                req.setStartTime(parseGbTime(event.getStartTime()));
                req.setEndTime(parseGbTime(event.getEndTime()));
                operation.setSourceSessionId(
                        "Download".equalsIgnoreCase(sessionType)
                                ? runtime.download(req).getId()
                                : runtime.playback(req).getId());
            } else if ("GB28181".equals(channel.getSourceType())) {
                registerLiveCascade(operation, channel);
                driveSend(operation);
                return;
            }
            else bindSource(operation, channel);
        } catch (RuntimeException ex) {
            answer(platform, event.getInviteId(), 503, null);
            log.warn(
                    "[acceptInvite][上级平台{}点播通道{}本地取流失败]",
                    platform.getServerGbId(),
                    channel.getId(),
                    ex);
            return;
        }
        store.save(operation);
        driveSend(operation);
    }

    /** 通道准入与来源会话回收共用边界，登记级联持有权之前再次核对物理代次。 */
    private void registerLiveCascade(VideoOperation operation, VideoChannelDO channel) {
        store.locked("preview-stream:" + operation.getTenantId() + ":" + channel.getId(), () -> {
            String sessionId = runtime.preview(new VideoRuntimeReqVO().setChannelId(channel.getId())).getId();
            return store.locked(sessionId, () -> {
                var source = store.get(sessionId);
                if (source == null || source.terminal() || source.getState() == VideoOperation.State.STOPPING
                        || !Objects.equals(source.getTenantId(), operation.getTenantId()))
                    throw exception(VIDEO_RUNTIME_UNAVAILABLE);
                operation.setSourceSessionId(sessionId);
                store.save(operation);
                return null;
            });
        });
    }

    /**
     * 推进一路级联推流：待发的等本地流就绪后发送并应答，已发的在本地流断掉时向上级发 BYE。
     *
     * <p>本地取流失败或超时一律给上级明确失败，不留下上级以为还在收流的会话。
     */
    public void driveSend(VideoOperation operation) {
        VideoPlatformDO platform =
                IotTenantUtils.executeIgnoreAndUnwrap(
                        () -> platformMapper.selectById(operation.getPlatformId()));
        if (platform == null) {
            release(operation);
            return;
        }
        boolean fromDevice = operation.getSourceSessionId() != null;
        VideoOperation source = fromDevice ? store.get(operation.getSourceSessionId()) : null;
        // 国标通道看本地取流会话；推流与拉流代理通道看媒体节点上那路流还在不在。
        boolean lost = fromDevice ? source == null || source.terminal() : !sourceAlive(operation);
        if (operation.getState() == VideoOperation.State.READY) {
            // 已在向上级发流：本地流没了就主动告诉上级，避免上级一直等着收不到的流。
            if (lost) {
                publish(
                        command(platform, VideoPlatformCommand.Type.BYE)
                                .setInviteId(operation.getInviteId()));
                stopSend(operation);
            }
            return;
        }
        if (operation.getState() != VideoOperation.State.PENDING) return;
        boolean expired = operation.getDeadline() <= System.currentTimeMillis();
        if (lost || expired) {
            answer(platform, operation.getInviteId(), 503, null);
            operation.setState(VideoOperation.State.FAILED);
            operation.setMessage(expired ? com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_PLATFORM_RUNTIME_SERVICE_DRIVE_SEND_MESSAGE : com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_PLATFORM_RUNTIME_SERVICE_DRIVE_SEND_MESSAGE_2);
            store.save(operation);
            if (operation.getSourceSessionId() != null)
                runtime.releaseSystemUse(operation.getSourceSessionId());
            log.warn(
                    "[driveSend][上级平台{}点播失败：{}]",
                    platform.getServerGbId(),
                    operation.getMessage());
            return;
        }
        if (fromDevice && source.getState() != VideoOperation.State.READY) return;
        try {
            VideoMediaServerDO node =
                    nodes.getMediaServer(
                            fromDevice ? source.getMediaServerId() : operation.getMediaServerId());
            int localPort =
                    media.startSendRtp(
                            node,
                            fromDevice ? "rtp" : operation.getSourceApp(),
                            fromDevice ? source.getStream() : operation.getStream(),
                            operation.getRemoteSsrc(),
                            operation.getRemoteHost(),
                            operation.getRemotePort(),
                            operation.isRemoteUdp());
            if (fromDevice) operation.setStream(source.getStream());
            operation.setMediaServerId(node.getId());
            operation.setState(VideoOperation.State.READY);
            operation.setReadyAt(System.currentTimeMillis());
            // 就绪后不再按「操作超时」限制：这一路是否继续由上级、本地流与巡检任务决定。
            operation.setDeadline(
                    properties.getMaxSessionSeconds() > 0
                            ? System.currentTimeMillis()
                                    + properties.getMaxSessionSeconds() * 1000L
                            : Long.MAX_VALUE);
            store.save(operation);
            answer(
                    platform,
                    operation.getInviteId(),
                    200,
                    sendSdp(platform, sendHost(platform, node), localPort, operation));
        } catch (RuntimeException ex) {
            answer(platform, operation.getInviteId(), 500, null);
            operation.setState(VideoOperation.State.FAILED);
            operation.setMessage(com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_PLATFORM_RUNTIME_SERVICE_DRIVE_SEND_MESSAGE_3);
            store.save(operation);
            if (operation.getSourceSessionId() != null)
                runtime.releaseSystemUse(operation.getSourceSessionId());
            log.warn("[driveSend][上级平台{}推流失败]", platform.getServerGbId(), ex);
        }
    }

    /**
     * 上级结束或取消点播。
     *
     * <p>上级带了请求标识就只停对应的那一路；没带标识（部分平台的 CANCEL 如此）才停该平台全部推流。
     */
    private void stopSend(VideoPlatformDO platform, String inviteId) {
        for (VideoOperation operation : cascadeOperations(platform.getId())) {
            if (inviteId != null && !inviteId.equals(operation.getInviteId())) continue;
            stopSend(operation);
        }
        // 上级结束的也可能是它推给我们的那一路广播，按同一个请求标识一起收。
        for (VideoOperation operation : receiveOperations(platform.getId())) {
            if (inviteId != null && !inviteId.equals(operation.getInviteId())) continue;
            stopReceive(operation);
        }
    }

    /**
     * 结束一路上级广播收流。
     *
     * <p>先停设备侧那一路广播，再把登记转入已停止；收流端口与流名占用由运行时清理任务释放。
     * 设备侧停不掉要写进登记，不当作已经停了。
     */
    public void stopReceive(VideoOperation operation) {
        if (operation.getSourceSessionId() != null) {
            try {
                broadcasts.stop(operation.getSourceSessionId());
            } catch (RuntimeException ex) {
                operation.setMessage("上级广播已结束，设备侧停止未确认");
                log.warn("[stopReceive][设备侧广播停止失败，操作{}]", operation.getId(), ex);
            }
        }
        release(operation);
    }

    /**
     * 媒体节点报告某路向上级的发流已经停止。
     *
     * <p>上级那边只会一直等着收不到的流，平台必须主动发 BYE 告诉它这一路结束了。
     * 媒体节点已经停发，所以不再让它停一次。
     *
     * @return 本次收敛的登记数
     */
    public int sendRtpStopped(Long nodeId, String app, String stream) {
        if (stream == null || app == null) return 0;
        int handled = 0;
        for (VideoOperation operation : cascadeOperations(null)) {
            if (!Objects.equals(operation.getMediaServerId(), nodeId)
                    || !stream.equals(operation.getStream())
                    || !app.equals(
                            operation.getSourceApp() == null ? "rtp" : operation.getSourceApp()))
                continue;
            VideoPlatformDO platform =
                    IotTenantUtils.executeIgnoreAndUnwrap(
                            () -> platformMapper.selectById(operation.getPlatformId()));
            handled++;
            VideoRuntimeActor.run(
                    operation.getTenantId(),
                    () -> {
                        if (platform != null)
                            publish(
                                    command(platform, VideoPlatformCommand.Type.BYE)
                                            .setInviteId(operation.getInviteId()));
                        operation.setRemoteSsrc(null);
                        operation.setMessage("媒体节点已停止发送，已通知上级结束");
                        release(operation);
                        return null;
                    });
        }
        return handled;
    }

    /** 停止一路级联推流并释放登记；媒体节点停发失败要记下来，不当作已释放。 */
    public void stopSend(VideoOperation operation) {
        try {
            if (operation.getStream() != null && operation.getMediaServerId() != null)
                media.stopSendRtp(
                        nodes.getMediaServer(operation.getMediaServerId()),
                        operation.getSourceApp() == null ? "rtp" : operation.getSourceApp(),
                        operation.getStream(),
                        operation.getRemoteSsrc());
        } catch (RuntimeException ex) {
            log.warn("[stopSend][级联推流停止失败，操作{}]", operation.getId(), ex);
        }
        release(operation);
    }

    /** 级联登记转入已停止：保留一段时间便于排查，由运行时清理任务回收。 */
    private void release(VideoOperation operation) {
        operation.setState(VideoOperation.State.STOPPED);
        operation.setRetainUntil(
                Math.min(
                        operation.getRetainUntil(),
                        System.currentTimeMillis() + properties.getRetentionSeconds() * 1000L));
        store.save(operation);
        if (operation.getSourceSessionId() != null)
            runtime.releaseSystemUse(operation.getSourceSessionId());
    }

    /** 该上级平台下未结束的级联推流登记。 */
    public List<VideoOperation> cascadeOperations(Long platformId) {
        return store.operations().stream()
                .filter(item -> item.getKind() == VideoOperation.Kind.CASCADE_SEND)
                .filter(item -> !item.terminal())
                .filter(item -> platformId == null || Objects.equals(item.getPlatformId(), platformId))
                .toList();
    }

    /**
     * 把来源流绑到这次级联推流上。
     *
     * <p>推流来源必须正在推流；拉流代理按需拉流的会在这里被拉起，上级点播才不至于收到一路空流。
     */
    private void bindSource(VideoOperation operation, VideoChannelDO channel) {
        sources.prepareForCascade(channel.getSourceType(), channel.getSourceId());
        if ("PUSH".equals(channel.getSourceType())) {
            var push = sources.getStreamPush(channel.getSourceId());
            operation.setSourceApp(push.getApp());
            operation.setStream(push.getStream());
            operation.setMediaServerId(push.getMediaServerId());
            return;
        }
        var proxy = sources.getStreamProxy(channel.getSourceId());
        operation.setSourceApp(proxy.getApp());
        operation.setStream(proxy.getStream());
        operation.setMediaServerId(
                proxy.getRunningMediaServerId() == null
                        ? proxy.getMediaServerId()
                        : proxy.getRunningMediaServerId());
    }

    /** 来源流是否还在媒体节点上。 */
    private boolean sourceAlive(VideoOperation operation) {
        if (operation.getMediaServerId() == null || operation.getStream() == null) return false;
        try {
            return media.streamExists(
                    nodes.getMediaServer(operation.getMediaServerId()),
                    operation.getSourceApp(),
                    operation.getStream());
        } catch (RuntimeException ex) {
            return false;
        }
    }

    /**
     * 把上级下发的控制转成对设备的控制。
     *
     * <p>只转已共享给该上级的通道，且只转平台自己也支持的那几类；
     * 上级要求控制没共享给它的通道，直接忽略并记日志——共享关系就是授权边界。
     */
    private void forwardControl(VideoPlatformDO platform, VideoPlatformEvent event) {
        VideoChannelDO channel = resolveSharedChannel(platform, event.getTargetGbId());
        if (channel == null) {
            log.warn(
                    "[forwardControl][上级平台{}控制未共享通道{}，已忽略]",
                    platform.getServerGbId(),
                    event.getTargetGbId());
            return;
        }
        if (!Boolean.TRUE.equals(platform.getPtzEnabled())) {
            log.info("[forwardControl][上级平台{}未开放云台，已忽略]", platform.getServerGbId());
            return;
        }
        Map<String, String> payload = event.getPayload() == null ? Map.of() : event.getPayload();
        String ptz = payload.get("PTZCmd");
        try {
            if (ptz != null && !ptz.isBlank()) {
                runtime.rawPtz(channel.getId(), ptz);
                return;
            }
            String controlType = controlTypeOf(payload);
            if (controlType == null) {
                log.info("[forwardControl][上级平台{}下发的控制不支持转发]", platform.getServerGbId());
                return;
            }
            runtime.deviceControl(
                    new com.mlr.module.iot.controller.admin.video.runtime.vo.VideoDeviceControlReqVO()
                            .setDeviceId(channel.getDeviceId())
                            .setChannelId(channel.getId())
                            .setControlType(controlType));
        } catch (RuntimeException ex) {
            log.warn("[forwardControl][上级平台{}控制转发失败]", platform.getServerGbId(), ex);
        }
    }

    /** 上级控制报文里的动作转成平台的控制类型；不认识的返回空，不硬猜。 */
    private String controlTypeOf(Map<String, String> payload) {
        if (payload.containsKey("TeleBoot")) return "TELEBOOT";
        if (payload.containsKey("RecordCmd")) return "RECORD";
        if (payload.containsKey("GuardCmd")) return "GUARD";
        if (payload.containsKey("AlarmCmd")) return "ALARM_RESET";
        if (payload.containsKey("IFameCmd") || payload.containsKey("IFrameCmd")) return "IFRAME";
        return null;
    }

    /**
     * 登记上级的订阅。
     *
     * <p>订阅按平台与事件类型存到运行登记里，带到期时间；目录变化、告警与位置产生时据此决定推给谁。
     * 上级发的退订（有效期 0）直接删掉登记。
     */
    private void acceptSubscribe(VideoPlatformDO platform, VideoPlatformEvent event) {
        String type = event.getCmdType() == null ? "" : event.getCmdType();
        if (!Set.of("Catalog", "Alarm", "MobilePosition").contains(type)) return;
        int expires = event.getExpires() == null ? 0 : event.getExpires();
        String key = subscribeKey(platform.getId(), type);
        if (expires <= 0) {
            store.remove(key);
            log.info("[acceptSubscribe][上级平台{}退订{}]", platform.getServerGbId(), type);
            return;
        }
        VideoOperation subscription = new VideoOperation();
        subscription.setId(key);
        subscription.setTenantId(platform.getTenantId());
        subscription.setPlatformId(platform.getId());
        subscription.setKind(VideoOperation.Kind.CASCADE_SEND);
        subscription.setState(VideoOperation.State.READY);
        subscription.setMessage("上级订阅" + type);
        subscription.setSourceApp("subscribe:" + type);
        subscription.setDeadline(System.currentTimeMillis() + Math.min(expires, 86400) * 1000L);
        subscription.setRetainUntil(subscription.getDeadline());
        store.save(subscription);
        log.info(
                "[acceptSubscribe][上级平台{}订阅{}，有效期{}秒]",
                platform.getServerGbId(),
                type,
                expires);
    }

    /** 订阅登记的标识：按平台与事件类型固定，重复订阅覆盖同一条。 */
    private String subscribeKey(Long platformId, String type) {
        return "platform-subscribe-" + platformId + "-" + type;
    }

    /** 该上级是否订阅了这类事件且未过期。 */
    private boolean subscribed(Long platformId, String type) {
        VideoOperation subscription = store.get(subscribeKey(platformId, type));
        return subscription != null && subscription.getDeadline() > System.currentTimeMillis();
    }

    /**
     * 把告警推给订阅了的上级平台。
     *
     * <p>只推共享给该上级的通道的告警；没订阅、没共享、平台没启用都不推。
     */
    public void notifyAlarm(Long channelId, Map<String, String> fields) {
        if (channelId == null) return;
        for (VideoPlatformDO platform : platformMapper.selectEnabledList()) {
            if (!subscribed(platform.getId(), "Alarm")) continue;
            VideoChannelDO shared = sharedById(platform, channelId);
            if (shared == null) continue;
            publish(
                    command(platform, VideoPlatformCommand.Type.MESSAGE)
                            .setBody(alarmBody(platform, shared, fields)));
        }
    }

    /** 把位置推给订阅了的上级平台。 */
    public void notifyPosition(Long channelId, Map<String, String> fields) {
        if (channelId == null) return;
        for (VideoPlatformDO platform : platformMapper.selectEnabledList()) {
            if (!subscribed(platform.getId(), "MobilePosition")) continue;
            VideoChannelDO shared = sharedById(platform, channelId);
            if (shared == null) continue;
            publish(
                    command(platform, VideoPlatformCommand.Type.MESSAGE)
                            .setBody(positionBody(platform, shared, fields)));
        }
    }

    /** 该通道是否共享给了这个上级；共享了才返回通道本身。 */
    private VideoChannelDO sharedById(VideoPlatformDO platform, Long channelId) {
        return platforms.listSharedChannelDetails(platform.getId()).stream()
                .filter(item -> Objects.equals(item.getId(), channelId))
                .findFirst()
                .orElse(null);
    }

    /** 告警通知报文；通道编码取对外覆盖值，和目录里给上级的那一份保持一致。 */
    private String alarmBody(VideoPlatformDO platform, VideoChannelDO channel, Map<String, String> fields) {
        Map<String, String> values = fields == null ? Map.of() : fields;
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Notify><CmdType>Alarm</CmdType><SN>"
                + (System.currentTimeMillis() % 1000000)
                + "</SN><DeviceID>"
                + escape(outwardCode(platform, channel))
                + "</DeviceID><AlarmPriority>"
                + escape(values.getOrDefault("AlarmPriority", "4"))
                + "</AlarmPriority><AlarmMethod>"
                + escape(values.getOrDefault("AlarmMethod", "5"))
                + "</AlarmMethod><AlarmTime>"
                + escape(values.getOrDefault("AlarmTime", ""))
                + "</AlarmTime><AlarmDescription>"
                + escape(values.getOrDefault("AlarmDescription", ""))
                + "</AlarmDescription><Longitude>"
                + escape(values.getOrDefault("Longitude", "0"))
                + "</Longitude><Latitude>"
                + escape(values.getOrDefault("Latitude", "0"))
                + "</Latitude></Notify>";
    }

    /** 位置通知报文。 */
    private String positionBody(VideoPlatformDO platform, VideoChannelDO channel, Map<String, String> fields) {
        Map<String, String> values = fields == null ? Map.of() : fields;
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Notify><CmdType>MobilePosition</CmdType><SN>"
                + (System.currentTimeMillis() % 1000000)
                + "</SN><DeviceID>"
                + escape(outwardCode(platform, channel))
                + "</DeviceID><Time>"
                + escape(values.getOrDefault("Time", ""))
                + "</Time><Longitude>"
                + escape(values.getOrDefault("Longitude", "0"))
                + "</Longitude><Latitude>"
                + escape(values.getOrDefault("Latitude", "0"))
                + "</Latitude><Speed>"
                + escape(values.getOrDefault("Speed", "0"))
                + "</Speed><Direction>"
                + escape(values.getOrDefault("Direction", "0"))
                + "</Direction><Altitude>"
                + escape(values.getOrDefault("Altitude", "0"))
                + "</Altitude></Notify>";
    }

    /** 对外公布的通道编码：共享覆盖优先，其次通道对外编码，最后设备上报编码。 */
    private String outwardCode(VideoPlatformDO platform, VideoChannelDO channel) {
        VideoPlatformChannelDO override = overrides(platform.getId()).get(channel.getId());
        return first(
                override == null ? null : override.getCustomGbId(),
                channel.getGbChannelId(),
                channel.getSourceChannelId());
    }

    /** 国标时间串转平台内部时间；上级可能给 ISO 也可能给国标格式。 */
    private LocalDateTime parseGbTime(String value) {
        if (value == null || value.isBlank()) throw exception(INVALID_ARGUMENT);
        String text = value.trim().replace('T', ' ');
        try {
            return LocalDateTime.parse(text.replace(' ', 'T'));
        } catch (RuntimeException ex) {
            throw exception(INVALID_ARGUMENT);
        }
    }

    /**
     * 收下上级推来的广播音频。
     *
     * <p>平台在媒体节点上开一个收流端口，应答里把地址给上级；流到了之后由级联推进任务把它转给设备。
     * 这一步只负责"收"，转给设备是下一步——上级流没到就先不打扰设备。
     */
    private void receiveBroadcast(VideoPlatformDO platform, VideoPlatformEvent event, VideoChannelDO channel) {
        if (!"GB28181".equals(channel.getSourceType()) || channel.getDeviceId() == null) {
            answer(platform, event.getInviteId(), 488, null);
            return;
        }
        VideoMediaServerDO node;
        int port;
        String stream = "platform-" + platform.getId() + "-" + channel.getId();
        String ssrc = event.getSsrc() != null && event.getSsrc().matches("[0-9]{1,10}")
                ? event.getSsrc()
                : String.format("%010d", System.nanoTime() % 1000000000L);
        String operationId = UUID.randomUUID().toString().replace("-", "");
        // 先占住流名再开端口：媒体节点的到流回调只带 app 与流名，靠流名反查是哪一路会话。
        // 不占就等于这路流没人认领——上级的音频到了也推不给设备，最后被当成超时收掉。
        String owner = store.claimStream(stream, operationId);
        if (!owner.equals(operationId)) {
            VideoOperation current = store.get(owner);
            if (current != null && !current.terminal()) {
                answer(platform, event.getInviteId(), 486, null);
                log.info(
                        "[receiveBroadcast][上级平台{}对通道{}重复发起广播，已在收流]",
                        platform.getServerGbId(),
                        channel.getId());
                return;
            }
            store.releaseStream(stream, owner);
            store.claimStream(stream, operationId);
        }
        try {
            node = nodes.chooseMediaServer(null);
            if (node == null) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
            media.verifyHooks(node);
            port = media.open(node, stream, ssrc, "UDP");
        } catch (RuntimeException ex) {
            store.releaseStream(stream, operationId);
            answer(platform, event.getInviteId(), 503, null);
            log.warn("[receiveBroadcast][上级平台{}广播收流端口申请失败]", platform.getServerGbId(), ex);
            return;
        }
        VideoOperation operation = new VideoOperation();
        operation.setId(operationId);
        operation.setTenantId(platform.getTenantId());
        operation.setKind(VideoOperation.Kind.CASCADE_RECEIVE);
        operation.setState(VideoOperation.State.STARTING);
        operation.setPlatformId(platform.getId());
        operation.setInviteId(event.getInviteId());
        operation.setChannelId(channel.getId());
        operation.setMediaServerId(node.getId());
        operation.setStream(stream);
        operation.setSsrc(ssrc);
        operation.setRtpRequested(true);
        operation.setCleanupRequired(true);
        operation.setDeadline(System.currentTimeMillis() + properties.getOperationTimeoutSeconds() * 1000L);
        operation.setRetainUntil(System.currentTimeMillis() + properties.getRetentionSeconds() * 1000L);
        store.save(operation);
        String host = node.getSdpHost() == null || node.getSdpHost().isBlank()
                ? node.getStreamHost() : node.getSdpHost();
        answer(platform, event.getInviteId(), 200, receiveSdp(platform, host, port, ssrc));
    }

    /** 平台收上级音频时的应答 SDP：本端只收不发。 */
    private String receiveSdp(VideoPlatformDO platform, String host, int port, String ssrc) {
        return "v=0\r\no="
                + platform.getLocalGbId()
                + " 0 0 IN IP4 "
                + host
                + "\r\ns=Broadcast\r\nc=IN IP4 "
                + host
                + "\r\nt=0 0\r\nm=audio "
                + port
                + " RTP/AVP 8\r\na=recvonly\r\na=rtpmap:8 PCMA/8000\r\ny="
                + ssrc
                + "\r\n";
    }

    /**
     * 上级音频到了就转给设备。
     *
     * <p>由级联推进任务调用：收流会话就绪后，用这路流作为音频源对设备发起广播。
     * 设备侧的链路与页面发起的广播完全一样。
     */
    public void driveReceive(VideoOperation operation) {
        if (operation.getState() != VideoOperation.State.READY || operation.isMediaForwarded()) return;
        try {
            var task =
                    broadcasts.broadcastFromStream(
                            operation.getChannelId(),
                            operation.getMediaServerId(),
                            "rtp",
                            operation.getStream());
            // 记住设备侧那一路广播：上级结束时要靠它把设备也停下来。
            operation.setSourceSessionId(task.getRequestId());
            operation.setMediaForwarded(true);
            operation.setMessage("上级音频已转给设备");
            store.save(operation);
        } catch (RuntimeException ex) {
            operation.setMediaForwarded(true);
            operation.setMessage(com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_PLATFORM_RUNTIME_SERVICE_DRIVE_RECEIVE_MESSAGE);
            store.save(operation);
            log.warn("[driveReceive][上级广播转发设备失败，操作{}]", operation.getId(), ex);
        }
    }

    /** 该上级平台下未结束的收流登记。 */
    public List<VideoOperation> receiveOperations(Long platformId) {
        return store.operations().stream()
                .filter(item -> item.getKind() == VideoOperation.Kind.CASCADE_RECEIVE)
                .filter(item -> !item.terminal())
                .filter(item -> platformId == null || Objects.equals(item.getPlatformId(), platformId))
                .toList();
    }

    /** 应答上级的点播请求。 */
    private void answer(VideoPlatformDO platform, String inviteId, int status, String sdp) {
        publish(
                command(platform, VideoPlatformCommand.Type.INVITE_ANSWER)
                        .setInviteId(inviteId)
                        .setStatusCode(status)
                        .setSdp(sdp));
    }

    /** 发流地址：优先用级联配置里对上级公布的地址，未配置才用媒体节点自身地址。 */
    private String sendHost(VideoPlatformDO platform, VideoMediaServerDO node) {
        if (platform.getSendStreamHost() != null && !platform.getSendStreamHost().isBlank())
            return platform.getSendStreamHost();
        return node.getSdpHost() == null || node.getSdpHost().isBlank()
                ? node.getStreamHost()
                : node.getSdpHost();
    }

    /** 向上级发送媒体时的应答 SDP：本端只发不收。 */
    private String sendSdp(
            VideoPlatformDO platform, String host, int localPort, VideoOperation operation) {
        return "v=0\r\no="
                + platform.getLocalGbId()
                + " 0 0 IN IP4 "
                + host
                + "\r\ns=Play\r\nc=IN IP4 "
                + host
                + "\r\nt=0 0\r\nm=video "
                + localPort
                + " "
                + (operation.isRemoteUdp() ? "RTP/AVP" : "TCP/RTP/AVP")
                + " 96\r\na=sendonly\r\na=rtpmap:96 PS/90000\r\ny="
                + operation.getRemoteSsrc()
                + "\r\n";
    }

    /** 按上级发来的通道编码定位共享通道：共享覆盖编码、通道对外编码、设备上报编码依次匹配。 */
    private VideoChannelDO resolveSharedChannel(VideoPlatformDO platform, String targetGbId) {
        if (targetGbId == null || targetGbId.isBlank()) return null;
        Map<Long, VideoPlatformChannelDO> overrides = overrides(platform.getId());
        List<VideoChannelDO> channels = platforms.listSharedChannelDetails(platform.getId());
        for (VideoChannelDO channel : channels) {
            VideoPlatformChannelDO override = overrides.get(channel.getId());
            if (override != null && targetGbId.equals(override.getCustomGbId())) return channel;
        }
        for (VideoChannelDO channel : channels) {
            if (overrides.get(channel.getId()) != null
                    && overrides.get(channel.getId()).getCustomGbId() != null
                    && !overrides.get(channel.getId()).getCustomGbId().isBlank()) continue;
            if (targetGbId.equals(channel.getGbChannelId())
                    || targetGbId.equals(channel.getSourceChannelId())) return channel;
        }
        return null;
    }

    private String catalogBody(
            VideoPlatformDO platform,
            String sn,
            int total,
            List<VideoChannelDO> channels,
            Map<Long, VideoPlatformChannelDO> overrides,
            List<String> organizationItems) {
        StringBuilder builder = new StringBuilder();
        builder.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Response><CmdType>Catalog</CmdType><SN>")
                .append(escape(sn))
                .append("</SN><DeviceID>")
                .append(escape(platform.getLocalGbId()))
                .append("</DeviceID><SumNum>")
                .append(total)
                .append("</SumNum><DeviceList Num=\"")
                .append(channels.size() + organizationItems.size())
                .append("\">");
        organizationItems.forEach(builder::append);
        for (VideoChannelDO channel : channels) builder.append(item(platform, channel, overrides));
        builder.append("</DeviceList></Response>");
        return builder.toString();
    }

    private String notifyBody(
            VideoPlatformDO platform,
            VideoChannelDO channel,
            Map<Long, VideoPlatformChannelDO> overrides,
            String event) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Notify><CmdType>Catalog</CmdType><SN>"
                + (System.currentTimeMillis() % 1000000)
                + "</SN><DeviceID>"
                + escape(platform.getLocalGbId())
                + "</DeviceID><SumNum>1</SumNum><DeviceList Num=\"1\">"
                + item(platform, channel, overrides).replace("</Item>", "<Event>" + escape(event) + "</Event></Item>")
                + "</DeviceList></Notify>";
    }

    /** 单个目录条目；覆盖值优先级：该平台的共享覆盖 → 通道对外覆盖 → 设备上报原值。 */
    private String item(
            VideoPlatformDO platform,
            VideoChannelDO channel,
            Map<Long, VideoPlatformChannelDO> overrides) {
        VideoPlatformChannelDO override = overrides.get(channel.getId());
        String code =
                first(
                        override == null ? null : override.getCustomGbId(),
                        channel.getGbChannelId(),
                        channel.getSourceChannelId());
        String name =
                first(
                        override == null ? null : override.getCustomName(),
                        channel.getGbName(),
                        channel.getCustomName(),
                        channel.getName());
        String civilCode =
                first(
                        override == null ? null : override.getCustomCivilCode(),
                        channel.getGbCivilCode(),
                        channel.getCivilCode(),
                        platform.getCivilCode());
        String parentId =
                first(
                        override == null ? null : override.getCustomParentId(),
                        channel.getGbParentId(),
                        platform.getLocalGbId());
        return "<Item><DeviceID>"
                + escape(code)
                + "</DeviceID><Name>"
                + escape(name)
                + "</Name><Manufacturer>"
                + escape(first(channel.getGbManufacturer(), channel.getManufacturer(), platform.getManufacturer()))
                + "</Manufacturer><Model>"
                + escape(first(channel.getGbModel(), channel.getModel(), platform.getModel()))
                + "</Model><Owner>"
                + escape(first(channel.getGbOwner(), channel.getOwner(), ""))
                + "</Owner><CivilCode>"
                + escape(civilCode)
                + "</CivilCode><Address>"
                + escape(first(channel.getGbAddress(), channel.getAddress(), platform.getAddress()))
                + "</Address><Parental>0</Parental><ParentID>"
                + escape(parentId)
                + "</ParentID><RegisterWay>"
                + (channel.getGbRegisterWay() == null ? platform.getRegisterWay() : channel.getGbRegisterWay())
                + "</RegisterWay><Secrecy>"
                + (channel.getGbSecrecy() == null ? platform.getSecrecy() : channel.getGbSecrecy())
                + "</Secrecy><Status>"
                + (Boolean.TRUE.equals(channel.getOnline()) ? "ON" : "OFF")
                + "</Status></Item>";
    }

    private String first(String... values) {
        for (String value : values) if (value != null && !value.isBlank()) return value;
        return "";
    }

    private VideoPlatformCommand command(VideoPlatformDO platform, VideoPlatformCommand.Type type) {
        return new VideoPlatformCommand()
                .setRequestId(UUID.randomUUID().toString().replace("-", ""))
                .setGatewayId(gatewayId())
                .setTenantId(platform.getTenantId())
                .setPlatformId(platform.getId())
                .setType(type)
                .setServerGbId(platform.getServerGbId())
                .setServerGbDomain(platform.getServerGbDomain())
                .setServerHost(platform.getServerHost())
                .setServerPort(platform.getServerPort())
                .setLocalGbId(platform.getLocalGbId())
                .setTransport(platform.getTransport())
                .setUsername(platform.getUsername())
                .setCharset(platform.getCharacterSet());
    }

    private void publish(VideoPlatformCommand command) {
        bus.post(VideoGatewayTokenUtils.platformCommandTopic(command.getGatewayId()), command);
    }

    /** XML 文本统一转义，避免名称、地址里的特殊字符破坏报文结构。 */
    private String escape(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}

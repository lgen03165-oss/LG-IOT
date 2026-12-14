package com.mlr.module.iot.service.video.broadcast;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;

import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoBroadcastReqVO;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoRuntimeReqVO;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoSessionRespVO;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.dal.dataobject.video.source.VideoStreamPushDO;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;
import com.mlr.module.iot.service.video.runtime.VideoOperation;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeService;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeStore;
import com.mlr.module.iot.service.video.runtime.VideoZlmClient;
import com.mlr.module.iot.service.video.source.VideoStreamSourceService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.util.Objects;

/**
 * 语音对讲：平台与设备双向说话。
 *
 * <p>和广播的区别在方向：广播是平台单向送音频，设备只放；对讲是两边都有声音——
 * 平台既要收设备的麦克风，也要把本端音频送过去。
 *
 * <p>流程分两步：先 INVITE 设备建立双向会话并开好收流端口，等设备应答里带回它的收流地址，
 * 再把平台侧音频发过去。设备没给地址就只收不发，不往猜出来的地址送音频。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class VideoTalkService {

    private final VideoRuntimeProperties properties;
    private final VideoRuntimeStore store;
    private final VideoRuntimeService runtime;
    private final VideoStreamSourceService sources;
    private final VideoMediaServerService nodes;
    private final VideoZlmClient media;

    /**
     * 发起对讲。
     *
     * <p>返回的会话里带播放地址，页面用它听设备那一侧；平台这一侧的音频由 {@link #speak} 推给设备。
     */
    public VideoSessionRespVO start(Long channelId) {
        runtime.enabled();
        Long tenant = TenantContextHolder.getRequiredTenantId();
        String resource = properties.getMobileTalkVerifiedResources().get(channelId);
        return store.locked("talk-resource:" + tenant + ":" + (resource == null ? "channel-" + channelId : resource), () -> {
            boolean busy = store.operations().stream().anyMatch(op -> op.getKind() == VideoOperation.Kind.TALK && (!op.terminal() || op.isCleanupRequired())
                    && Objects.equals(op.getTenantId(), tenant) && (Objects.equals(op.getChannelId(), channelId)
                    || resource != null && Objects.equals(resource, properties.getMobileTalkVerifiedResources().get(op.getChannelId()))));
            if (busy) throw exception(VIDEO_TALK_RESOURCE_BUSY);
            return runtime.talk(new VideoRuntimeReqVO().setChannelId(channelId));
        });
    }

    /**
     * 把一路已在推流的音频送给对讲中的设备。
     *
     * <p>要求对讲会话已经就绪且设备给出了收流地址；音频来源必须是本租户登记的推流。
     */
    public void speak(VideoBroadcastReqVO req) {
        runtime.enabled();
        VideoOperation talk = find(req.getChannelId());
        if (talk != null && talk.getMobileTalkUserId() != null) throw exception(VIDEO_OPERATION_UNSUPPORTED);
        if (talk == null || talk.getState() != VideoOperation.State.READY)
            throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        if (talk.getRemoteHost() == null || talk.getRemotePort() == null)
            throw exception(VIDEO_OPERATION_UNSUPPORTED);
        VideoStreamPushDO audio = sources.getStreamPush(req.getPushId());
        if (!Boolean.TRUE.equals(audio.getPushing()) || audio.getMediaServerId() == null)
            throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        VideoMediaServerDO node = nodes.getMediaServer(audio.getMediaServerId());
        if (!media.streamExists(node, audio.getApp(), audio.getStream()))
            throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        String ssrc = talk.getSsrc() == null
                ? String.format("%010d", System.nanoTime() % 1000000000L)
                : talk.getSsrc();
        media.startSendRtp(
                node,
                audio.getApp(),
                audio.getStream(),
                ssrc,
                talk.getRemoteHost(),
                talk.getRemotePort(),
                talk.isRemoteUdp());
        // 记下发的是哪一路，停止时才停得掉；发送端与收流端在同一条登记上。
        talk.setSourceApp(audio.getApp());
        talk.setRemoteSsrc(ssrc);
        talk.setMessage("对讲中，音频来源" + audio.getApp() + "/" + audio.getStream());
        store.save(talk);
    }

    /** 停止对讲：先停平台这一侧的发送，再按会话停止释放收流资源。 */
    public void stop(Long channelId) {
        VideoOperation talk = find(channelId);
        if (talk == null) return;
        // 旧接口没有操作代次，不能凭通道停止后继APP本人会话。
        if (talk.getMobileTalkUserId() != null) throw exception(VIDEO_OPERATION_UNSUPPORTED);
        if (talk.getRemoteSsrc() != null && talk.getSourceApp() != null) {
            try {
                // 发送用的是音频来源那一路流，停发要按来源流的节点与流名停。
                VideoStreamPushDO audio = sources.getStreamPush(pushIdOf(talk));
                media.stopSendRtp(
                        nodes.getMediaServer(audio.getMediaServerId()),
                        audio.getApp(),
                        audio.getStream(),
                        talk.getRemoteSsrc());
            } catch (RuntimeException ex) {
                log.warn("[stop][对讲{}停止发送失败，需人工确认媒体节点]", talk.getId());
            }
        }
        runtime.stop(talk.getId());
    }

    /**
     * 从对讲登记里取音频来源主键。
     *
     * <p>登记里只留了应用名与流名，这里按名字反查来源；找不到就当没有在发，交给调用方按未发送处理。
     */
    private Long pushIdOf(VideoOperation talk) {
        var page = new com.mlr.module.iot.controller.admin.video.source.vo.VideoStreamPushPageReqVO();
        page.setApp(talk.getSourceApp());
        page.setPageNo(1);
        page.setPageSize(10);
        return sources.getStreamPushPage(page).getList().stream()
                .filter(item -> Objects.equals(item.getApp(), talk.getSourceApp()))
                .map(VideoStreamPushDO::getId)
                .findFirst()
                .orElseThrow(() -> exception(STREAM_PUSH_NOT_EXISTS));
    }

    /** 该通道当前未结束的对讲登记。 */
    private VideoOperation find(Long channelId) {
        return store.operations().stream()
                .filter(item -> item.getKind() == VideoOperation.Kind.TALK)
                .filter(item -> !item.terminal())
                .filter(item -> Objects.equals(item.getChannelId(), channelId))
                .filter(item -> Objects.equals(
                        item.getTenantId(), TenantContextHolder.getRequiredTenantId()))
                .findFirst()
                .orElse(null);
    }
}

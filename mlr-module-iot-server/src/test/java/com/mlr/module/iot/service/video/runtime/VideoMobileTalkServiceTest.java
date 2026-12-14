package com.mlr.module.iot.service.video.runtime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.mlr.framework.common.exception.ServiceException;
import com.mlr.framework.security.core.LoginUser;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoSessionRespVO;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.service.video.broadcast.VideoTalkService;
import com.mlr.module.iot.service.video.channel.VideoChannelService;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import java.util.*;
import java.util.function.Supplier;

class VideoMobileTalkServiceTest {
    private static final String ID = "11111111111111111111111111111111";
    VideoRuntimeStore store;
    VideoRuntimeService runtime;
    VideoTalkService talks;
    VideoChannelService channels;
    VideoZlmClient media;
    VideoMobileTalkService service;
    com.mlr.module.iot.service.video.camera.VideoCameraAudio cameraAudio;
    VideoOperation op;
    VideoChannelDO channel;

    @BeforeEach void setup() {
        TenantContextHolder.setTenantId(124L);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new LoginUser().setId(100L).setUserType(2).setTenantId(124L), null, List.of()));
        store = mock(VideoRuntimeStore.class); runtime = mock(VideoRuntimeService.class);
        talks = mock(VideoTalkService.class); channels = mock(VideoChannelService.class); media = mock(VideoZlmClient.class);
        channel = new VideoChannelDO().setId(1L).setEnableBroadcast(true).setHasAudio(true);
        when(channels.getChannel(1L)).thenReturn(channel);
        op = new VideoOperation().setId(ID).setTenantId(124L).setChannelId(1L).setKind(VideoOperation.Kind.TALK)
                .setState(VideoOperation.State.READY).setDeadline(System.currentTimeMillis()+600000)
                .setMobileTalkUserId(100L).setMobileTalkRequestId(ID).setMobileTalkStream("mic-"+ID)
                .setMobileTalkExpiresAt(System.currentTimeMillis()+60000);
        when(store.get(ID)).thenReturn(op);
        when(store.operations()).thenReturn(List.of(op));
        when(store.locked(anyString(), any())).thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(1)).get());
        when(runtime.browserPlaybackSession(ID, 100L)).thenAnswer(invocation -> new VideoSessionRespVO().setId(ID).setState(op.getState().name()).setPlayUrls(Map.of()));
        var properties = new VideoRuntimeProperties();
        properties.setMobileTalkVerifiedResources(Map.of(1L, "test-speaker"));
        cameraAudio = mock(com.mlr.module.iot.service.video.camera.VideoCameraAudio.class);
        service = new VideoMobileTalkService(store, runtime, talks, properties, channels, mock(VideoMediaServerService.class), media, cameraAudio);
    }
    @AfterEach void cleanup() { TenantContextHolder.clear(); SecurityContextHolder.clearContext(); }

    @Test void lostStartResponseUsesSameRequestWithoutAnotherInvite() {
        assertEquals(ID, service.start(1L, ID).getId());
        verifyNoInteractions(talks);
    }

    /** 当前客户端只提交业务通道，本次会话标识由服务端分配并保存。 */
    @Test
    void startWithoutClientRequestIdUsesServerSessionId() {
        op.setMobileTalkRequestId(null);
        when(talks.start(1L)).thenReturn(new VideoSessionRespVO().setId(ID));
        assertEquals(ID, service.start(1L, null).getId());
        assertEquals(ID, op.getMobileTalkRequestId());
        verify(talks).start(1L);
        verify(store).save(op);
    }

    @Test void missingHardwareAudioDoesNotInvite() {
        when(store.operations()).thenReturn(List.of()); channel.setHasAudio(false);
        assertThrows(ServiceException.class, () -> service.start(1L, ID));
        verifyNoInteractions(talks, media);
    }

    @Test void audioOutputListenRequiresOwnLiveViewerLease() {
        op.setAudioOutputTalk(true);
        assertThrows(ServiceException.class, () -> service.listen(ID, "v=0\r\nm=audio 9 RTP/AVP 8"));
        verifyNoInteractions(media);
        var preview = new VideoOperation().setId("preview").setKind(VideoOperation.Kind.PREVIEW)
                .setTenantId(124L).setChannelId(1L).setState(VideoOperation.State.READY)
                .setStream("live");
        preview.getViewers().put("lease", new VideoViewerLease().setId("lease").setUserId(101L).setExpiresAt(System.currentTimeMillis()+60000));
        when(store.operations()).thenReturn(List.of(op, preview));
        assertThrows(ServiceException.class, () -> service.listen(ID, "v=0\r\nm=audio 9 RTP/AVP 8"));
        verifyNoInteractions(media);
        preview.getViewers().get("lease").setUserId(100L);
        when(runtime.viewerSession("lease", 100L)).thenReturn(new com.mlr.module.iot.controller.admin.video.runtime.vo.VideoViewerRespVO()
                .setSession(new VideoSessionRespVO().setPlayUrls(Map.of(
                        "https_hls", "https://media/rtp/live/hls.m3u8?token=own-viewer"))));
        service.listen(ID, "v=0\r\nm=audio 9 RTP/AVP 8");
        verify(media).negotiateAudio(any(), eq("rtp"), eq("live"), eq("own-viewer"), anyString(), eq("play"));
    }
    @Test void otherUserCannotReadOrStop() {
        op.setMobileTalkUserId(101L);
        assertThrows(ServiceException.class, () -> service.status(ID));
        assertThrows(ServiceException.class, () -> service.stop(ID));
        verify(runtime, never()).stopMobileTalk(anyString());
    }
    @Test void otherTenantCannotReadOrRenew() {
        TenantContextHolder.setTenantId(125L);
        assertThrows(ServiceException.class, () -> service.status(ID));
        assertThrows(ServiceException.class, () -> service.renew(ID));
        verify(store, never()).save(any());
    }
    @Test void expiredLeaseCannotBeRevived() {
        op.setMobileTalkExpiresAt(System.currentTimeMillis()-1);
        assertThrows(ServiceException.class, () -> service.renew(ID));
        verify(store, never()).save(any());
    }
    @Test void renewalPreservesHardSessionDeadline() {
        long deadline = System.currentTimeMillis()+10000; op.setDeadline(deadline);
        service.renew(ID);
        assertEquals(deadline, op.getMobileTalkExpiresAt());
    }
    @Test void videoOrUnsupportedAudioOfferNeverReachesNode() {
        assertThrows(ServiceException.class, () -> service.publish(ID, "v=0\r\nm=video 9 RTP/AVP 96"));
        assertThrows(ServiceException.class, () -> service.publish(ID, "v=0\r\nm=audio 9 RTP/AVP 111\r\na=rtpmap:111 opus/48000/2"));
        verifyNoInteractions(media);
    }
    @Test void noDeviceReceiveAddressCannotPretendToSpeak() {
        assertThrows(ServiceException.class, () -> service.speak(ID));
        verifyNoInteractions(media);
    }
    @Test void verifiedDeviceAudioWaitsForActualBytesAndUsesOnlyPrivateRelay() {
        op.setRemoteHost("192.168.1.41").setRemotePort(15066).setSsrc("0200000001");
        when(media.streamExists(any(), eq("app-talk"), eq(op.getMobileTalkStream()))).thenReturn(true);
        when(cameraAudio.enabled(op)).thenReturn(true);
        when(cameraAudio.prepare(eq(op), any(), any())).thenReturn(32000);
        when(cameraAudio.relayHost()).thenReturn("172.25.0.26");
        service.speak(ID);
        var order = inOrder(cameraAudio, media);
        order.verify(cameraAudio).prepare(eq(op), any(), any());
        order.verify(media).startMicrophoneRtp(any(), eq("app-talk"), eq(op.getMobileTalkStream()), eq("0200000001"), eq("172.25.0.26"), eq(32000), eq(false));
        order.verify(cameraAudio).awaitAudio(ID);
        assertEquals("0200000001", op.getRemoteSsrc());
        verify(media, never()).startMicrophoneRtp(any(), any(), any(), any(), eq("192.168.1.41"), anyInt(), anyBoolean());
    }
}

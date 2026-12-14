package com.mlr.module.iot.service.video.source;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.mlr.framework.common.exception.ServiceException;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.common.biz.system.permission.PermissionCommonApi;
import com.mlr.framework.security.core.LoginUser;
import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoSessionRespVO;
import com.mlr.module.iot.controller.admin.video.source.vo.VideoStreamProxySaveReqVO;
import com.mlr.module.iot.controller.admin.video.source.vo.VideoStreamPushSaveReqVO;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.dal.dataobject.video.source.VideoStreamProxyDO;
import com.mlr.module.iot.dal.dataobject.video.source.VideoStreamPushDO;
import com.mlr.module.iot.dal.mysql.video.source.VideoStreamProxyMapper;
import com.mlr.module.iot.dal.mysql.video.source.VideoStreamPushMapper;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;
import com.mlr.module.iot.service.video.runtime.VideoOperation;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeService;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeStore;
import com.mlr.module.iot.service.video.runtime.VideoZlmClient;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.core.context.SecurityContextHolder;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import java.util.Map;

/**
 * 推流与拉流代理回归。
 *
 * <p>回调密钥本身的校验在 {@code VideoRuntimeServiceTest} 覆盖，这里盯的是来源侧的判断：
 * 未登记的推流不许进、流标识不许和国标流打架、按需拉流该拉该停。
 */
class VideoStreamSourceServiceTest {

    VideoStreamPushMapper pushMapper;
    VideoStreamProxyMapper proxyMapper;
    VideoMediaServerService nodes;
    VideoZlmClient media;
    VideoRuntimeService runtime;
    VideoRuntimeProperties props;
    PermissionCommonApi permissions;
    VideoRuntimeStore store;
    VideoRuntimeStore secondStore;
    VideoStreamSourceServiceImpl service;
    VideoMediaServerDO node;

    @BeforeEach
    void setup() {
        TenantContextHolder.setTenantId(1L);
        SecurityFrameworkUtils.setLoginUser(new LoginUser().setId(10L).setTenantId(1L).setUserType(2), new org.springframework.mock.web.MockHttpServletRequest());
        pushMapper = mock(VideoStreamPushMapper.class);
        proxyMapper = mock(VideoStreamProxyMapper.class);
        nodes = mock(VideoMediaServerService.class);
        media = mock(VideoZlmClient.class);
        runtime = mock(VideoRuntimeService.class);
        permissions = mock(PermissionCommonApi.class);
        when(permissions.hasAnyPermissions(anyLong(), any())).thenReturn(CommonResult.success(true));
        store = mock(VideoRuntimeStore.class);
        var locks = new java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.locks.ReentrantLock>();
        doAnswer(call -> {
            String key = call.getArgument(0);
            java.util.function.Supplier<?> action = call.getArgument(1);
            var lock = locks.computeIfAbsent(key, ignored -> new java.util.concurrent.locks.ReentrantLock());
            lock.lock();
            try { return action.get(); } finally { lock.unlock(); }
        }).when(store).locked(anyString(), any());
        secondStore = store;
        props = new VideoRuntimeProperties();
        props.setEnabled(true);
        props.setHookSecret("01234567890123456789012345678901");
        node =
                new VideoMediaServerDO()
                        .setId(4L)
                        .setEnabled(true)
                        .setStreamHost("10.0.0.2")
                        .setHttpPort(8080);
        when(nodes.getMediaServer(4L)).thenReturn(node);
        when(nodes.chooseMediaServer(any())).thenReturn(node);
        when(runtime.verifyHookNode(eq(props.getHookSecret()), eq(4L), any())).thenReturn(node);
        when(runtime.verifyHookNode(eq("wrong"), anyLong(), any()))
                .thenThrow(new ServiceException(403, "视频网关认证失败"));
        when(runtime.playUrls(any(), anyString(), anyString()))
                .thenAnswer(
                        call ->
                                Map.of(
                                        "flv",
                                        "http://10.0.0.2:8080/"
                                                + call.getArgument(1)
                                                + "/"
                                                + call.getArgument(2)
                                                + ".live.flv",
                                        "rtc",
                                        "http://10.0.0.2:8080/index/api/webrtc?app="
                                                + call.getArgument(1)
                                                + "&stream="
                                                + call.getArgument(2)
                                                + "&type=play"));
        service =
                new VideoStreamSourceServiceImpl(
                        pushMapper, proxyMapper, nodes, media, runtime, props, permissions, store);
    }

    @AfterEach
    void clear() {
        TenantContextHolder.clear();
        SecurityContextHolder.clearContext();
    }

    /** rtp 应用留给国标收流：来源流占了它会把设备流顶掉。 */
    @Test
    void gbApplicationNameIsReserved() {
        VideoStreamPushSaveReqVO req = new VideoStreamPushSaveReqVO();
        req.setName("门口枪机");
        req.setApp("rtp");
        req.setStream("abc");
        assertThrows(ServiceException.class, () -> service.createStreamPush(req));
        verifyNoInteractions(pushMapper);
    }

    /** 媒体节点上一个 app/stream 只有一路流，别的租户占了也不能再建。 */
    @Test
    void streamKeyIsUniqueAcrossTenants() {
        VideoStreamPushDO other = new VideoStreamPushDO();
        other.setId(9L);
        other.setTenantId(2L);
        when(pushMapper.selectByStream("live", "gate")).thenReturn(other);
        VideoStreamProxySaveReqVO req = new VideoStreamProxySaveReqVO();
        req.setName("代理");
        req.setApp("live");
        req.setStream("gate");
        req.setSrcUrl("rtsp://10.0.0.30/live");
        assertThrows(ServiceException.class, () -> service.createStreamProxy(req));
        verify(proxyMapper, never()).insert(any(VideoStreamProxyDO.class));
    }

    /** 没登记的推流一律拒绝，否则任何人都能凭空推一路流进来。 */
    @Test
    void unregisteredPublishIsRejected() {
        assertThrows(
                ServiceException.class,
                () ->
                        service.publishAuth(
                                props.getHookSecret(), 4L, "node-1", "live", "gate", null));
        verify(pushMapper, never()).updateById(any(VideoStreamPushDO.class));
    }

    /** 登记了密钥就必须带对签名；签名对了才标记为正在推流。 */
    @Test
    void publishRequiresMatchingSign() {
        var entity = push();
        when(pushMapper.selectByStream("live", "gate")).thenReturn(entity);
        when(pushMapper.selectById(5L)).thenReturn(entity);
        assertThrows(
                ServiceException.class,
                () ->
                        service.publishAuth(
                                props.getHookSecret(), 4L, "node-1", "live", "gate", "sign=bad"));
        verify(pushMapper, never()).updateById(any(VideoStreamPushDO.class));

        Map<String, Object> result =
                service.publishAuth(
                        props.getHookSecret(), 4L, "node-1", "live", "gate", "sign=push-key");
        assertEquals(0, result.get("code"));
        assertEquals(Boolean.TRUE, result.get("enable_audio"));
        verify(pushMapper).updateById(argThat((VideoStreamPushDO item) -> Boolean.TRUE.equals(item.getPushing())));
    }

    /**
     * 国标流是平台为点播会话打开的收流端口产生的，不在推流登记表里：有对应会话就放行。
     *
     * <p>dev 实机复现：此前一律按「未登记推流」拒绝，摄像头的流一到媒体节点就被断开，预览永远停在「正在连接」。
     */
    @Test
    void gbPublishOfActiveSessionIsAccepted() {
        when(runtime.gbPublishKind(4L, "34020000001320000088_34020000001320000008"))
                .thenReturn(VideoOperation.Kind.PREVIEW);
        Map<String, Object> result =
                service.publishAuth(
                        props.getHookSecret(), 4L, "node-1", "rtp",
                        "34020000001320000088_34020000001320000008", null);
        assertEquals(0, result.get("code"));
        assertEquals(Boolean.FALSE, result.get("rtmp_demand"));
        verifyNoInteractions(pushMapper);
    }

    /** 回放和下载保留媒体节点原有的按需封装策略。 */
    @ParameterizedTest
    @ValueSource(strings = {"PLAYBACK", "DOWNLOAD"})
    void nonPreviewGbPublishKeepsNodeMuxingPolicy(String kind) {
        when(runtime.gbPublishKind(4L, "device_recording")).thenReturn(VideoOperation.Kind.valueOf(kind));

        Map<String, Object> result = service.publishAuth(
                props.getHookSecret(), 4L, "node-1", "rtp", "device_recording", null);

        assertEquals(0, result.get("code"));
        assertFalse(result.containsKey("rtmp_demand"));
    }

    /** 派生流必须走发布令牌校验，不能借用原国标流的匿名准入。 */
    @Test
    void transcodePublishRequiresDedicatedAuthorization() {
        when(runtime.isTranscodeStream(4L, "rtp", "derived_h264")).thenReturn(true);
        Map<String, Object> result = service.publishAuth(
                props.getHookSecret(), 4L, "node-1", "rtp", "derived_h264", "token=publish-token");
        assertEquals(0, result.get("code"));
        verify(runtime).authorizeTranscodePublish(props.getHookSecret(), 4L, "rtp", "derived_h264", "publish-token");
        assertFalse(result.containsKey("rtmp_demand"));
        verify(runtime, never()).gbPublishKind(anyLong(), anyString());
        verifyNoInteractions(pushMapper);
    }

    @Test
    void rejectedTranscodePublishCannotFallbackToAnonymousGb() {
        when(runtime.isTranscodeStream(4L, "rtp", "derived_h264")).thenReturn(true);
        when(runtime.gbPublishKind(4L, "derived_h264")).thenReturn(VideoOperation.Kind.PREVIEW);
        doThrow(new ServiceException(403, "转码发布凭据无效"))
                .when(runtime).authorizeTranscodePublish(props.getHookSecret(), 4L, "rtp", "derived_h264", null);
        assertThrows(ServiceException.class, () -> service.publishAuth(
                props.getHookSecret(), 4L, "node-1", "rtp", "derived_h264", null));
        verify(runtime, never()).gbPublishKind(anyLong(), anyString());
        verifyNoInteractions(pushMapper);
    }

    /** 没有对应会话的国标流照样拒绝，不能因为走了收流端口就当成可信来源。 */
    @Test
    void gbPublishWithoutSessionIsRejected() {
        assertThrows(
                ServiceException.class,
                () ->
                        service.publishAuth(
                                props.getHookSecret(), 4L, "node-1", "rtp",
                                "34020000001320000088_34020000001320000008", null));
        verifyNoInteractions(pushMapper);
    }

    /** 回调密钥不对时，来源侧不做任何判断也不写库。 */
    @Test
    void wrongHookSecretNeverReachesDatabase() {
        assertThrows(
                ServiceException.class,
                () -> service.publishAuth("wrong", 4L, "node-1", "live", "gate", null));
        verifyNoInteractions(pushMapper, media);
    }

    /** 流不存在时，按需拉流的代理被拉起并登记实际承载节点。 */
    @Test
    void onDemandProxyIsPulledWhenStreamMissing() {
        var entity = proxy(true);
        when(proxyMapper.selectByStream("live", "gate")).thenReturn(entity);
        when(proxyMapper.selectById(6L)).thenReturn(entity);
        assertTrue(service.pullOnDemand(props.getHookSecret(), 4L, "node-1", "live", "gate"));
        verify(media).addStreamProxy(node, "live", "gate", "rtsp://10.0.0.30/live", 0, 5000, true, false);
        verify(proxyMapper).updateById(argThat((VideoStreamProxyDO item) -> Boolean.TRUE.equals(item.getPulling())));
    }

    /** 关闭按需拉流的代理不在流不存在时自动拉起，避免把停用的源悄悄拉活。 */
    @Test
    void alwaysOnProxyIsNotPulledByStreamNotFound() {
        when(proxyMapper.selectByStream("live", "gate")).thenReturn(proxy(false));
        assertFalse(service.pullOnDemand(props.getHookSecret(), 4L, "node-1", "live", "gate"));
        verifyNoInteractions(media);
    }

    /** 无人观看：按需拉流的代理关掉，推流来源保持，不去切断还在推的推流端。 */
    @Test
    void noneReaderClosesProxyButKeepsPush() {
        var entity = proxy(true);
        entity.setPulling(true);
        entity.setRunningMediaServerId(4L);
        when(proxyMapper.selectByStream("live", "gate")).thenReturn(entity);
        when(proxyMapper.selectById(6L)).thenReturn(entity);
        assertTrue(service.noneReader(props.getHookSecret(), 4L, "live", "gate"));
        verify(proxyMapper).updateById(argThat((VideoStreamProxyDO item) -> Boolean.FALSE.equals(item.getPulling())));

        when(pushMapper.selectByStream("live", "push")).thenReturn(push());
        assertFalse(service.noneReader(props.getHookSecret(), 4L, "live", "push"));
    }

    /** 推流已断而离流回调没到时，播放要如实失败，不给页面一个放不出来的地址。 */
    @Test
    void playFailsWhenPushIsNotAliveOnNode() {
        VideoStreamPushDO entity = push();
        entity.setPushing(true);
        entity.setMediaServerId(4L);
        when(pushMapper.selectById(5L)).thenReturn(entity);
        when(media.streamExists(node, "live", "gate")).thenReturn(false);
        assertThrows(ServiceException.class, () -> service.play("PUSH", 5L));
        verify(pushMapper).updateById(argThat((VideoStreamPushDO item) -> Boolean.FALSE.equals(item.getPushing())));
    }

    /** 播放令牌只对这一路流、这个租户有效，换一路流即失效。 */
    @Test
    void playTokenIsBoundToStreamAndTenant() {
        VideoStreamPushDO entity = push();
        entity.setPushing(true);
        entity.setMediaServerId(4L);
        when(pushMapper.selectById(5L)).thenReturn(entity);
        when(pushMapper.selectByStream("live", "gate")).thenReturn(entity);
        when(media.streamExists(node, "live", "gate")).thenReturn(true);

        VideoSessionRespVO session = service.play("PUSH", 5L);
        String token = session.getPlayUrls().get("flv").split("token=")[1];
        assertTrue(session.getPlayUrls().get("rtc").endsWith("type=play&token=" + token),
                "自带查询串的地址追加令牌要用 &");
        assertDoesNotThrow(
                () -> service.authorizePlay(props.getHookSecret(), 4L, "live", "gate", token));
        assertThrows(
                ServiceException.class,
                () -> service.authorizePlay(props.getHookSecret(), 4L, "live", "other", token));
    }

    /** 浏览器凭据必须绑定实际登录用户、来源编号和承载节点。 */
    @Test
    void browserTokenCarriesTrustedOwnerAndResource() {
        readyPush();
        String token = service.play("PUSH", 5L).getPlayUrls().get("flv").split("token=")[1];
        var claims = cn.hutool.jwt.JWTUtil.parseToken(token).getPayloads();
        assertEquals(10L, claims.getLong("user"));
        assertEquals(5L, claims.getLong("resourceId"));
        assertEquals("PUSH", claims.getStr("sourceType"));
        assertEquals(4L, claims.getLong("node"));
    }

    /** 无登录身份不能借内部来源方法签发浏览器凭据。 */
    @Test
    void anonymousCallerCannotIssueBrowserToken() {
        readyPush();
        SecurityContextHolder.clearContext();
        assertThrows(ServiceException.class, () -> service.play("PUSH", 5L));
        verifyNoInteractions(media);
    }

    /** 旧版令牌没有用户归属，必须拒绝，不能默认补成回调身份。 */
    @Test
    void legacyTokenWithoutUserIsRejected() {
        readyPush();
        String token = cn.hutool.jwt.JWTUtil.createToken(
                Map.of("aud", "iot-video-source-play", "sub", "live/gate", "tenant", 1L,
                        "exp", Instant.now().getEpochSecond() + props.getPlayTokenSeconds()),
                props.getHookSecret().getBytes(StandardCharsets.UTF_8));
        assertThrows(ServiceException.class,
                () -> service.authorizePlay(props.getHookSecret(), 4L, "live", "gate", token));
    }

    /** 同租户的不同媒体节点也不能使用原节点的播放凭据。 */
    @Test
    void browserTokenCannotMoveToAnotherNode() {
        readyPush();
        String token = service.play("PUSH", 5L).getPlayUrls().get("flv").split("token=")[1];
        assertThrows(ServiceException.class,
                () -> service.authorizePlay(props.getHookSecret(), 9L, "live", "gate", token));
    }

    /** 匿名回调按签名用户复查权限，撤权和权限服务异常都拒绝并还原原上下文。 */
    @Test
    void revokedPermissionAndRpcFailureRestoreAnonymousContext() {
        readyPush();
        String token = service.play("PUSH", 5L).getPlayUrls().get("flv").split("token=")[1];
        SecurityContextHolder.clearContext();
        TenantContextHolder.setTenantId(99L);
        TenantContextHolder.setIgnore(true);
        doAnswer(call -> {
            assertEquals(1L, TenantContextHolder.getTenantId());
            assertFalse(TenantContextHolder.isIgnore());
            assertNull(SecurityFrameworkUtils.getLoginUserId());
            return CommonResult.success(false);
        }).when(permissions).hasAnyPermissions(10L, "iot:video-stream-push:play");
        assertThrows(ServiceException.class,
                () -> service.authorizePlay(props.getHookSecret(), 4L, "live", "gate", token));
        assertEquals(99L, TenantContextHolder.getTenantId());
        assertTrue(TenantContextHolder.isIgnore());
        assertNull(SecurityFrameworkUtils.getLoginUserId());
        doThrow(new IllegalStateException("权限服务不可用")).when(permissions)
                .hasAnyPermissions(10L, "iot:video-stream-push:play");
        assertThrows(ServiceException.class,
                () -> service.authorizePlay(props.getHookSecret(), 4L, "live", "gate", token));
        assertEquals(99L, TenantContextHolder.getTenantId());
        assertTrue(TenantContextHolder.isIgnore());
        assertNull(SecurityFrameworkUtils.getLoginUserId());
    }

    /** 同一流名重新登记不能复用原来源令牌；删除或归属变化也立即拒绝新连接。 */
    @Test
    void deletedOrMovedResourceIsRejected() {
        readyPush();
        String token = service.play("PUSH", 5L).getPlayUrls().get("flv").split("token=")[1];
        var entity = pushMapper.selectById(5L);
        entity.setDeleted(true);
        assertThrows(ServiceException.class,
                () -> service.authorizePlay(props.getHookSecret(), 4L, "live", "gate", token));
        entity.setDeleted(false);
        entity.setTenantId(2L);
        assertThrows(ServiceException.class,
                () -> service.authorizePlay(props.getHookSecret(), 4L, "live", "gate", token));
        when(pushMapper.selectById(5L)).thenReturn(null);
        assertThrows(ServiceException.class,
                () -> service.authorizePlay(props.getHookSecret(), 4L, "live", "gate", token));
    }

    /** 重取流前已撤权时，不能启动代理或调用媒体服务。 */
    @Test
    void deniedBrowserCannotRestartSource() {
        doReturn(CommonResult.success(false)).when(permissions).hasAnyPermissions(10L, "iot:video-stream-proxy:play");
        assertThrows(ServiceException.class, () -> service.play("PROXY", 6L));
        verifyNoInteractions(media, proxyMapper);
    }

    /** 可信级联就绪路径不借系统审计身份生成浏览器令牌。 */
    @Test
    void cascadePreparationDoesNotIssueBrowserCredential() {
        readyPush();
        SecurityContextHolder.clearContext();
        assertDoesNotThrow(() -> service.prepareForCascade("PUSH", 5L));
        verify(media).streamExists(node, "live", "gate");
        verify(runtime, never()).playUrls(any(), anyString(), anyString());
        verifyNoInteractions(permissions);
        var entity = pushMapper.selectById(5L);
        entity.setTenantId(2L);
        assertThrows(ServiceException.class, () -> service.prepareForCascade("PUSH", 5L));
    }

    /** 代理节点已有真实流时，修复迟到离流状态后新凭据才能通过匿名回调。 */
    @Test
    void existingProxyStreamRepairsStateBeforeAnonymousAuthorization() {
        var entity = proxy(true);
        entity.setMediaServerId(4L);
        when(proxyMapper.selectById(6L)).thenReturn(entity);
        when(media.streamExists(node, "live", "gate")).thenReturn(true);
        doAnswer(call -> {
            VideoStreamProxyDO update = call.getArgument(0);
            entity.setPulling(update.getPulling());
            entity.setRunningMediaServerId(update.getRunningMediaServerId());
            return 1;
        }).when(proxyMapper).updateById(any(VideoStreamProxyDO.class));
        String token = service.play("PROXY", 6L).getPlayUrls().get("flv").split("token=")[1];
        assertTrue(entity.getPulling());
        assertEquals(4L, entity.getRunningMediaServerId());
        SecurityContextHolder.clearContext();
        TenantContextHolder.clear();
        doAnswer(call -> {
            assertEquals(1L, TenantContextHolder.getTenantId());
            assertFalse(TenantContextHolder.isIgnore());
            assertNull(SecurityFrameworkUtils.getLoginUserId());
            return CommonResult.success(true);
        }).when(permissions).hasAnyPermissions(10L, "iot:video-stream-proxy:play");
        var hook = new com.mlr.module.iot.api.video.VideoMediaHookApi(runtime, service,
                mock(com.mlr.module.iot.service.video.platform.VideoPlatformRuntimeService.class));
        assertEquals(0, hook.play(4L, props.getHookSecret(),
                Map.of("app", "live", "stream", "gate", "params", "token=" + token)).get("code"));
        assertNull(TenantContextHolder.getTenantId());
        assertFalse(TenantContextHolder.isIgnore());
        assertNull(SecurityFrameworkUtils.getLoginUserId());
        entity.setPulling(false);
        assertThrows(ServiceException.class,
                () -> service.authorizePlay(props.getHookSecret(), 4L, "live", "gate", token));
        entity.setPulling(true);
        entity.setEnabled(false);
        assertThrows(ServiceException.class,
                () -> service.authorizePlay(props.getHookSecret(), 4L, "live", "gate", token));
        verify(media, never()).addStreamProxy(any(), any(), any(), any(), anyInt(), anyInt(), anyBoolean(), anyBoolean());
    }

    /** 两个服务实例的取流修复与停止共用来源锁，迟到取流不能覆盖停止结果。 */
    @ParameterizedTest
    @ValueSource(strings = {"停止", "删除"})
    void concurrentProxyStopCannotBeOverwrittenByLateReadyState(String action) throws Exception {
        var entity = proxy(true);
        entity.setMediaServerId(4L);
        when(proxyMapper.selectById(6L)).thenReturn(entity);
        doAnswer(call -> {
            VideoStreamProxyDO update = call.getArgument(0);
            entity.setPulling(update.getPulling());
            entity.setRunningMediaServerId(update.getRunningMediaServerId());
            return 1;
        }).when(proxyMapper).updateById(any(VideoStreamProxyDO.class));
        doAnswer(call -> { entity.setDeleted(true); return 1; }).when(proxyMapper).deleteById(6L);
        var entered = new java.util.concurrent.CountDownLatch(1);
        var continueRead = new java.util.concurrent.CountDownLatch(1);
        var stopping = new java.util.concurrent.CountDownLatch(1);
        var closed = new java.util.concurrent.CountDownLatch(1);
        doAnswer(call -> {
            entered.countDown();
            if (!continueRead.await(5, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("取流回归等待超时");
            return true;
        }).when(media).streamExists(node, "live", "gate");
        doAnswer(call -> { closed.countDown(); return null; }).when(media).closeStream(node, "live", "gate");
        var second = new VideoStreamSourceServiceImpl(pushMapper, proxyMapper, nodes, media, runtime, props, permissions, secondStore);
        var workers = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var playing = workers.submit(() -> {
                TenantContextHolder.setTenantId(1L);
                SecurityFrameworkUtils.setLoginUser(new LoginUser().setId(10L).setTenantId(1L).setUserType(2), new org.springframework.mock.web.MockHttpServletRequest());
                try { return service.play("PROXY", 6L); }
                finally { TenantContextHolder.clear(); SecurityContextHolder.clearContext(); }
            });
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            var stopped = workers.submit(() -> {
                TenantContextHolder.setTenantId(1L);
                stopping.countDown();
                try {
                    if ("删除".equals(action)) second.deleteStreamProxy(6L);
                    else second.stopStreamProxy(6L);
                }
                finally { TenantContextHolder.clear(); }
            });
            assertTrue(stopping.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertFalse(closed.await(300, java.util.concurrent.TimeUnit.MILLISECONDS), "取流提交前停止不得穿过同一来源锁");
            continueRead.countDown();
            String token = playing.get(5, java.util.concurrent.TimeUnit.SECONDS).getPlayUrls().get("flv").split("token=")[1];
            stopped.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertFalse(entity.getPulling());
            assertNull(entity.getRunningMediaServerId());
            assertThrows(ServiceException.class,
                    () -> service.authorizePlay(props.getHookSecret(), 4L, "live", "gate", token));
        } finally {
            continueRead.countDown();
            workers.shutdownNow();
            assertTrue(workers.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS));
        }
    }

    /** 专用 Redis 的独立客户端复验同来源停止与删除，媒体与数据库仍为替身。 */
    @ParameterizedTest
    @ValueSource(strings = {"停止", "删除"})
    @EnabledIfEnvironmentVariable(named = "IOT_VIEWER_TEST_REDIS_URL", matches = "redis://127\\.0\\.0\\.1:16386")
    void isolatedRedisSerializesProxyReadyWithStopAndDelete(String action) throws Exception {
        var firstClient = isolatedRedisClient();
        var secondClient = isolatedRedisClient();
        try {
            assertNotSame(firstClient, secondClient);
            store = new com.mlr.module.iot.service.video.runtime.VideoRedisRuntimeStore(firstClient);
            secondStore = new com.mlr.module.iot.service.video.runtime.VideoRedisRuntimeStore(secondClient);
            service = new VideoStreamSourceServiceImpl(pushMapper, proxyMapper, nodes, media, runtime, props, permissions, store);
            concurrentProxyStopCannotBeOverwrittenByLateReadyState(action);
        } finally {
            firstClient.shutdown();
            secondClient.shutdown();
        }
    }

    /** 真 Redis 验证失败释放、不同来源互不阻塞，以及客户端丢失后看门狗租期接管。 */
    @Test
    @EnabledIfEnvironmentVariable(named = "IOT_VIEWER_TEST_REDIS_URL", matches = "redis://127\\.0\\.0\\.1:16386")
    void isolatedRedisRecoversOwnerFailureWithoutBlockingOtherSources() throws Exception {
        var firstClient = isolatedRedisClient();
        var secondClient = isolatedRedisClient();
        var workers = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var firstStore = new com.mlr.module.iot.service.video.runtime.VideoRedisRuntimeStore(firstClient);
            var nextStore = new com.mlr.module.iot.service.video.runtime.VideoRedisRuntimeStore(secondClient);
            assertThrows(IllegalStateException.class, () -> firstStore.locked("source:1:PROXY:failure", () -> {
                throw new IllegalStateException("模拟请求失败");
            }));
            assertTrue(nextStore.locked("source:1:PROXY:failure", () -> true));
            String key = "iot:video:runtime:lock:source:1:PROXY:6";
            var held = firstClient.getLock(key);
            held.lock();
            long leaseMillis = held.remainTimeToLive();
            assertTrue(leaseMillis > 0 && leaseMillis <= firstClient.getConfig().getLockWatchdogTimeout());
            assertTrue(nextStore.locked("source:1:PROXY:7", () -> true));
            assertTrue(nextStore.locked("source:2:PROXY:6", () -> true));
            firstClient.shutdown();
            var entered = new java.util.concurrent.CountDownLatch(1);
            var takeover = workers.submit(() -> {
                entered.countDown();
                return nextStore.locked("source:1:PROXY:6", () -> true);
            });
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertThrows(java.util.concurrent.TimeoutException.class,
                    () -> takeover.get(300, java.util.concurrent.TimeUnit.MILLISECONDS));
            assertTrue(takeover.get(40, java.util.concurrent.TimeUnit.SECONDS));
            assertFalse(secondClient.getLock(key).isLocked());
        } finally {
            workers.shutdownNow();
            if (!firstClient.isShutdown()) firstClient.shutdown();
            secondClient.shutdown();
            assertTrue(workers.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS));
        }
    }

    private org.redisson.api.RedissonClient isolatedRedisClient() {
        var config = new org.redisson.config.Config();
        config.useSingleServer()
                .setAddress(System.getenv("IOT_VIEWER_TEST_REDIS_URL"))
                .setNameMapper(new org.redisson.config.NameMapper() {
                    private final String prefix = "mlr-video-source-regression-20261007:";
                    public String map(String name) { return prefix + name; }
                    public String unmap(String name) { return name.startsWith(prefix) ? name.substring(prefix.length()) : name; }
                });
        return org.redisson.Redisson.create(config);
    }

    @Test
    void oldNodeCallbacksCannotStopProxyOnNewNode() {
        var entity = proxy(true);
        entity.setPulling(true);
        entity.setRunningMediaServerId(8L);
        when(proxyMapper.selectByStream("live", "gate")).thenReturn(entity);
        when(proxyMapper.selectById(6L)).thenReturn(entity);
        service.streamChanged(props.getHookSecret(), 4L, null, "live", "gate", false);
        assertFalse(service.noneReader(props.getHookSecret(), 4L, "live", "gate"));
        verify(proxyMapper, never()).updateById(any(VideoStreamProxyDO.class));
    }

    @Test
    void oldNodeUnregisterCannotStopPushOnNewNode() {
        var entity = push();
        entity.setPushing(true);
        entity.setMediaServerId(8L);
        when(pushMapper.selectByStream("live", "gate")).thenReturn(entity);
        when(pushMapper.selectById(5L)).thenReturn(entity);
        service.streamChanged(props.getHookSecret(), 4L, null, "live", "gate", false);
        verify(pushMapper, never()).updateById(any(VideoStreamPushDO.class));
    }

    @Test
    void removedProxyIsNotWrittenByCallbackUsingOldLookup() {
        var entity = proxy(true);
        entity.setPulling(true);
        entity.setRunningMediaServerId(4L);
        when(proxyMapper.selectByStream("live", "gate")).thenReturn(entity);
        when(proxyMapper.selectById(6L)).thenReturn(null);
        service.streamChanged(props.getHookSecret(), 4L, null, "live", "gate", false);
        verify(proxyMapper, never()).updateById(any(VideoStreamProxyDO.class));
        verify(store).locked(eq("source:1:PROXY:6"), any());
    }

    @Test
    void oldPushLookupCannotAuthorizeChangedKey() {
        var previous = push();
        var current = push();
        current.setPushKey("changed-key");
        when(pushMapper.selectByStream("live", "gate")).thenReturn(previous);
        when(pushMapper.selectById(5L)).thenReturn(current);
        assertThrows(ServiceException.class, () -> service.publishAuth(
                props.getHookSecret(), 4L, null, "live", "gate", "sign=push-key"));
        verify(pushMapper, never()).updateById(any(VideoStreamPushDO.class));
    }

    @Test
    void oldProxyLookupCannotPullDeletedSource() {
        when(proxyMapper.selectByStream("live", "gate")).thenReturn(proxy(true));
        when(proxyMapper.selectById(6L)).thenReturn(null);
        assertFalse(service.pullOnDemand(props.getHookSecret(), 4L, null, "live", "gate"));
        verifyNoInteractions(media);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void currentNodeProxyCallbackStillUpdatesState(boolean registered) {
        var entity = proxy(true);
        entity.setPulling(true);
        entity.setRunningMediaServerId(4L);
        when(proxyMapper.selectByStream("live", "gate")).thenReturn(entity);
        when(proxyMapper.selectById(6L)).thenReturn(entity);
        service.streamChanged(props.getHookSecret(), 4L, null, "live", "gate", registered);
        verify(proxyMapper).updateById(argThat((VideoStreamProxyDO update) ->
                Boolean.valueOf(registered).equals(update.getPulling())
                        && java.util.Objects.equals(registered ? 4L : null, update.getRunningMediaServerId())));
        verify(store).locked(eq("source:1:PROXY:6"), any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void currentNodePushCallbackStillUpdatesState(boolean registered) {
        var entity = push();
        entity.setPushing(true);
        entity.setMediaServerId(4L);
        when(pushMapper.selectByStream("live", "gate")).thenReturn(entity);
        when(pushMapper.selectById(5L)).thenReturn(entity);
        service.streamChanged(props.getHookSecret(), 4L, null, "live", "gate", registered);
        verify(pushMapper).updateById(argThat((VideoStreamPushDO update) ->
                Boolean.valueOf(registered).equals(update.getPushing())
                        && java.util.Objects.equals(registered ? 4L : null, update.getMediaServerId())));
        verify(store).locked(eq("source:1:PUSH:5"), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"deleted", "disabled", "moved", "tenant", "node"})
    void changedProxyLookupCannotStartOldMedia(String change) {
        var previous = proxy(true);
        var current = proxy(true);
        switch (change) {
            case "deleted" -> current.setDeleted(true);
            case "disabled" -> current.setEnabled(false);
            case "moved" -> current.setStream("changed");
            case "tenant" -> current.setTenantId(2L);
            case "node" -> current.setRunningMediaServerId(8L);
            default -> fail("未知用例");
        }
        when(proxyMapper.selectByStream("live", "gate")).thenReturn(previous);
        when(proxyMapper.selectById(6L)).thenReturn(current);
        assertFalse(service.pullOnDemand(props.getHookSecret(), 4L, null, "live", "gate"));
        verifyNoInteractions(media);
        assertEquals(1L, TenantContextHolder.getTenantId());
    }

    private void readyPush() {
        VideoStreamPushDO entity = push();
        entity.setPushing(true);
        entity.setMediaServerId(4L);
        when(pushMapper.selectById(5L)).thenReturn(entity);
        when(pushMapper.selectByStream("live", "gate")).thenReturn(entity);
        when(media.streamExists(node, "live", "gate")).thenReturn(true);
    }

    private VideoStreamPushDO push() {
        VideoStreamPushDO entity = new VideoStreamPushDO();
        entity.setId(5L);
        entity.setTenantId(1L);
        entity.setName("门口枪机");
        entity.setApp("live");
        entity.setStream("gate");
        entity.setPushKey("push-key");
        entity.setEnableAudio(true);
        entity.setEnableMp4(false);
        entity.setPushing(false);
        return entity;
    }

    private VideoStreamProxyDO proxy(boolean onDemand) {
        VideoStreamProxyDO entity = new VideoStreamProxyDO();
        entity.setId(6L);
        entity.setTenantId(1L);
        entity.setName("代理");
        entity.setApp("live");
        entity.setStream("gate");
        entity.setSrcUrl("rtsp://10.0.0.30/live");
        entity.setProxyType("default");
        entity.setRtspType("tcp");
        entity.setTimeoutMs(5000);
        entity.setEnableAudio(true);
        entity.setEnableMp4(false);
        entity.setPullOnDemand(onDemand);
        entity.setEnabled(true);
        entity.setPulling(false);
        return entity;
    }
}

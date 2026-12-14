package com.mlr.module.iot.service.video.runtime;

import com.mlr.framework.common.biz.system.permission.PermissionCommonApi;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.service.video.channel.VideoChannelService;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;
import org.junit.jupiter.api.*;
import org.springframework.security.access.AccessDeniedException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FenceVideoSourceServiceTest {
    final VideoChannelService channels=mock(VideoChannelService.class);
    final VideoRuntimeService runtime=mock(VideoRuntimeService.class);
    final VideoRuntimeStore store=mock(VideoRuntimeStore.class);
    final VideoMediaServerService nodes=mock(VideoMediaServerService.class);
    final VideoZlmClient media=mock(VideoZlmClient.class);
    final PermissionCommonApi permissions=mock(PermissionCommonApi.class);
    final VideoRuntimeProperties properties=new VideoRuntimeProperties();
    final FenceVideoSourceService service=new FenceVideoSourceService(channels,runtime,store,nodes,media,properties,permissions);
    @BeforeEach void setup(){properties.setHookSecret("fence-source-test-secret-"+"x".repeat(32));TenantContextHolder.setTenantId(124L);when(permissions.hasAnyPermissions(eq(251L),any(String[].class))).thenReturn(CommonResult.success(true));
        var channel=new VideoChannelDO();channel.setId(42L);channel.setDeviceId(3L);channel.setGbChannelId("14000000001320000001");channel.setName("原通道");channel.setCustomName("场所东门");when(channels.getChannel(42L)).thenReturn(channel);}
    @AfterEach void clear(){TenantContextHolder.clear();}
    @Test void durableSourceIsDeterministicButBoundToTenantUserChannelAndBindingRevision(){
        var token=service.sourceToken(251,42);assertEquals(token,service.sourceToken(251,42));
        var scope=service.verify(token);assertEquals(124,scope.tenant());assertEquals(251,scope.user());assertEquals(42,scope.camera());
        assertThrows(AccessDeniedException.class,()->service.verify("x"+token));
        TenantContextHolder.setTenantId(125L);assertNotEquals(token,service.sourceToken(251,42));
        assertEquals("场所东门",service.name(channels.getChannel(42L)));
        var before=service.revision(channels.getChannel(42L));channels.getChannel(42L).setDeviceId(4L);assertNotEquals(before,service.revision(channels.getChannel(42L)));
        verifyNoInteractions(runtime,store,nodes,media);
    }
    @Test void removedConfigurationPermissionStopsSourceIssuingBeforeAnyStreamIsStarted(){
        when(permissions.hasAnyPermissions(251L,"safety:fence:configure")).thenReturn(CommonResult.success(false));
        assertThrows(AccessDeniedException.class,()->service.sourceToken(251,42));verifyNoInteractions(runtime,store,nodes,media);verify(channels,never()).getChannel(anyLong());
    }

    @Test
    void warehouseAnalysisStopsBeforeAcquiringAViewerWhenTheChannelMoves() {
        var channel = channels.getChannel(42L).setDeptId(100L);
        channel.setTenantId(124L);
        String token = service.warehouseSourceToken(channel);
        assertEquals(-42, service.verify(token).user());
        assertEquals(100L, service.verify(token).dept());
        channel.setDeptId(200L);

        assertThrows(AccessDeniedException.class, () -> service.stream(token, new java.io.ByteArrayOutputStream()));
        verifyNoInteractions(runtime, store, nodes, media);
    }
    @Test void snapshotReleasesOnlyItsOwnLeaseAndDoesNotUpdateAChannelCover(){
        var session=new com.mlr.module.iot.controller.admin.video.runtime.vo.VideoSessionRespVO().setId("operation").setState("READY").setChannelId(42L);
        var viewer=new com.mlr.module.iot.controller.admin.video.runtime.vo.VideoViewerRespVO().setLeaseId("own-analysis-lease").setSession(session);
        when(runtime.acquireViewer(eq(42L),anyString(),anyString(),eq(251L))).thenReturn(viewer);
        var op=new VideoOperation();op.setId("operation");op.setChannelId(42L);op.setSourceApp("proxy");op.setStream("original-stream");op.setMediaServerId(2L);when(store.get("operation")).thenReturn(op);
        var node=new com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO();when(nodes.getMediaServer(2L)).thenReturn(node);when(media.snapshot(node,"proxy","original-stream",5,null)).thenReturn(new byte[]{1,2,3});
        assertArrayEquals(new byte[]{1,2,3},service.snapshot(42,251));verify(runtime).releaseViewer("own-analysis-lease",251L);verify(runtime,never()).stop(anyString());
    }
    @Test void httpsOnlyMediaNodeStreamsThroughItsPrivateAddressWithTheOriginalViewerCredential() throws Exception {
        var server=com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
        byte[] bytes="ftyp-original-hevc-mp4-bytes".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        server.createContext("/rtp/original.live.mp4",exchange->{
            assertEquals("token=own-viewer-token",exchange.getRequestURI().getQuery());
            exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();
        });server.start();
        try {
            var session=new com.mlr.module.iot.controller.admin.video.runtime.vo.VideoSessionRespVO().setId("operation").setState("READY").setChannelId(42L)
                .setPlayUrls(java.util.Map.of("https_flv","https://public-video.test:19443/rtp/original.live.flv?token=own-viewer-token",
                    "https_fmp4","https://public-video.test:19443/rtp/original.live.mp4?token=own-viewer-token"));
            var viewer=new com.mlr.module.iot.controller.admin.video.runtime.vo.VideoViewerRespVO().setLeaseId("own-analysis-lease").setSession(session);
            when(runtime.acquireViewer(eq(42L),anyString(),anyString(),eq(251L))).thenReturn(viewer);
            var op=new VideoOperation();op.setId("operation");op.setChannelId(42L);op.setMediaServerId(2L);when(store.get("operation")).thenReturn(op);
            var node=new com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO().setApiHost("127.0.0.1").setApiPort(server.getAddress().getPort()).setHttpsPort(19443);
            when(nodes.getMediaServer(2L)).thenReturn(node);
            var output=new java.io.ByteArrayOutputStream();service.stream(service.sourceToken(251,42),output);
            assertArrayEquals(bytes,output.toByteArray());verify(runtime).releaseViewer("own-analysis-lease",251L);verify(runtime,never()).stop(anyString());
        }finally {server.stop(0);}
    }
}

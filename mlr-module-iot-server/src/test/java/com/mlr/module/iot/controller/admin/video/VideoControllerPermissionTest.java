package com.mlr.module.iot.controller.admin.video;

import com.mlr.framework.security.core.service.SecurityFrameworkService;
import com.mlr.module.iot.controller.admin.monitornotice.MonitorNoticeConfigController;
import com.mlr.module.iot.controller.admin.monitornotice.vo.MonitorNoticeSaveReqVO;
import com.mlr.module.iot.enums.notice.MonitorNoticeTarget;
import com.mlr.module.iot.service.notice.MonitorNoticeConfigService;
import com.mlr.module.iot.controller.admin.video.organization.VideoOrganizationController;
import com.mlr.module.iot.dal.dataobject.video.organization.VideoOrganizationDO;
import com.mlr.module.iot.service.video.VideoDepartmentService;
import com.mlr.module.iot.service.video.organization.VideoOrganizationService;
import com.mlr.module.iot.controller.admin.video.record.VideoRecordAppContentController;
import com.mlr.module.iot.controller.admin.video.record.VideoRecordWindowController;
import com.mlr.module.iot.controller.admin.video.runtime.VideoRuntimeController;
import com.mlr.module.iot.service.video.record.VideoRecordExactClipService;
import com.mlr.module.iot.service.video.record.VideoRecordFileAccessService;
import com.mlr.module.iot.service.video.record.VideoRecordWindowService;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeService;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 用真实方法权限代理检查全部视频管理入口，授权数据源以测试桩替代。 */
class VideoControllerPermissionTest {

    /** 旧客户端不能被受理为不会续约的观看者，应在建流前明确要求刷新。 */
    @Test
    void legacyPreviewRequiresRefreshBeforeCreatingStream() {
        var service = mock(VideoRuntimeService.class);
        var controller = new VideoRuntimeController(service,
                mock(com.mlr.module.iot.service.video.broadcast.VideoBroadcastService.class),
                mock(com.mlr.module.iot.service.video.broadcast.VideoTalkService.class),
                mock(SecurityFrameworkService.class));
        var failure = assertThrows(com.mlr.framework.common.exception.ServiceException.class,
                () -> controller.preview(new com.mlr.module.iot.controller.admin.video.runtime.vo.VideoRuntimeReqVO()
                        .setChannelId(3L)));
        assertEquals("视频页面版本已更新，请刷新页面后重新打开预览", failure.getMessage());
        verifyNoInteractions(service);
    }

    /** 仅装配方法权限，不启动外部认证、消息或设备连接。 */
    @Configuration(proxyBeanMethods = false)
    @EnableMethodSecurity
    static class MethodSecurityConfig {
    }

    @Test
    void allHttpActionsMustRejectMissingPermission() throws Exception {
        String[][] resources = {
                {"device", "VideoDevice"}, {"channel", "VideoChannel"},
                {"mediaserver", "VideoMediaServer"}, {"organization", "VideoOrganization"},
                {"recordplan", "VideoRecordPlan"}, {"record", "VideoRecord"},
                {"alarm", "VideoAlarmConfig"},
                {"runtime", "VideoRuntime"}
        };
        for (String[] resource : resources) {
            Class<?> controllerType = Class.forName("com.mlr.module.iot.controller.admin.video."
                    + resource[0] + "." + resource[1] + "Controller");
            Class<?> serviceType = Class.forName("com.mlr.module.iot.service.video."
                    + resource[0] + "." + resource[1] + "Service");
            Object service = mock(serviceType);
            var departments = mock(VideoDepartmentService.class);
            SecurityFrameworkService permissions = mock(SecurityFrameworkService.class);
            Object broadcasts =
                    mock(com.mlr.module.iot.service.video.broadcast.VideoBroadcastService.class);
            Object talks = mock(com.mlr.module.iot.service.video.broadcast.VideoTalkService.class);
            Object runtimeStore = mock(com.mlr.module.iot.service.video.runtime.VideoRuntimeStore.class);
            try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
                context.register(MethodSecurityConfig.class);
                context.getBeanFactory().registerSingleton("ss", permissions);
                context.getBeanFactory().registerSingleton("videoService", service);
                // 视频列表附带监管配置摘要，在隔离容器内仍需装配该依赖以验证入口权限。
                context.getBeanFactory().registerSingleton("monitorNotices",
                        mock(MonitorNoticeConfigService.class));
                // 归属入口应在进入服务前拒绝没有更新权限的请求。
                context.getBeanFactory().registerSingleton("videoDepartmentService", departments);
                context.getBeanFactory().registerSingleton("videoBroadcastService", broadcasts);
                context.getBeanFactory().registerSingleton("videoTalkService", talks);
                context.getBeanFactory().registerSingleton("videoRuntimeStore", runtimeStore);
                if ("mediaserver".equals(resource[0])) {
                    // 媒体节点的 SSRC 接口依赖运行服务，未授权请求须在调用前被拒绝。
                    context.getBeanFactory().registerSingleton("videoRuntimeService", mock(VideoRuntimeService.class));
                }
                context.getBeanFactory().registerSingleton("videoSnapshotAccess",
                        mock(com.mlr.module.iot.service.video.snapshot.VideoSnapshotAccess.class));
                context.getBeanFactory().registerSingleton("videoRuntimeProperties",
                        new com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties());
                // 通道页面的截封面按钮依赖截图服务，装配时一并提供替身。
                context.getBeanFactory().registerSingleton(
                        "videoSnapshotService",
                        mock(com.mlr.module.iot.service.video.snapshot.VideoSnapshotService.class));
                context.register(controllerType);
                context.refresh();
                Object controller = context.getBean(controllerType);
                int checked = 0;
                for (Method method : controllerType.getDeclaredMethods()) {
                    if (!AnnotatedElementUtils.hasAnnotation(method, RequestMapping.class)) {
                        continue;
                    }
                    checked++;
                    InvocationTargetException failure = assertThrows(InvocationTargetException.class,
                            () -> method.invoke(controller, new Object[method.getParameterCount()]),
                            controllerType.getSimpleName() + "." + method.getName());
                    assertInstanceOf(AccessDeniedException.class, failure.getCause());
                }
                assertTrue(checked >= 2, "必须包含详情与分页接口");
                verifyNoInteractions(service, departments);
            }
        }
    }

    /** 类型由请求选择，读写权限也必须检查所选对象，避免用普通设备权限更新视频通道。 */
    @Test
    void monitorSettingsCheckTheSelectedTargetsQueryAndUpdatePermissions() {
        var service = mock(MonitorNoticeConfigService.class);
        var permissions = mock(SecurityFrameworkService.class);
        try (var context = new AnnotationConfigApplicationContext()) {
            context.register(MethodSecurityConfig.class, MonitorNoticeConfigController.class);
            context.getBeanFactory().registerSingleton("ss", permissions);
            context.getBeanFactory().registerSingleton("configs", service);
            context.refresh();
            var controller = context.getBean(MonitorNoticeConfigController.class);
            for (var type : MonitorNoticeTarget.values()) {
                var request = new MonitorNoticeSaveReqVO();
                request.setTargetType(type);
                assertThrows(AccessDeniedException.class, () -> controller.get(type, 1L));
                when(permissions.hasPermission(type.permission("query"))).thenReturn(true);
                controller.get(type, 1L);
                verify(service).get(type, 1L);
                assertThrows(AccessDeniedException.class, () -> controller.save(request));
                when(permissions.hasPermission(type.permission("update"))).thenReturn(true);
                controller.save(request);
                verify(service).save(request);
            }
        }
    }

    @Test
    void exactWindowUsesRecordingPermissionAndPrivateResponse() throws Exception {
        var service = mock(VideoRecordWindowService.class);
        var permissions = mock(SecurityFrameworkService.class);
        String path = "/iot/video/record/exact-window";
        try (var context = new AnnotationConfigApplicationContext()) {
            context.register(MethodSecurityConfig.class, VideoRecordWindowController.class);
            context.getBeanFactory().registerSingleton("ss", permissions);
            context.getBeanFactory().registerSingleton("videoRecordWindowService", service);
            context.getBeanFactory().registerSingleton("videoRecordExactClipService",
                    mock(VideoRecordExactClipService.class));
            context.refresh();
            var mvc = MockMvcBuilders.standaloneSetup(context.getBean(VideoRecordWindowController.class)).build();
            mvc.perform(get(path).param("channelId", "3").param("startTimeMs", "100").param("endTimeMs", "200"))
                    .andExpect(status().isForbidden());
            verifyNoInteractions(service);

            when(permissions.hasPermission("iot:video-record:query")).thenReturn(true);
            mvc.perform(get(path).param("channelId", "other").param("startTimeMs", "100").param("endTimeMs", "200"))
                    .andExpect(status().isBadRequest());
            verifyNoInteractions(service);

            when(service.find(3L, 100L, 200L)).thenReturn(new VideoRecordWindowService.Window(
                    "3", 100L, 200L, VideoRecordWindowService.Coverage.MISSING, java.util.List.of()));
            mvc.perform(get(path).param("channelId", "3").param("startTimeMs", "100").param("endTimeMs", "200"))
                    .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "private, no-store"))
                    .andExpect(jsonPath("$.data.channelId").value("3"))
                    .andExpect(jsonPath("$.data.coverage").value("MISSING"))
                    .andExpect(jsonPath("$.data.clips").isEmpty());
        }
    }

    @Test
    void preparedClipsKeepLegacyCoverageAndSupportVersionBoundRange() throws Exception {
        var windows = mock(VideoRecordWindowService.class);
        var clips = mock(VideoRecordExactClipService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new VideoRecordWindowController(windows, clips)).build();
        var window = new VideoRecordWindowService.Window("3", 100, 200,
                VideoRecordWindowService.Coverage.CLIP_REQUIRED, java.util.List.of());
        var clip = new VideoRecordExactClipService.DerivedClip("DERIVED", "a".repeat(32), 100, 200,
                "b".repeat(64), 300);
        when(windows.find(3, 100, 200)).thenReturn(window);
        when(clips.status(3, 100, 200, true)).thenReturn(new VideoRecordExactClipService.Status(
                true, VideoRecordExactClipService.PreparationState.READY, clip));
        when(clips.prepare(3, 100, 200)).thenReturn(new VideoRecordExactClipService.Status(
                true, VideoRecordExactClipService.PreparationState.PREPARING, null));
        when(clips.content(clip.clipId(), clip.metadataVersion())).thenReturn(new byte[]{1, 2, 3, 4});

        var path = "/iot/video/record/exact-window";
        mvc.perform(get(path).param("channelId", "3").param("startTimeMs", "100").param("endTimeMs", "200"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.preparationAvailable").doesNotExist());
        mvc.perform(get(path).param("channelId", "3").param("startTimeMs", "100").param("endTimeMs", "200")
                        .param("includePrepared", "true"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.coverage").value("CLIP_REQUIRED"))
                .andExpect(jsonPath("$.data.preparationState").value("READY"))
                .andExpect(jsonPath("$.data.derivedClip.clipId").value(clip.clipId()));
        mvc.perform(request(HttpMethod.POST, path + "/prepare")
                        .param("channelId", "3").param("startTimeMs", "100").param("endTimeMs", "200"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.preparationState").value("PREPARING"));

        String contentPath = "/iot/video/record/exact-content/" + clip.clipId() + ".mp4";
        mvc.perform(get(contentPath).header("X-Video-Record-Version", clip.metadataVersion()).header("Range", "bytes=1-2"))
                .andExpect(status().isPartialContent()).andExpect(header().string("Content-Range", "bytes 1-2/4"))
                .andExpect(content().bytes(new byte[]{2, 3}));
        mvc.perform(request(HttpMethod.HEAD, contentPath).header("X-Video-Record-Version", clip.metadataVersion()))
                .andExpect(status().isOk()).andExpect(header().longValue("Content-Length", 4))
                .andExpect(content().bytes(new byte[0]));
        mvc.perform(get(contentPath).header("X-Video-Record-Version", clip.metadataVersion()).header("Range", "bytes=5-"))
                .andExpect(status().isRequestedRangeNotSatisfiable())
                .andExpect(header().string("Content-Range", "bytes */4"));
    }

    @Test
    void appPlaybackChecksProvidedVersionOnBothGetAndHead() throws Exception {
        var files = mock(VideoRecordFileAccessService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new VideoRecordAppContentController(files)).build();
        String version = "a".repeat(64);
        when(files.appContent(7L, version)).thenThrow(new ResponseStatusException(HttpStatus.CONFLICT));
        for (HttpMethod method : java.util.List.of(HttpMethod.GET, HttpMethod.HEAD)) {
            mvc.perform(request(method, "/iot/video/record/app-content/7.mp4")
                            .header("X-Video-Record-Version", version))
                    .andExpect(status().isConflict())
                    .andExpect(header().string("Cache-Control", "private, no-store"));
        }
        verify(files, times(2)).appContent(7L, version);
        verify(files, never()).appContent(7L);
    }

    @Test
    void queryPermissionAllowsReadButCannotDelete() {
        VideoOrganizationService service = mock(VideoOrganizationService.class);
        SecurityFrameworkService permissions = mock(SecurityFrameworkService.class);
        when(permissions.hasPermission("iot:video-organization:query")).thenReturn(true);
        VideoOrganizationDO organization = new VideoOrganizationDO();
        organization.setId(123L);
        organization.setName("测试分组");
        when(service.get(123L)).thenReturn(organization);
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.register(MethodSecurityConfig.class, VideoOrganizationController.class);
            context.getBeanFactory().registerSingleton("ss", permissions);
            context.getBeanFactory().registerSingleton("videoService", service);
            context.refresh();
            VideoOrganizationController controller = context.getBean(VideoOrganizationController.class);
            assertEquals("测试分组", controller.get(123L).getData().getName());
            assertThrows(AccessDeniedException.class, () -> controller.delete(123L));
            verify(service).get(123L);
            verify(service, never()).delete(anyLong());
        }
    }

    /** 仅有广播权限的用户可刷新对讲；撤权后在方法入口拒绝。 */
    @Test
    void talkPollingAcceptsOnlyCurrentBroadcastPermission() {
        var service = mock(VideoRuntimeService.class);
        var permissions = mock(SecurityFrameworkService.class);
        when(permissions.hasAnyPermissions(any(String[].class))).thenAnswer(invocation ->
                java.util.Arrays.asList((String[]) invocation.getRawArguments()[0])
                        .contains("iot:video-channel:broadcast"));
        when(permissions.hasPermission("iot:video-channel:broadcast")).thenReturn(true);
        when(service.requiredPermission("talk-session")).thenReturn("iot:video-channel:broadcast");
        try (var context = new AnnotationConfigApplicationContext()) {
            context.register(MethodSecurityConfig.class, VideoRuntimeController.class);
            context.getBeanFactory().registerSingleton("ss", permissions);
            context.getBeanFactory().registerSingleton("videoRuntimeService", service);
            context.getBeanFactory().registerSingleton("videoBroadcastService",
                    mock(com.mlr.module.iot.service.video.broadcast.VideoBroadcastService.class));
            context.getBeanFactory().registerSingleton("videoTalkService",
                    mock(com.mlr.module.iot.service.video.broadcast.VideoTalkService.class));
            context.refresh();
            var controller = context.getBean(VideoRuntimeController.class);
            assertDoesNotThrow(() -> controller.session("talk-session"));
            verify(service).browserPlaybackSession(eq("talk-session"), any());
            when(permissions.hasPermission("iot:video-channel:broadcast")).thenReturn(false);
            assertThrows(AccessDeniedException.class, () -> controller.session("talk-session"));
        }
    }

    @Test
    void runtimePollingAndStopRequireTheOperationsOwnPermission() {
        VideoRuntimeService service = mock(VideoRuntimeService.class);
        SecurityFrameworkService permissions = mock(SecurityFrameworkService.class);
        when(permissions.hasAnyPermissions(any(String[].class))).thenReturn(true);
        when(permissions.hasPermission("iot:video-channel:preview")).thenReturn(true);
        when(service.requiredPermission("playback-session")).thenReturn("iot:video-channel:playback");
        when(service.requiredPermission("record-task")).thenReturn("iot:video-channel:record-query");

        var previousSecurity = org.springframework.security.core.context.SecurityContextHolder.getContext();
        org.springframework.security.core.context.SecurityContextHolder.setContext(
                org.springframework.security.core.context.SecurityContextHolder.createEmptyContext());
        com.mlr.framework.security.core.util.SecurityFrameworkUtils.setLoginUser(
                new com.mlr.framework.security.core.LoginUser().setId(20L).setUserType(2).setTenantId(1L), new org.springframework.mock.web.MockHttpServletRequest());
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.register(MethodSecurityConfig.class, VideoRuntimeController.class);
            context.getBeanFactory().registerSingleton("ss", permissions);
            context.getBeanFactory().registerSingleton("videoRuntimeService", service);
            context.getBeanFactory()
                    .registerSingleton(
                            "videoBroadcastService",
                            mock(com.mlr.module.iot.service.video.broadcast.VideoBroadcastService.class));
            context.getBeanFactory()
                    .registerSingleton(
                            "videoTalkService",
                            mock(com.mlr.module.iot.service.video.broadcast.VideoTalkService.class));
            context.refresh();
            VideoRuntimeController controller = context.getBean(VideoRuntimeController.class);

            assertThrows(AccessDeniedException.class, () -> controller.session("playback-session"));
            assertThrows(AccessDeniedException.class, () -> controller.stop("playback-session"));
            assertThrows(AccessDeniedException.class, () -> controller.task("record-task"));
            verify(service, never()).session(anyString());
            verify(service, never()).browserPlaybackSession(anyString(), any());
            verify(service, never()).stop(anyString());
            verify(service, never()).task(anyString());

            when(permissions.hasPermission("iot:video-channel:playback")).thenReturn(true);
            controller.session("playback-session");
            controller.stop("playback-session");
            verify(service).browserPlaybackSession("playback-session", 20L);
            verify(service, never()).session(anyString());
            verify(service).stop("playback-session");
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.setContext(previousSecurity);
        }
    }
}

package com.mlr.module.iot.service.video.record;

import com.mlr.framework.security.core.LoginUser;
import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.dal.dataobject.video.record.VideoRecordDO;
import com.mlr.module.iot.dal.mysql.video.record.VideoRecordMapper;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 云录像必须指向受控 HTTPS 单文件，不能把有索引冒充授权文件可用。 */
class VideoRecordFileAccessServiceTest {
    private final VideoRecordMapper mapper = mock(VideoRecordMapper.class);
    private final VideoMediaServerService nodes = mock(VideoMediaServerService.class);
    private final VideoRecordServiceImpl records = new VideoRecordServiceImpl();
    private final VideoRecordAssistClient assist = mock(VideoRecordAssistClient.class);
    private final com.mlr.module.iot.service.video.runtime.VideoRuntimeService runtime = mock(com.mlr.module.iot.service.video.runtime.VideoRuntimeService.class);
    private final com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties properties = new com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties();
    private final com.mlr.module.iot.service.video.runtime.VideoZlmClient media = mock(com.mlr.module.iot.service.video.runtime.VideoZlmClient.class);
    private final com.mlr.framework.common.biz.system.permission.PermissionCommonApi permissions = mock(com.mlr.framework.common.biz.system.permission.PermissionCommonApi.class);
    private final VideoRecordFileAccessService access = new VideoRecordFileAccessService(mapper, nodes, properties, media, permissions);
    private final VideoRecordDO row = new VideoRecordDO();
    private final VideoMediaServerDO node = new VideoMediaServerDO();

    @BeforeEach void setup() {
        TenantContextHolder.setTenantId(1L);
        SecurityFrameworkUtils.setLoginUser(new LoginUser().setId(11L).setUserType(2).setTenantId(1L), new org.springframework.mock.web.MockHttpServletRequest());
        row.setId(7L); row.setTenantId(1L); row.setChannelId(2L); row.setMediaServerId(3L);
        row.setStartTime(LocalDateTime.now().minusMinutes(1)); row.setEndTime(LocalDateTime.now());
        row.setDurationMs(60_000L); row.setFileSize(1024L); row.setFileName("现场.mp4");
        row.setExtra(Map.of("url", "/record/rtp/可信流/现场.mp4"));
        row.setFilePath("/opt/media/www/record/rtp/可信流/现场.mp4");
        properties.setHookSecret("01234567890123456789012345678901");
        properties.getRecordFileBaseUrls().put(3L, "https://media.example.test");
        properties.getRecordFileIngressVerifiedNodes().add(3L);
        when(permissions.hasAnyPermissions(11L, "iot:video-record:query"))
                .thenReturn(com.mlr.framework.common.pojo.CommonResult.success(true));
        node.setId(3L); node.setNodeCode("可信节点"); node.setStreamHost("media.example.test");
        node.setHttpPort(80); node.setHttpsPort(443);
        node.setRecordPath("/opt/media/www/record");
        when(mapper.selectById(7L)).thenReturn(row);
        when(nodes.getMediaServer(3L)).thenReturn(node);
        ReflectionTestUtils.setField(records, "recordMapper", mapper);
        ReflectionTestUtils.setField(records, "mediaServers", nodes);
        ReflectionTestUtils.setField(records, "fileAccess", access);
        ReflectionTestUtils.setField(records, "media", media);
        ReflectionTestUtils.setField(records, "runtime", runtime);
        ReflectionTestUtils.setField(records, "assist", assist);
    }

    @AfterEach void clear() { TenantContextHolder.clear(); SecurityContextHolder.clearContext(); }

    @Test void cloudFileAddressIsHttpsAndCarriesScopedToken() {
        URI address = URI.create(records.playUrl(7L));
        assertEquals("https", address.getScheme());
        assertNotNull(address.getRawQuery());
        assertTrue(address.getRawQuery().contains("token="));
        assertEquals("media.example.test", address.getHost());
    }

    /** 仅代理节点返回同源路径，旧客户端仍要求 HTTPS，权限撤销后不签发入口。 */
    @Test void gatewayPlaybackRequiresOptInAndVerifiedNode() {
        ReflectionTestUtils.setField(records, "properties", properties);
        properties.getRecordFileAppProxyNodes().add(3L);
        properties.getRecordFileAppProxyPrefixes().put(3L, "/archive");
        node.setApiHost("media-private"); node.setApiPort(8080);
        assertTrue(records.playUrl(7L, true).startsWith("https://"));
        properties.getRecordFileIngressVerifiedNodes().clear();
        assertThrows(RuntimeException.class, () -> records.playUrl(7L, false));
        assertEquals("/admin-api/iot/video/record/app-content/7.mp4", records.playUrl(7L, true));
        when(permissions.hasAnyPermissions(11L, "iot:video-record:query"))
                .thenReturn(com.mlr.framework.common.pojo.CommonResult.success(false));
        assertThrows(RuntimeException.class, () -> records.playUrl(7L, true));
    }

    @Test void appProxyRequiresExplicitNodeAndRemainsBoundToCurrentTenantAndPermission() {
        assertThrows(RuntimeException.class, () -> access.appContent(7L));
        properties.getRecordFileAppProxyNodes().add(3L);
        properties.getRecordFileAppProxyPrefixes().put(3L, "/archive");
        node.setApiHost("media-private"); node.setApiPort(8080);
        URI address = access.appContent(7L);
        assertEquals("media-private", address.getHost());
        String token = org.springframework.web.util.UriComponentsBuilder.fromUri(address).build().getQueryParams().getFirst("token");
        access.authorize(3L, address.getPath(), row.getFilePath(), false, token);
        when(permissions.hasAnyPermissions(11L, "iot:video-record:query"))
                .thenReturn(com.mlr.framework.common.pojo.CommonResult.success(false));
        assertThrows(RuntimeException.class, () -> access.authorize(3L, address.getPath(), row.getFilePath(), false, token));
        assertThrows(RuntimeException.class, () -> access.appContent(7L));
    }

    @Test void exactClipArchiveKeyUsesLiteralSourceUnderConfiguredRoot() {
        row.setFilePath("/opt/media/www/record/rtp/camera/day/file.mp4");
        var source = access.exactClipSource(row);
        assertEquals("/opt/media/www/record", source.archiveRoot());
        assertEquals("rtp/camera/day/file.mp4", source.archiveKey());

        row.setFilePath("/opt/media/www/record/rtp/camera%2fday/file.mp4");
        assertThrows(RuntimeException.class, () -> access.exactClipSource(row));
        verifyNoInteractions(media);
    }

    @Test void discoveryVersionRejectsChangedPhysicalRecordingBeforeMediaAccess() {
        properties.getRecordFileAppProxyNodes().add(3L);
        properties.getRecordFileAppProxyPrefixes().put(3L, "/archive");
        node.setApiHost("media-private"); node.setApiPort(8080);
        row.setApp("rtp"); row.setStream("trusted-stream");
        String version = access.appContentMetadataVersion(row);
        verifyNoInteractions(media);
        assertNotNull(access.appContent(7L, version));
        row.setStartTime(row.getStartTime().plusSeconds(1));
        var changed = assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> access.appContent(7L, version));
        assertEquals(org.springframework.http.HttpStatus.CONFLICT, changed.getStatusCode());
        verify(media, times(1)).verifyRecordFileHook(node);
        assertNotNull(access.appContent(7L));
    }

    @Test void appProxyNeverChangesExternalHttpsRequirementsOrAcceptsWrongTenant() {
        properties.getRecordFileAppProxyNodes().add(3L);
        properties.getRecordFileAppProxyPrefixes().put(3L, "/archive");
        node.setApiHost("media-private"); node.setApiPort(8080);
        properties.getRecordFileIngressVerifiedNodes().clear();
        assertNotNull(access.appContent(7L));
        assertThrows(RuntimeException.class, () -> access.issue(7L));
        TenantContextHolder.setTenantId(124L);
        assertThrows(RuntimeException.class, () -> access.appContent(7L));
    }

    @Test void recordingCoverUsesActualFileVersionAndChecksRevocationBeforeCache() {
        properties.getRecordFileAppProxyNodes().add(3L);
        properties.getRecordFileAppProxyPrefixes().put(3L, "/archive");
        node.setApiHost("media-private"); node.setApiPort(8080);
        byte[] image = new byte[] {(byte) 0xff, (byte) 0xd8};
        when(media.recordCover(eq(node), any())).thenReturn(image);
        assertArrayEquals(image, access.cover(7L)); assertArrayEquals(image, access.cover(7L));
        verify(media, times(1)).recordCover(eq(node), any());
        row.setFileSize(2048L); access.cover(7L);
        verify(media, times(2)).recordCover(eq(node), any());
        when(permissions.hasAnyPermissions(11L, "iot:video-record:query"))
                .thenReturn(com.mlr.framework.common.pojo.CommonResult.success(false));
        assertThrows(RuntimeException.class, () -> access.cover(7L));
        verify(media, times(2)).recordCover(eq(node), any());
    }
    @Test void nativeRelativeCallbackUrlDoesNotPreventAppPlayback() {
        row.setExtra(Map.of("url", "record/rtp/camera/day/file.mp4"));
        properties.getRecordFileAppProxyNodes().add(3L);
        properties.getRecordFileAppProxyPrefixes().put(3L, "/archive");
        node.setApiHost("media-private"); node.setApiPort(8080);
        assertEquals("/archive/rtp/可信流/现场.mp4", access.appContent(7L).getPath());
        assertEquals("/record/rtp/camera/day/file.mp4", URI.create(access.issue(7L)).getPath());
    }

    @Test void fileAddressWithoutTrustedHttpsIsRejected() {
        properties.getRecordFileBaseUrls().put(3L, "http://media.example.test");
        assertThrows(RuntimeException.class, () -> records.playUrl(7L));
    }

    @Test void callbackUrlCannotTraverseOrContainAnotherAddress() {
        for (String path : new String[] {"https://other.test/secret.mp4", "/record/../secret.mp4", "/record/%2e%2e/secret.mp4", "/record/file.mp4?secret=输入", "/record/file.mp4#段"}) {
            row.setExtra(Map.of("url", path));
            assertThrows(RuntimeException.class, () -> records.playUrl(7L), path);
        }
    }

    @Test void incompleteOrEmptyFilesNeverGetAddress() {
        row.setFileSize(0L);
        assertThrows(RuntimeException.class, () -> records.playUrl(7L));
        row.setFileSize(1024L); row.setEndTime(null);
        assertThrows(RuntimeException.class, () -> records.playUrl(7L));
    }

    @Test void persistentTaskSliceCannotGetFileCredentialBeforeVerification() {
        row.setExtra(Map.of("_record_task_id", 100L,
                "url", "/record/rtp/可信流/现场.mp4"));
        assertThrows(RuntimeException.class, () -> access.issue(7L));
        verifyNoInteractions(media);
    }

    @Test void existingCredentialCannotBypassPendingTaskSliceProtection() {
        URI address = URI.create(access.issue(7L));
        String token = java.net.URLDecoder.decode(address.getRawQuery().substring("token=".length()),
                java.nio.charset.StandardCharsets.UTF_8);
        row.setExtra(Map.of("_record_task_id", 100L,
                "url", "/record/rtp/可信流/现场.mp4"));
        assertThrows(RuntimeException.class, () -> access.authorize(3L, address.getPath(),
                row.getFilePath(), false, token));
    }

    @Test void foreignRecordCannotGetAddress() {
        row.setTenantId(2L);
        assertThrows(RuntimeException.class, () -> records.playUrl(7L));
    }

    /** 保存了回调 URL 也不能绕过真实录像目录边界。 */
    @Test void savedCallbackUrlCannotAuthorizeFileOutsideRecordRoot() {
        node.setRecordPath("/opt/media/www/record");
        for (String path : new String[] {"/etc/private.mp4", "/opt/media/www/record-other/private.mp4"}) {
            row.setFilePath(path);
            assertThrows(RuntimeException.class, () -> records.playUrl(7L), path);
        }
    }

    /** 节点目录变化后，每次实际文件请求仍要重新核实目录边界。 */
    @Test void recordRootChangeInvalidatesIssuedFileToken() {
        node.setRecordPath("/opt/media/www/record");
        String token = token();
        node.setRecordPath("/opt/media/new-record");
        assertThrows(RuntimeException.class, () -> access.authorize(
                3L, "/record/rtp/可信流/现场.mp4", row.getFilePath(), false, token));
    }

    @Test void revokedIngressVerificationInvalidatesIssuedFileToken() {
        node.setRecordPath("/opt/media/www/record");
        String token = token();
        properties.getRecordFileIngressVerifiedNodes().clear();
        assertThrows(RuntimeException.class, () -> access.authorize(
                3L, "/record/rtp/可信流/现场.mp4", row.getFilePath(), false, token));
    }

    private String token() { return URI.create(records.playUrl(7L)).getRawQuery().substring(6); }

    @Test void validFileRequestRestoresCallingTenant() {
        String token = token();
        TenantContextHolder.setTenantId(99L);
        access.authorize(3L, "/record/rtp/可信流/现场.mp4", row.getFilePath(), false, token);
        assertEquals(99L, TenantContextHolder.getTenantId());
    }

    @Test void anotherFileNodeDirectoryAndTamperedTokenAreRejected() {
        String token = token();
        assertThrows(RuntimeException.class, () -> access.authorize(4L, "/record/rtp/可信流/现场.mp4", row.getFilePath(), false, token));
        assertThrows(RuntimeException.class, () -> access.authorize(3L, "/record/rtp/可信流/其他.mp4", row.getFilePath(), false, token));
        assertThrows(RuntimeException.class, () -> access.authorize(3L, "/record/rtp/可信流/现场.mp4", "/opt/media/www/其他.mp4", false, token));
        assertThrows(RuntimeException.class, () -> access.authorize(3L, "/record/rtp/可信流/现场.mp4", row.getFilePath(), true, token));
        assertThrows(RuntimeException.class, () -> access.authorize(3L, "/record/rtp/可信流/现场.mp4", row.getFilePath(), false, "x" + token));
    }

    @Test void anonymousFileHookUsesSignedIdentityAndRestoresEmptyContext() {
        String token = token();
        properties.setEnabled(true);
        properties.setHookBaseUrl("https://internal.example.test");
        properties.setGatewaySecret(properties.getHookSecret());
        var trustedRuntime = new com.mlr.module.iot.service.video.runtime.VideoRuntimeService(
                properties, null, null, null, nodes, null, media, records, null, null);
        var hook = new com.mlr.module.iot.api.video.VideoMediaHookApi(trustedRuntime,
                mock(com.mlr.module.iot.service.video.source.VideoStreamSourceService.class),
                mock(com.mlr.module.iot.service.video.platform.VideoPlatformRuntimeService.class));
        ReflectionTestUtils.setField(hook, "fileAccess", access);
        var body = new java.util.HashMap<String, Object>(Map.of("mediaServerId", node.getNodeCode(),
                "path", "/record/rtp/可信流/现场.mp4", "file_path", row.getFilePath(),
                "is_dir", false, "params", "token=" + token));
        SecurityContextHolder.clearContext();
        TenantContextHolder.clear();
        when(permissions.hasAnyPermissions(11L, "iot:video-record:query")).thenAnswer(invocation -> {
            assertNull(SecurityFrameworkUtils.getLoginUserId());
            assertEquals(1L, TenantContextHolder.getTenantId());
            assertFalse(TenantContextHolder.isIgnore());
            return com.mlr.framework.common.pojo.CommonResult.success(true);
        });
        assertEquals("", hook.file(3L, properties.getHookSecret(), body).get("err"));
        assertNull(TenantContextHolder.getTenantId());
        assertFalse(TenantContextHolder.isIgnore());
        assertNull(SecurityFrameworkUtils.getLoginUserId());
        assertEquals("录像文件授权无效或已过期", hook.file(3L, "错误密钥", body).get("err"));
        body.put("mediaServerId", "错误节点");
        assertEquals("录像文件授权无效或已过期", hook.file(3L, properties.getHookSecret(), body).get("err"));
        body.remove("mediaServerId");
        assertEquals("录像文件授权无效或已过期", hook.file(3L, properties.getHookSecret(), body).get("err"));
    }

    @Test void anonymousFailureRestoresTenantIgnoreAndNeverCreatesLoginContext() {
        String token = token();
        SecurityContextHolder.clearContext();
        TenantContextHolder.setTenantId(99L);
        TenantContextHolder.setIgnore(true);
        when(permissions.hasAnyPermissions(11L, "iot:video-record:query"))
                .thenThrow(new IllegalStateException("权限服务不可用"));
        assertThrows(RuntimeException.class, () -> access.authorize(3L, "/record/rtp/可信流/现场.mp4", row.getFilePath(), false, token));
        assertEquals(99L, TenantContextHolder.getTenantId());
        assertTrue(TenantContextHolder.isIgnore());
        assertNull(SecurityFrameworkUtils.getLoginUserId());
        doReturn(com.mlr.framework.common.pojo.CommonResult.success(true)).when(permissions)
                .hasAnyPermissions(11L, "iot:video-record:query");
        row.setTenantId(2L);
        assertThrows(RuntimeException.class, () -> access.authorize(3L, "/record/rtp/可信流/现场.mp4", row.getFilePath(), false, token));
        assertEquals(99L, TenantContextHolder.getTenantId());
        assertTrue(TenantContextHolder.isIgnore());
    }

    @Test void expiredTokenIsRejected() {
        java.time.Instant now = java.time.Instant.parse("2026-10-07T12:00:00Z");
        ReflectionTestUtils.setField(access, "clock", java.time.Clock.fixed(now, java.time.ZoneOffset.UTC));
        String token = token();
        ReflectionTestUtils.setField(access, "clock", java.time.Clock.fixed(now.plusSeconds(120), java.time.ZoneOffset.UTC));
        assertThrows(RuntimeException.class, () -> access.authorize(3L, "/record/rtp/可信流/现场.mp4", row.getFilePath(), false, token));
    }

    @Test void revocationDeletionAndFileReplacementInvalidateIssuedToken() {
        String token = token();
        when(permissions.hasAnyPermissions(11L, "iot:video-record:query"))
                .thenReturn(com.mlr.framework.common.pojo.CommonResult.success(false));
        assertThrows(RuntimeException.class, () -> access.authorize(3L, "/record/rtp/可信流/现场.mp4", row.getFilePath(), false, token));
        when(permissions.hasAnyPermissions(11L, "iot:video-record:query"))
                .thenReturn(com.mlr.framework.common.pojo.CommonResult.success(true));
        row.setDeleted(true);
        assertThrows(RuntimeException.class, () -> access.authorize(3L, "/record/rtp/可信流/现场.mp4", row.getFilePath(), false, token));
        row.setDeleted(false); row.setFileSize(2048L);
        assertThrows(RuntimeException.class, () -> access.authorize(3L, "/record/rtp/可信流/现场.mp4", row.getFilePath(), false, token));
    }

    @Test void missingVerifiedFileHookPreventsIssuingToken() {
        doThrow(new IllegalStateException("文件回调未验证")).when(media).verifyRecordFileHook(node);
        assertThrows(RuntimeException.class, () -> records.playUrl(7L));
    }

    @Test void nativeHttpsPortOrUnverifiedIngressCannotIssueAddress() {
        properties.getRecordFileIngressVerifiedNodes().clear();
        var error = assertThrows(com.mlr.framework.common.exception.ServiceException.class, () -> records.playUrl(7L));
        assertEquals(com.mlr.module.iot.enums.video.VideoErrorCodeConstants.VIDEO_RECORD_FILE_ACCESS_UNAVAILABLE.getCode(), error.getCode());
        properties.getRecordFileIngressVerifiedNodes().add(3L);
        properties.getRecordFileBaseUrls().clear();
        assertThrows(RuntimeException.class, () -> records.playUrl(7L));
    }

    @Test void legacyLoadCannotCreateUnsignedFileStream() {
        when(runtime.playUrls(node, "record", "record-7")).thenReturn(Map.of("flv", "http://media.example.test/record/record-7.live.flv"));
        var urls = records.loadRecord(7L);
        assertFalse(urls.isEmpty());
        assertTrue(urls.values().stream().allMatch(url -> url.startsWith("https://") && url.contains("token=")));
        verify(media, never()).loadRecordFile(any(), any(), any(), any());
    }

    @Test void legacyCloudControlsCannotOperateUnsignedMediaStream() {
        var seek = assertThrows(com.mlr.framework.common.exception.ServiceException.class, () -> records.seekRecord(7L, 1000));
        var speed = assertThrows(com.mlr.framework.common.exception.ServiceException.class, () -> records.speedRecord(7L, 2));
        assertEquals(com.mlr.module.iot.enums.video.VideoErrorCodeConstants.VIDEO_RECORD_PLAYER_UPGRADE_REQUIRED.getCode(), seek.getCode());
        assertEquals(seek.getCode(), speed.getCode());
        verify(media, never()).seekRecord(any(), any(), any(), anyLong());
        verify(media, never()).recordSpeed(any(), any(), any(), anyDouble());
    }

    @Test void unownedPackageTasksCannotBeListedOrCreated() {
        when(assist.available(node)).thenReturn(true);
        when(assist.downloadTasks(node, null, null, null, null, null))
                .thenReturn(java.util.List.of(Map.of("id", "其他租户任务", "downloadFile", "http://media.example.test/private.mp4")));
        when(mapper.selectByRange(eq(2L), any(), any())).thenReturn(java.util.List.of(row));
        when(assist.addDownloadTask(any(), any(), any(), any(), any(), any(), any())).thenReturn("未归属任务");
        var denied = assertThrows(com.mlr.framework.common.exception.ServiceException.class, () -> records.downloadTasks(3L, null, null));
        assertEquals(com.mlr.module.iot.enums.video.VideoErrorCodeConstants.VIDEO_RECORD_PACKAGE_UNAVAILABLE.getCode(), denied.getCode());
        assertThrows(com.mlr.framework.common.exception.ServiceException.class, () -> records.createDownloadTask(2L, row.getStartTime(), row.getEndTime()));
        verify(assist, never()).downloadTasks(any(), any(), any(), any(), any(), any());
        verify(assist, never()).addDownloadTask(any(), any(), any(), any(), any(), any(), any());
    }
}

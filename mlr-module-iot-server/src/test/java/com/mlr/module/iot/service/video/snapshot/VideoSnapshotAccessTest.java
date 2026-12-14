package com.mlr.module.iot.service.video.snapshot;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import cn.hutool.jwt.JWTUtil;
import com.mlr.framework.common.biz.system.permission.PermissionCommonApi;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.security.core.LoginUser;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.mysql.video.alarm.VideoAlarmMapper;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import org.junit.jupiter.api.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;
import java.nio.charset.StandardCharsets;
import java.util.*;

class VideoSnapshotAccessTest {
    final VideoSnapshotAccess access = new VideoSnapshotAccess();
    final PermissionCommonApi permissions = mock(PermissionCommonApi.class);
    final VideoChannelMapper channels = mock(VideoChannelMapper.class);
    final VideoSnapshotFiles files = mock(VideoSnapshotFiles.class);
    final String secret = "snapshot-test-secret-32-characters";
    final UUID file = UUID.randomUUID();

    @BeforeEach void setup() {
        var properties = new VideoRuntimeProperties(); properties.setHookSecret(secret);
        ReflectionTestUtils.setField(access, "properties", properties);
        ReflectionTestUtils.setField(access, "permissions", permissions);
        ReflectionTestUtils.setField(access, "channels", channels);
        ReflectionTestUtils.setField(access, "alarms", mock(VideoAlarmMapper.class));
        ReflectionTestUtils.setField(access, "files", files);
        ReflectionTestUtils.setField(access, "tenants", mock(com.mlr.framework.tenant.core.service.TenantFrameworkService.class));
        ReflectionTestUtils.setField(access, "publicBase", "http://gateway.example");
        TenantContextHolder.setTenantId(124L);
        var user = new LoginUser().setId(260L).setTenantId(124L).setUserType(2);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
        when(permissions.hasAnyPermissions(260L, "iot:video-channel:preview")).thenReturn(CommonResult.success(true));
        var channel = new VideoChannelDO(); channel.setId(3L); channel.setTenantId(124L); channel.setDeleted(false);
        when(channels.selectById(3L)).thenReturn(channel);
        when(files.content(124L, file)).thenReturn(new byte[]{1});
    }
    @AfterEach void cleanup() { TenantContextHolder.clear(); SecurityContextHolder.clearContext(); }

    String ticket() { return access.url("mlr-infra:" + file, "CHANNEL", 3L).split("token=")[1]; }

    @Test void returnsPermanentOssAddressWithoutWrappingOrChangingItsPath() {
        String address = "https://bucket.oss-cn-beijing.aliyuncs.com/mlr-v3/plain/124/alarm.jpg";
        assertEquals(address, access.url(address, "ALARM", 12L));
        verifyNoInteractions(files);
    }

    @Test void signedImageRechecksOriginalUserAndTenantAndRestoresThreadContext() {
        String token = ticket();
        assertArrayEquals(new byte[]{1}, access.read(token));
        assertEquals(124L, TenantContextHolder.getTenantId());
        when(permissions.hasAnyPermissions(260L, "iot:video-channel:preview")).thenReturn(CommonResult.success(false));
        assertThrows(SecurityException.class, () -> access.read(token));
        verify(files, times(1)).content(124L, file);
        assertNull(access.url("mlr-infra:" + file, "CHANNEL", 3L));
    }

    @Test void rejectsModifiedExpiredWrongAudienceAndCrossTenantObjects() {
        String token = ticket();
        var claims = new HashMap<String, Object>(JWTUtil.parseToken(token).getPayloads());
        for (var mutation : List.of(Map.entry("aud", "iot-play"), Map.entry("exp", (Object)1L))) {
            var changed = new HashMap<>(claims); changed.put(mutation.getKey(), mutation.getValue());
            assertThrows(SecurityException.class, () -> access.read(JWTUtil.createToken(changed, secret.getBytes(StandardCharsets.UTF_8))));
        }
        assertThrows(SecurityException.class, () -> access.read(token + "corrupt"));
        var other = new VideoChannelDO(); other.setTenantId(1L); other.setDeleted(false);
        when(channels.selectById(3L)).thenReturn(other);
        assertThrows(SecurityException.class, () -> access.read(token));
        verifyNoInteractions(files);
    }
}

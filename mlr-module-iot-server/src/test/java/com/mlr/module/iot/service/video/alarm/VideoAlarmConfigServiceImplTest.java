package com.mlr.module.iot.service.video.alarm;

import com.mlr.framework.common.exception.ServiceException;
import com.mlr.framework.security.core.LoginUser;
import com.mlr.framework.security.core.service.SecurityFrameworkService;
import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.framework.tenant.config.TenantProperties;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmConfigSaveReqVO;
import com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmConfigDO;
import com.mlr.module.iot.dal.mysql.video.alarm.VideoAlarmConfigMapper;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 校验配置范围、部署默认值、权限和修订号。 */
class VideoAlarmConfigServiceImplTest {
    private final VideoAlarmConfigServiceImpl service = new VideoAlarmConfigServiceImpl();
    private final VideoAlarmConfigMapper mapper = mock(VideoAlarmConfigMapper.class);
    private final SecurityFrameworkService security = mock(SecurityFrameworkService.class);
    private final VideoRuntimeProperties runtime = new VideoRuntimeProperties();
    private final VideoAlarmConfigSaveReqVO request = new VideoAlarmConfigSaveReqVO();

    @BeforeEach
    void setup() {
        TenantContextHolder.setTenantId(2L);
        SecurityFrameworkUtils.setLoginUser(new LoginUser().setId(11L).setUserType(2).setTenantId(1L),
                new MockHttpServletRequest());
        ReflectionTestUtils.setField(service, "mapper", mapper);
        ReflectionTestUtils.setField(service, "runtime", runtime);
        ReflectionTestUtils.setField(service, "tenants", new TenantProperties());
        ReflectionTestUtils.setField(service, "security", security);
        request.setEnabled(true);
        request.setSnapshotEnabled(false);
        request.setRevision(0L);
    }

    @AfterEach
    void clear() {
        TenantContextHolder.clear();
        SecurityContextHolder.clearContext();
    }

    @Test
    void deploymentDefaultYieldsToSavedPolicy() {
        runtime.setStoreSipAlarm(false);
        assertFalse(service.currentPolicy().getPlatform().getEnabled());
        var row = new VideoAlarmConfigDO();
        row.setScopeId(0L);
        row.setEnabled(true);
        row.setKeepDays(30);
        when(mapper.selectByIds(List.of(0L, 2L))).thenReturn(List.of(row));
        var settings = service.currentPolicy();
        assertTrue(settings.getPlatform().getEnabled());
        assertEquals(30, settings.getPlatform().getKeepDays());
        assertTrue(settings.getTenant().getEnabled());
        assertNull(settings.getTenant().getKeepDays());
    }

    /** 升级时不主动拉流，启用录像必须另有录像管理权限。 */
    @Test
    void mediaOptInRequiresRecordingPermission() {
        var tenant = service.currentPolicy().getTenant();
        assertFalse(tenant.getPullOnAlarm());
        assertFalse(tenant.getAlarmRecording());
        assertEquals(10, tenant.getBeforeSeconds());
        assertEquals(10, tenant.getAfterSeconds());
        when(security.hasAnyRoles("super_admin", "tenant_admin")).thenReturn(true);
        request.setAlarmRecording(true);
        assertThrows(AccessDeniedException.class, () -> service.update(false, request));
        verify(mapper, never()).saveIfCurrent(any(), any());
        when(security.hasPermission("iot:video-record:collect")).thenReturn(true);
        when(mapper.saveIfCurrent(any(), eq("11"))).thenReturn(1);
        service.update(false, request);
    }

    @Test
    void onlyPlatformAdminInOwnTenantCanSaveGlobalPolicy() {
        when(security.hasRole("super_admin")).thenReturn(true);
        assertThrows(AccessDeniedException.class, () -> service.update(true, request));
        TenantContextHolder.setTenantId(1L);
        assertThrows(ServiceException.class, () -> service.update(true, request));
        request.setKeepDays(0);
        when(mapper.saveIfCurrent(argThat(row -> row.getScopeId() == 0L), eq("11"))).thenReturn(1);
        service.update(true, request);
    }

    @Test
    void tenantEditsCannotModifyPlatformOrOverwriteStaleRevision() {
        when(security.hasAnyRoles("super_admin", "tenant_admin")).thenReturn(true);
        assertThrows(AccessDeniedException.class, () -> service.update(true, request));
        when(mapper.saveIfCurrent(argThat(row -> row.getScopeId() == 2L && row.getKeepDays() == null),
                eq("11"))).thenReturn(1, 0);
        service.update(false, request);
        assertThrows(ServiceException.class, () -> service.update(false, request));
    }
}

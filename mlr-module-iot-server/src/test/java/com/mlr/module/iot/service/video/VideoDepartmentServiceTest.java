package com.mlr.module.iot.service.video;

import com.mlr.framework.common.biz.system.permission.dto.DeptDataPermissionRespDTO;
import com.mlr.framework.common.enums.UserTypeEnum;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.datapermission.core.rule.dept.DeptDataPermissionRule;
import com.mlr.framework.security.core.LoginUser;
import com.mlr.framework.security.core.service.SecurityFrameworkService;
import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.framework.test.core.ut.BaseMockitoUnitTest;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.dal.mysql.video.device.VideoDeviceMapper;
import com.mlr.module.system.api.dept.DeptApi;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Set;

import static com.mlr.framework.common.exception.enums.GlobalErrorCodeConstants.FORBIDDEN;
import static com.mlr.framework.test.core.util.AssertUtils.assertServiceException;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 验证未分配的国标设备、通道和已分配档案的归属写权限。 */
class VideoDepartmentServiceTest extends BaseMockitoUnitTest {

    @InjectMocks
    private VideoDepartmentService service;
    @Mock
    private VideoDeviceMapper devices;
    @Mock
    private VideoChannelMapper channels;
    @Mock
    private DeptDataPermissionRule departmentRule;
    @Mock
    private DeptApi deptApi;
    @Mock
    private SecurityFrameworkService security;
    @Mock
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    void prepareScope() {
        var user = new LoginUser().setId(1L).setTenantId(1L).setUserType(UserTypeEnum.ADMIN.getValue());
        TenantContextHolder.setTenantId(1L);
        SecurityFrameworkUtils.setLoginUser(user, new MockHttpServletRequest());
        var scope = new DeptDataPermissionRespDTO();
        scope.setAll(true);
        scope.setEnterpriseId(100L);
        scope.setDeptId(103L);
        scope.setEnterpriseDeptIds(Set.of(100L, 103L));
        when(departmentRule.getDeptDataPermission(user)).thenReturn(scope);
        ReflectionTestUtils.setField(service, "transactions", new TransactionTemplate(transactionManager));
    }

    @AfterEach
    void clearScope() {
        TenantContextHolder.clear();
        SecurityContextHolder.clearContext();
    }

    @Test
    void administratorCanAssignUnownedDeviceAndChannel() {
        allowTargetDepartment();
        when(security.hasAnyRoles("super_admin", "tenant_admin")).thenReturn(true);
        when(devices.selectForUpdate(1L)).thenReturn(new VideoDeviceDO());
        when(channels.selectForUpdate(2L)).thenReturn(new VideoChannelDO());

        service.updateDeviceDepartment(1L, 103L);
        service.updateChannelDepartment(2L, 103L);

        verify(devices).updateDepartment(1L, 103L);
        verify(channels).inheritUnassignedDeviceDepartment(1L, 103L);
        verify(channels).updateDepartment(2L, 103L);
    }

    @Test
    void fillsUnassignedChannelsWhenSavingSameDeviceDepartment() {
        allowTargetDepartment();
        when(devices.selectForUpdate(1L)).thenReturn(new VideoDeviceDO().setDeptId(103L));

        service.updateDeviceDepartment(1L, 103L);

        verify(devices, never()).updateDepartment(1L, 103L);
        verify(channels).inheritUnassignedDeviceDepartment(1L, 103L);
    }

    @Test
    void rejectsUnownedChannelForOrdinaryOperator() {
        allowTargetDepartment();
        when(channels.selectForUpdate(2L)).thenReturn(new VideoChannelDO());

        assertServiceException(() -> service.updateChannelDepartment(2L, 103L), FORBIDDEN);
    }

    @Test
    void rejectsCurrentDepartmentOutsideEnterpriseEvenWithAllDepartmentScope() {
        allowTargetDepartment();
        when(devices.selectForUpdate(1L)).thenReturn(new VideoDeviceDO().setDeptId(201L));

        assertServiceException(() -> service.updateDeviceDepartment(1L, 103L), FORBIDDEN);

        verifyNoInteractions(channels);
    }

    @Test
    void rejectsTargetOutsideEnterpriseBeforeCheckingVideoArchive() {
        assertServiceException(() -> service.updateChannelDepartment(2L, 201L), FORBIDDEN);

        verifyNoInteractions(deptApi, devices, channels);
    }

    private void allowTargetDepartment() {
        when(departmentRule.hasDeptPermission(103L)).thenReturn(true);
        when(deptApi.validateDeptList(List.of(103L))).thenReturn(CommonResult.success(true));
    }
}

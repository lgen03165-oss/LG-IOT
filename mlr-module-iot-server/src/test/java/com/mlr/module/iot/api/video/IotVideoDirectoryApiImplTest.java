package com.mlr.module.iot.api.video;

import com.mlr.module.iot.api.video.dto.IotVideoDirectoryChannelRespDTO;
import com.mlr.framework.common.biz.system.permission.PermissionCommonApi;
import com.mlr.framework.common.biz.system.permission.dto.DeptDataPermissionRespDTO;
import com.mlr.framework.common.enums.UserTypeEnum;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.security.core.LoginUser;
import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.service.video.channel.IotVideoDirectoryServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 仓储目录仅向当前企业和岗位范围返回已归属的视频通道。 */
class IotVideoDirectoryApiImplTest {

    @AfterEach
    void clearContext() {
        TenantContextHolder.clear();
        SecurityContextHolder.clearContext();
    }

    @Test
    void enterpriseAllDoesNotIncludeOtherEnterprisesOrTenants() {
        var user = new LoginUser().setId(10L).setTenantId(1L).setUserType(UserTypeEnum.ADMIN.getValue());
        SecurityFrameworkUtils.setLoginUser(user, new MockHttpServletRequest());
        TenantContextHolder.setTenantId(1L);
        var scope = new DeptDataPermissionRespDTO();
        scope.setAll(true);
        scope.setEnterpriseId(100L);
        scope.setDeptId(101L);
        scope.setEnterpriseDeptIds(Set.of(100L, 101L));
        var permissions = mock(PermissionCommonApi.class);
        when(permissions.getDeptDataPermission(10L)).thenReturn(CommonResult.success(scope));
        var mapper = mock(VideoChannelMapper.class);
        var ids = List.of(1L, 2L, 3L, 4L, 5L);
        when(mapper.selectByIds(ids)).thenReturn(List.of(
                channel(1L, 1L, 101L),
                channel(2L, 1L, 201L),
                channel(3L, 2L, 101L),
                channel(4L, 1L, null),
                channel(5L, 1L, 101L).setChannelType("BUSINESS_GROUP")));
        var service = new IotVideoDirectoryServiceImpl();
        ReflectionTestUtils.setField(service, "permissionApi", permissions);
        ReflectionTestUtils.setField(service, "channelMapper", mapper);
        var api = new IotVideoDirectoryApiImpl();
        ReflectionTestUtils.setField(api, "directoryService", service);

        assertEquals(List.of(new IotVideoDirectoryChannelRespDTO(1L, "通道", 101L)), api.list(ids).getCheckedData());
    }

    private VideoChannelDO channel(Long id, Long tenantId, Long deptId) {
        var result = new VideoChannelDO().setId(id).setName("通道").setDeptId(deptId);
        result.setTenantId(tenantId);
        return result;
    }
}

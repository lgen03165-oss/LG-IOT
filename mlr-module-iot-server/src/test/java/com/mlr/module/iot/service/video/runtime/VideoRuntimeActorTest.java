package com.mlr.module.iot.service.video.runtime;

import com.mlr.framework.common.enums.UserTypeEnum;
import com.mlr.framework.common.exception.ServiceException;
import com.mlr.framework.security.core.LoginUser;
import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.*;

/** 验证视频后台任务的租户与审计作用域不会污染处理线程。 */
class VideoRuntimeActorTest {

    @AfterEach
    void clearContext() {
        TenantContextHolder.clear();
        SecurityContextHolder.clearContext();
    }

    @Test
    void successRestoresExistingUserAndTenant() {
        LoginUser originalUser = new LoginUser().setId(91L)
                .setUserType(UserTypeEnum.ADMIN.getValue()).setTenantId(12L);
        SecurityFrameworkUtils.setLoginUser(originalUser, new org.springframework.mock.web.MockHttpServletRequest());
        var originalSecurity = SecurityContextHolder.getContext();
        TenantContextHolder.setTenantId(12L);
        TenantContextHolder.setIgnore(true);

        String result = VideoRuntimeActor.run(28L, () -> {
            assertEquals(28L, TenantContextHolder.getRequiredTenantId());
            assertFalse(TenantContextHolder.isIgnore());
            assertEquals(28L, SecurityFrameworkUtils.getLoginUser().getTenantId());
            assertNotNull(SecurityFrameworkUtils.getLoginUserId(), "后台写入必须有审计操作人");
            assertNotEquals(originalUser.getId(), SecurityFrameworkUtils.getLoginUserId());
            return "完成";
        });

        assertEquals("完成", result);
        assertSame(originalSecurity, SecurityContextHolder.getContext());
        assertSame(originalUser, SecurityFrameworkUtils.getLoginUser());
        assertEquals(12L, TenantContextHolder.getRequiredTenantId());
        assertTrue(TenantContextHolder.isIgnore());
    }

    @Test
    void failurePreservesBusinessErrorAndRestoresContext() {
        TenantContextHolder.setTenantId(12L);
        var originalSecurity = SecurityContextHolder.getContext();
        ServiceException businessError = new ServiceException(1002003, "测试业务异常");

        ServiceException actual = assertThrows(ServiceException.class,
                () -> VideoRuntimeActor.run(28L, () -> {
                    assertEquals(28L, TenantContextHolder.getRequiredTenantId());
                    throw businessError;
                }));

        assertSame(businessError, actual);
        assertSame(originalSecurity, SecurityContextHolder.getContext());
        assertNull(SecurityFrameworkUtils.getLoginUser());
        assertEquals(12L, TenantContextHolder.getRequiredTenantId());
        assertFalse(TenantContextHolder.isIgnore());
    }

    @Test
    void nestedBackgroundTasksRestoreOuterScopeThenClearIdentity() {
        assertNull(TenantContextHolder.getTenantId());
        assertNull(SecurityFrameworkUtils.getLoginUser());

        VideoRuntimeActor.run(28L, () -> {
            var outerUser = SecurityFrameworkUtils.getLoginUser();
            VideoRuntimeActor.run(39L, () -> {
                assertEquals(39L, TenantContextHolder.getRequiredTenantId());
                assertEquals(39L, SecurityFrameworkUtils.getLoginUser().getTenantId());
                return null;
            });
            assertEquals(28L, TenantContextHolder.getRequiredTenantId());
            assertSame(outerUser, SecurityFrameworkUtils.getLoginUser());
            return null;
        });

        assertNull(TenantContextHolder.getTenantId());
        assertNull(SecurityFrameworkUtils.getLoginUser());
        assertFalse(TenantContextHolder.isIgnore());
    }
}

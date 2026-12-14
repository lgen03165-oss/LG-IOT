package com.mlr.module.iot.service.video.runtime;

import com.mlr.framework.security.core.LoginUser;
import com.mlr.module.iot.framework.tenant.IotTenantUtils;

import org.springframework.security.core.context.SecurityContextHolder;

import java.util.function.Supplier;

/** 回调与定时任务显式恢复可信租户和系统审计身份，并保证退出时恢复原上下文。 */
public final class VideoRuntimeActor {
    public static final Long SYSTEM_ACTOR_ID = 0L;

    private VideoRuntimeActor() {}

    public static <T> T run(Long tenant, Supplier<T> action) {
        var previous = SecurityContextHolder.getContext();
        try {
            SecurityContextHolder.setContext(SecurityContextHolder.createEmptyContext());
            var actor = new LoginUser().setId(SYSTEM_ACTOR_ID)
                    .setUserType(com.mlr.framework.common.enums.UserTypeEnum.ADMIN.getValue())
                    .setTenantId(tenant);
            SecurityContextHolder.getContext().setAuthentication(
                    new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                            actor, null, java.util.Collections.emptyList()));
            return IotTenantUtils.executeAndUnwrap(tenant, action::get);
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }
}

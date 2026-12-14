package com.mlr.module.iot.framework;

import com.mlr.module.iot.core.security.IotSecurityProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 钉住打包进去的 application.yaml：媒体回调免集群签名这一项确实绑上、能过启动校验，以及仓储视频目录由接口使用 System 登录态核权。
 * 缩进写错时配置会静默不生效，切 ENFORCE 后媒体回调全被 401，单靠肉眼看不出来。
 */
class IotSelfAuthenticatedRpcPathsConfigTest {

    @Test
    void packagedConfigUsesEndpointCredentialsForMediaHooksAndWarehouseDirectory() throws Exception {
        StandardEnvironment environment = new StandardEnvironment();
        for (PropertySource<?> source : new YamlPropertySourceLoader()
                .load("application.yaml", new ClassPathResource("application.yaml"))) {
            environment.getPropertySources().addLast(source);
        }
        IotSecurityProperties properties = new Binder(ConfigurationPropertySources.get(environment))
                .bind("mlr.security", IotSecurityProperties.class).orElseGet(IotSecurityProperties::new);
        IotSecurityProperties.InternalAuth auth = properties.getInternalAuth();

        assertEquals(List.of("/rpc-api/iot/video/hook",
                "/rpc-api/iot/video-directory/list", "/rpc-api/iot/video-directory/visible",
                "/rpc-api/iot/video-directory/fence-source"), auth.getSelfAuthenticatedRpcPaths());
        assertTrue(auth.isSelfAuthenticatedRpcPathsValid());
        assertTrue(auth.isSelfAuthenticatedRpcPath("/rpc-api/iot/video/hook/1/on_play"));
        assertFalse(auth.isSelfAuthenticatedRpcPath("/rpc-api/iot/video/authenticate"), "视频网关接口仍须集群签名");
        assertFalse(auth.isSelfAuthenticatedRpcPath("/rpc-api/iot/device/auth"), "设备认证接口仍须集群签名");
    }

    @Test
    void registeredFilterRejectsUnsignedRpcByDefault() throws Exception {
        IotSecurityProperties properties = new IotSecurityProperties();
        properties.getInternalAuth().setSecret("iot-test-only-secret-32-bytes-long");
        var registration = new com.mlr.module.iot.framework.security.config.IotInternalAuthConfiguration()
                .iotInternalRpcFilter(properties);
        assertTrue(registration.getUrlPatterns().contains("/*"));
        assertTrue(registration.getOrder() < 0, "内部签名必须在请求进入业务接口前校验");
        var request = new org.springframework.mock.web.MockHttpServletRequest("POST", "/rpc-api/iot/device/auth");
        var response = new org.springframework.mock.web.MockHttpServletResponse();
        registration.getFilter().doFilter(request, response, (req, res) -> fail("未签名请求不能进入接口"));
        assertEquals(401, response.getStatus());
    }

}

package com.mlr.module.iot.framework.security.config;
import com.mlr.module.iot.core.security.IotSecurityProperties;
import com.mlr.module.iot.core.security.RpcServiceAuthenticationFilter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
/** 仅在物联网服务注册内部验签，不改动芋道全局安全底座。 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(IotSecurityProperties.class)
public class IotInternalAuthConfiguration {
    @Bean
    public FilterRegistrationBean<RpcServiceAuthenticationFilter> iotInternalRpcFilter(IotSecurityProperties properties) {
        var bean = new FilterRegistrationBean<>(new RpcServiceAuthenticationFilter(properties));
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        bean.addUrlPatterns("/*");
        return bean;
    }
}

package com.mlr.module.iot.framework.security.config;

import cn.nqkj.mlr.runtime.security.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.*;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="mlr.fence.video-enabled",havingValue="true")
@EnableConfigurationProperties(InternalClients.class)
public class FenceVideoInternalConfiguration {
    @Bean public FilterRegistrationBean<InternalAuthenticationFilter> fenceVideoInternalFilter(InternalClients clients) {
        var bean=new FilterRegistrationBean<>(new InternalAuthenticationFilter(clients));
        bean.setName("fenceVideoInternalFilter");bean.setOrder(-200);bean.addUrlPatterns("/internal/fence/video/*");return bean;
    }
}

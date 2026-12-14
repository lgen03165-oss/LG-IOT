package com.mlr.module.iot.gateway.config;

import com.mlr.module.iot.core.biz.IotDeviceCommonApi;
import com.mlr.module.iot.core.mq.producer.IotDeviceMessageProducer;
import com.mlr.module.iot.gateway.protocol.IotProtocolManager;
import com.mlr.module.iot.gateway.protocol.access.IotAccessRuntimeClient;
import com.mlr.module.iot.gateway.protocol.access.IotPublishedAccessRuntime;
import com.mlr.module.iot.gateway.serialize.IotMessageSerializerManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * IoT 网关配置类
 *
 * @author 芋道源码
 */
@Configuration
@EnableConfigurationProperties({IotGatewayProperties.class, IotRpcInternalAuthProperties.class})
public class IotGatewayConfiguration {

    @Bean
    public IotMessageSerializerManager iotMessageSerializerManager() {
        return new IotMessageSerializerManager();
    }

    @Bean
    public IotProtocolManager iotProtocolManager(IotGatewayProperties gatewayProperties,
                                                 IotAccessRuntimeClient client, IotDeviceCommonApi devices,
                                                 IotDeviceMessageProducer producer) {
        return new IotProtocolManager(gatewayProperties,
                new IotPublishedAccessRuntime(gatewayProperties.getAccessRuntime(), client, devices, producer));
    }

    @Bean
    public IotRpcSignatureInterceptor iotRpcSignatureInterceptor(IotRpcInternalAuthProperties properties,
                                                                 @Value("${spring.application.name}") String serviceId) {
        return new IotRpcSignatureInterceptor(properties, serviceId);
    }

}

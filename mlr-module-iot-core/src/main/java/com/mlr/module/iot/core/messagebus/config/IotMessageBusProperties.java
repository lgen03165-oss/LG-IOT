package com.mlr.module.iot.core.messagebus.config;

import com.mlr.module.iot.core.constants.ErrorCodeConstants;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

/**
 * IoT 消息总线配置属性
 *
 * @author 芋道源码
 */
@ConfigurationProperties("mlr.iot.message-bus")
@Data
@Validated
public class IotMessageBusProperties {

    /**
     * 消息总线类型
     *
     * 可选值：local、redis、rocketmq、kafka、rabbitmq
     */
    @NotNull(message = ErrorCodeConstants.IOT_MESSAGE_BUS_PROPERTIES_TYPE_MESSAGE)
    private String type = "local";

}

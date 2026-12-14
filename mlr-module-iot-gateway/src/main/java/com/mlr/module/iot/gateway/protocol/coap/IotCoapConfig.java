package com.mlr.module.iot.gateway.protocol.coap;

import com.mlr.module.iot.gateway.constants.ErrorCodeConstants;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * IoT CoAP 协议配置
 *
 * @author 芋道源码
 */
@Data
public class IotCoapConfig {

    /**
     * 最大消息大小（字节）
     */
    @NotNull(message = ErrorCodeConstants.IOT_COAP_CONFIG_MAX_MESSAGE_SIZE_MESSAGE)
    @Min(value = 64, message = ErrorCodeConstants.IOT_COAP_CONFIG_MAX_MESSAGE_SIZE_MESSAGE_2)
    private Integer maxMessageSize = 1024;

    /**
     * ACK 超时时间（毫秒）
     */
    @NotNull(message = ErrorCodeConstants.IOT_COAP_CONFIG_ACK_TIMEOUT_MS_MESSAGE)
    @Min(value = 100, message = ErrorCodeConstants.IOT_COAP_CONFIG_ACK_TIMEOUT_MS_MESSAGE_2)
    private Integer ackTimeoutMs = 2000;

    /**
     * 最大重传次数
     */
    @NotNull(message = ErrorCodeConstants.IOT_COAP_CONFIG_MAX_RETRANSMIT_MESSAGE)
    @Min(value = 0, message = ErrorCodeConstants.IOT_COAP_CONFIG_MAX_RETRANSMIT_MESSAGE_2)
    private Integer maxRetransmit = 4;

}

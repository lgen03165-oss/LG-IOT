package com.mlr.module.iot.gateway.protocol.udp;

import com.mlr.module.iot.gateway.constants.ErrorCodeConstants;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * IoT UDP 协议配置
 *
 * @author 芋道源码
 */
@Data
public class IotUdpConfig {

    /**
     * 最大会话数
     */
    @NotNull(message = ErrorCodeConstants.IOT_UDP_CONFIG_MAX_SESSIONS_MESSAGE)
    @Min(value = 1, message = ErrorCodeConstants.IOT_UDP_CONFIG_MAX_SESSIONS_MESSAGE_2)
    private Integer maxSessions = 1000;
    /**
     * 会话超时时间（毫秒）
     * <p>
     * 基于 Guava Cache 的 expireAfterAccess 实现自动过期清理
     */
    @NotNull(message = ErrorCodeConstants.IOT_UDP_CONFIG_SESSION_TIMEOUT_MS_MESSAGE)
    @Min(value = 1000, message = ErrorCodeConstants.IOT_UDP_CONFIG_SESSION_TIMEOUT_MS_MESSAGE_2)
    private Long sessionTimeoutMs = 60000L;

    /**
     * 接收缓冲区大小（字节）
     */
    @NotNull(message = ErrorCodeConstants.IOT_UDP_CONFIG_RECEIVE_BUFFER_SIZE_MESSAGE)
    @Min(value = 1024, message = ErrorCodeConstants.IOT_UDP_CONFIG_RECEIVE_BUFFER_SIZE_MESSAGE_2)
    private Integer receiveBufferSize = 65536;
    /**
     * 发送缓冲区大小（字节）
     */
    @NotNull(message = ErrorCodeConstants.IOT_UDP_CONFIG_SEND_BUFFER_SIZE_MESSAGE)
    @Min(value = 1024, message = ErrorCodeConstants.IOT_UDP_CONFIG_SEND_BUFFER_SIZE_MESSAGE_2)
    private Integer sendBufferSize = 65536;

}

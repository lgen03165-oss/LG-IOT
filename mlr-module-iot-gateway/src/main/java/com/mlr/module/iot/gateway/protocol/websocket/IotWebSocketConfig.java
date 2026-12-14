package com.mlr.module.iot.gateway.protocol.websocket;

import com.mlr.module.iot.gateway.constants.ErrorCodeConstants;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * IoT WebSocket 协议配置
 *
 * @author 芋道源码
 */
@Data
public class IotWebSocketConfig {

    /**
     * WebSocket 路径（默认：/ws）
     */
    @NotEmpty(message = ErrorCodeConstants.IOT_WEB_SOCKET_CONFIG_PATH_MESSAGE)
    private String path = "/ws";

    /**
     * 最大消息大小（字节，默认 64KB）
     */
    @NotNull(message = ErrorCodeConstants.IOT_COAP_CONFIG_MAX_MESSAGE_SIZE_MESSAGE)
    private Integer maxMessageSize = 65536;
    /**
     * 最大帧大小（字节，默认 64KB）
     */
    @NotNull(message = ErrorCodeConstants.IOT_WEB_SOCKET_CONFIG_MAX_FRAME_SIZE_MESSAGE)
    private Integer maxFrameSize = 65536;

    /**
     * 空闲超时时间（秒，默认 60）
     */
    @NotNull(message = ErrorCodeConstants.IOT_WEB_SOCKET_CONFIG_IDLE_TIMEOUT_SECONDS_MESSAGE)
    private Integer idleTimeoutSeconds = 60;

}

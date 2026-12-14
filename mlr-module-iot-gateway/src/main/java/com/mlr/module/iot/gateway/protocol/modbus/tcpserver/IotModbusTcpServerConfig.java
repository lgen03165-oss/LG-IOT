package com.mlr.module.iot.gateway.protocol.modbus.tcpserver;

import com.mlr.module.iot.gateway.constants.ErrorCodeConstants;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * IoT Modbus TCP Server 协议配置
 *
 * @author 芋道源码
 */
@Data
public class IotModbusTcpServerConfig {

    /**
     * 配置刷新间隔（秒）
     */
    @NotNull(message = ErrorCodeConstants.IOT_MODBUS_TCP_CLIENT_CONFIG_CONFIG_REFRESH_INTERVAL_MESSAGE)
    @Min(value = 1, message = ErrorCodeConstants.IOT_MODBUS_TCP_CLIENT_CONFIG_CONFIG_REFRESH_INTERVAL_MESSAGE_2)
    private Integer configRefreshInterval = 30;

    /**
     * 自定义功能码（用于认证等扩展交互）
     * Modbus 协议保留 65-72 给用户自定义，默认 65
     */
    @NotNull(message = ErrorCodeConstants.IOT_MODBUS_TCP_SERVER_CONFIG_CUSTOM_FUNCTION_CODE_MESSAGE)
    @Min(value = 65, message = ErrorCodeConstants.IOT_MODBUS_TCP_SERVER_CONFIG_CUSTOM_FUNCTION_CODE_MESSAGE_2)
    @Max(value = 72, message = ErrorCodeConstants.IOT_MODBUS_TCP_SERVER_CONFIG_CUSTOM_FUNCTION_CODE_MESSAGE_3)
    private Integer customFunctionCode = 65;

    /**
     * Pending Request 超时时间（毫秒）
     */
    @NotNull(message = ErrorCodeConstants.IOT_MODBUS_TCP_SERVER_CONFIG_REQUEST_TIMEOUT_MESSAGE)
    private Integer requestTimeout = 5000;

    /**
     * Pending Request 清理间隔（毫秒）
     */
    @NotNull(message = ErrorCodeConstants.IOT_MODBUS_TCP_SERVER_CONFIG_REQUEST_CLEANUP_INTERVAL_MESSAGE)
    private Integer requestCleanupInterval = 10000;

}

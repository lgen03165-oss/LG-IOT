package com.mlr.module.iot.gateway.protocol.modbus.tcpclient;

import com.mlr.module.iot.gateway.constants.ErrorCodeConstants;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * IoT Modbus TCP Client 协议配置
 *
 * @author 芋道源码
 */
@Data
public class IotModbusTcpClientConfig {

    /**
     * 配置刷新间隔（秒）
     */
    @NotNull(message = ErrorCodeConstants.IOT_MODBUS_TCP_CLIENT_CONFIG_CONFIG_REFRESH_INTERVAL_MESSAGE)
    @Min(value = 1, message = ErrorCodeConstants.IOT_MODBUS_TCP_CLIENT_CONFIG_CONFIG_REFRESH_INTERVAL_MESSAGE_2)
    private Integer configRefreshInterval = 30;

}

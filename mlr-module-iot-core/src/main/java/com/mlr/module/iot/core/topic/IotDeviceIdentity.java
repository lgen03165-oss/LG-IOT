package com.mlr.module.iot.core.topic;

import com.mlr.module.iot.core.constants.ErrorCodeConstants;

import jakarta.validation.constraints.NotEmpty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * IoT 设备标识
 *
 * 用于标识一个设备的基本信息（productKey + deviceName）
 *
 * @author 芋道源码
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class IotDeviceIdentity {

    /**
     * 产品标识
     */
    @NotEmpty(message = ErrorCodeConstants.IOT_DEVICE_IDENTITY_PRODUCT_KEY_MESSAGE)
    private String productKey;

    /**
     * 设备名称
     */
    @NotEmpty(message = ErrorCodeConstants.IOT_DEVICE_IDENTITY_DEVICE_NAME_MESSAGE)
    private String deviceName;

}

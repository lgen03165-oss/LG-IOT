package com.mlr.module.iot.core.biz.dto;

import com.mlr.module.iot.core.constants.ErrorCodeConstants;

import com.mlr.module.iot.core.topic.auth.IotSubDeviceRegisterReqDTO;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/**
 * IoT 子设备动态注册 Request DTO
 * <p>
 * 额外包含了网关设备的标识信息
 *
 * @author 芋道源码
 */
@Data
public class IotSubDeviceRegisterFullReqDTO {

    /**
     * 网关设备 ProductKey
     */
    @NotEmpty(message = ErrorCodeConstants.IOT_SUB_DEVICE_REGISTER_FULL_REQ_DTO_GATEWAY_PRODUCT_KEY_MESSAGE)
    private String gatewayProductKey;

    /**
     * 网关设备 DeviceName
     */
    @NotEmpty(message = ErrorCodeConstants.IOT_SUB_DEVICE_REGISTER_FULL_REQ_DTO_GATEWAY_DEVICE_NAME_MESSAGE)
    private String gatewayDeviceName;

    /**
     * 子设备注册列表
     */
    @NotNull(message = ErrorCodeConstants.IOT_SUB_DEVICE_REGISTER_FULL_REQ_DTO_SUB_DEVICES_MESSAGE)
    private List<IotSubDeviceRegisterReqDTO> subDevices;

}

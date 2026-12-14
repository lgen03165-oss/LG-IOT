package com.mlr.module.iot.core.biz.dto;

import com.mlr.module.iot.core.constants.ErrorCodeConstants;

import jakarta.validation.constraints.NotEmpty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * IoT 设备认证 Request DTO
 *
 * @author 芋道源码
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class IotDeviceAuthReqDTO {

    /**
     * 客户端 ID
     */
    @NotEmpty(message = ErrorCodeConstants.IOT_DEVICE_AUTH_REQ_DTO_CLIENT_ID_MESSAGE)
    private String clientId;

    /**
     * 用户名
     */
    @NotEmpty(message = ErrorCodeConstants.IOT_DEVICE_AUTH_REQ_DTO_USERNAME_MESSAGE)
    private String username;

    /**
     * 密码
     */
    @NotEmpty(message = ErrorCodeConstants.IOT_DEVICE_AUTH_REQ_DTO_PASSWORD_MESSAGE)
    private String password;

}

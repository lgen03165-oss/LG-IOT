package com.mlr.module.iot.core.topic.topo;

import com.mlr.module.iot.core.constants.ErrorCodeConstants;

import com.mlr.module.iot.core.enums.IotDeviceMessageMethodEnum;
import com.mlr.module.iot.core.topic.IotDeviceIdentity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

/**
 * IoT 设备拓扑删除 Request DTO
 * <p>
 * 用于 {@link IotDeviceMessageMethodEnum#TOPO_DELETE} 消息的 params 参数
 *
 * @author 芋道源码
 * @see <a href="https://help.aliyun.com/zh/marketplace/delete-a-topological-relationship">阿里云 - 删除拓扑关系</a>
 */
@Data
public class IotDeviceTopoDeleteReqDTO {

    /**
     * 子设备标识列表
     */
    @Valid
    @NotEmpty(message = ErrorCodeConstants.IOT_DEVICE_TOPO_DELETE_REQ_DTO_SUB_DEVICES_MESSAGE)
    private List<IotDeviceIdentity> subDevices;

}

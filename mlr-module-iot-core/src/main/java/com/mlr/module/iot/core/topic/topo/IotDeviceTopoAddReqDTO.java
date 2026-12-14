package com.mlr.module.iot.core.topic.topo;

import com.mlr.module.iot.core.constants.ErrorCodeConstants;

import com.mlr.module.iot.core.biz.dto.IotDeviceAuthReqDTO;
import com.mlr.module.iot.core.enums.IotDeviceMessageMethodEnum;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

/**
 * IoT 设备拓扑添加 Request DTO
 * <p>
 * 用于 {@link IotDeviceMessageMethodEnum#TOPO_ADD} 消息的 params 参数
 *
 * @author 芋道源码
 * @see <a href="http://help.aliyun.com/zh/marketplace/add-topological-relationship">阿里云 - 添加拓扑关系</a>
 */
@Data
public class IotDeviceTopoAddReqDTO {

    /**
     * 子设备认证信息列表
     * <p>
     * 复用 {@link IotDeviceAuthReqDTO}，包含 clientId、username、password
     */
    @NotEmpty(message = ErrorCodeConstants.IOT_DEVICE_TOPO_ADD_REQ_DTO_SUB_DEVICES_MESSAGE)
    private List<IotDeviceAuthReqDTO> subDevices;

}

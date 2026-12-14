package com.mlr.module.iot.controller.admin.rule.vo.scene;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import com.mlr.framework.common.enums.CommonStatusEnum;
import com.mlr.framework.common.validation.InEnum;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Schema(description = "管理后台 - IoT 场景联动更新状态 Request VO")
@Data
public class IotSceneRuleUpdateStatusReqVO {

    @Schema(description = "场景联动编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1024")
    @NotNull(message = ErrorCodeConstants.IOT_SCENE_RULE_UPDATE_STATUS_REQ_VO_ID_MESSAGE)
    private Long id;

    @Schema(description = "状态", requiredMode = Schema.RequiredMode.REQUIRED, example = "0")
    @NotNull(message = ErrorCodeConstants.IOT_DEVICE_MODBUS_CONFIG_SAVE_REQ_VO_STATUS_MESSAGE)
    @InEnum(value = CommonStatusEnum.class, message = com.mlr.module.iot.constants.ErrorCodeConstants.IOT_SCENE_RULE_UPDATE_STATUS_REQ_VO_VALIDATION_MESSAGE)
    private Integer status;

}

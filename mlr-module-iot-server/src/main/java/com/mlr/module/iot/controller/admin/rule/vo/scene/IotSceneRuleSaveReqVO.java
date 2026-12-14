package com.mlr.module.iot.controller.admin.rule.vo.scene;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import com.mlr.framework.common.enums.CommonStatusEnum;
import com.mlr.framework.common.validation.InEnum;
import com.mlr.module.iot.dal.dataobject.rule.IotSceneRuleDO;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Schema(description = "管理后台 - IoT 场景联动新增/修改 Request VO")
@Data
public class IotSceneRuleSaveReqVO {

    @Schema(description = "场景编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "15865")
    private Long id;

    @Schema(description = "场景名称", requiredMode = Schema.RequiredMode.REQUIRED, example = "赵六")
    @NotEmpty(message = ErrorCodeConstants.IOT_SCENE_RULE_SAVE_REQ_VO_NAME_MESSAGE)
    private String name;

    @Schema(description = "场景描述", example = "你猜")
    private String description;

    @Schema(description = "场景状态", requiredMode = Schema.RequiredMode.REQUIRED, example = "2")
    @NotNull(message = ErrorCodeConstants.IOT_SCENE_RULE_SAVE_REQ_VO_STATUS_MESSAGE)
    @InEnum(CommonStatusEnum.class)
    private Integer status;

    @Schema(description = "触发器数组", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotEmpty(message = ErrorCodeConstants.IOT_SCENE_RULE_SAVE_REQ_VO_TRIGGERS_MESSAGE)
    private List<IotSceneRuleDO.Trigger> triggers;

    @Schema(description = "执行器数组", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotEmpty(message = ErrorCodeConstants.IOT_SCENE_RULE_SAVE_REQ_VO_ACTIONS_MESSAGE)
    private List<IotSceneRuleDO.Action> actions;

}

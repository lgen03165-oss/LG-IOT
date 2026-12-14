package com.mlr.module.iot.controller.admin.rule.vo.data.rule;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import com.mlr.framework.common.enums.CommonStatusEnum;
import com.mlr.framework.common.validation.InEnum;
import com.mlr.module.iot.dal.dataobject.rule.IotDataRuleDO;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Schema(description = "管理后台 - IoT 数据流转规则新增/修改 Request VO")
@Data
public class IotDataRuleSaveReqVO {

    @Schema(description = "数据流转规则编号", example = "8540")
    private Long id;

    @Schema(description = "数据流转规则名称", requiredMode = Schema.RequiredMode.REQUIRED, example = "芋艿")
    @NotEmpty(message = ErrorCodeConstants.IOT_DATA_RULE_SAVE_REQ_VO_NAME_MESSAGE)
    private String name;

    @Schema(description = "数据流转规则描述", example = "你猜")
    private String description;

    @Schema(description = "数据流转规则状态", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    @NotNull(message = ErrorCodeConstants.IOT_DATA_RULE_SAVE_REQ_VO_STATUS_MESSAGE)
    @InEnum(CommonStatusEnum.class)
    private Integer status;

    @Schema(description = "数据源配置数组", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotEmpty(message = ErrorCodeConstants.IOT_DATA_RULE_SAVE_REQ_VO_SOURCE_CONFIGS_MESSAGE)
    private List<IotDataRuleDO.SourceConfig> sourceConfigs;

    @Schema(description = "数据目的编号数组", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotEmpty(message = ErrorCodeConstants.IOT_DATA_RULE_SAVE_REQ_VO_SINK_IDS_MESSAGE)
    private List<Long> sinkIds;

}

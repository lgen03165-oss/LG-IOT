package com.mlr.module.iot.controller.admin.rule.vo.data.sink;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import com.mlr.framework.common.enums.CommonStatusEnum;
import com.mlr.framework.common.validation.InEnum;
import com.mlr.module.iot.dal.dataobject.rule.config.IotAbstractDataSinkConfig;
import com.mlr.module.iot.enums.rule.IotDataSinkTypeEnum;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Schema(description = "管理后台 - IoT 数据流转目的新增/修改 Request VO")
@Data
public class IotDataSinkSaveReqVO {

    @Schema(description = "数据目的编号", example = "18564")
    private Long id;

    @Schema(description = "数据目的名称", requiredMode = Schema.RequiredMode.REQUIRED, example = "赵六")
    @NotEmpty(message = ErrorCodeConstants.IOT_DATA_SINK_SAVE_REQ_VO_NAME_MESSAGE)
    private String name;

    @Schema(description = "数据目的描述", example = "随便")
    private String description;

    @Schema(description = "数据目的状态", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    @NotNull(message = ErrorCodeConstants.IOT_DATA_SINK_SAVE_REQ_VO_STATUS_MESSAGE)
    @InEnum(CommonStatusEnum.class)
    private Integer status;

    @Schema(description = "数据目的类型", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    @NotNull(message = ErrorCodeConstants.IOT_DATA_SINK_SAVE_REQ_VO_TYPE_MESSAGE)
    @InEnum(IotDataSinkTypeEnum.class)
    private Integer type;

    @Schema(description = "数据目的配置")
    @NotNull(message = ErrorCodeConstants.IOT_DATA_SINK_SAVE_REQ_VO_CONFIG_MESSAGE)
    private IotAbstractDataSinkConfig config;

}

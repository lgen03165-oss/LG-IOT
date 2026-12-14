package com.mlr.module.iot.controller.admin.alert.vo.config;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import com.mlr.framework.common.enums.CommonStatusEnum;
import com.mlr.framework.common.validation.InEnum;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Schema(description = "管理后台 - IoT 告警配置新增/修改 Request VO")
@Data
public class IotAlertConfigSaveReqVO {

    @Schema(description = "配置编号", example = "3566")
    private Long id;

    @Schema(description = "配置名称", requiredMode = Schema.RequiredMode.REQUIRED, example = "赵六")
    @NotEmpty(message = ErrorCodeConstants.IOT_ALERT_CONFIG_SAVE_REQ_VO_NAME_MESSAGE)
    private String name;

    @Schema(description = "配置描述", example = "你猜")
    private String description;

    @Schema(description = "告警级别", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    @NotNull(message = ErrorCodeConstants.IOT_ALERT_CONFIG_SAVE_REQ_VO_LEVEL_MESSAGE)
    private Integer level;

    @Schema(description = "配置状态", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    @NotNull(message = ErrorCodeConstants.IOT_ALERT_CONFIG_SAVE_REQ_VO_STATUS_MESSAGE)
    @InEnum(CommonStatusEnum.class)
    private Integer status;

    @Schema(description = "关联的场景联动规则编号数组")
    @NotEmpty(message = ErrorCodeConstants.IOT_ALERT_CONFIG_SAVE_REQ_VO_SCENE_RULE_IDS_MESSAGE)
    private List<Long> sceneRuleIds;

    @Schema(description = "接收的用户编号数组")
    @NotEmpty(message = ErrorCodeConstants.IOT_ALERT_CONFIG_SAVE_REQ_VO_RECEIVE_USER_IDS_MESSAGE)
    private List<Long> receiveUserIds;

    @Schema(description = "接收的类型数组")
    @NotEmpty(message = ErrorCodeConstants.IOT_ALERT_CONFIG_SAVE_REQ_VO_RECEIVE_TYPES_MESSAGE)
    private List<Integer> receiveTypes;

    @Schema(description = "短信模板编号", example = "iot_alert_sms")
    private String smsTemplateCode;

    @Schema(description = "邮件模板编号", example = "iot_alert_mail")
    private String mailTemplateCode;

    @Schema(description = "站内信模板编号", example = "iot_alert_notify")
    private String notifyTemplateCode;
}

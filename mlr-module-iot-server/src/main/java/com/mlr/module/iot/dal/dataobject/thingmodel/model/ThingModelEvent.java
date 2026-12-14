package com.mlr.module.iot.dal.dataobject.thingmodel.model;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import com.mlr.framework.common.validation.InEnum;
import com.mlr.module.iot.enums.thingmodel.IotThingModelServiceEventTypeEnum;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

import java.util.List;

/**
 * IoT 物模型中的事件
 *
 * @author HUIHUI
 */
@Data
public class ThingModelEvent {

    /**
     * 事件标识符
     */
    @NotEmpty(message = ErrorCodeConstants.THING_MODEL_EVENT_IDENTIFIER_MESSAGE)
    @Pattern(regexp = "^[a-zA-Z][a-zA-Z0-9_]{0,31}$", message = ErrorCodeConstants.THING_MODEL_EVENT_IDENTIFIER_MESSAGE_2)
    private String identifier;
    /**
     * 事件名称
     */
    @NotEmpty(message = ErrorCodeConstants.THING_MODEL_EVENT_NAME_MESSAGE)
    private String name;
    /**
     * 是否是标准品类的必选事件
     */
    private Boolean required;
    /**
     * 事件类型
     *
     * 枚举 {@link IotThingModelServiceEventTypeEnum}
     */
    @NotEmpty(message = ErrorCodeConstants.THING_MODEL_EVENT_TYPE_MESSAGE)
    @InEnum(IotThingModelServiceEventTypeEnum.class)
    private String type;
    /**
     * 事件的输出参数
     *
     * 输出参数定义事件调用后返回的结果或反馈信息，用于确认操作结果或提供额外的信息。
     */
    @Valid
    private List<ThingModelParam> outputParams;
    /**
     * 标识设备需要执行的具体操作
     */
    private String method;

}

package com.mlr.module.iot.dal.dataobject.thingmodel.model;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import com.mlr.framework.common.validation.InEnum;
import com.mlr.module.iot.dal.dataobject.thingmodel.model.dataType.ThingModelDataSpecs;
import com.mlr.module.iot.enums.thingmodel.IotDataSpecsDataTypeEnum;
import com.mlr.module.iot.enums.thingmodel.IotThingModelAccessModeEnum;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

import java.util.List;

/**
 * IoT 物模型中的属性
 *
 * dataSpecs 和 dataSpecsList 之中必须传入且只能传入一个
 *
 * @author HUIHUI
 */
@Data
public class ThingModelProperty {

    /**
     * 属性标识符
     */
    @NotEmpty(message = ErrorCodeConstants.IOT_DEVICE_PROPERTY_HISTORY_LIST_REQ_VO_IDENTIFIER_MESSAGE)
    @Pattern(regexp = "^[a-zA-Z][a-zA-Z0-9_]{0,31}$", message = ErrorCodeConstants.THING_MODEL_PROPERTY_IDENTIFIER_MESSAGE)
    private String identifier;
    /**
     * 属性名称
     */
    @NotEmpty(message = ErrorCodeConstants.THING_MODEL_PROPERTY_NAME_MESSAGE)
    private String name;
    /**
     * 云端可以对该属性进行的操作类型
     *
     * 枚举 {@link IotThingModelAccessModeEnum}
     */
    @NotEmpty(message = ErrorCodeConstants.THING_MODEL_PROPERTY_ACCESS_MODE_MESSAGE)
    @InEnum(IotThingModelAccessModeEnum.class)
    private String accessMode;
    /**
     * 是否是标准品类的必选服务
     */
    private Boolean required;
    /**
     * 参数值的数据类型，与 dataSpecs 的 dataType 保持一致
     *
     * 枚举 {@link IotDataSpecsDataTypeEnum}
     */
    @NotEmpty(message = ErrorCodeConstants.THING_MODEL_PARAM_DATA_TYPE_MESSAGE)
    @InEnum(IotDataSpecsDataTypeEnum.class)
    private String dataType;
    /**
     * 数据类型（dataType）为非列表型（int、float、double、text、date、array）的数据规范存储在 dataSpecs 中
     */
    private ThingModelDataSpecs dataSpecs;
    /**
     * 数据类型（dataType）为列表型（enum、bool、struct）的数据规范存储在 dataSpecsList 中
     */
    private List<ThingModelDataSpecs> dataSpecsList;

}

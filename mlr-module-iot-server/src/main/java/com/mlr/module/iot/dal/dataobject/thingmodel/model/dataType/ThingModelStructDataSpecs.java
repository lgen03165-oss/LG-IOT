package com.mlr.module.iot.dal.dataobject.thingmodel.model.dataType;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import com.mlr.framework.common.validation.InEnum;
import com.mlr.module.iot.enums.thingmodel.IotThingModelAccessModeEnum;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * IoT 物模型数据类型为 struct 的 DataSpec 定义
 *
 * @author HUIHUI
 */
@Data
@EqualsAndHashCode(callSuper = true)
@JsonIgnoreProperties({"dataType"}) // 忽略子类中的 dataType 字段，从而避免重复
public class ThingModelStructDataSpecs extends ThingModelDataSpecs {

    @NotEmpty(message = ErrorCodeConstants.IOT_DEVICE_PROPERTY_HISTORY_LIST_REQ_VO_IDENTIFIER_MESSAGE)
    @Pattern(regexp = "^[a-zA-Z][a-zA-Z0-9_]{0,31}$", message = ErrorCodeConstants.THING_MODEL_PROPERTY_IDENTIFIER_MESSAGE)
    private String identifier;

    @NotEmpty(message = ErrorCodeConstants.THING_MODEL_PROPERTY_NAME_MESSAGE)
    private String name;

    @NotEmpty(message = ErrorCodeConstants.THING_MODEL_PROPERTY_ACCESS_MODE_MESSAGE)
    @InEnum(IotThingModelAccessModeEnum.class)
    private String accessMode;

    /**
     * 是否是标准品类的必选服务
     */
    private Boolean required;

    @NotEmpty(message = ErrorCodeConstants.THING_MODEL_PARAM_DATA_TYPE_MESSAGE)
    @Pattern(regexp = "^(int|float|double|text|date|enum|bool)$", message = ErrorCodeConstants.THING_MODEL_STRUCT_DATA_SPECS_CHILD_DATA_TYPE_MESSAGE)
    private String childDataType;

    /**
     * 数据类型（dataType）为非列表型（int、float、double、text、date、array）的数据规范存储在 dataSpecs 中
     */
    @Valid
    private ThingModelDataSpecs dataSpecs;

    /**
     * 数据类型（dataType）为列表型（enum、bool、struct）的数据规范存储在 dataSpecsList 中
     */
    @Valid
    private List<ThingModelDataSpecs> dataSpecsList;

}

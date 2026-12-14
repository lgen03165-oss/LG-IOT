package com.mlr.module.iot.dal.dataobject.thingmodel.model.dataType;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * IoT 物模型数据类型为数组的 DataSpec 定义
 *
 * @author HUIHUI
 */
@Data
@EqualsAndHashCode(callSuper = true)
@JsonIgnoreProperties({"dataType"}) // 忽略子类中的 dataType 字段，从而避免重复
public class ThingModelArrayDataSpecs extends ThingModelDataSpecs {

    @NotNull(message = ErrorCodeConstants.THING_MODEL_ARRAY_DATA_SPECS_SIZE_MESSAGE)
    private Integer size;

    @NotEmpty(message = ErrorCodeConstants.THING_MODEL_ARRAY_DATA_SPECS_CHILD_DATA_TYPE_MESSAGE)
    @Pattern(regexp = "^(struct|int|float|double|text)$", message = ErrorCodeConstants.THING_MODEL_ARRAY_DATA_SPECS_CHILD_DATA_TYPE_MESSAGE_2)
    private String childDataType;
    /**
     * 数据类型（childDataType）为列表型 struct 的数据规范存储在 dataSpecsList 中
     * 此时 struct 取值范围为：int、float、double、text、date、enum、bool
     */
    @Valid
    private List<ThingModelDataSpecs> dataSpecsList;

}

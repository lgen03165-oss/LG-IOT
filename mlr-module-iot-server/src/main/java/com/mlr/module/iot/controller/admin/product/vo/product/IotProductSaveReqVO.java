package com.mlr.module.iot.controller.admin.product.vo.product;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import com.mlr.framework.common.validation.InEnum;
import com.mlr.module.iot.core.enums.IotProtocolTypeEnum;
import com.mlr.module.iot.core.enums.IotSerializeTypeEnum;
import com.mlr.module.iot.enums.product.IotNetTypeEnum;
import com.mlr.module.iot.enums.product.IotProductDeviceTypeEnum;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Schema(description = "管理后台 - IoT 产品新增/修改 Request VO")
@Data
public class IotProductSaveReqVO {

    @Schema(description = "产品编号", requiredMode = Schema.RequiredMode.AUTO, example = "1")
    private Long id;

    @Schema(description = "产品名称", requiredMode = Schema.RequiredMode.REQUIRED, example = "温湿度")
    @NotEmpty(message = ErrorCodeConstants.IOT_PRODUCT_SAVE_REQ_VO_NAME_MESSAGE)
    private String name;

    @Schema(description = "产品 Key", requiredMode = Schema.RequiredMode.AUTO, example = "12345abc")
    private String productKey;

    @Schema(description = "产品分类编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    @NotNull(message = ErrorCodeConstants.IOT_PRODUCT_SAVE_REQ_VO_CATEGORY_ID_MESSAGE)
    private Long categoryId;

    @Schema(description = "产品图标", example = "https://iocoder.cn/1.svg")
    private String icon;

    @Schema(description = "产品图片", example = "https://iocoder.cn/1.png")
    private String picUrl;

    @Schema(description = "产品描述", example = "描述")
    private String description;

    @Schema(description = "设备类型", requiredMode = Schema.RequiredMode.REQUIRED, example = "0")
    @InEnum(value = IotProductDeviceTypeEnum.class, message = com.mlr.module.iot.constants.ErrorCodeConstants.IOT_PRODUCT_SAVE_REQ_VO_VALIDATION_MESSAGE)
    @NotNull(message = ErrorCodeConstants.IOT_PRODUCT_SAVE_REQ_VO_DEVICE_TYPE_MESSAGE)
    private Integer deviceType;

    @Schema(description = "联网方式", requiredMode = Schema.RequiredMode.REQUIRED, example = "0")
    @InEnum(value = IotNetTypeEnum.class, message = com.mlr.module.iot.constants.ErrorCodeConstants.IOT_PRODUCT_SAVE_REQ_VO_VALIDATION_MESSAGE_2)
    private Integer netType;

    @Schema(description = "协议类型", requiredMode = Schema.RequiredMode.REQUIRED, example = "mqtt")
    @InEnum(value = IotProtocolTypeEnum.class, message = com.mlr.module.iot.constants.ErrorCodeConstants.IOT_PRODUCT_SAVE_REQ_VO_VALIDATION_MESSAGE_3)
    @NotEmpty(message = ErrorCodeConstants.IOT_PRODUCT_SAVE_REQ_VO_PROTOCOL_TYPE_MESSAGE)
    private String protocolType;

    @Schema(description = "序列化类型", requiredMode = Schema.RequiredMode.REQUIRED, example = "json")
    @InEnum(value = IotSerializeTypeEnum.class, message = com.mlr.module.iot.constants.ErrorCodeConstants.IOT_PRODUCT_SAVE_REQ_VO_VALIDATION_MESSAGE_4)
    @NotEmpty(message = ErrorCodeConstants.IOT_PRODUCT_SAVE_REQ_VO_SERIALIZE_TYPE_MESSAGE)
    private String serializeType;

    @Schema(description = "是否开启动态注册", example = "false")
    @NotNull(message = ErrorCodeConstants.IOT_PRODUCT_SAVE_REQ_VO_REGISTER_ENABLED_MESSAGE)
    private Boolean registerEnabled;

}

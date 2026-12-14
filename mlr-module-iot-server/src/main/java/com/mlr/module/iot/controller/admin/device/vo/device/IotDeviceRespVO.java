package com.mlr.module.iot.controller.admin.device.vo.device;

import java.util.List;

import com.mlr.framework.excel.core.annotations.DictFormat;
import com.mlr.framework.excel.core.convert.DictConvert;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import org.apache.fesod.sheet.annotation.ExcelIgnoreUnannotated;
import org.apache.fesod.sheet.annotation.ExcelProperty;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Set;

import static com.mlr.module.iot.enums.DictTypeConstants.DEVICE_STATE;

/** 后台设备资料，Excel 只导出显式标注的字段。 */
@Schema(description = "管理后台 - IoT 设备 Response VO")
@Data
@ExcelIgnoreUnannotated
public class IotDeviceRespVO {
    /** 当前对象已配置的监管类型，未启用时返回空数组。 */
    private List<String> noticeTypes = List.of();

    @Schema(description = "设备编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "177")
    private Long id;

    @Schema(description = "设备名称", requiredMode = Schema.RequiredMode.REQUIRED, example = "王五")
    @ExcelProperty("设备名称")
    private String deviceName;

    @Schema(description = "设备备注名称", example = "张三")
    @ExcelProperty("设备备注名称")
    private String nickname;

    @Schema(description = "设备序列号", example = "1024")
    @ExcelProperty("设备序列号")
    private String serialNumber;

    @Schema(description = "设备图片", example = "我是一名码农")
    @ExcelProperty("设备图片")
    private String picUrl;

    @Schema(description = "设备分组编号数组", example = "1,2")
    private Set<Long> groupIds;

    @Schema(description = "产品编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "26202")
    @ExcelProperty("产品编号")
    private Long productId;

    @Schema(description = "产品名称", example = "温湿度传感器")
    private String productName; // 只有部分接口返回，例如 getDeviceLocationList

    @Schema(description = "产品标识", requiredMode = Schema.RequiredMode.REQUIRED)
    @ExcelProperty("产品 Key")
    private String productKey;

    @Schema(description = "设备类型", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    @ExcelProperty("设备类型")
    private Integer deviceType;

    @Schema(description = "网关设备 ID", example = "16380")
    private Long gatewayId;

    @Schema(description = "设备状态", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    @ExcelProperty(value = "设备状态", converter = DictConvert.class)
    @DictFormat(DEVICE_STATE)
    private Integer state;

    @Schema(description = "最后上线时间")
    @ExcelProperty("最后上线时间")
    private LocalDateTime onlineTime;

    @Schema(description = "最后离线时间")
    @ExcelProperty("最后离线时间")
    private LocalDateTime offlineTime;

    @Schema(description = "设备激活时间")
    @ExcelProperty("设备激活时间")
    private LocalDateTime activeTime;

    @Schema(description = "设备配置", example = "{\"abc\": \"efg\"}")
    @lombok.ToString.Exclude
    private String config;

    public String getConfig() {
        return com.mlr.module.iot.service.device.IotHttpCameraConfig.redact(config);
    }

    @Schema(description = "设备位置的纬度", example = "45.000000")
    private BigDecimal latitude;

    @Schema(description = "设备位置的经度", example = "45.000000")
    private BigDecimal longitude;

    @Schema(description = "创建时间", requiredMode = Schema.RequiredMode.REQUIRED)
    @ExcelProperty("创建时间")
    private LocalDateTime createTime;

}

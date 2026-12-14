package com.mlr.module.iot.controller.admin.video.recordplan.vo;
import jakarta.validation.constraints.*;
import lombok.Data;
/** 计划时段，按分钟半开区间保存。 */
@Data
public class VideoRecordPlanSlotSaveReqVO {
    @NotNull @Min(1) @Max(7)
    /** 星期，周一1至周日7。 */
    private Integer weekDay;
    @NotNull @Min(0) @Max(1439)
    /** 开始分钟，0至1439，包含。 */
    private Integer startMinute;
    @NotNull @Min(1) @Max(1440)
    /** 结束分钟，1至1440，不包含。 */
    private Integer endMinute;
}

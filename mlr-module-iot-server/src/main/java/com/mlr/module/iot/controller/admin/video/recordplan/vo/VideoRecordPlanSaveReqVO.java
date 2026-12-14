package com.mlr.module.iot.controller.admin.video.recordplan.vo;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.Data;
import java.util.List;
/** 保存视频录像计划，不接受租户及审计字段。 */
@Data
public class VideoRecordPlanSaveReqVO {
    /** 记录主键。 */
    private Long id;
    @NotBlank @Size(max = 255)
    /** 名称。 */
    private String name;
    @NotNull
    /** 是否启用。 */
    private Boolean enabled;
    @NotNull
    /** 是否同时抓图。 */
    private Boolean snapshotEnabled;
    @NotNull @Size(max = 336) @Valid
    /** 完整计划时段列表，更新时整体替换。 */
    private List<VideoRecordPlanSlotSaveReqVO> slots;
}

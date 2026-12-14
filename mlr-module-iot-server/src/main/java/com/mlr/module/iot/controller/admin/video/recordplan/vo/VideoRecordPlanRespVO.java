package com.mlr.module.iot.controller.admin.video.recordplan.vo;
import lombok.Data;
import java.time.LocalDateTime;
import java.util.List;
/** 视频录像计划响应，不暴露租户内部信息或媒体文件系统路径。 */
@Data
public class VideoRecordPlanRespVO {
    /** 记录主键。 */
    private Long id;
    /** 名称。 */
    private String name;
    /** 是否启用。 */
    private Boolean enabled;
    /** 是否同时抓图。 */
    private Boolean snapshotEnabled;
    /** 完整计划时段列表，更新时整体替换。 */
    private List<VideoRecordPlanSlotSaveReqVO> slots;
    /** 创建时间。 */
    private LocalDateTime createTime;
}

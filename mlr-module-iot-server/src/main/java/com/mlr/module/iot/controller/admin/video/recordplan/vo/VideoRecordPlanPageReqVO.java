package com.mlr.module.iot.controller.admin.video.recordplan.vo;
import com.mlr.framework.common.pojo.PageParam;
import lombok.Data;
/** 视频录像计划分页条件。 */
@Data
public class VideoRecordPlanPageReqVO extends PageParam {
    /** 名称。 */
    private String name;
}

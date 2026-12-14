package com.mlr.module.iot.controller.admin.video.device.vo;

import com.mlr.module.iot.dal.mysql.notice.MonitorNoticeFilter;
import com.mlr.framework.common.pojo.PageParam;
import lombok.*;
/** 视频设备分页条件。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class VideoDevicePageReqVO extends PageParam {
    /** 先按监管通知类型筛选，再计算分页总数。 */
    private MonitorNoticeFilter noticeFilter;
    private String name;
    /** 匹配设备名称或国标编号。 */
    private String keyword;
    private Boolean asMessageChannel;
    private Boolean online;
    private String gbDeviceId;
    private Long mediaServerId;
}

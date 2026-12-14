package com.mlr.module.iot.controller.admin.video.channel.vo;

import com.mlr.module.iot.dal.mysql.notice.MonitorNoticeFilter;
import com.mlr.framework.common.pojo.PageParam;
import lombok.*;
/** 视频通道分页条件。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class VideoChannelPageReqVO extends PageParam {
    /** 先按监管通知类型筛选，再计算分页总数。 */
    private MonitorNoticeFilter noticeFilter;
    private String name;
    /** 同时匹配通道名称和国标编号。 */
    private String keyword;
    /** 父目录必须与 deviceId 同时使用，以免不同设备目录混在一起。 */
    private String parentCode;
    private Boolean online;
    private String gbChannelId;
    private Long deviceId;
    private Long groupId;
    private Long regionId;
    private Long recordPlanId;
    /** 只看没挂业务分组的通道。 */
    private Boolean groupUnassigned;
    /** 只看没挂行政区划的通道。 */
    private Boolean regionUnassigned;
    /** 只看还没关联任何录像计划的通道；配计划时要从这批里挑。 */
    private Boolean recordPlanUnassigned;
    /** 按来源类型筛选：GB28181、PUSH、PROXY。 */
    private String sourceType;
    /** true 筛选子目录，false 筛选设备通道，省略显示全部。 */
    private Boolean directory;
}

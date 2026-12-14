package com.mlr.module.iot.controller.admin.video.organization.vo;
import com.mlr.framework.common.pojo.PageParam;
import lombok.Data;
/** 视频组织分页条件。 */
@Data
public class VideoOrganizationPageReqVO extends PageParam {
    /** 名称。 */
    private String name;
    /** 组织类型GROUP分组、REGION区域。 */
    private String kind;
}

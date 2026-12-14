package com.mlr.module.iot.controller.admin.video.platform.vo;

import com.mlr.framework.common.pojo.PageParam;

import lombok.Data;

/** 上级平台分页条件。 */
@Data
public class VideoPlatformPageReqVO extends PageParam {

    /** 平台名称，模糊匹配。 */
    private String name;
    /** 上级平台国标编码，模糊匹配。 */
    private String serverGbId;
    /** 是否启用级联。 */
    private Boolean enabled;
    /** 运行态注册状态。 */
    private Boolean online;
}

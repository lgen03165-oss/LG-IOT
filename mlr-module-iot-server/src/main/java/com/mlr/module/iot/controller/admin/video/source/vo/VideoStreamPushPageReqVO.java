package com.mlr.module.iot.controller.admin.video.source.vo;

import com.mlr.framework.common.pojo.PageParam;

import lombok.Data;

/** 推流来源分页条件。 */
@Data
public class VideoStreamPushPageReqVO extends PageParam {

    /** 来源名称，模糊匹配。 */
    private String name;
    /** 媒体应用名，精确匹配。 */
    private String app;
    /** 媒体流标识，模糊匹配。 */
    private String stream;
    /** 运行态是否正在推流。 */
    private Boolean pushing;
}

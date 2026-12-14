package com.mlr.module.iot.controller.admin.video.source.vo;

import com.mlr.framework.common.pojo.PageParam;

import lombok.Data;

/** 拉流代理分页条件。 */
@Data
public class VideoStreamProxyPageReqVO extends PageParam {

    /** 代理名称，模糊匹配。 */
    private String name;
    /** 媒体应用名，精确匹配。 */
    private String app;
    /** 媒体流标识，模糊匹配。 */
    private String stream;
    /** 是否启用。 */
    private Boolean enabled;
    /** 运行态是否正在拉流。 */
    private Boolean pulling;
}

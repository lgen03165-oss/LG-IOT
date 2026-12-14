package com.mlr.module.iot.controller.admin.video.mediaserver.vo;
import com.mlr.framework.common.pojo.PageParam;
import lombok.*;
/** 媒体节点分页条件。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class VideoMediaServerPageReqVO extends PageParam {
    private String name;
    private Boolean online;
    private String nodeCode;
    private Boolean enabled;
}

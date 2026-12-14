package com.mlr.module.iot.controller.admin.video.mediaserver.vo;

import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;

import io.swagger.v3.oas.annotations.media.Schema;

import lombok.Data;

/** 可选媒体节点，仅用于关联选择；不含管理地址、端口与密钥。 */
@Data
public class VideoMediaServerSimpleRespVO {

    @Schema(description = "媒体节点数据库主键")
    private Long id;

    @Schema(description = "节点编码")
    private String nodeCode;

    @Schema(description = "节点名称")
    private String name;

    @Schema(description = "运行态是否在线")
    private Boolean online;

    @Schema(description = "是否默认节点")
    private Boolean defaultNode;

    /** 由持久化对象生成可选项。 */
    public static VideoMediaServerSimpleRespVO from(VideoMediaServerDO value) {
        VideoMediaServerSimpleRespVO result = new VideoMediaServerSimpleRespVO();
        result.setId(value.getId());
        result.setNodeCode(value.getNodeCode());
        result.setName(value.getName());
        result.setOnline(value.getOnline());
        result.setDefaultNode(value.getDefaultNode());
        return result;
    }
}

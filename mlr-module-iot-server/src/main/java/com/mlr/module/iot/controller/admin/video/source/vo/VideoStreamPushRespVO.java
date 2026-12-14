package com.mlr.module.iot.controller.admin.video.source.vo;

import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.module.iot.dal.dataobject.video.source.VideoStreamPushDO;

import io.swagger.v3.oas.annotations.media.Schema;

import lombok.Data;

import java.time.LocalDateTime;

/** 推流来源响应；推流密钥不出接口。 */
@Data
public class VideoStreamPushRespVO {
    @Schema(description = "推流来源主键")
    private Long id;
    @Schema(description = "推流来源名称")
    private String name;
    @Schema(description = "媒体应用名")
    private String app;
    @Schema(description = "媒体流标识")
    private String stream;
    @Schema(description = "运行态推流所在媒体节点，只读")
    private Long mediaServerId;
    @Schema(description = "是否保留音频")
    private Boolean enableAudio;
    @Schema(description = "推流时是否自动录制MP4")
    private Boolean enableMp4;
    @Schema(description = "运行态是否正在推流，只读")
    private Boolean pushing;
    @Schema(description = "运行态本次推流开始时间，只读")
    private LocalDateTime pushStartTime;
    @Schema(description = "创建时间")
    private LocalDateTime createTime;
    @Schema(description = "更新时间")
    private LocalDateTime updateTime;
    @Schema(description = "是否已配置推流密钥")
    private Boolean hasPushKey;

    /** 将持久化对象转换为不含密钥的接口对象。 */
    public static VideoStreamPushRespVO from(VideoStreamPushDO value) {
        VideoStreamPushRespVO result = BeanUtils.toBean(value, VideoStreamPushRespVO.class);
        result.setHasPushKey(value.getPushKey() != null && !value.getPushKey().isEmpty());
        return result;
    }
}

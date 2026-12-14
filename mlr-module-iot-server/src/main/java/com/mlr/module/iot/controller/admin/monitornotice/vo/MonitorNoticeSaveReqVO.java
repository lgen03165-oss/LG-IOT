package com.mlr.module.iot.controller.admin.monitornotice.vo;

import com.mlr.module.iot.enums.notice.MonitorNoticeTarget;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import lombok.Data;

import java.util.List;

/** 一个设备的完整通知选择。传入三个空渠道列表表示关闭该对象的通知。 */
@Data
@Schema(description = "管理后台 - 设备监管通知设置")
public class MonitorNoticeSaveReqVO {
    @NotNull
    @Schema(description = "设备、视频设备或视频通道，三个档案的编号独立")
    private MonitorNoticeTarget targetType;
    @NotNull @Positive
    @Schema(description = "目标档案主键")
    private Long targetId;
    @NotNull
    @Schema(description = "本对象各类通知共用的后台接收账号编号")
    private List<@NotNull @Positive Long> recipientIds;
    @NotNull
    @Schema(description = "真实上线时使用的渠道，可选 INBOX、SMS、APP")
    private List<@NotBlank String> onlineChannels;
    @NotNull
    @Schema(description = "真实离线时使用的渠道，可选 INBOX、SMS、APP")
    private List<@NotBlank String> offlineChannels;
    @NotNull
    @Schema(description = "普通设备选中属性发生变化时使用的渠道")
    private List<@NotBlank String> dataChannels;
    @NotNull
    @Schema(description = "数据更新关注的物模型属性标识")
    private List<@NotBlank String> propertyKeys;
}

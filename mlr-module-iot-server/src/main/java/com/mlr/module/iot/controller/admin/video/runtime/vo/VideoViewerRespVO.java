package com.mlr.module.iot.controller.admin.video.runtime.vo;

import lombok.Data;

/** 观看退出结果与物理流状态分开返回，退出不等于共享流已经停止。 */
@Data
public class VideoViewerRespVO {
    private String leaseId;
    private String sessionId;
    private String generation;
    private String state;
    private long expiresAt;
    private long playUrlExpiresAt;
    private VideoSessionRespVO session;
}

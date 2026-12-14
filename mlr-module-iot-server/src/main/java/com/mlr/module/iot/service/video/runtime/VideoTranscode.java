package com.mlr.module.iot.service.video.runtime;

import lombok.Data;

/** 父会话持有的派生转码资源，包含启动与清理重试所需状态。 */
@Data
public class VideoTranscode {
    private String generation;
    private String stream;
    private String sourceStream;
    private String destination;
    private String key;
    private Long mediaServerId;
    private String app = "rtp";
    private VideoOperation.State state;
    private long credentialExpiresAt;
    private long nextCheckAt;
    private long launchDeadline;
    private boolean registered;
    private boolean creationPending;
    private boolean cleanupRunning;
}

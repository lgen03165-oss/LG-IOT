package com.mlr.module.iot.service.video.runtime;

import lombok.Data;

/** 绑定物理会话代次的观看使用权，按用户或已核验的内部分析源发放。 */
@Data
public class VideoViewerLease {
    private String id;
    private Long userId;
    private String clientId;
    private String requestId;
    /** 仅可信监管内部入口登记的授权及版本；普通观看入口不可续用，最长30秒需重新核权。 */
    private String supervisionAuthority;
    /** 已核验的仓储围栏分析源所属部门，媒体节点回调时再次核对当前通道归属。 */
    private Long warehouseFenceDeptId;
    /** 本观看者的请求档位，旧租约沿用默认档位。 */
    private String streamProfile = "DEFAULT";
    /** 已有观看租约绑定的转码代次，不额外增加观看计数。 */
    private String transcodeGeneration;
    private long createdAt;
    /** 终态幂等结果的保留期限，零表示仍持有观看权。 */
    private long retainUntil;
    private long expiresAt;
    private String state = "ACTIVE";
}

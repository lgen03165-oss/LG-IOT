package com.mlr.module.iot.controller.admin.video.runtime.vo;

import lombok.Data;

import java.util.Map;

/** 预览或回放状态；只有READY时提供播放地址。 */
@Data
public class VideoSessionRespVO {
    private String id;
    /** 持久下载任务编号，后续进度与结果按任务回查，不依赖媒体会话保留期。 */
    private Long recordTaskId;
    /** 持久任务状态，与媒体会话状态分别回查。 */
    private String recordTaskState;
    /** 浏览器预览只持有自己的观看权，不能凭物理会话编号续播。 */
    private String leaseId;
    private Long expiresAt;
    private Long playUrlExpiresAt;
    private Long channelId;
    /** 请求档位与已解析档位分别呈现，未指定参数不伪造主流。 */
    private String streamProfile;
    private String resolvedStreamProfile;
    /** 只有设备及并发能力已验证才允许页面自动切换。 */
    private Boolean streamProfileSwitchSupported;
    private String state;
    private String message;
    private Map<String, String> playUrls;
    /** 下载接收进度估算，0 到 99，不表示最终文件完成；非下载或已终结会话为空。 */
    private Integer progress;
}

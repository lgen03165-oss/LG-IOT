package com.mlr.module.iot.controller.admin.video.runtime.vo;

import lombok.Data;

import java.util.*;

/** 异步信令操作结果；请求受理不代表设备执行成功。 */
@Data
public class VideoTaskRespVO {
    private String requestId;
    private String state;
    private String message;
    private List<Map<String, Object>> records;
    /** 设备自报的条目总数；分片结果到齐之前用它算进度。设备还没回第一片时为空。 */
    private Integer total;
    /** 已经收到的条目数。 */
    private Integer received;
    /** 单对象查询结果，如设备信息、设备状态、设备配置，字段名保留国标原名。 */
    private Map<String, String> payload;
}

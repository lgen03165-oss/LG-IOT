package com.mlr.module.iot.controller.admin.monitornotice.vo;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/** 返回已选渠道以及该普通设备物模型中可用于数据更新的属性。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class MonitorNoticeRespVO extends MonitorNoticeSaveReqVO {
    private List<MonitorNoticePropertyRespVO> availableProperties;
}

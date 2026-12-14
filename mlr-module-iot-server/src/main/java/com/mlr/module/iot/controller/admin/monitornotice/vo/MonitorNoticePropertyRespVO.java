package com.mlr.module.iot.controller.admin.monitornotice.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

/** 属性稳定标识和当前产品为它配置的显示名称。 */
@Data
@AllArgsConstructor
public class MonitorNoticePropertyRespVO {
    private String key;
    private String name;
}

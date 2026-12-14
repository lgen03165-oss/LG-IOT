package com.mlr.module.iot.framework.datapermission.config;

import com.mlr.framework.datapermission.core.rule.dept.DeptDataPermissionRuleCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 将视频设备和通道接入 System 的部门数据权限。 */
@Configuration(proxyBeanMethods = false)
public class IotVideoDepartmentConfiguration {

    /** 由框架统一过滤列表和按编号查询，部门范围取自当前登录人的角色。 */
    @Bean
    public DeptDataPermissionRuleCustomizer videoDepartmentTables() {
        return rule -> {
            rule.addDeptColumn("iot_video_device", "dept_id");
            // 告警列表、详情与处置统一按上报通道的部门授权。
            rule.addDeptColumn("iot_video_alarm", "dept_id");
            rule.addDeptColumn("iot_video_channel", "dept_id");
        };
    }
}

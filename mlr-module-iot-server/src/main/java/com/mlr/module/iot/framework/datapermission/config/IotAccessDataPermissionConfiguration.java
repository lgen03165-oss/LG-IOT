package com.mlr.module.iot.framework.datapermission.config;

import com.mlr.framework.datapermission.core.enterprise.EnterpriseDataPermissionRuleCustomizer;
import com.mlr.framework.datapermission.core.rule.dept.DeptDataPermissionRuleCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 将接入配置、发布记录及运行状态纳入企业和岗位数据范围。 */
@Configuration(proxyBeanMethods = false)
public class IotAccessDataPermissionConfiguration {

    /** 企业隔离随数据一同生效。 */
    @Bean
    public EnterpriseDataPermissionRuleCustomizer accessEnterpriseTables() {
        return rule -> {
            rule.addTable("iot_network_component");
            rule.addTable("iot_protocol_definition");
            rule.addTable("iot_access_gateway");
            rule.addTable("iot_access_release");
            rule.addTable("iot_access_runtime_status");
        };
    }

    /** 查询列表和详情都受登录人的部门数据权限约束。 */
    @Bean
    public DeptDataPermissionRuleCustomizer accessDepartmentTables() {
        return rule -> {
            rule.addDeptColumn("iot_network_component", "dept_id");
            rule.addDeptColumn("iot_protocol_definition", "dept_id");
            rule.addDeptColumn("iot_access_gateway", "dept_id");
            rule.addDeptColumn("iot_access_release", "dept_id");
            rule.addDeptColumn("iot_access_runtime_status", "dept_id");
        };
    }
}

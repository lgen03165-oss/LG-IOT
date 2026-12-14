package com.mlr.module.iot.dal.mysql.notice;

import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.enums.notice.MonitorNoticeTarget;

/** 在原有设备分页查询中追加通知条件，保留权限、排序及总数口径。 */
public enum MonitorNoticeFilter {
    CONFIGURED, UNCONFIGURED, ONLINE, OFFLINE, DATA;

    /** 仅从枚举取得表列名，租户和对象编号与外层记录关联。 */
    public static <T> LambdaQueryWrapperX<T> query(MonitorNoticeTarget target, MonitorNoticeFilter filter) {
        LambdaQueryWrapperX<T> query = new LambdaQueryWrapperX<>();
        if (filter == null) {
            return query;
        }
        String condition = switch (filter) {
            case ONLINE -> " AND cardinality(cfg.online_channels) > 0";
            case OFFLINE -> " AND cardinality(cfg.offline_channels) > 0";
            case DATA -> " AND cardinality(cfg.data_channels) > 0";
            default -> "";
        };
        String selection = "SELECT 1 FROM iot_monitor_notice_config cfg WHERE cfg.target_type = '"
                + target.name() + "' AND cfg.tenant_id = " + target.getTable() + ".tenant_id AND cfg.target_id = "
                + target.getTable() + ".id" + condition;
        if (filter == UNCONFIGURED) {
            query.notExists(selection);
        } else {
            query.exists(selection);
        }
        return query;
    }
}

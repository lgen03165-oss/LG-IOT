package com.mlr.module.iot.service.notice;

import com.mlr.module.iot.controller.admin.monitornotice.vo.MonitorNoticeRespVO;
import com.mlr.module.iot.controller.admin.monitornotice.vo.MonitorNoticeSaveReqVO;
import com.mlr.module.iot.enums.notice.MonitorNoticeTarget;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/** 企业管理员按单个档案配置平台监管通知。 */
public interface MonitorNoticeConfigService {
    /** 读取可见对象的渠道及字段选择。 */
    MonitorNoticeRespVO get(MonitorNoticeTarget type, Long id);

    /** 核验接收人、目标和物模型后完整替换设置。 */
    void save(MonitorNoticeSaveReqVO config);

    /** 批量返回已通过对象分页权限检查的档案的通知类型。 */
    Map<Long, List<String>> getTypes(MonitorNoticeTarget type, Collection<Long> ids);
}

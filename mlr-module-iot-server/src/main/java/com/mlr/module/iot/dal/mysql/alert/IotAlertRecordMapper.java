package com.mlr.module.iot.dal.mysql.alert;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.controller.admin.alert.vo.recrod.IotAlertRecordPageReqVO;
import com.mlr.module.iot.dal.dataobject.alert.IotAlertRecordDO;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

/**
 * IoT 告警记录 Mapper
 *
 * @author 芋道源码
 */
@Mapper
public interface IotAlertRecordMapper extends BaseMapperX<IotAlertRecordDO> {

    default PageResult<IotAlertRecordDO> selectPage(IotAlertRecordPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<IotAlertRecordDO>()
                .eqIfPresent(IotAlertRecordDO::getConfigId, reqVO.getConfigId())
                .eqIfPresent(IotAlertRecordDO::getConfigLevel, reqVO.getConfigLevel())
                .eqIfPresent(IotAlertRecordDO::getProductId, reqVO.getProductId())
                .eqIfPresent(IotAlertRecordDO::getDeviceId, reqVO.getDeviceId())
                .eqIfPresent(IotAlertRecordDO::getProcessStatus, reqVO.getProcessStatus())
                .betweenIfPresent(IotAlertRecordDO::getCreateTime, reqVO.getCreateTime())
                // 共用产品的地磅与门禁先按注册设备划分，再由框架统计总数和分页。
                .apply(reqVO.getDeviceNamePrefix() != null, """
                        EXISTS (SELECT 1 FROM iot_device device
                                WHERE device.id = iot_alert_record.device_id
                                  AND device.product_id = iot_alert_record.product_id
                                  AND device.tenant_id = iot_alert_record.tenant_id
                                  AND device.deleted = 0
                                  AND LEFT(device.device_name, CHAR_LENGTH({0})) = {0})
                        """, reqVO.getDeviceNamePrefix())
                .orderByDesc(IotAlertRecordDO::getId));
    }

    default List<IotAlertRecordDO> selectListBySceneRuleId(Long sceneRuleId, Long deviceId, Boolean processStatus) {
        return selectList(new LambdaQueryWrapperX<IotAlertRecordDO>()
                .eq(IotAlertRecordDO::getSceneRuleId, sceneRuleId)
                .eqIfPresent(IotAlertRecordDO::getDeviceId, deviceId)
                .eqIfPresent(IotAlertRecordDO::getProcessStatus, processStatus)
                .orderByDesc(IotAlertRecordDO::getId));
    }

    default int updatePendingList(Collection<Long> ids, IotAlertRecordDO updateObj) {
        return update(updateObj, new LambdaUpdateWrapper<IotAlertRecordDO>()
                .in(IotAlertRecordDO::getId, ids)
                .eq(IotAlertRecordDO::getProcessStatus, false));
    }

}

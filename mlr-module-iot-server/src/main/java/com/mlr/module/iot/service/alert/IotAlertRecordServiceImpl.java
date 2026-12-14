package com.mlr.module.iot.service.alert;

import cn.hutool.core.collection.CollUtil;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.controller.admin.alert.vo.recrod.IotAlertRecordPageReqVO;
import com.mlr.module.iot.core.mq.message.IotDeviceMessage;
import com.mlr.module.iot.dal.dataobject.alert.IotAlertConfigDO;
import com.mlr.module.iot.dal.dataobject.alert.IotAlertRecordDO;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceDO;
import com.mlr.module.iot.dal.mysql.alert.IotAlertRecordMapper;
import jakarta.annotation.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception0;
import static com.mlr.module.iot.enums.ErrorCodeConstants.ALERT_RECORD_NOT_EXISTS;

import java.util.Collection;
import java.util.List;

/**
 * IoT 告警记录 Service 实现类
 *
 * @author 芋道源码
 */
@Service
@Validated
public class IotAlertRecordServiceImpl implements IotAlertRecordService {

    @Resource
    private IotAlertRecordMapper alertRecordMapper;

    @Override
    public IotAlertRecordDO getAlertRecord(Long id) {
        return alertRecordMapper.selectById(id);
    }

    @Override
    public PageResult<IotAlertRecordDO> getAlertRecordPage(IotAlertRecordPageReqVO pageReqVO) {
        return alertRecordMapper.selectPage(pageReqVO);
    }

    @Override
    public List<IotAlertRecordDO> getAlertRecordListBySceneRuleId(Long sceneRuleId, Long deviceId, Boolean processStatus) {
        return alertRecordMapper.selectListBySceneRuleId(sceneRuleId, deviceId, processStatus);
    }

    @Override
    public void processAlertRecordList(Collection<Long> ids, String processRemark) {
        if (CollUtil.isNotEmpty(ids)) {
            updatePending(ids, processRemark);
        }
    }

    @Override
    public void processAlertRecord(Long id, String processRemark) {
        if (updatePending(List.of(id), processRemark) == 0) {
            if (getAlertRecord(id) == null) {
                throw exception(ALERT_RECORD_NOT_EXISTS);
            }
            // 并发处置过的记录沿用原接口的 409 业务码，提示前端刷新。
            throw exception0(HttpStatus.CONFLICT.value(), "告警已处理，请刷新后查看处理结果");
        }
    }

    private int updatePending(Collection<Long> ids, String processRemark) {
        return alertRecordMapper.updatePendingList(ids, IotAlertRecordDO.builder()
                .processStatus(true).processRemark(processRemark).build());
    }

    @Override
    public Long createAlertRecord(IotAlertConfigDO config, Long sceneRuleId,
                                  IotDeviceMessage message, IotDeviceDO device) {
        // 构建告警记录
        IotAlertRecordDO.IotAlertRecordDOBuilder builder = IotAlertRecordDO.builder()
                .configId(config.getId()).configName(config.getName()).configLevel(config.getLevel())
                .sceneRuleId(sceneRuleId).processStatus(false);
        if (message != null) {
            builder.deviceMessage(message);
        }
        if (device != null) {
            builder.productId(device.getProductId()).deviceId(device.getId());
        }
        // 插入记录
        IotAlertRecordDO record = builder.build();
        alertRecordMapper.insert(record);
        return record.getId();
    }

}

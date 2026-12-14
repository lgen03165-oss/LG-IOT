package com.mlr.module.iot.service.alert;

import com.mlr.framework.common.exception.ServiceException;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.controller.admin.alert.IotAlertRecordController;
import com.mlr.module.iot.controller.admin.alert.vo.recrod.IotAlertRecordPageReqVO;
import com.mlr.module.iot.controller.admin.alert.vo.recrod.IotAlertRecordProcessReqVO;
import com.mlr.module.iot.dal.dataobject.alert.IotAlertRecordDO;
import com.mlr.module.iot.dal.mysql.alert.IotAlertRecordMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static com.mlr.module.iot.enums.ErrorCodeConstants.ALERT_RECORD_NOT_EXISTS;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class IotAlertRecordServiceImplTest {

    @Test
    void filtersSharedProductAlarmsByRegisteredDeviceBeforePaging() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "alert"),
                IotAlertRecordDO.class);
        var mapper = mock(IotAlertRecordMapper.class, CALLS_REAL_METHODS);
        var service = new IotAlertRecordServiceImpl();
        ReflectionTestUtils.setField(service, "alertRecordMapper", mapper);
        var controller = new IotAlertRecordController();
        ReflectionTestUtils.setField(controller, "alertRecordService", service);
        var request = new IotAlertRecordPageReqVO();
        request.setProductId(17L);
        request.setDeviceNamePrefix("uws-");
        doAnswer(call -> {
            var query = (AbstractWrapper<?, ?, ?>) call.getArgument(1);
            String sql = query.getSqlSegment();
            assertTrue(sql.contains("product_id ="));
            assertTrue(sql.contains("device.id = iot_alert_record.device_id"));
            assertTrue(sql.contains("device.tenant_id = iot_alert_record.tenant_id"));
            assertTrue(sql.contains("device.product_id = iot_alert_record.product_id"));
            assertTrue(sql.contains("device.deleted = 0"));
            assertTrue(query.getParamNameValuePairs().containsValue("uws-"));
            return new PageResult<IotAlertRecordDO>(List.of(), 0L);
        }).when(mapper).selectPage(same(request), any());

        assertEquals(0L, controller.getAlertRecordPage(request).getData().getTotal());
        verify(mapper).selectPage(same(request), any());
    }

    @Test
    void manualProcessingAndAutomaticRecoveryOnlyUpdatePendingRecords() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "alert"), IotAlertRecordDO.class);
        var mapper = mock(IotAlertRecordMapper.class, CALLS_REAL_METHODS);
        var service = new IotAlertRecordServiceImpl();
        ReflectionTestUtils.setField(service, "alertRecordMapper", mapper);
        var controller = new IotAlertRecordController();
        ReflectionTestUtils.setField(controller, "alertRecordService", service);
        var request = new IotAlertRecordProcessReqVO();
        request.setId(7L);
        request.setProcessRemark("调度已确认");
        var processed = IotAlertRecordDO.builder().id(7L).processStatus(true).build();
        doReturn(processed).when(mapper).selectById(7L);
        doAnswer(call -> {
            IotAlertRecordDO update = call.getArgument(0);
            var wrapper = (com.baomidou.mybatisplus.core.conditions.Wrapper<?>) call.getArgument(1);
            assertTrue(wrapper.getSqlSegment().contains("process_status ="));
            assertTrue(update.getProcessStatus());
            return 1;
        }).doReturn(0, 0).when(mapper).update(any(IotAlertRecordDO.class), any());

        assertTrue(controller.processAlertRecord(request).getData());
        assertEquals(409, assertThrows(ServiceException.class, () -> controller.processAlertRecord(request)).getCode());
        assertDoesNotThrow(() -> service.processAlertRecordList(List.of(7L), "设备自动恢复"));
    }

    @Test
    void deletedRecordCannotReturnSuccessfulProcessing() {
        var mapper = mock(IotAlertRecordMapper.class);
        var service = new IotAlertRecordServiceImpl();
        ReflectionTestUtils.setField(service, "alertRecordMapper", mapper);
        var controller = new IotAlertRecordController();
        ReflectionTestUtils.setField(controller, "alertRecordService", service);
        var request = new IotAlertRecordProcessReqVO();
        request.setId(9L);

        assertEquals(ALERT_RECORD_NOT_EXISTS.getCode(),
                assertThrows(ServiceException.class, () -> controller.processAlertRecord(request)).getCode());
    }
}

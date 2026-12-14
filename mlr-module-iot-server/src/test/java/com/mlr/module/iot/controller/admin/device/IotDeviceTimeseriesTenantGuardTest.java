package com.mlr.module.iot.controller.admin.device;

import com.mlr.framework.common.exception.ServiceException;
import com.mlr.module.iot.controller.admin.device.vo.message.IotDeviceMessagePageReqVO;
import com.mlr.module.iot.controller.admin.device.vo.property.IotDevicePropertyHistoryListReqVO;
import com.mlr.module.iot.service.device.IotDeviceService;
import com.mlr.module.iot.service.device.message.IotDeviceMessageService;
import com.mlr.module.iot.service.device.property.IotDevicePropertyService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.ErrorCodeConstants.DEVICE_NOT_EXISTS;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 时序存储按设备编号查询时不带租户条件，入口必须先用带租户过滤的设备查询确认归属；
 * 其他租户的设备编号要在读时序数据之前被拒绝。
 */
@ExtendWith(MockitoExtension.class)
class IotDeviceTimeseriesTenantGuardTest {

    private static final Long OTHER_TENANT_DEVICE_ID = 9001L;

    @Mock
    private IotDeviceService deviceService;
    @Mock
    private IotDeviceMessageService deviceMessageService;
    @Mock
    private IotDevicePropertyService devicePropertyService;

    @InjectMocks
    private IotDeviceMessageController messageController;
    @InjectMocks
    private IotDevicePropertyController propertyController;

    @Test
    void messagePageRejectsDeviceOfOtherTenant() {
        when(deviceService.validateDeviceExists(OTHER_TENANT_DEVICE_ID)).thenThrow(exception(DEVICE_NOT_EXISTS));
        IotDeviceMessagePageReqVO reqVO = new IotDeviceMessagePageReqVO();
        reqVO.setDeviceId(OTHER_TENANT_DEVICE_ID);

        assertThrows(ServiceException.class, () -> messageController.getDeviceMessagePage(reqVO));
        verify(deviceMessageService, never()).getDeviceMessagePage(any());
    }

    @Test
    void messagePairPageRejectsDeviceOfOtherTenant() {
        when(deviceService.validateDeviceExists(OTHER_TENANT_DEVICE_ID)).thenThrow(exception(DEVICE_NOT_EXISTS));
        IotDeviceMessagePageReqVO reqVO = new IotDeviceMessagePageReqVO();
        reqVO.setDeviceId(OTHER_TENANT_DEVICE_ID);

        assertThrows(ServiceException.class, () -> messageController.getDeviceMessagePairPage(reqVO));
        verify(deviceMessageService, never()).getDeviceMessagePage(any());
    }

    @Test
    void propertyHistoryRejectsDeviceOfOtherTenant() {
        when(deviceService.validateDeviceExists(OTHER_TENANT_DEVICE_ID)).thenThrow(exception(DEVICE_NOT_EXISTS));
        IotDevicePropertyHistoryListReqVO reqVO = new IotDevicePropertyHistoryListReqVO();
        reqVO.setDeviceId(OTHER_TENANT_DEVICE_ID);

        assertThrows(ServiceException.class, () -> propertyController.getHistoryDevicePropertyList(reqVO));
        verify(devicePropertyService, never()).getHistoryDevicePropertyList(any());
    }

}

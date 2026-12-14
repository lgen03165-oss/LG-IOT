package com.mlr.module.iot.service.notice;

import com.mlr.framework.common.exception.ServiceException;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.framework.test.core.ut.BaseMockitoUnitTest;
import com.mlr.module.iot.controller.admin.monitornotice.vo.MonitorNoticeSaveReqVO;
import com.mlr.module.iot.dal.mysql.notice.MonitorNoticeConfigMapper;
import com.mlr.module.iot.enums.notice.MonitorNoticeTarget;
import com.mlr.module.iot.service.video.device.VideoDeviceService;
import com.mlr.module.system.api.notify.IotMonitorNoticeApi;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/** 验证设备类型、独立渠道和接收人组织范围在保存接口均受约束。 */
class MonitorNoticeConfigServiceTest extends BaseMockitoUnitTest {
    @InjectMocks private MonitorNoticeConfigServiceImpl service;
    @Mock private MonitorNoticeConfigMapper configs;
    @Mock private VideoDeviceService videoDevices;
    @Mock private IotMonitorNoticeApi recipients;

    @AfterEach
    void clearTenant() {
        TenantContextHolder.clear();
    }

    private MonitorNoticeSaveReqVO config() {
        TenantContextHolder.setTenantId(4L);
        MonitorNoticeSaveReqVO value = new MonitorNoticeSaveReqVO();
        value.setTargetType(MonitorNoticeTarget.VIDEO_DEVICE);
        value.setTargetId(6L);
        value.setRecipientIds(List.of(9L));
        value.setOnlineChannels(List.of("APP"));
        value.setOfflineChannels(List.of("SMS"));
        value.setDataChannels(List.of());
        value.setPropertyKeys(List.of());
        return value;
    }

    @Test
    void videoRejectsPropertyNotifications() {
        var value = config();
        value.setDataChannels(List.of("APP"));
        value.setPropertyKeys(List.of("weight"));
        assertThrows(ServiceException.class, () -> service.save(value));
        verify(configs, never()).save(anyLong(), any());
    }

    @Test
    void recipientMustRetainViewPermission() {
        var value = config();
        when(configs.getOwnership(4L, MonitorNoticeTarget.VIDEO_DEVICE, 6L))
                .thenReturn(Map.of("dept_id", 5L, "creator", "8"));
        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(8L);
            when(recipients.canReceive("VIDEO_DEVICE", 5L, 8L, 8L)).thenReturn(CommonResult.success(true));
            when(recipients.canReceive("VIDEO_DEVICE", 5L, 8L, 9L)).thenReturn(CommonResult.success(false));
            assertThrows(ServiceException.class, () -> service.save(value));
            verify(configs, never()).save(anyLong(), any());
            when(recipients.canReceive("VIDEO_DEVICE", 5L, 8L, 9L)).thenReturn(CommonResult.success(true));
            service.save(value);
            verify(configs).save(4L, value);
            org.junit.jupiter.api.Assertions.assertEquals(List.of("APP"), value.getOnlineChannels());
        }
    }
}

package com.mlr.module.iot.dal.timeseries.tdengine;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.test.core.ut.BaseMockitoUnitTest;
import com.mlr.module.iot.controller.admin.device.vo.message.IotDeviceMessagePageReqVO;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceMessageDO;
import com.mlr.module.iot.dal.tdengine.IotDeviceMessageMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * {@link TDengineDeviceMessageStore} 的单元测试：原 IotDeviceMessageServiceImpl 中 TDengine 专属分支迁移至此
 */
public class TDengineDeviceMessageStoreTest extends BaseMockitoUnitTest {

    @InjectMocks
    private TDengineDeviceMessageStore store;

    @Mock
    private IotDeviceMessageMapper deviceMessageMapper;

    @Test
    public void testInitialize_whenTableExists_skipCreate() {
        when(deviceMessageMapper.showSTable()).thenReturn("device_message");

        store.initialize();

        verify(deviceMessageMapper, never()).createSTable();
    }

    @Test
    public void testInitialize_whenTableMissing_create() {
        when(deviceMessageMapper.showSTable()).thenReturn("");

        store.initialize();

        verify(deviceMessageMapper, times(1)).createSTable();
    }

    @Test
    public void testSelectPage_normal() {
        IotDeviceMessagePageReqVO reqVO = buildPageReqVO();
        Page<IotDeviceMessageDO> page = new Page<>(1, 10, 1L);
        page.setRecords(Collections.singletonList(new IotDeviceMessageDO().setId("msg-1")));
        when(deviceMessageMapper.selectPage(any(), eq(reqVO))).thenReturn(page);

        PageResult<IotDeviceMessageDO> result = store.selectPage(reqVO);

        assertEquals(1L, result.getTotal());
        assertEquals("msg-1", result.getList().get(0).getId());
    }

    @Test
    public void testSelectPage_whenTableMissing_returnEmpty() {
        // 设备还没有消息时子表不存在，视为空结果
        when(deviceMessageMapper.selectPage(any(), any())).thenThrow(new RuntimeException("Table does not exist"));

        PageResult<IotDeviceMessageDO> result = store.selectPage(buildPageReqVO());

        assertEquals(0L, result.getTotal());
        assertTrue(result.getList().isEmpty());
    }

    @Test
    public void testSelectPage_otherException_rethrow() {
        when(deviceMessageMapper.selectPage(any(), any())).thenThrow(new RuntimeException("Connection refused"));

        assertThrows(RuntimeException.class, () -> store.selectPage(buildPageReqVO()));
    }

    @Test
    public void testStatistics_delegateToMapper() {
        when(deviceMessageMapper.selectCountByCreateTime(100L)).thenReturn(7L);
        when(deviceMessageMapper.selectDeviceMessageCountGroupByDate(1L, 2L)).thenReturn(Collections.emptyList());

        assertEquals(7L, store.selectCountByCreateTime(100L));
        assertTrue(store.selectCountGroupByHour(1L, 2L).isEmpty());
        verify(deviceMessageMapper).selectDeviceMessageCountGroupByDate(1L, 2L);
    }

    private static IotDeviceMessagePageReqVO buildPageReqVO() {
        IotDeviceMessagePageReqVO reqVO = new IotDeviceMessagePageReqVO();
        reqVO.setDeviceId(2L);
        reqVO.setPageNo(1);
        reqVO.setPageSize(10);
        return reqVO;
    }

}

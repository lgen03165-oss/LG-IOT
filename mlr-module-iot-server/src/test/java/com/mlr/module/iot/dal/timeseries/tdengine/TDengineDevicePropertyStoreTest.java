package com.mlr.module.iot.dal.timeseries.tdengine;

import com.mlr.framework.test.core.ut.BaseMockitoUnitTest;
import com.mlr.module.iot.controller.admin.device.vo.property.IotDevicePropertyHistoryListReqVO;
import com.mlr.module.iot.dal.dataobject.thingmodel.IotThingModelDO;
import com.mlr.module.iot.dal.dataobject.thingmodel.model.ThingModelProperty;
import com.mlr.module.iot.dal.tdengine.IotDevicePropertyMapper;
import com.mlr.module.iot.enums.thingmodel.IotDataSpecsDataTypeEnum;
import com.mlr.module.iot.framework.tdengine.core.TDengineTableField;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * {@link TDengineDevicePropertyStore} 的单元测试：原 IotDevicePropertyServiceImpl 中 TDengine 建表逻辑迁移至此
 */
public class TDengineDevicePropertyStoreTest extends BaseMockitoUnitTest {

    @InjectMocks
    private TDengineDevicePropertyStore store;

    @Mock
    private IotDevicePropertyMapper devicePropertyMapper;

    @Test
    @SuppressWarnings("unchecked")
    public void testDefineProductProperties_fieldNameToLowerCase() {
        // 全大写缩写和驼峰缩写都需要转换为 TDengine 实际的小写字段名
        Long productId = 2L;
        List<IotThingModelDO> thingModels = Arrays.asList(
                buildThingModel("Ua"), buildThingModel("PfT"), buildThingModel("PT"), buildThingModel("PA"));
        when(devicePropertyMapper.getProductPropertySTableFieldList(productId)).thenReturn(Collections.emptyList());

        store.defineProductProperties(productId, thingModels);

        ArgumentCaptor<List<TDengineTableField>> captor = ArgumentCaptor.forClass(List.class);
        verify(devicePropertyMapper).createProductPropertySTable(eq(productId), captor.capture());
        assertEquals(Arrays.asList("ua", "pf_t", "pt", "pa"), captor.getValue().stream()
                .map(TDengineTableField::getField)
                .collect(Collectors.toList()));
    }

    @Test
    public void testDefineProductProperties_whenTableMissingAndNoProperty_skip() {
        when(devicePropertyMapper.getProductPropertySTableFieldList(3L))
                .thenThrow(new RuntimeException("Table does not exist"));

        store.defineProductProperties(3L, Collections.emptyList());

        verify(devicePropertyMapper, never()).createProductPropertySTable(any(), any());
    }

    @Test
    public void testSelectListByHistory_whenTableMissing_returnEmpty() {
        when(devicePropertyMapper.selectListByHistory(any())).thenThrow(new RuntimeException("Table does not exist"));

        assertTrue(store.selectListByHistory(new IotDevicePropertyHistoryListReqVO()).isEmpty());
    }

    private static IotThingModelDO buildThingModel(String identifier) {
        ThingModelProperty property = new ThingModelProperty();
        property.setIdentifier(identifier);
        property.setDataType(IotDataSpecsDataTypeEnum.FLOAT.getDataType());
        return IotThingModelDO.builder().identifier(identifier).property(property).build();
    }

}

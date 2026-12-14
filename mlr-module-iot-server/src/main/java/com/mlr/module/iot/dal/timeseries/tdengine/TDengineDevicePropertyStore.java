package com.mlr.module.iot.dal.timeseries.tdengine;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.map.MapUtil;
import cn.hutool.core.util.StrUtil;
import com.mlr.framework.common.util.object.ObjectUtils;
import com.mlr.module.iot.controller.admin.device.vo.property.IotDevicePropertyHistoryListReqVO;
import com.mlr.module.iot.controller.admin.device.vo.property.IotDevicePropertyRespVO;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceDO;
import com.mlr.module.iot.dal.dataobject.thingmodel.IotThingModelDO;
import com.mlr.module.iot.dal.dataobject.thingmodel.model.dataType.ThingModelDateOrTextDataSpecs;
import com.mlr.module.iot.dal.tdengine.IotDevicePropertyMapper;
import com.mlr.module.iot.dal.timeseries.IotDevicePropertyStore;
import com.mlr.module.iot.enums.thingmodel.IotDataSpecsDataTypeEnum;
import com.mlr.module.iot.framework.tdengine.core.TDengineTableField;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.mlr.framework.common.util.collection.CollectionUtils.convertList;

/**
 * 设备属性历史的 TDengine 存储：包装原有 {@link IotDevicePropertyMapper}，行为与迁移前一致
 *
 * 每个产品一张超级表 product_property_{productId}（每个属性一列），每台设备一张子表 device_property_{deviceId}。
 */
@Slf4j
@RequiredArgsConstructor
public class TDengineDevicePropertyStore implements IotDevicePropertyStore {

    /**
     * 物模型的数据类型，与 TDengine 数据类型的映射关系
     *
     * @see <a href="https://docs.taosdata.com/reference/taos-sql/data-type/">TDEngine 数据类型</a>
     */
    private static final Map<String, String> TYPE_MAPPING = MapUtil.<String, String>builder()
            .put(IotDataSpecsDataTypeEnum.INT.getDataType(), TDengineTableField.TYPE_INT)
            .put(IotDataSpecsDataTypeEnum.FLOAT.getDataType(), TDengineTableField.TYPE_FLOAT)
            .put(IotDataSpecsDataTypeEnum.DOUBLE.getDataType(), TDengineTableField.TYPE_DOUBLE)
            .put(IotDataSpecsDataTypeEnum.ENUM.getDataType(), TDengineTableField.TYPE_TINYINT)
            .put(IotDataSpecsDataTypeEnum.BOOL.getDataType(), TDengineTableField.TYPE_TINYINT)
            .put(IotDataSpecsDataTypeEnum.TEXT.getDataType(), TDengineTableField.TYPE_VARCHAR)
            .put(IotDataSpecsDataTypeEnum.DATE.getDataType(), TDengineTableField.TYPE_TIMESTAMP)
            .put(IotDataSpecsDataTypeEnum.STRUCT.getDataType(), TDengineTableField.TYPE_VARCHAR)
            .put(IotDataSpecsDataTypeEnum.ARRAY.getDataType(), TDengineTableField.TYPE_VARCHAR)
            .build();

    private final IotDevicePropertyMapper devicePropertyMapper;

    @Override
    public void defineProductProperties(Long productId, List<IotThingModelDO> propertyThingModels) {
        // 1. 解析 DB 里的字段
        List<TDengineTableField> oldFields = new ArrayList<>();
        try {
            oldFields.addAll(devicePropertyMapper.getProductPropertySTableFieldList(productId));
        } catch (Exception e) {
            if (!StrUtil.contains(e.getMessage(), "Table does not exist")) {
                throw e;
            }
        }

        // 2.1 情况一：如果是新增的时候，需要创建表
        List<TDengineTableField> newFields = buildTableFieldList(propertyThingModels);
        if (CollUtil.isEmpty(oldFields)) {
            if (CollUtil.isEmpty(newFields)) {
                log.info("[defineProductProperties][productId({}) 没有需要定义的属性]", productId);
                return;
            }
            devicePropertyMapper.createProductPropertySTable(productId, newFields);
            return;
        }
        // 2.2 情况二：如果是修改的时候，需要更新表
        devicePropertyMapper.alterProductPropertySTable(productId, oldFields, newFields);
    }

    private List<TDengineTableField> buildTableFieldList(List<IotThingModelDO> thingModels) {
        return convertList(thingModels, thingModel -> {
            TDengineTableField field = new TDengineTableField(
                    TDengineTableField.buildFieldName(thingModel.getIdentifier()),
                    TYPE_MAPPING.get(thingModel.getProperty().getDataType()));
            String dataType = thingModel.getProperty().getDataType();
            if (Objects.equals(dataType, IotDataSpecsDataTypeEnum.TEXT.getDataType())) {
                field.setLength(((ThingModelDateOrTextDataSpecs) thingModel.getProperty().getDataSpecs()).getLength());
            } else if (ObjectUtils.equalsAny(dataType, IotDataSpecsDataTypeEnum.STRUCT.getDataType(),
                    IotDataSpecsDataTypeEnum.ARRAY.getDataType())) {
                field.setLength(TDengineTableField.LENGTH_VARCHAR);
            }
            return field;
        });
    }

    @Override
    public void insert(IotDeviceDO device, Map<String, Object> properties, Long ts, Long reportTime) {
        devicePropertyMapper.insert(device, properties, ts, reportTime);
    }

    @Override
    public List<IotDevicePropertyRespVO> selectListByHistory(IotDevicePropertyHistoryListReqVO reqVO) {
        try {
            return devicePropertyMapper.selectListByHistory(reqVO);
        } catch (Exception exception) {
            // 设备还没有任何属性上报时，子表不存在
            if (StrUtil.contains(exception.getMessage(), "Table does not exist")) {
                return Collections.emptyList();
            }
            throw exception;
        }
    }

}

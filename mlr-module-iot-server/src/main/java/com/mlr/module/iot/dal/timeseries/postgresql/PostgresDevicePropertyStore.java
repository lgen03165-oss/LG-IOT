package com.mlr.module.iot.dal.timeseries.postgresql;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.date.LocalDateTimeUtil;
import cn.hutool.core.util.ArrayUtil;
import com.mlr.module.iot.controller.admin.device.vo.property.IotDevicePropertyHistoryListReqVO;
import com.mlr.module.iot.controller.admin.device.vo.property.IotDevicePropertyRespVO;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceDO;
import com.mlr.module.iot.dal.dataobject.thingmodel.IotThingModelDO;
import com.mlr.module.iot.dal.timeseries.IotDevicePropertyStore;
import com.mlr.module.iot.dal.timeseries.postgresql.mapper.IotDevicePropertyPgMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.mlr.framework.common.util.collection.CollectionUtils.convertList;

/**
 * 设备属性历史的 PostgreSQL 存储（窄表 iot_device_property，可为 TimescaleDB 时序表），走主数据源
 *
 * 一行一个属性值，value 列存 JSON 序列化后的值：数值、布尔、字符串读回时还原为对应类型，
 * 结构体 / 数组在进入存储前已被物模型转换为 JSON 字符串，读回仍是同一字符串，与 TDengine 版一致。
 * 物模型变化不需要改表结构，因此 {@link #defineProductProperties} 为空操作。
 */
@Slf4j
@RequiredArgsConstructor
public class PostgresDevicePropertyStore implements IotDevicePropertyStore {

    /**
     * 独立的 ObjectMapper：不受全局 Jackson 定制（如 Long 转字符串）影响，保证写入与读回的类型稳定
     */
    private static final ObjectMapper VALUE_MAPPER = new ObjectMapper();

    private final IotDevicePropertyPgMapper devicePropertyMapper;

    @Override
    public void defineProductProperties(Long productId, List<IotThingModelDO> propertyThingModels) {
        log.debug("[defineProductProperties][productId({}) PostgreSQL 窄表无需调整结构]", productId);
    }

    @Override
    public void insert(IotDeviceDO device, Map<String, Object> properties, Long ts, Long reportTime) {
        if (CollUtil.isEmpty(properties)) {
            return;
        }
        Map<String, String> values = new LinkedHashMap<>(properties.size());
        properties.forEach((identifier, value) -> values.put(identifier, writeValue(value)));
        devicePropertyMapper.insertBatch(device.getId(), device.getProductId(), device.getTenantId(),
                values, ts, reportTime);
    }

    @Override
    public List<IotDevicePropertyRespVO> selectListByHistory(IotDevicePropertyHistoryListReqVO reqVO) {
        LocalDateTime[] times = reqVO.getTimes();
        Long startTime = ArrayUtil.length(times) == 2 && times[0] != null ? LocalDateTimeUtil.toEpochMilli(times[0]) : null;
        Long endTime = ArrayUtil.length(times) == 2 && times[1] != null ? LocalDateTimeUtil.toEpochMilli(times[1]) : null;
        // 特殊：必须新建对象，不能就地改 Mapper 返回的对象。同一事务内重复查询会命中 MyBatis 一级缓存、
        // 拿到同一批对象，就地反序列化会把已还原的字符串（如结构体 JSON）再解析一次，变成 Map
        return convertList(devicePropertyMapper.selectListByHistory(reqVO, startTime, endTime), row -> {
            IotDevicePropertyRespVO item = new IotDevicePropertyRespVO();
            item.setIdentifier(row.getIdentifier());
            item.setValue(readValue(row.getValue()));
            item.setUpdateTime(row.getUpdateTime());
            return item;
        });
    }

    static String writeValue(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return VALUE_MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(ErrorCodeConstants.formatPostgresDevicePropertyStoreWriteValueMessage(String.valueOf((Object) (value.getClass().getName()))), e);
        }
    }

    static Object readValue(Object stored) {
        if (!(stored instanceof String)) {
            return stored;
        }
        String json = (String) stored;
        try {
            return VALUE_MAPPER.readValue(json, Object.class);
        } catch (JsonProcessingException e) {
            // 非本存储写入的历史数据（例如人工导入的裸文本），按原文返回
            return json;
        }
    }

}

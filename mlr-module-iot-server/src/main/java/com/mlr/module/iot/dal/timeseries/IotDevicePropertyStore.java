package com.mlr.module.iot.dal.timeseries;

import com.mlr.module.iot.controller.admin.device.vo.property.IotDevicePropertyHistoryListReqVO;
import com.mlr.module.iot.controller.admin.device.vo.property.IotDevicePropertyRespVO;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceDO;
import com.mlr.module.iot.dal.dataobject.thingmodel.IotThingModelDO;

import java.util.List;
import java.util.Map;

/**
 * 设备属性历史的时序存储
 *
 * 由配置 {@code mlr.iot.timeseries.type} 选择实现：postgresql（默认）或 tdengine，
 * 见 {@link com.mlr.module.iot.framework.timeseries.config.IotTimeseriesConfiguration}。
 */
public interface IotDevicePropertyStore {

    /**
     * 结构体、数组属性序列化为 JSON 后允许的最大字节数（两种存储保持同一上限）
     */
    int JSON_VALUE_MAX_LENGTH = 1024;

    /**
     * 按产品的物模型属性定义存储结构
     *
     * TDengine：创建或调整产品超级表的列；PostgreSQL：窄表无需改结构，空操作。
     *
     * @param productId           产品编号
     * @param propertyThingModels 该产品的属性类物模型
     */
    void defineProductProperties(Long productId, List<IotThingModelDO> propertyThingModels);

    /**
     * 写入设备一次上报的属性值
     *
     * @param device     设备
     * @param properties 属性标识符 → 已按物模型转换后的值
     * @param ts         存储时间（毫秒）
     * @param reportTime 上报时间（毫秒）
     */
    void insert(IotDeviceDO device, Map<String, Object> properties, Long ts, Long reportTime);

    /**
     * 按设备 + 属性标识符 + 时间段查询历史值，按时间倒序。设备归属由调用方先行校验。
     */
    List<IotDevicePropertyRespVO> selectListByHistory(IotDevicePropertyHistoryListReqVO reqVO);

}

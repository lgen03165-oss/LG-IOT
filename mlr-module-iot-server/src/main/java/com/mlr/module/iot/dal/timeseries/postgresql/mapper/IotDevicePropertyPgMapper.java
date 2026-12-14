package com.mlr.module.iot.dal.timeseries.postgresql.mapper;

import com.mlr.module.iot.controller.admin.device.vo.property.IotDevicePropertyHistoryListReqVO;
import com.mlr.module.iot.controller.admin.device.vo.property.IotDevicePropertyRespVO;
import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

/**
 * 设备属性历史 PostgreSQL Mapper，表 iot_device_property（窄表），走主数据源
 *
 * 不加 {@code @Mapper}：只在 postgresql 模式下由
 * {@link com.mlr.module.iot.framework.timeseries.config.IotTimeseriesConfiguration} 扫描注册。
 */
@InterceptorIgnore(tenantLine = "true")
public interface IotDevicePropertyPgMapper {

    /**
     * 批量写入属性值；同设备、同属性、同毫秒再次写入时覆盖
     *
     * @param values 属性标识符 → JSON 序列化后的值
     */
    void insertBatch(@Param("deviceId") Long deviceId,
                     @Param("productId") Long productId,
                     @Param("tenantId") Long tenantId,
                     @Param("values") Map<String, String> values,
                     @Param("ts") Long ts,
                     @Param("reportTime") Long reportTime);

    /**
     * 查询历史值；返回的 value 为 JSON 字符串，由调用方反序列化
     */
    List<IotDevicePropertyRespVO> selectListByHistory(@Param("reqVO") IotDevicePropertyHistoryListReqVO reqVO,
                                                      @Param("startTime") Long startTime,
                                                      @Param("endTime") Long endTime);

}

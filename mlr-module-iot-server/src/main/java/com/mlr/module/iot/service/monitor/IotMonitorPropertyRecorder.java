package com.mlr.module.iot.service.monitor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mlr.module.iot.core.mq.message.IotDeviceMessage;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceDO;
import com.mlr.module.iot.dal.mysql.monitor.IotMonitorPropertyMapper;
import com.mlr.module.iot.dal.redis.device.DevicePropertyRedisDAO;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/** 在属性写入事务中按物模型转换后的值比较，只为真实的数据变化建立通知及待投递任务。 */
@Component
public class IotMonitorPropertyRecorder {
    // 与历史库沿用相同的 JSON 数字、布尔、字符串表示，避免通用 Web 序列化把 Long 转成字符串。
    private static final ObjectMapper VALUES = new ObjectMapper();
    @Resource
    private IotMonitorPropertyMapper propertyMapper;
    @Resource
    private DevicePropertyRedisDAO latestProperties;

    /** 在持久化本次上报前调用，配置行锁使同一设备并发比较时读取到上一次已经提交的值。 */
    public void record(IotDeviceDO device, IotDeviceMessage message, Map<String, Object> values) {
        String incoming = VALUES.valueToTree(values).toString();
        if (propertyMapper.lockWatchedProperties(device.getTenantId(), device.getId(), incoming).isEmpty()) {
            return;
        }
        // 存量 TDengine 设备也可使用最近一次成功上报的缓存作为初始基准。
        Map<String, Object> cached = new HashMap<>();
        latestProperties.get(device.getId()).forEach((key, property) -> {
            if (values.containsKey(key) && property.getUpdateTime() != null && property.getValue() != null) {
                cached.put(key, Map.of("time", property.getUpdateTime().toString(), "value", property.getValue()));
            }
        });
        propertyMapper.capture(device.getTenantId(), device.getId(), message.getId(), message.getReportTime(),
                incoming, VALUES.valueToTree(cached).toString());
    }

}

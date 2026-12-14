package com.mlr.module.iot.core.biz;

import com.mlr.module.iot.core.biz.dto.IotAccessPointDTO;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 将协议驱动输出的寄存器字节按产品配置换算成物模型属性。 */
public final class IotAccessPointMapper {

    private IotAccessPointMapper() {
    }

    /** 产品未配置点位时使用驱动默认属性。实时采集和离线解析使用同一换算口径。 */
    public static Map<String, BigDecimal> map(byte[] registers, List<IotAccessPointDTO> mappings,
                                              Map<String, BigDecimal> defaults) {
        if (mappings == null || mappings.isEmpty()) {
            return defaults;
        }

        Map<String, BigDecimal> values = new LinkedHashMap<>();
        for (IotAccessPointDTO point : mappings) {
            int start = point.getRegisterAddress() * 2;
            String order = point.getByteOrder();
            if (registers == null || start < 0 || start + order.length() > registers.length) {
                throw new IllegalArgumentException("产品点位超出本次应答的寄存器范围");
            }
            long value = 0;
            for (int index = 0; index < order.length(); index++) {
                value = value << 8 | (registers[start + order.charAt(index) - 'A'] & 0xff);
            }
            // Java 强制转换执行符号扩展，无符号值直接保存在 long 中。
            long scaledValue = switch (point.getDataType()) {
                case "int16" -> (short) value;
                case "int32" -> (int) value;
                default -> value;
            };
            values.put(point.getIdentifier(), BigDecimal.valueOf(scaledValue).multiply(point.getScale()));
        }
        return values;
    }
}

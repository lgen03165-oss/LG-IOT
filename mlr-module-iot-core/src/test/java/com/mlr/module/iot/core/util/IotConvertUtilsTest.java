package com.mlr.module.iot.core.util;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

/** 验证上游报文在 MLR 公共 JSON 配置下的兼容转换。 */
class IotConvertUtilsTest {
    public static class Payload { public int sw1; }
    @Test void convertsDecodedPropertyMaps() {
        assertEquals(1, IotConvertUtils.convertObject(Map.of("sw1", 1), Payload.class).sw1);
        assertEquals(0, IotConvertUtils.convertList(List.of(Map.of("sw1", 0)), Payload.class).get(0).sw1);
    }
    @Test void handlesMissingPayloads() {
        assertNull(IotConvertUtils.convertObject(null, Payload.class));
        assertTrue(IotConvertUtils.convertList(null, Payload.class).isEmpty());
    }
    @Test void preservesLocationPrecisionAndRejectsMalformedValues() {
        assertEquals(new BigDecimal("123.123456789012345"),
                IotConvertUtils.getBigDecimal(Map.of("longitude", "123.123456789012345"), "longitude"));
        assertNull(IotConvertUtils.getBigDecimal(Map.of("longitude", "invalid"), "longitude"));
        assertNull(IotConvertUtils.getBigDecimal(Map.of(), "longitude"));
    }
}

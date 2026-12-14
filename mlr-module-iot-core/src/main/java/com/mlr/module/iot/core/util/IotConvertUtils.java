package com.mlr.module.iot.core.util;

import com.mlr.framework.common.util.json.JsonUtils;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.math.BigDecimal;

/** 新版上游接口的模块内兼容，复用平台 JSON 配置。 */
public final class IotConvertUtils {
    private IotConvertUtils() {}
    public static <T> T convertObject(Object value, Class<T> type) {
        return value == null ? null : JsonUtils.getObjectMapper().convertValue(value, type);
    }
    public static <T> List<T> convertList(Object value, Class<T> type) {
        if (value == null) return new ArrayList<>();
        return JsonUtils.getObjectMapper().convertValue(value,
                JsonUtils.getObjectMapper().getTypeFactory().constructCollectionType(List.class, type));
    }
    public static BigDecimal getBigDecimal(Map<String, ?> values, String key) {
        if (values == null || values.get(key) == null) return null;
        try { return new BigDecimal(values.get(key).toString()); }
        catch (NumberFormatException ex) { return null; }
    }
}

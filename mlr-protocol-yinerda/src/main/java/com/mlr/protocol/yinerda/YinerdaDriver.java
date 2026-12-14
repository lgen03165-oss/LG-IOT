package com.mlr.protocol.yinerda;

import com.mlr.module.iot.protocol.sdk.MqttProtocolDriver;
import com.mlr.module.iot.protocol.sdk.MqttReading;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 银尔达四路继电器专用协议。开关可读写，输入和信号强度只读。 */
public final class YinerdaDriver implements MqttProtocolDriver {
    public static final String KEY = "yinerda-sw1004m";
    public static final String VERSION = "1.0.0";

    @Override
    public String getDriverKey() {
        return KEY;
    }

    @Override
    public String getVersion() {
        return VERSION;
    }

    @Override
    public String getParserVersion() {
        return KEY + "-" + VERSION;
    }

    @Override
    public String upstream(String prefix, String device) {
        return "dev2app/" + channel(prefix, device);
    }

    @Override
    public String downstream(String prefix, String device) {
        return "app2dev/" + channel(prefix, device);
    }

    private static String channel(String prefix, String device) {
        if (prefix == null || !prefix.matches("[A-Za-z0-9_-]{1,64}") || device == null || !device.matches("[0-9]{15}")) {
            throw new IllegalArgumentException("无效的 MQTT 设备标识或主题前缀");
        }
        return prefix + "_" + device;
    }

    @Override
    public MqttReading receive(String device, Map<String, Object> body) {
        if (device == null || !device.matches("[0-9]{15}") || body == null
                || (body.containsKey("imei") && !device.equals(body.get("imei")))) {
            throw new IllegalArgumentException("报文与设备身份不符");
        }
        String id = identifier(body.get("did"));
        if (!(body.get("cmd") instanceof String cmd)) {
            throw new IllegalArgumentException("缺少命令");
        }
        return switch (cmd) {
            case "dreg" -> {
                if (!device.equals(body.get("imei"))) {
                    throw new IllegalArgumentException("注册身份不匹配");
                }
                yield new MqttReading(id, "thing.state.update", null, Map.of());
            }
            case "dup" -> new MqttReading(id, "thing.property.post", null, properties(body.get("param")));
            case "sgetbck", "ssetbck" -> {
                int code = integer(body.get("rst"), 999);
                boolean get = "sgetbck".equals(cmd);
                yield new MqttReading(id, get ? "thing.property.get" : "thing.property.set", code,
                        get && code == 0 ? properties(body.get("param")) : Map.of());
            }
            default -> throw new IllegalArgumentException("未知上行命令");
        };
    }

    @Override
    public Map<String, Object> command(String requestId, String method, Object params) {
        String id = identifier(requestId);
        if ("thing.property.set".equals(method) && params instanceof Map<?, ?> values && !values.isEmpty()) {
            Map<String, Integer> output = new LinkedHashMap<>();
            for (var entry : values.entrySet()) {
                if (!(entry.getKey() instanceof String key) || !key.matches("sw[1-4]")) {
                    throw new IllegalArgumentException("仅允许写入四路开关");
                }
                output.put(key, integer(entry.getValue(), 1));
            }
            return Map.of("did", id, "cmd", "sset", "param", output);
        }
        if ("thing.property.get".equals(method) && params instanceof Collection<?> keys && !keys.isEmpty()
                && keys.stream().allMatch(key -> key instanceof String name && known(name))) {
            return Map.of("did", id, "cmd", "sget", "param", Map.of("datapoint", List.copyOf(keys)));
        }
        throw new IllegalArgumentException("不支持的继电器指令或属性");
    }

    private static Map<String, Integer> properties(Object value) {
        if (!(value instanceof Map<?, ?> param)) {
            throw new IllegalArgumentException("缺少属性");
        }
        Map<String, Integer> result = new LinkedHashMap<>();
        for (var entry : param.entrySet()) {
            if (entry.getKey() instanceof String key && known(key)) {
                result.put(key, integer(entry.getValue(), "rssi".equals(key) ? 100 : 1));
            }
        }
        if (result.isEmpty()) {
            throw new IllegalArgumentException("报文无有效属性");
        }
        return result;
    }

    private static boolean known(String key) {
        return key.matches("(?:sw|in)[1-4]") || "rssi".equals(key);
    }

    private static String identifier(Object value) {
        if (!(value instanceof String || value instanceof Integer || value instanceof Long)
                || value.toString().isBlank() || value.toString().length() > 128) {
            throw new IllegalArgumentException("请求编号无效");
        }
        return value.toString();
    }

    private static int integer(Object value, int max) {
        if (!(value instanceof String || value instanceof Integer || value instanceof Long)
                || !value.toString().matches("[0-9]{1,3}") || Integer.parseInt(value.toString()) > max) {
            throw new IllegalArgumentException("属性值超出物模型范围");
        }
        return Integer.parseInt(value.toString());
    }
}

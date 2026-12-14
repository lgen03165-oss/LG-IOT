package com.mlr.module.iot.service.device;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.core.lang.Validator;

/** HTTP相机接入配置校验与脱敏，不下发接入凭据。 */
public final class IotHttpCameraConfig {
    private IotHttpCameraConfig() { }
    public static JSONObject parse(String config) {
        try { return JSONUtil.parseObj(config); }
        catch (RuntimeException e) { throw new IllegalArgumentException(ErrorCodeConstants.IOT_HTTP_CAMERA_CONFIG_PARSE_MESSAGE); }
    }
    public static JSONObject camera(String config) {
        if (StrUtil.isBlank(config)) return null;
        Object value = parse(config).get("httpCamera");
        if (value == null) return null;
        if (!(value instanceof JSONObject)) throw new IllegalArgumentException(ErrorCodeConstants.IOT_HTTP_CAMERA_CONFIG_CAMERA_MESSAGE);
        return (JSONObject) value;
    }
    public static String normalize(String config, String previous) {
        if (StrUtil.isBlank(config)) return config;
        if (!JSONUtil.isTypeJSONObject(config) && !config.contains("httpCamera")) return config;
        JSONObject root = parse(config);
        if (Boolean.TRUE.equals(root.getBool("httpCameraConfigInvalid"))) throw new IllegalArgumentException(ErrorCodeConstants.IOT_HTTP_CAMERA_CONFIG_NORMALIZE_MESSAGE);
        JSONObject c = camera(config);
        if (c == null) return config;
        c.remove("tokenConfigured");
        for (String key : new String[] {"adapter", "externalId", "peerHost", "authMode", "token"}) {
            if (c.get(key) != null && !(c.get(key) instanceof String)) throw new IllegalArgumentException(ErrorCodeConstants.formatIotHttpCameraConfigNormalizeMessage2(String.valueOf((Object) (key))));
        }
        if (!(c.get("enabled") instanceof Boolean)) throw new IllegalArgumentException(ErrorCodeConstants.IOT_HTTP_CAMERA_CONFIG_NORMALIZE_MESSAGE_3);
        if (!"ipnc-v1".equals(c.getStr("adapter"))) throw new IllegalArgumentException(ErrorCodeConstants.IOT_HTTP_CAMERA_CONFIG_NORMALIZE_MESSAGE_4);
        String mode = c.getStr("authMode");
        if (!"source_ip".equals(mode) && !"query_token".equals(mode)) throw new IllegalArgumentException(ErrorCodeConstants.IOT_HTTP_CAMERA_CONFIG_NORMALIZE_MESSAGE_5);
        if ("source_ip".equals(mode)) c.remove("token");
        else if (StrUtil.isBlank(c.getStr("token"))) {
            JSONObject old = camera(previous);
            if (old != null) c.set("token", old.getStr("token"));
        }
        if (Boolean.TRUE.equals(c.getBool("enabled"))) {
            if (StrUtil.isBlank(c.getStr("externalId")) || !c.getStr("externalId").matches("[A-Za-z0-9_-]{1,128}")) throw new IllegalArgumentException(ErrorCodeConstants.IOT_HTTP_CAMERA_CONFIG_NORMALIZE_MESSAGE_6);
            String host = c.getStr("peerHost");
            if (StrUtil.isBlank(host) || !(Validator.isIpv4(host) || Validator.isIpv6(host))) throw new IllegalArgumentException(ErrorCodeConstants.IOT_HTTP_CAMERA_CONFIG_NORMALIZE_MESSAGE_7);
            if ("query_token".equals(mode) && (StrUtil.isBlank(c.getStr("token")) || c.getStr("token").length() < 16 || c.getStr("token").length() > 256)) throw new IllegalArgumentException(ErrorCodeConstants.IOT_HTTP_CAMERA_CONFIG_NORMALIZE_MESSAGE_8);
        }
        root.set("httpCamera", c);
        return root.toString();
    }
    public static String redact(String config) {
        if (StrUtil.isBlank(config)) return config;
        if (!JSONUtil.isTypeJSONObject(config) && !config.contains("httpCamera")) return config;
        JSONObject root, c;
        try { root = parse(config); c = camera(config); }
        catch (IllegalArgumentException e) { return "{\"httpCameraConfigInvalid\":true}"; }
        if (c != null) { c.set("tokenConfigured", StrUtil.isNotBlank(c.getStr("token"))); c.remove("token"); root.set("httpCamera", c); }
        return root.toString();
    }
    public static Object withoutCamera(Object params) {
        JSONObject root = params instanceof String ? parse((String) params) : JSONUtil.parseObj(params);
        root.remove("httpCamera");
        return root;
    }
}

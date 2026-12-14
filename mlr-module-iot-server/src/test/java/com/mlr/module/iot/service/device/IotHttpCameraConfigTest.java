package com.mlr.module.iot.service.device;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
/** 相机认证配置的保存、回显与下发边界回归。 */
class IotHttpCameraConfigTest {
    static String config(String mode, String token) {
        return "{\"keep\":1,\"httpCamera\":{\"adapter\":\"ipnc-v1\",\"enabled\":true,\"externalId\":\"camera-1\",\"peerHost\":\"192.168.1.12\",\"authMode\":\"" + mode + "\",\"token\":\"" + token + "\"}}";
    }
    @Test void ordinaryDeviceProjectionNeverSerializesAuthenticationSecret() {
        var device = new com.mlr.module.iot.dal.dataobject.device.IotDeviceDO()
                .setId(7L).setDeviceName("camera-1").setDeviceSecret("test-credential");
        var projection = com.mlr.framework.common.util.object.BeanUtils.toBean(device,
                com.mlr.module.iot.controller.admin.device.vo.device.IotDeviceRespVO.class);
        var json = com.mlr.framework.common.util.json.JsonUtils.toJsonString(projection);

        assertTrue(json.contains("camera-1"));
        assertFalse(json.contains("deviceSecret"));
        assertFalse(json.contains("test-credential"));
    }

    @Test void preservesBlankTokenAndRedactsResponse() {
        String saved = IotHttpCameraConfig.normalize(config("query_token", ""), config("query_token", "1234567890123456"));
        assertEquals("1234567890123456", IotHttpCameraConfig.camera(saved).getStr("token"));
        String redacted = IotHttpCameraConfig.redact(saved);
        assertFalse(redacted.contains("1234567890123456"));
        assertTrue(IotHttpCameraConfig.camera(redacted).getBool("tokenConfigured"));
        assertEquals(1, IotHttpCameraConfig.parse(redacted).getInt("keep"));
    }
    @Test void unreadableHistoricalConfigDoesNotLeakOrBreakResponse() {
        assertTrue(IotHttpCameraConfig.redact("invalid-httpCamera-config").contains("httpCameraConfigInvalid"));
    }
    @Test void sourceIpRemovesOldToken() {
        assertNull(IotHttpCameraConfig.camera(IotHttpCameraConfig.normalize(config("source_ip", "1234567890123456"), null)).getStr("token"));
    }
    @Test void rejectsWeakTokenHostAndUnknownAdapter() {
        assertThrows(IllegalArgumentException.class, () -> IotHttpCameraConfig.normalize(config("query_token", "short"), null));
        assertThrows(IllegalArgumentException.class, () -> IotHttpCameraConfig.normalize(config("source_ip", "").replace("192.168.1.12", "http://remote/path"), null));
        assertThrows(IllegalArgumentException.class, () -> IotHttpCameraConfig.normalize(config("source_ip", "").replace("ipnc-v1", "unknown"), null));
    }
    @Test void excludesCameraFromDevicePush() {
        String result = IotHttpCameraConfig.withoutCamera(config("query_token", "1234567890123456")).toString();
        assertFalse(result.contains("httpCamera"));
        assertFalse(result.contains("1234567890123456"));
        assertEquals(1, IotHttpCameraConfig.parse(result).getInt("keep"));
    }
}

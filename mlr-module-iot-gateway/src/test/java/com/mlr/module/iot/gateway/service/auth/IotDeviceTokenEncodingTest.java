package com.mlr.module.iot.gateway.service.auth;
import cn.hutool.jwt.JWTUtil;
import com.mlr.module.iot.gateway.config.IotGatewayProperties;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;
/** 非ASCII设备令牌密钥始终采用UTF-8，与运行机器默认编码无关。 */
class IotDeviceTokenEncodingTest {
    @Test void usesUtf8ForSigningAndVerification() {
        String secret="test_中文密钥-key-0123456789";
        var properties=new IotGatewayProperties().setToken(new IotGatewayProperties.TokenProperties()
                .setSecret(secret).setExpiration(java.time.Duration.ofMinutes(5)));
        var service=new IotDeviceTokenServiceImpl();ReflectionTestUtils.setField(service,"gatewayProperties",properties);
        String token=service.createToken("产品","设备");assertTrue(JWTUtil.verify(token,secret.getBytes(StandardCharsets.UTF_8)));
        String external=JWTUtil.createToken(java.util.Map.of("productKey","产品","deviceName","设备","exp",java.time.Instant.now().getEpochSecond()+60),secret.getBytes(StandardCharsets.UTF_8));
        assertEquals("设备",service.verifyToken(external).getDeviceName());
    }
}

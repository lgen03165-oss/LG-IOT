package com.mlr.module.iot.core.video;

import cn.hutool.jwt.JWT;
import cn.hutool.jwt.JWTUtil;
import cn.hutool.jwt.signers.JWTSignerUtil;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

/** 视频可信令牌边界测试，不访问远端服务。 */
class VideoGatewayTokenUtilsTest {
    private static final String SECRET = "test_video_secret_at_least_32_bytes";
    @Test void acceptsOwnShortLivedToken() { assertDoesNotThrow(() -> VideoGatewayTokenUtils.verify(VideoGatewayTokenUtils.create("gw1", SECRET), "gw1", SECRET)); }
    @Test void rejectsWrongSubjectAndShortSecret() {
        assertThrows(IllegalArgumentException.class, () -> VideoGatewayTokenUtils.verify(VideoGatewayTokenUtils.create("gw1", SECRET), "gw2", SECRET));
        assertThrows(IllegalArgumentException.class, () -> VideoGatewayTokenUtils.create("gw1", "short"));
    }
    private Map<String, Object> claims() {
        long now = Instant.now().getEpochSecond();
        return new HashMap<>(Map.of("sub", "gw1", "aud", VideoGatewayTokenUtils.AUDIENCE, "iat", now, "exp", now + 60));
    }
    private void reject(Map<String, Object> claims) {
        String token = JWTUtil.createToken(claims, SECRET.getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class, () -> VideoGatewayTokenUtils.verify(token, "gw1", SECRET));
    }
    @Test void rejectsInvalidAudienceAndTimeWindow() {
        Map<String, Object> data = claims(); data.put("aud", "device"); reject(data);
        data = claims(); data.put("exp", Instant.now().getEpochSecond() - 1); reject(data);
        data = claims(); data.put("iat", Instant.now().getEpochSecond() + 20); reject(data);
        data = claims(); data.put("exp", Instant.now().getEpochSecond() + 600); reject(data);
    }
    @Test void rejectsAlgorithmSubstitution() {
        String hs384 = JWT.create().addPayloads(claims()).setSigner(JWTSignerUtil.hs384(SECRET.getBytes(StandardCharsets.UTF_8))).sign();
        assertThrows(IllegalArgumentException.class, () -> VideoGatewayTokenUtils.verify(hs384, "gw1", SECRET));
        String none = JWT.create().addPayloads(claims()).setSigner(JWTSignerUtil.none()).sign();
        assertThrows(IllegalArgumentException.class, () -> VideoGatewayTokenUtils.verify(none, "gw1", SECRET));
    }
}

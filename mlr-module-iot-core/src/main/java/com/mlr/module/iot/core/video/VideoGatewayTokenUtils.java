package com.mlr.module.iot.core.video;

import com.mlr.module.iot.core.constants.ErrorCodeConstants;

import cn.hutool.jwt.JWT;
import cn.hutool.jwt.JWTUtil;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;

/** 视频可信 RPC 的短效网关令牌，与设备 HTTP 令牌严格隔离。 */
public final class VideoGatewayTokenUtils {
    public static final String AUDIENCE = "iot-video-rpc";
    private VideoGatewayTokenUtils() { }
    private static byte[] key(String secret) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32)
            throw new IllegalArgumentException(ErrorCodeConstants.VIDEO_GATEWAY_TOKEN_UTILS_KEY_MESSAGE);
        return secret.getBytes(StandardCharsets.UTF_8);
    }
    /** 为当前网关生成 60 秒有效令牌。 */
    public static String create(String gatewayId, String secret) {
        validateGatewayId(gatewayId);
        long now = Instant.now().getEpochSecond();
        return JWTUtil.createToken(Map.of("sub", gatewayId, "aud", AUDIENCE, "iat", now, "exp", now + 60), key(secret));
    }
    /** 校验签名、固定算法、用途、网关绑定和时间窗口。 */
    public static void verify(String token, String gatewayId, String secret) {
        validateGatewayId(gatewayId);
        JWT jwt = JWTUtil.parseToken(token);
        long now = Instant.now().getEpochSecond();
        Long issued = jwt.getPayloads().getLong("iat");
        Long expires = jwt.getPayloads().getLong("exp");
        if (!"HS256".equals(jwt.getHeader("alg")) || !JWTUtil.verify(token, key(secret))
                || !gatewayId.equals(jwt.getPayload("sub")) || !AUDIENCE.equals(jwt.getPayload("aud"))
                || issued == null || expires == null || issued > now + 5 || issued < now - 65
                || expires <= now || expires > issued + 60 || expires <= issued)
            throw new IllegalArgumentException(ErrorCodeConstants.VIDEO_GATEWAY_TOKEN_UTILS_VERIFY_MESSAGE);
    }
    /** 网关标识同时用于总线主题，禁止注入其他路径或主题。 */
    public static void validateGatewayId(String gatewayId) {
        if (gatewayId == null || !gatewayId.matches("[A-Za-z0-9_-]{1,64}"))
            throw new IllegalArgumentException(ErrorCodeConstants.VIDEO_GATEWAY_TOKEN_UTILS_VALIDATE_GATEWAY_ID_MESSAGE);
    }
    /** 下行命令主题。 */
    public static String commandTopic(String gatewayId) {
        validateGatewayId(gatewayId);
        return "iot_video_command_" + gatewayId;
    }

    /** 级联命令主题；与设备命令分开，避免一类命令解析失败影响另一类。 */
    public static String platformCommandTopic(String gatewayId) {
        validateGatewayId(gatewayId);
        return "iot_video_platform_command_" + gatewayId;
    }
}

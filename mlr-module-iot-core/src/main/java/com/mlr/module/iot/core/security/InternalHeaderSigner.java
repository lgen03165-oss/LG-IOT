package com.mlr.module.iot.core.security;

import com.mlr.module.iot.core.constants.ErrorCodeConstants;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HexFormat;
import java.util.Locale;

/**
 * 内部请求头签名器
 *
 * <p>职责说明：为内部身份请求头生成和校验带时间窗的 HMAC-SHA256 签名。
 *
 * <p>设计说明：签名内容包含用途域、毫秒时间戳和原始载荷，不同用途域之间不能重放。
 *
 * @author MLR Team
 */
public final class InternalHeaderSigner {

    /** 登录用户身份签名域。 */
    public static final String LOGIN_USER = "mlr-login-user-v1";

    /** RPC 集群成员签名域。 */
    public static final String RPC_SERVICE = "mlr-rpc-svc-v1";

    /** 内部共享密钥的最低 UTF-8 字节长度。 */
    public static final int MIN_SECRET_BYTES = 32;

    private static final String HMAC_SHA_256 = "HmacSHA256";

    private InternalHeaderSigner() {
    }

    /**
     * 判断内部共享密钥是否达到统一最低强度。
     *
     * @param secret 共享密钥
     * @return 非空且 UTF-8 编码后不少于 32 字节时返回 true
     */
    public static boolean isStrongSecret(String secret) {
        return secret != null && !secret.isBlank()
                && secret.getBytes(StandardCharsets.UTF_8).length >= MIN_SECRET_BYTES;
    }

    /**
     * 构造 RPC 集群成员签名的规范载荷。
     *
     * <p>共享密钥只能证明请求来自持有密钥的集群成员；serviceId 是成员自报的审计声明，不能用于服务级授权。
     * 查询参数和请求体不参与签名，因此该签名也不提供完整 HTTP 请求的完整性保护。
     * 时间窗口只拒绝过期签名，未引入 nonce 或重放缓存，窗口内相同请求仍可重放。
     */
    public static String rpcPayload(String serviceId, String method, String requestUri) {
        if (serviceId == null || serviceId.isBlank() || method == null || method.isBlank()
                || requestUri == null || requestUri.isBlank()) {
            throw new IllegalArgumentException(ErrorCodeConstants.INTERNAL_HEADER_SIGNER_RPC_PAYLOAD_MESSAGE);
        }
        return serviceId.trim() + "\n" + method.trim().toUpperCase(Locale.ROOT) + "\n"
                + normalizeRpcUri(requestUri);
    }

    /** 规范化 RPC URI，仅保留并折叠路径。 */
    public static String normalizeRpcUri(String requestUri) {
        return normalizeRpcUri(requestUri, "");
    }

    /**
     * 按 Servlet 应用内路径口径规范化 RPC URI。
     *
     * <p>百分号编码逐段且只解码一次；编码斜杠和反斜杠一律拒绝，避免改变路径段边界。
     */
    public static String normalizeRpcUri(String requestUri, String contextPath) {
        if (requestUri == null || requestUri.isBlank()) {
            throw new IllegalArgumentException(ErrorCodeConstants.INTERNAL_HEADER_SIGNER_NORMALIZE_RPC_URI_MESSAGE);
        }
        String path = requestUri;
        int queryIndex = path.indexOf('?');
        if (queryIndex >= 0) {
            path = path.substring(0, queryIndex);
        }
        int fragmentIndex = path.indexOf('#');
        if (fragmentIndex >= 0) {
            path = path.substring(0, fragmentIndex);
        }
        String applicationContext = contextPath == null ? "" : contextPath;
        if (!applicationContext.isEmpty()) {
            if (!path.startsWith(applicationContext)
                    || (path.length() > applicationContext.length()
                    && path.charAt(applicationContext.length()) != '/')) {
                throw new IllegalArgumentException(ErrorCodeConstants.INTERNAL_HEADER_SIGNER_NORMALIZE_RPC_URI_MESSAGE_2);
            }
            path = path.substring(applicationContext.length());
        }
        if (!path.startsWith("/")) {
            path = "/" + path;
        }
        String[] rawSegments = path.split("/", -1);
        Deque<String> segments = new ArrayDeque<>();
        for (int index = 1; index < rawSegments.length; index++) {
            String segment = decodePathSegmentOnce(rawSegments[index]);
            int matrixIndex = segment.indexOf(';');
            String pathSegment = matrixIndex >= 0 ? segment.substring(0, matrixIndex) : segment;
            // 空段（重复斜杠、尾斜杠、仅含矩阵参数的段）一律折叠：Tomcat 路由前同样合并重复斜杠，
            // 否则 "//rpc-api/..." 这类别名会与规范路径口径不一致而绕过校验。
            if (pathSegment.isEmpty() || ".".equals(pathSegment)) {
                continue;
            }
            if ("..".equals(pathSegment)) {
                if (segments.isEmpty()) {
                    throw new IllegalArgumentException(ErrorCodeConstants.INTERNAL_HEADER_SIGNER_NORMALIZE_RPC_URI_MESSAGE_3);
                }
                segments.removeLast();
                continue;
            }
            // 已解码的段直接保留，不再当完整 URI 重新解析：%20 等合法编码解码后的空格、#、? 不应导致拒绝。
            segments.addLast(pathSegment);
        }
        return segments.isEmpty() ? "/" : "/" + String.join("/", segments);
    }

    private static String decodePathSegmentOnce(String rawSegment) {
        StringBuilder decoded = new StringBuilder(rawSegment.length());
        for (int index = 0; index < rawSegment.length();) {
            char current = rawSegment.charAt(index);
            if (current != '%') {
                if (current == '/' || current == '\\') {
                    throw new IllegalArgumentException(ErrorCodeConstants.INTERNAL_HEADER_SIGNER_DECODE_PATH_SEGMENT_ONCE_MESSAGE);
                }
                decoded.append(current);
                index++;
                continue;
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            while (index < rawSegment.length() && rawSegment.charAt(index) == '%') {
                if (index + 2 >= rawSegment.length()) {
                    throw new IllegalArgumentException(ErrorCodeConstants.INTERNAL_HEADER_SIGNER_DECODE_PATH_SEGMENT_ONCE_MESSAGE_2);
                }
                int high = Character.digit(rawSegment.charAt(index + 1), 16);
                int low = Character.digit(rawSegment.charAt(index + 2), 16);
                if (high < 0 || low < 0) {
                    throw new IllegalArgumentException(ErrorCodeConstants.INTERNAL_HEADER_SIGNER_DECODE_PATH_SEGMENT_ONCE_MESSAGE_3);
                }
                bytes.write((high << 4) + low);
                index += 3;
            }
            try {
                String value = StandardCharsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(bytes.toByteArray())).toString();
                if (value.indexOf('/') >= 0 || value.indexOf('\\') >= 0) {
                    throw new IllegalArgumentException(ErrorCodeConstants.INTERNAL_HEADER_SIGNER_DECODE_PATH_SEGMENT_ONCE_MESSAGE_4);
                }
                decoded.append(value);
            } catch (CharacterCodingException exception) {
                throw new IllegalArgumentException(ErrorCodeConstants.INTERNAL_HEADER_SIGNER_DECODE_PATH_SEGMENT_ONCE_MESSAGE_5, exception);
            }
        }
        return decoded.toString();
    }

    /**
     * 生成内部请求头签名。
     *
     * @param domain 签名用途域
     * @param payload 原始载荷
     * @param timestamp 毫秒时间戳
     * @param secret 共享密钥
     * @return 十六进制 HMAC-SHA256 签名
     */
    public static String sign(String domain, String payload, long timestamp, byte[] secret) {
        if (domain == null || payload == null || secret == null || secret.length == 0) {
            throw new IllegalArgumentException(ErrorCodeConstants.INTERNAL_HEADER_SIGNER_SIGN_MESSAGE);
        }
        try {
            Mac mac = Mac.getInstance(HMAC_SHA_256);
            mac.init(new SecretKeySpec(secret, HMAC_SHA_256));
            byte[] content = (domain + "\n" + timestamp + "\n" + payload).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(mac.doFinal(content));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException(ErrorCodeConstants.INTERNAL_HEADER_SIGNER_SIGN_MESSAGE_2, exception);
        }
    }

    /**
     * 校验内部请求头签名及时间窗。
     *
     * @param domain 签名用途域
     * @param payload 原始载荷
     * @param timestamp 毫秒时间戳
     * @param signature 待校验签名
     * @param secret 共享密钥
     * @param nowMillis 当前毫秒时间
     * @param maxSkewMillis 最大允许时钟偏差
     * @return 是否校验通过
     */
    public static boolean verify(String domain, String payload, long timestamp, String signature,
                                 byte[] secret, long nowMillis, long maxSkewMillis) {
        if (domain == null || payload == null || signature == null || secret == null || secret.length == 0
                || maxSkewMillis < 0 || timestamp <= 0) {
            return false;
        }
        long difference;
        try {
            difference = Math.abs(Math.subtractExact(nowMillis, timestamp));
        } catch (ArithmeticException exception) {
            return false;
        }
        if (difference > maxSkewMillis) {
            return false;
        }
        try {
            byte[] expected = HexFormat.of().parseHex(sign(domain, payload, timestamp, secret));
            byte[] actual = HexFormat.of().parseHex(signature);
            return MessageDigest.isEqual(expected, actual);
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}

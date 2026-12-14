package com.mlr.module.iot.core.security;

import com.mlr.module.iot.core.constants.ErrorCodeConstants;

import com.mlr.module.iot.core.security.InternalHeaderSigner;
import jakarta.annotation.PostConstruct;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.Collections;
import java.util.List;

@ConfigurationProperties(prefix = "mlr.security")
@Validated
@Data
@Slf4j
public class IotSecurityProperties {

    /**
     * HTTP 请求时，访问令牌的请求 Header
     */
    @NotEmpty(message = ErrorCodeConstants.IOT_SECURITY_PROPERTIES_TOKEN_HEADER_MESSAGE)
    private String tokenHeader = "Authorization";
    /**
     * HTTP 请求时，访问令牌的请求参数
     *
     * 初始目的：解决 WebSocket 无法通过 header 传参，只能通过 token 参数拼接
     */
    @NotEmpty(message = ErrorCodeConstants.IOT_SECURITY_PROPERTIES_TOKEN_PARAMETER_MESSAGE)
    private String tokenParameter = "token";

    /**
     * mock 模式的开关
     */
    @NotNull(message = ErrorCodeConstants.IOT_SECURITY_PROPERTIES_MOCK_ENABLE_MESSAGE)
    private Boolean mockEnable = false;
    /**
     * mock 模式的密钥
     * 一定要配置密钥，保证安全性
     */
    @NotEmpty(message = ErrorCodeConstants.IOT_SECURITY_PROPERTIES_MOCK_SECRET_MESSAGE) // 这里设置了一个默认值，因为实际上只有 mockEnable 为 true 时才需要配置。
    private String mockSecret = "test";

    /**
     * 免登录的 URL 列表
     */
    private List<String> permitAllUrls = Collections.emptyList();

    /**
     * PasswordEncoder 加密复杂度，越高开销越大
     */
    private Integer passwordEncoderLength = 4;

    /**
     * 内部身份请求头认证配置
     */
    @Valid
    @NotNull(message = ErrorCodeConstants.IOT_SECURITY_PROPERTIES_INTERNAL_AUTH_MESSAGE)
    private InternalAuth internalAuth = new InternalAuth();

    @PostConstruct
    public void warnWeakSecretForCompatibleMode() {
        if (internalAuth.getMode() != InternalAuthMode.ENFORCE && !internalAuth.hasStrongSecret()) {
            log.warn("内部身份共享密钥未配置或强度不足，当前 {} 模式仅用于首次发布兼容观察", internalAuth.getMode());
        }
    }

    /**
     * 内部身份请求头认证模式
     */
    public enum InternalAuthMode {
        /** 保留旧行为，不校验签名。 */
        OFF,
        /** 记录无效签名，但在混跑观察期继续采纳旧请求头。 */
        LOG_ONLY,
        /** 仅采纳验签通过的内部身份请求头。 */
        ENFORCE
    }

    /**
     * 内部身份请求头认证配置项
     */
    @Data
    public static class InternalAuth {

        private static final String RPC_PREFIX = "/rpc-api/";
        /** 令牌签发、刷新、注销所在前缀，任何情况下都不允许豁免集群签名。 */
        private static final String TOKEN_RPC_PREFIX = "/rpc-api/system/oauth2";

        /** 由配置中心注入的内部共享密钥，不在代码中提供默认值。 */
        private String secret;

        /** 认证模式；首次发布默认观察，完成密钥配置和混跑验证后再切换 ENFORCE。 */
        @NotNull(message = ErrorCodeConstants.INTERNAL_AUTH_MODE_MESSAGE)
        private InternalAuthMode mode = InternalAuthMode.ENFORCE;

        /** 请求时间戳允许的最大时钟偏差，单位毫秒。 */
        @NotNull(message = ErrorCodeConstants.INTERNAL_AUTH_MAX_SKEW_MILLIS_MESSAGE)
        @Positive(message = ErrorCodeConstants.INTERNAL_AUTH_MAX_SKEW_MILLIS_MESSAGE_2)
        private Long maxSkewMillis = 300_000L;

        /**
         * 自带凭据、免集群成员签名的 RPC 路径前缀。
         *
         * <p>只给签不了集群签名、但接口自己校验调用方凭据的外部组件用（如 ZLM 媒体回调自带 hookKey）。
         * 每项必须是规范化后的精确前缀：位于 {@code /rpc-api/} 下且至少三级，不含通配符、编码、{@code ..}
         * 与重复斜杠，也不得覆盖令牌端点；命中规则为「等于该前缀或以『前缀/』开头」。默认空，即不豁免任何路径。
         */
        private List<String> selfAuthenticatedRpcPaths = Collections.emptyList();

        /**
         * 自带凭据路径必须收窄到具体接口组，配错时启动失败，而不是静默放宽整个 RPC 面。
         *
         * @return 全部配置项都满足收窄规则时返回 true
         */
        @AssertTrue(message = ErrorCodeConstants.INTERNAL_AUTH_IS_SELF_AUTHENTICATED_RPC_PATHS_VALID_MESSAGE)
        public boolean isSelfAuthenticatedRpcPathsValid() {
            if (selfAuthenticatedRpcPaths == null) {
                return true;
            }
            for (String path : selfAuthenticatedRpcPaths) {
                if (!isNarrowRpcPrefix(path)) {
                    return false;
                }
            }
            return true;
        }

        /**
         * 判断已规范化的 RPC 路径是否命中自带凭据前缀。
         *
         * @param normalizedPath {@link InternalHeaderSigner#normalizeRpcUri} 规范化后的路径
         * @return 命中时返回 true
         */
        public boolean isSelfAuthenticatedRpcPath(String normalizedPath) {
            if (normalizedPath == null || selfAuthenticatedRpcPaths == null) {
                return false;
            }
            for (String prefix : selfAuthenticatedRpcPaths) {
                if (isNarrowRpcPrefix(prefix)
                        && (normalizedPath.equals(prefix) || normalizedPath.startsWith(prefix + "/"))) {
                    return true;
                }
            }
            return false;
        }

        private static boolean isNarrowRpcPrefix(String path) {
            if (path == null || !path.startsWith(RPC_PREFIX) || path.endsWith("/")
                    || path.contains("*") || path.contains("?") || path.contains("%") || path.contains("\\")
                    || path.contains("//") || path.contains("/./") || path.contains("/../")) {
                return false;
            }
            String normalized;
            try {
                normalized = InternalHeaderSigner.normalizeRpcUri(path);
            } catch (IllegalArgumentException exception) {
                return false;
            }
            if (!normalized.equals(path)) {
                return false;
            }
            if (path.substring(RPC_PREFIX.length()).split("/").length < 3) {
                return false;
            }
            return !path.startsWith(TOKEN_RPC_PREFIX) && !TOKEN_RPC_PREFIX.startsWith(path + "/");
        }

        /**
         * ENFORCE 模式下必须配置至少 32 个 UTF-8 字节的共享密钥。
         *
         * @return 配置是否满足强制验签要求
         */
        @AssertTrue(message = ErrorCodeConstants.INTERNAL_AUTH_IS_ENFORCE_SECRET_VALID_MESSAGE)
        public boolean isEnforceSecretValid() {
            return mode != InternalAuthMode.ENFORCE || hasStrongSecret();
        }

        /**
         * 判断共享密钥是否达到最低强度。
         *
         * @return 非空且 UTF-8 编码后不少于 32 字节时返回 true
         */
        public boolean hasStrongSecret() {
            return InternalHeaderSigner.isStrongSecret(secret);
        }
    }
}

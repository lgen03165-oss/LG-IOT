package com.mlr.module.iot.core.security;

import cn.hutool.core.util.StrUtil;
import com.mlr.framework.common.enums.RpcConstants;
import com.mlr.module.iot.core.security.InternalHeaderConstants;
import com.mlr.module.iot.core.security.InternalHeaderSigner;
import com.mlr.module.iot.core.security.IotSecurityProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

/**
 * 验证所有 {@code /rpc-api/**} 请求是否来自持有共享密钥的集群成员。
 *
 * <p>请求头中的 serviceId 仅是已认证集群成员的审计声明，不能作为调用方授权依据。
 * <p>{@code mlr.security.internal-auth.self-authenticated-rpc-paths} 列出的前缀免签名放行，交由接口自带凭据鉴权；
 * 令牌变更端点不在可豁免之列。
 */
@Slf4j
@RequiredArgsConstructor
public class RpcServiceAuthenticationFilter extends OncePerRequestFilter {

    private static final String NORMALIZED_PATH_ATTRIBUTE =
            RpcServiceAuthenticationFilter.class.getName() + ".normalizedPath";
    private static final String PATH_PARSE_FAILED_ATTRIBUTE =
            RpcServiceAuthenticationFilter.class.getName() + ".pathParseFailed";

    private static final String RPC_PREFIX_TOKEN = RpcConstants.RPC_API_PREFIX.substring(1);
    private static final String OAUTH_TOKEN_PREFIX = "/rpc-api/system/oauth2/token";
    private static final Set<String> SENSITIVE_RPC_MUTATIONS = Set.of(
            OAUTH_TOKEN_PREFIX + "/create", OAUTH_TOKEN_PREFIX + "/refresh",
            OAUTH_TOKEN_PREFIX + "/remove", OAUTH_TOKEN_PREFIX + "/remove-by-user",
            "/rpc-api/infra/file/create-retention-evidence");

    private final IotSecurityProperties securityProperties;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        try {
            String normalizedPath = InternalHeaderSigner.normalizeRpcUri(
                    request.getRequestURI(), request.getContextPath());
            request.setAttribute(NORMALIZED_PATH_ATTRIBUTE, normalizedPath);
            return !isRpcPath(normalizedPath);
        } catch (IllegalArgumentException exception) {
            // 无法严格解析时只对可能指向 RPC 的路径 fail-closed；其余路径交给防火墙与 MVC 自行处理，
            // 避免把普通接口的编码问题统一变成 401。
            if (!mayTargetRpc(request.getRequestURI())) {
                return true;
            }
            request.setAttribute(PATH_PARSE_FAILED_ATTRIBUTE, Boolean.TRUE);
            return false;
        }
    }

    /**
     * 宽松判断原始 URI 是否可能指向 RPC：多轮容错解码（非法编码原样保留）、统一分隔符并忽略大小写后，
     * 只要出现 rpc-api 即视为可能，宁可误拒也不放过编码别名。
     */
    static boolean mayTargetRpc(String requestUri) {
        if (requestUri == null) {
            return false;
        }
        String text = requestUri;
        for (int round = 0; round < 3; round++) {
            text = lenientPercentDecode(text);
        }
        return text.replace('\\', '/').toLowerCase(Locale.ROOT).contains(RPC_PREFIX_TOKEN);
    }

    private static String lenientPercentDecode(String text) {
        StringBuilder decoded = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            char current = text.charAt(index);
            if (current == '%' && index + 2 < text.length()) {
                int high = Character.digit(text.charAt(index + 1), 16);
                int low = Character.digit(text.charAt(index + 2), 16);
                if (high >= 0 && low >= 0) {
                    decoded.append((char) ((high << 4) + low));
                    index += 2;
                    continue;
                }
            }
            decoded.append(current);
        }
        return decoded.toString();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        IotSecurityProperties.InternalAuth internalAuth = securityProperties.getInternalAuth();
        if (Boolean.TRUE.equals(request.getAttribute(PATH_PARSE_FAILED_ATTRIBUTE))) {
            reject(request, response, com.mlr.module.iot.core.constants.ErrorCodeConstants.RPC_SERVICE_AUTHENTICATION_FILTER_DO_FILTER_INTERNAL_MESSAGE);
            return;
        }
        String normalizedPath = (String) request.getAttribute(NORMALIZED_PATH_ATTRIBUTE);
        if (normalizedPath == null) {
            try {
                normalizedPath = InternalHeaderSigner.normalizeRpcUri(
                        request.getRequestURI(), request.getContextPath());
            } catch (IllegalArgumentException exception) {
                reject(request, response, com.mlr.module.iot.core.constants.ErrorCodeConstants.RPC_SERVICE_AUTHENTICATION_FILTER_DO_FILTER_INTERNAL_MESSAGE);
                return;
            }
        }
        boolean sensitiveMutation = SENSITIVE_RPC_MUTATIONS.contains(normalizedPath);
        boolean verified = verify(request, internalAuth, normalizedPath);
        if (verified) {
            request.setAttribute(InternalHeaderConstants.RPC_SERVICE_VERIFIED_ATTRIBUTE, Boolean.TRUE);
            chain.doFilter(request, response);
            return;
        }
        // 自带凭据的接口（如媒体回调的 hookKey）由接口自己鉴权；不打已验签标记，下游不能把它当集群成员。
        if (!sensitiveMutation && internalAuth.isSelfAuthenticatedRpcPath(normalizedPath)) {
            chain.doFilter(request, response);
            return;
        }

        boolean explicitlyOff = internalAuth.getMode() == IotSecurityProperties.InternalAuthMode.OFF;
        if (sensitiveMutation || (!explicitlyOff
                && internalAuth.getMode() == IotSecurityProperties.InternalAuthMode.ENFORCE)) {
            reject(request, response, com.mlr.module.iot.core.constants.ErrorCodeConstants.RPC_SERVICE_AUTHENTICATION_FILTER_DO_FILTER_INTERNAL_MESSAGE_2);
            return;
        }
        if (internalAuth.getMode() == IotSecurityProperties.InternalAuthMode.LOG_ONLY
                && internalAuth.hasStrongSecret()) {
            log.warn("[doFilterInternal][观察到未通过集群成员签名校验的 RPC 请求，URI({}) 来源 IP({})]",
                    request.getRequestURI(), request.getRemoteAddr());
        }
        chain.doFilter(request, response);
    }

    private boolean verify(HttpServletRequest request, IotSecurityProperties.InternalAuth internalAuth,
                           String normalizedPath) {
        if (!internalAuth.hasStrongSecret()) {
            return false;
        }
        String serviceId = request.getHeader(InternalHeaderConstants.RPC_SERVICE_ID_HEADER);
        String timestampText = request.getHeader(InternalHeaderConstants.RPC_SERVICE_TIMESTAMP_HEADER);
        String signature = request.getHeader(InternalHeaderConstants.RPC_SERVICE_SIGNATURE_HEADER);
        if (StrUtil.isBlank(serviceId) || StrUtil.isBlank(timestampText) || StrUtil.isBlank(signature)) {
            return false;
        }
        try {
            long timestamp = Long.parseLong(timestampText);
            String payload = InternalHeaderSigner.rpcPayload(serviceId, request.getMethod(), normalizedPath);
            return InternalHeaderSigner.verify(InternalHeaderSigner.RPC_SERVICE, payload, timestamp, signature,
                    internalAuth.getSecret().getBytes(StandardCharsets.UTF_8), System.currentTimeMillis(),
                    internalAuth.getMaxSkewMillis());
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private boolean isRpcPath(String normalizedPath) {
        return normalizedPath.equals(RpcConstants.RPC_API_PREFIX)
                || normalizedPath.startsWith(RpcConstants.RPC_API_PREFIX + "/");
    }

    private void reject(HttpServletRequest request, HttpServletResponse response, String message) throws IOException {
        log.warn("[doFilterInternal][拒绝未通过集群成员签名校验的 RPC 请求，URI({}) 来源 IP({})]",
                request.getRequestURI(), request.getRemoteAddr());
        response.sendError(HttpServletResponse.SC_UNAUTHORIZED, message);
    }
}

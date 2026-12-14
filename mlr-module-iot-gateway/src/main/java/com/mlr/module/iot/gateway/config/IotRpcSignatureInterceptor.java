package com.mlr.module.iot.gateway.config;

import com.mlr.framework.common.enums.RpcConstants;
import com.mlr.module.iot.core.security.InternalHeaderConstants;
import com.mlr.module.iot.core.security.InternalHeaderSigner;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 为网关发往 iot 的 {@code /rpc-api/**} 请求附加集群成员签名。
 *
 * <p>网关用 RestTemplate 直连 iot，不经 Feign，框架的 {@code RpcServiceRequestInterceptor} 管不到；
 * 签名口径与之一致（serviceId、方法、规范化路径），服务端切 ENFORCE 后才能继续调用设备认证与视频接口。
 * serviceId 只是审计声明，不作授权依据。
 */
@Slf4j
public class IotRpcSignatureInterceptor implements ClientHttpRequestInterceptor {

    private final AtomicBoolean missingSecretWarned = new AtomicBoolean();

    private final IotRpcInternalAuthProperties properties;
    private final String serviceId;

    public IotRpcSignatureInterceptor(IotRpcInternalAuthProperties properties, String serviceId) {
        this.properties = properties;
        this.serviceId = serviceId;
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        String path = request.getURI().getRawPath();
        if (path != null && path.startsWith(RpcConstants.RPC_API_PREFIX + "/")) {
            sign(request, path);
        }
        return execution.execute(request, body);
    }

    private void sign(HttpRequest request, String path) {
        String secret = properties.getSecret();
        if (!InternalHeaderSigner.isStrongSecret(secret)) {
            if (missingSecretWarned.compareAndSet(false, true)) {
                log.warn("[sign][内部共享密钥未配置或强度不足，网关 RPC 请求未附加集群成员签名]");
            }
            return;
        }
        long timestamp = System.currentTimeMillis();
        String payload = InternalHeaderSigner.rpcPayload(serviceId, request.getMethod().name(), path);
        String signature = InternalHeaderSigner.sign(InternalHeaderSigner.RPC_SERVICE, payload, timestamp,
                secret.getBytes(StandardCharsets.UTF_8));
        request.getHeaders().set(InternalHeaderConstants.RPC_SERVICE_ID_HEADER, serviceId);
        request.getHeaders().set(InternalHeaderConstants.RPC_SERVICE_TIMESTAMP_HEADER, String.valueOf(timestamp));
        request.getHeaders().set(InternalHeaderConstants.RPC_SERVICE_SIGNATURE_HEADER, signature);
    }

}

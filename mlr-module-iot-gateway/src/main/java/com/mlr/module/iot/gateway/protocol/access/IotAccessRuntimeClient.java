package com.mlr.module.iot.gateway.protocol.access;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.core.biz.IotAccessRuntimeApi;
import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeSnapshotDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeStatusDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeSyncDTO;
import com.mlr.module.iot.gateway.config.IotGatewayProperties;
import com.mlr.module.iot.gateway.config.IotRpcSignatureInterceptor;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.Objects;

/** 网关进程的签名 RPC 客户端，复用设备网关的服务地址、超时和内部鉴权。 */
@Service
public class IotAccessRuntimeClient implements IotAccessRuntimeApi {

    @Resource
    private IotGatewayProperties gatewayProperties;
    @Resource
    private IotRpcSignatureInterceptor rpcSignatureInterceptor;

    private RestTemplate client;

    @PostConstruct
    void init() {
        IotGatewayProperties.RpcProperties rpc = gatewayProperties.getRpc();
        client = new RestTemplateBuilder()
                .rootUri(rpc.getUrl())
                .connectTimeout(rpc.getConnectTimeout())
                .readTimeout(rpc.getReadTimeout())
                .additionalInterceptors(rpcSignatureInterceptor)
                .build();
    }

    @Override
    public CommonResult<IotAccessRuntimeSnapshotDTO> synchronize(IotAccessRuntimeSyncDTO request) {
        return Objects.requireNonNull(client.exchange("/rpc-api/iot/access-runtime/synchronize",
                HttpMethod.POST, new HttpEntity<>(request), new ParameterizedTypeReference<
                        CommonResult<IotAccessRuntimeSnapshotDTO>>() { }).getBody(),
                "发布配置 RPC 未返回结果");
    }

    @Override
    public CommonResult<Boolean> releaseLease(IotAccessRuntimeSyncDTO request) {
        return Objects.requireNonNull(client.exchange("/rpc-api/iot/access-runtime/release-lease", HttpMethod.POST,
                new HttpEntity<>(request), new ParameterizedTypeReference<CommonResult<Boolean>>() { }).getBody(),
                "释放租约 RPC 未返回结果");
    }

    @Override
    public CommonResult<Boolean> report(IotAccessRuntimeStatusDTO status) {
        return Objects.requireNonNull(client.exchange("/rpc-api/iot/access-runtime/report", HttpMethod.POST,
                new HttpEntity<>(status), new ParameterizedTypeReference<CommonResult<Boolean>>() { }).getBody(),
                "运行回执 RPC 未返回结果");
    }

    @Override
    public CommonResult<Boolean> renewLease(IotAccessRuntimeSyncDTO request) {
        return Objects.requireNonNull(client.exchange("/rpc-api/iot/access-runtime/renew-lease", HttpMethod.POST,
                new HttpEntity<>(request), new ParameterizedTypeReference<CommonResult<Boolean>>() { }).getBody(),
                "续租 RPC 未返回结果");
    }
}

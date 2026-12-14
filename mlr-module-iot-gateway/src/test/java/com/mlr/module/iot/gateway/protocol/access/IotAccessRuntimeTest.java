package com.mlr.module.iot.gateway.protocol.access;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.core.biz.IotAccessRuntimeApi;
import com.mlr.module.iot.core.biz.IotDeviceCommonApi;
import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeConfigDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeSnapshotDTO;
import com.mlr.module.iot.core.mq.producer.IotDeviceMessageProducer;
import com.mlr.module.iot.gateway.config.IotGatewayProperties;
import com.mlr.module.iot.gateway.protocol.w610.W610TcpProtocol;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.mockito.Mockito.*;

/** 模拟节点快照，验证旧入口仅在合法租约下恢复，不真正申请生产端口。 */
class IotAccessRuntimeTest {
    private final IotAccessRuntimeApi api = mock(IotAccessRuntimeApi.class);
    private final W610TcpProtocol legacy = mock(W610TcpProtocol.class);
    private final IotGatewayProperties.AccessRuntimeProperties properties =
            new IotGatewayProperties.AccessRuntimeProperties();
    private IotPublishedAccessRuntime runtime;

    @BeforeEach
    void setup() {
        properties.setNodeCode("local");
        when(legacy.isEnabledByConfiguration()).thenReturn(true);
        when(legacy.getPort()).thenReturn(30935);
        when(legacy.getConfiguredBindings()).thenReturn(List.of());
        when(api.releaseLease(any())).thenReturn(CommonResult.success(true));
        when(api.report(any())).thenReturn(CommonResult.success(true));
    }

    private void start() {
        runtime = new IotPublishedAccessRuntime(properties, api, mock(IotDeviceCommonApi.class),
                mock(IotDeviceMessageProducer.class));
        runtime.start(List.of(legacy));
    }

    @AfterEach
    void cleanup() {
        if (runtime != null) runtime.stop();
    }

    @Test
    void standaloneUsesYamlWithoutSync() {
        properties.setNodeCode("");
        start();
        verify(legacy).start();
        verifyNoInteractions(api);
    }

    @Test
    void noSnapshotCannotOpenLegacyPort() {
        when(api.synchronize(any())).thenThrow(new IllegalStateException("模拟快照不可用"));
        start();
        verify(legacy, never()).start();
    }

    @Test
    void allowedUnclaimedPortStartsAndReleasesLease() {
        var snapshot = new IotAccessRuntimeSnapshotDTO();
        snapshot.setPublished(List.of());
        snapshot.setAllowedLegacyPorts(Set.of(30935));
        when(api.synchronize(any())).thenReturn(CommonResult.success(snapshot));
        start();
        verify(legacy).start();
        runtime.stop();
        verify(api).releaseLease(argThat(req -> "local".equals(req.getNodeCode()) && req.getInstanceId() != null));
    }

    @Test
    void missingContainerMappingReportsFailureWithoutOpeningPort() {
        properties.setEnforceDeployedPorts(true);
        var target = new IotAccessRuntimeConfigDTO();
        target.setNodeCode("local");
        target.setGatewayId(1L);
        target.setReleaseId(2L);
        target.setEnabled(true);
        target.setTransport("tcp");
        target.setPort(30935);
        target.setHost("0.0.0.0");
        var snapshot = new IotAccessRuntimeSnapshotDTO();
        snapshot.setPublished(List.of(target));
        snapshot.setAllowedLegacyPorts(Set.of());
        when(api.synchronize(any())).thenReturn(CommonResult.success(snapshot));
        start();
        verify(api, timeout(3000)).report(argThat(status -> "FAILED".equals(status.getStatus())
                && status.getAppliedReleaseId() == null && status.getError().contains("端口")));
        verify(legacy, never()).start();
    }
}

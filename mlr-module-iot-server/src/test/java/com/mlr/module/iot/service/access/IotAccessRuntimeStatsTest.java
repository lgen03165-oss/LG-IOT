package com.mlr.module.iot.service.access;

import com.mlr.module.iot.dal.dataobject.access.IotAccessGatewayDO;
import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeConfigDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessDeviceStatsDTO;
import com.mlr.module.iot.dal.timeseries.postgresql.mapper.IotDeviceMessagePgMapper;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 核对采集统计的权限、分母和动态 SQL 参数，避免把网关上报数当成实际入库数。 */
class IotAccessRuntimeStatsTest {

    private IotAccessDeviceStatsDTO sample(long id) {
        IotAccessDeviceStatsDTO row = new IotAccessDeviceStatsDTO();
        row.setDeviceId(id);
        row.setRecentPollIds(List.of(UUID.randomUUID().toString(), UUID.randomUUID().toString()));
        row.setSampledPolls(100);
        row.setStoredPolls(100);
        return row;
    }

    @Test
    void messagePermissionIsRequiredAndInternalIdsNeverEscape() {
        IotAccessDeviceStatsDTO row = sample(15);
        ReflectionTestUtils.invokeMethod(new IotAccessServiceImpl(), "fillStoredPolls", 1L, List.of(row), false);
        assertNull(row.getRecentPollIds());
        assertNull(row.getSampledPolls());
        assertNull(row.getStoredPolls());
    }

    @Test
    @SuppressWarnings("unchecked")
    void databaseCountsReplaceReportedCountsAndMissingSampleIsUnknown() {
        IotAccessServiceImpl service = new IotAccessServiceImpl();
        ObjectProvider<IotDeviceMessagePgMapper> provider = mock(ObjectProvider.class);
        IotDeviceMessagePgMapper mapper = mock(IotDeviceMessagePgMapper.class);
        when(provider.getIfAvailable()).thenReturn(mapper);
        ReflectionTestUtils.setField(service, "messageMappers", provider);
        var first = sample(15);
        var second = sample(16);
        var noPoll = sample(17);
        noPoll.setRecentPollIds(null);
        var result = new IotAccessDeviceStatsDTO();
        result.setDeviceId(15L);
        result.setStoredPolls(1);
        when(mapper.countStoredPolls(eq(1L), eq(List.of(first, second)), eq("thing.property.post")))
                .thenReturn(List.of(result));
        ReflectionTestUtils.invokeMethod(service, "fillStoredPolls", 1L, List.of(first, second, noPoll), true);
        assertEquals(2, first.getSampledPolls());
        assertEquals(1, first.getStoredPolls());
        assertEquals(0, second.getStoredPolls());
        assertNull(noPoll.getStoredPolls());
        assertNull(first.getRecentPollIds());
        assertNull(second.getRecentPollIds());
    }

    @Test
    void dynamicSqlBindsEachDeviceAndItsOwnRequestIds() {
        Configuration configuration = new Configuration();
        configuration.addMapper(IotDeviceMessagePgMapper.class);
        var statement = configuration.getMappedStatement(IotDeviceMessagePgMapper.class.getName() + ".countStoredPolls");
        var sql = statement.getBoundSql(Map.of("tenantId", 1L, "samples", List.of(sample(15), sample(16)),
                "method", "thing.property.post"));
        assertTrue(sql.getSql().contains("UNION ALL"));
        assertTrue(sql.getSql().contains("COUNT(DISTINCT request_id)"));
        assertEquals(12, sql.getParameterMappings().size());
    }

    /** 用户预览后其他人修改端口或发布版本，原确认摘要均须失效。 */
    @Test
    void releaseConfirmationTracksDraftAndPublicationBaseline() {
        var gateway = new IotAccessGatewayDO();
        gateway.setId(7L);
        gateway.setEnabled(true);
        var draft = new IotAccessRuntimeConfigDTO();
        draft.setPort(30935);
        String before = IotAccessServiceImpl.fingerprint(gateway, draft);
        assertTrue(before.matches("[a-f0-9]{64}"));
        assertEquals(before, IotAccessServiceImpl.fingerprint(gateway, draft));
        draft.setPort(30936);
        assertNotEquals(before, IotAccessServiceImpl.fingerprint(gateway, draft));
        draft.setPort(30935);
        gateway.setActiveReleaseId(2L);
        assertNotEquals(before, IotAccessServiceImpl.fingerprint(gateway, draft));
        String stopped = IotAccessServiceImpl.fingerprint(gateway, null);
        gateway.setLastAppliedReleaseId(2L);
        assertNotEquals(stopped, IotAccessServiceImpl.fingerprint(gateway, null));
    }

    /** 共享 YAML 中非串口监听和串口监听可同时存在，设备清单必须保持租户及站号。 */
    @Test
    void deploymentBindsOnlyConfiguredStations() {
        var source = new org.springframework.boot.context.properties.source.MapConfigurationPropertySource();
        source.put("mlr.iot.gateway.protocols[0].protocol", "http");
        String prefix = "mlr.iot.gateway.protocols[1].";
        source.put(prefix + "protocol", "tcp");
        source.put(prefix + "port", "30935");
        source.put(prefix + "w610.bindings[0].tenant-id", "1");
        source.put(prefix + "w610.bindings[0].device-id", "15");
        source.put(prefix + "w610.bindings[0].slave", "1");
        var config = new org.springframework.boot.context.properties.bind.Binder(source)
                .bind("mlr.iot.gateway", IotDeploymentProperties.class).get();
        assertNull(config.getProtocols().getFirst().getW610());
        var listener = config.getProtocols().getLast();
        assertEquals(30935, listener.getPort());
        var station = listener.getW610().getBindings().getFirst();
        assertEquals(1L, station.getTenantId());
        assertEquals(15L, station.getDeviceId());
        assertEquals(1, station.getSlave());
    }
}

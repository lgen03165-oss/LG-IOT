package com.mlr.module.iot.service.video.runtime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import cn.hutool.crypto.digest.DigestUtil;
import com.mlr.framework.common.biz.system.permission.PermissionCommonApi;
import com.mlr.framework.common.exception.ServiceException;
import com.mlr.framework.datapermission.core.aop.DataPermissionAnnotationAdvisor;
import com.mlr.framework.datapermission.core.rule.DataPermissionRuleFactoryImpl;
import com.mlr.framework.datapermission.core.rule.dept.DeptDataPermissionRule;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.core.video.*;
import com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.dal.mysql.video.device.VideoDeviceMapper;

import org.junit.jupiter.api.*;
import org.springframework.aop.framework.ProxyFactory;

import java.util.List;

/** 内部入口鉴权和可信归属回归，数据库与Redis由测试替身承载。 */
class VideoGatewayRuntimeServiceTest {
    VideoGatewayRuntimeService service;
    VideoRuntimeService runtime;
    VideoRuntimeProperties props;
    VideoRuntimeServiceTest.Store store;
    VideoDeviceMapper devices;
    VideoChannelMapper channels;
    VideoOfflineEventService offlineEvents;

    static class TestTransactions
            extends org.springframework.transaction.support.AbstractPlatformTransactionManager {
        boolean failCommit;

        protected Object doGetTransaction() {
            return new Object();
        }

        protected void doBegin(
                Object tx, org.springframework.transaction.TransactionDefinition definition) {}

        protected void doCommit(
                org.springframework.transaction.support.DefaultTransactionStatus status) {
            if (failCommit) throw new IllegalStateException("测试提交失败");
        }

        protected void doRollback(
                org.springframework.transaction.support.DefaultTransactionStatus status) {}
    }

    TestTransactions transactions;
    com.mlr.module.iot.service.video.alarm.VideoAlarmService alarms;
    com.mlr.module.iot.service.video.position.VideoMobilePositionService positions;

    @BeforeEach
    void setup() {
        var builder =
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(),
                        "video-runtime-test");
        builder.setCurrentNamespace("video.runtime.test");
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                builder, com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO.class);
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                builder, VideoDeviceDO.class);
        props = new VideoRuntimeProperties();
        props.setEnabled(true);
        props.setGatewaySecret("01234567890123456789012345678901");
        runtime = mock(VideoRuntimeService.class);
        store = new VideoRuntimeServiceTest.Store();
        devices = mock(VideoDeviceMapper.class);
        channels = mock(VideoChannelMapper.class);
        offlineEvents = mock(VideoOfflineEventService.class);
        transactions = new TestTransactions();
        alarms = mock(com.mlr.module.iot.service.video.alarm.VideoAlarmService.class);
        positions =
                mock(com.mlr.module.iot.service.video.position.VideoMobilePositionService.class);
        service =
                new VideoGatewayRuntimeService(
                        props,
                        runtime,
                        store,
                        devices,
                        channels,
                        alarms,
                        positions,
                        mock(com.mlr.module.iot.service.video.broadcast.VideoBroadcastService.class),
                        mock(VideoEventPublisher.class),
                        offlineEvents,
                        transactions);
    }

    @AfterEach
    void cleanup() {
        TenantContextHolder.clear();
    }

    @Test
    void rejectsMissingOrWrongGatewayTokenBeforeLookup() {
        assertThrows(
                ServiceException.class,
                () -> service.authenticate(null, new VideoSipAuthenticate().setGatewayId("g")));
        assertThrows(
                ServiceException.class,
                () ->
                        service.authenticate(
                                "Bearer "
                                        + VideoGatewayTokenUtils.create(
                                                "other", props.getGatewaySecret()),
                                new VideoSipAuthenticate().setGatewayId("g")));
        verifyNoInteractions(devices);
    }

    @Test
    void digestReturnsTrustedTenantWithoutPasswordAndRestoresContext() {
        var device =
                new VideoDeviceDO()
                        .setId(2L)
                        .setGbDeviceId("34020000001110000001")
                        .setSipPassword("device-password")
                        .setCharset("GB2312");
        device.setTenantId(8L);
        when(devices.selectOne(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class)))
                .thenReturn(device);
        String uri = "sip:34020000002000000001@3402000000";
        String response =
                DigestUtil.md5Hex(
                        DigestUtil.md5Hex(device.getGbDeviceId() + ":3402000000:device-password")
                                + ":nonce:"
                                + DigestUtil.md5Hex("REGISTER:" + uri));
        var req =
                new VideoSipAuthenticate()
                        .setGatewayId("g")
                        .setGbDeviceId(device.getGbDeviceId())
                        .setUsername(device.getGbDeviceId())
                        .setRealm("3402000000")
                        .setMethod("REGISTER")
                        .setNonce("nonce")
                        .setUri(uri)
                        .setResponse(response);
        TenantContextHolder.setTenantId(99L);
        var result =
                service.authenticate(
                        "Bearer " + VideoGatewayTokenUtils.create("g", props.getGatewaySecret()),
                        req);
        assertEquals(8L, result.getTenantId());
        assertNotNull(result.getRegistrationId());
        assertEquals(99L, TenantContextHolder.getTenantId());
        assertFalse(
                com.mlr.framework.common.util.json.JsonUtils.toJsonString(result)
                        .contains("password"));
    }

    @Test
    void oldRegistrationCannotMarkNewConnectionOffline() {
        store.bind(new VideoRuntimeStore.Binding(2L, 8L, "g", System.currentTimeMillis() + 60000, "new", "UDP", "127.0.0.1", 5060));
        var event =
                new VideoGatewayEvent()
                        .setGatewayId("g")
                        .setTenantId(8L)
                        .setDeviceId(2L)
                        .setRegistrationId("old")
                        .setTimestamp(System.currentTimeMillis())
                        .setType(VideoGatewayEvent.Type.OFFLINE);
        assertThrows(
                ServiceException.class,
                () ->
                        service.event(
                                "Bearer "
                                        + VideoGatewayTokenUtils.create(
                                                "g", props.getGatewaySecret()),
                                event));
        assertEquals("new", store.binding(2L).registrationId());
        verifyNoInteractions(devices);
    }

    /** 通过与启动时相同的数据权限切面验证注册回调和调用方的权限边界。 */
    @Test
    void verifiedRegistrationUsesBoundTenantWithoutDepartmentFilter() {
        var departmentRule = new DeptDataPermissionRule(mock(PermissionCommonApi.class));
        var rules = new DataPermissionRuleFactoryImpl(List.of(departmentRule));
        var proxyFactory = new ProxyFactory(service);
        proxyFactory.addAdvisor(new DataPermissionAnnotationAdvisor());
        var gateway = (VideoGatewayRuntimeService) proxyFactory.getProxy();

        var device = new VideoDeviceDO().setId(2L).setGbDeviceId("34020000001110000001")
                .setOnline(true).setManufacturer("Hikvision").setModel("NVR")
                .setHeartbeatInterval(60).setHeartbeatCount(3);
        device.setTenantId(8L);
        store.bind(new VideoRuntimeStore.Binding(2L, 8L, "g", System.currentTimeMillis() + 60000,
                "registration", "UDP", "127.0.0.1", 5060));
        var event = new VideoGatewayEvent().setGatewayId("g").setTenantId(99L).setDeviceId(2L)
                .setGbDeviceId(device.getGbDeviceId()).setRegistrationId("registration")
                .setTimestamp(System.currentTimeMillis()).setType(VideoGatewayEvent.Type.REGISTERED)
                .setSipRegistrationExpiresAt(System.currentTimeMillis() + 3600000);
        String authorization = "Bearer " + VideoGatewayTokenUtils.create("g", props.getGatewaySecret());
        TenantContextHolder.setTenantId(99L);
        assertThrows(ServiceException.class, () -> gateway.event(authorization, event));
        verifyNoInteractions(devices);

        when(devices.selectForUpdate(2L)).thenAnswer(invocation -> {
            assertEquals(8L, TenantContextHolder.getTenantId());
            assertFalse(TenantContextHolder.isIgnore());
            assertTrue(rules.getDataPermissionRule("videoDeviceMapper.selectList").isEmpty());
            return device;
        });
        gateway.event(authorization, event.setTenantId(8L));

        verify(devices).update(isNull(), any());
        assertEquals(99L, TenantContextHolder.getTenantId());
        assertEquals(List.of(departmentRule), rules.getDataPermissionRule("videoDeviceMapper.selectList"));
    }

    @Test
    void archivesOnlyExpiredConfirmedHeartbeatAndKeepsBindingIfDatabaseCommitFails() {
        long expired = System.currentTimeMillis() - 1000;
        var active = new VideoDeviceDO().setId(2L).setOnline(true).setHeartbeatRegistrationId("confirmed")
                .setHeartbeatSipExpiresAt(expired + 60000);
        active.setTenantId(8L);
        when(devices.selectForUpdate(2L)).thenReturn(active);
        store.bind(new VideoRuntimeStore.Binding(2L, 8L, "g", expired, "unconfirmed", "UDP", "127.0.0.1", 5060));
        service.expireRegistrations();
        verifyNoInteractions(offlineEvents);

        store.bind(new VideoRuntimeStore.Binding(2L, 8L, "g", expired, "confirmed", "UDP", "127.0.0.1", 5060));
        transactions.failCommit = true;
        // 租户上下文保留提交失败的原始原因，事务失败时需保留绑定以便下一轮重试。
        RuntimeException failure = assertThrows(RuntimeException.class, service::expireRegistrations);
        IllegalStateException commitFailure = assertInstanceOf(IllegalStateException.class, failure.getCause());
        assertEquals("测试提交失败", commitFailure.getMessage());
        assertNotNull(store.binding(2L));
        transactions.failCommit = false;
        service.expireRegistrations();
        verify(offlineEvents, times(2)).archive(active, "confirmed", java.time.Instant.ofEpochMilli(expired));
        assertNull(store.binding(2L));

        service.expireRegistrations();
        verifyNoMoreInteractions(offlineEvents);
    }

    private VideoGatewayEvent catalog(
            java.util.List<java.util.Map<String, String>> items, int total) {
        var device = new VideoDeviceDO().setId(2L).setGbDeviceId("34020000001110000001");
        device.setTenantId(8L);
        when(devices.selectForUpdate(2L)).thenReturn(device);
        store.bind(new VideoRuntimeStore.Binding(2L, 8L, "g", System.currentTimeMillis() + 60000, "registration", "UDP", "127.0.0.1", 5060));
        return new VideoGatewayEvent()
                .setGatewayId("g")
                .setTenantId(8L)
                .setDeviceId(2L)
                .setGbDeviceId(device.getGbDeviceId())
                .setRegistrationId("registration")
                .setTimestamp(System.currentTimeMillis())
                .setType(VideoGatewayEvent.Type.CATALOG)
                .setRequestId("catalog")
                .setTotal(total)
                .setItems(items);
    }

    /** 准入：未登记设备配了平台公共密码时自动建档，租户取国标编码第 14~17 位。 */
    @Test
    void unknownDeviceIsAutoRegisteredWithTenantFromGbCode() {
        props.setPublicSipPassword("public-password");
        when(devices.selectOne(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class)))
                .thenReturn(null);
        String gbDeviceId = "34020000001100070001";
        String uri = "sip:34020000002000000001@3402000000";
        String response =
                DigestUtil.md5Hex(
                        DigestUtil.md5Hex(gbDeviceId + ":3402000000:public-password")
                                + ":nonce:"
                                + DigestUtil.md5Hex("REGISTER:" + uri));
        var req =
                new VideoSipAuthenticate()
                        .setGatewayId("g")
                        .setGbDeviceId(gbDeviceId)
                        .setUsername(gbDeviceId)
                        .setRealm("3402000000")
                        .setMethod("REGISTER")
                        .setNonce("nonce")
                        .setUri(uri)
                        .setResponse(response)
                        .setTransport("UDP")
                        .setRemoteHost("127.0.0.1")
                        .setRemotePort(5060)
                        .setExpires(3600);
        var created = service.authenticate(
                "Bearer " + VideoGatewayTokenUtils.create("g", props.getGatewaySecret()), req);
        var captor = org.mockito.ArgumentCaptor.forClass(VideoDeviceDO.class);
        verify(devices).insert(captor.capture());
        assertEquals(70L, captor.getValue().getTenantId(), "国标编码第 14~17 位为 0070，租户取 70");
        assertEquals("AUTO", captor.getValue().getRegisteredSource());
        assertEquals(70L, created.getTenantId());
    }

    /** 未配置公共密码时，未登记设备一律拒绝，不允许凭设备自报身份入网。 */
    @Test
    void unknownDeviceIsRejectedWithoutPublicPassword() {
        props.setPublicSipPassword(null);
        when(devices.selectOne(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class)))
                .thenReturn(null);
        var req =
                new VideoSipAuthenticate()
                        .setGatewayId("g")
                        .setGbDeviceId("34020000001100070002")
                        .setUsername("34020000001100070002")
                        .setRealm("3402000000")
                        .setMethod("REGISTER")
                        .setNonce("nonce")
                        .setUri("sip:34020000002000000001@3402000000")
                        .setResponse("0123456789abcdef0123456789abcdef");
        assertThrows(
                ServiceException.class,
                () ->
                        service.authenticate(
                                "Bearer "
                                        + VideoGatewayTokenUtils.create(
                                                "g", props.getGatewaySecret()),
                                req));
        verify(devices, never()).insert(any(VideoDeviceDO.class));
    }

    /** 设备离线时通道一并置为离线，页面不会显示可播实则不可播。 */
    @Test
    void offlineCascadesToChannels() {
        var device = new VideoDeviceDO().setId(2L).setGbDeviceId("34020000001110000001");
        device.setTenantId(8L);
        when(devices.selectForUpdate(2L)).thenReturn(device);
        store.bind(
                new VideoRuntimeStore.Binding(
                        2L, 8L, "g", System.currentTimeMillis() + 60000, "registration", "UDP",
                        "127.0.0.1", 5060));
        service.event(
                "Bearer " + VideoGatewayTokenUtils.create("g", props.getGatewaySecret()),
                new VideoGatewayEvent()
                        .setGatewayId("g")
                        .setTenantId(8L)
                        .setDeviceId(2L)
                        .setGbDeviceId(device.getGbDeviceId())
                        .setRegistrationId("registration")
                        .setTimestamp(System.currentTimeMillis())
                        .setType(VideoGatewayEvent.Type.OFFLINE));
        verify(channels).update(isNull(), any());
        assertNull(store.binding(2L));
    }

    /** 目录里的行政区划、业务分组节点要按类型入库，嵌套的云台类型不能丢。 */
    @Test
    void catalogStoresNodeTypeAndNestedPtzType() {
        pendingCatalog();
        when(channels.selectOne(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class)))
                .thenReturn(null);
        service.event(
                "Bearer " + VideoGatewayTokenUtils.create("g", props.getGatewaySecret()),
                catalog(
                        java.util.List.of(
                                java.util.Map.of("DeviceID", "3402000000", "Name", "行政区划"),
                                java.util.Map.of(
                                        "DeviceID", "34020000002150000001", "Name", "业务分组"),
                                java.util.Map.of(
                                        "DeviceID",
                                        "34020000001320000001",
                                        "Name",
                                        "摄像头",
                                        "Status",
                                        "ON",
                                        "PTZType",
                                        "1")),
                        3));
        var captor =
                org.mockito.ArgumentCaptor.forClass(
                        com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO.class);
        verify(channels, times(3)).insert(captor.capture());
        var values = captor.getAllValues();
        assertEquals("CIVIL_CODE", values.get(0).getChannelType());
        assertEquals("BUSINESS_GROUP", values.get(1).getChannelType());
        assertEquals("CHANNEL", values.get(2).getChannelType());
        assertEquals(1, values.get(2).getPtzType());
        assertTrue(values.get(2).getOnline());
    }

    /** 只将当前注册设备名下通道的告警交给策略服务。 */
    @Test
    void alarmRequiresBoundChannelBeforeCheckingPolicy() {
        var event = catalog(java.util.List.of(), 0).setType(VideoGatewayEvent.Type.ALARM)
                .setChannelGbId("34020000001320000001").setPayload(java.util.Map.of("AlarmMethod", "5"));
        String token = "Bearer " + VideoGatewayTokenUtils.create("g", props.getGatewaySecret());
        service.event(token, event);
        verifyNoInteractions(alarms);
        var channel = new com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO()
                .setId(3L).setDeviceId(2L).setSourceChannelId(event.getChannelGbId());
        channel.setTenantId(8L);
        when(channels.selectOne(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(channel);
        service.event(token, event);
        verify(alarms).recordDeviceAlarm(2L, 3L, event.getChannelGbId(), event.getPayload());
    }

    private void pendingCatalog() {
        store.save(
                new VideoOperation()
                        .setId("catalog")
                        .setTenantId(8L)
                        .setDeviceId(2L)
                        .setGatewayId("g")
                        .setKind(VideoOperation.Kind.CATALOG)
                        .setState(VideoOperation.State.PENDING));
    }

    private VideoGatewayEvent pendingPosition() {
        var event = catalog(java.util.List.of(), 0).setType(VideoGatewayEvent.Type.MOBILE_POSITION)
                .setRequestId("position").setChannelGbId("34020000001320000001")
                .setPayload(java.util.Map.of("DeviceID", "34020000001320000001",
                        "Longitude", "116.30", "Latitude", "39.98"));
        store.save(new VideoOperation().setId("position").setTenantId(8L).setDeviceId(2L)
                .setGatewayId("g").setRegistrationId("registration").setChannelId(3L)
                .setGbChannelId("34020000001320000001").setKind(VideoOperation.Kind.POSITION_QUERY)
                .setState(VideoOperation.State.PENDING).setDeadline(System.currentTimeMillis() + 60000));
        when(channels.selectOne(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class)))
                .thenReturn(new com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO()
                        .setId(3L).setDeviceId(2L).setSourceChannelId("34020000001320000001"));
        when(positions.recordDevicePosition(eq(2L), eq(3L), anyString(), anyMap())).thenReturn(1L);
        when(positions.recordQueryPosition(eq(2L), eq(3L), anyString(), anyMap())).thenReturn(1L);
        return event;
    }

    @Test
    void correlatedPositionResponseCompletesQueryAfterCommit() {
        var event = pendingPosition();
        service.event("Bearer " + VideoGatewayTokenUtils.create("g", props.getGatewaySecret()), event);
        assertEquals(VideoOperation.State.SUCCEEDED, store.get("position").getState());
        assertEquals("116.30", store.get("position").getPayload().get("Longitude"));
    }

    @Test
    void positionNotifyNeverCompletesAnOutstandingQuery() {
        var event = pendingPosition().setRequestId(null);
        service.event("Bearer " + VideoGatewayTokenUtils.create("g", props.getGatewaySecret()), event);
        assertEquals(VideoOperation.State.PENDING, store.get("position").getState());
        verify(positions).recordDevicePosition(eq(2L), eq(3L), anyString(), anyMap());
    }

    @Test
    void positionCommitFailureCannotPublishQuerySuccess() {
        var event = pendingPosition(); transactions.failCommit = true;
        assertThrows(RuntimeException.class, () -> service.event(
                "Bearer " + VideoGatewayTokenUtils.create("g", props.getGatewaySecret()), event));
        assertEquals(VideoOperation.State.PENDING, store.get("position").getState());
    }

    @Test
    void invalidPositionResponseFailsInsteadOfInventingQuerySuccess() {
        var event = pendingPosition();
        when(positions.recordQueryPosition(eq(2L), eq(3L), anyString(), anyMap())).thenReturn(null);
        service.event("Bearer " + VideoGatewayTokenUtils.create("g", props.getGatewaySecret()), event);
        assertEquals(VideoOperation.State.FAILED, store.get("position").getState());
    }

    @Test
    void positionResponseCannotCompleteAnotherKindOfTask() {
        var event = pendingPosition(); store.get("position").setKind(VideoOperation.Kind.DEVICE_INFO);
        assertThrows(ServiceException.class, () -> service.event(
                "Bearer " + VideoGatewayTokenUtils.create("g", props.getGatewaySecret()), event));
        verify(positions, never()).recordQueryPosition(anyLong(), anyLong(), anyString(), anyMap());
        assertEquals(VideoOperation.State.PENDING, store.get("position").getState());
    }

    @Test
    void catalogCommitFailureNeverPublishesSuccessOrProgress() {
        pendingCatalog();
        transactions.failCommit = true;
        var event =
                catalog(
                        java.util.List.of(
                                java.util.Map.of(
                                        "DeviceID", "34020000001320000001", "Name", "摄像头")),
                        1);
        assertThrows(
                RuntimeException.class,
                () ->
                        service.event(
                                "Bearer "
                                        + VideoGatewayTokenUtils.create(
                                                "g", props.getGatewaySecret()),
                                event));
        assertEquals(VideoOperation.State.PENDING, store.get("catalog").getState());
        assertTrue(store.get("catalog").getRecords().isEmpty());
    }

    @Test
    void catalogDeduplicatesStableIdsAcrossPacketsAndOnlyCompletesAtTotal() {
        pendingCatalog();
        var existing =
                new com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO()
                        .setId(4L)
                        .setDeviceId(2L);
        existing.setTenantId(8L);
        when(channels.selectOne(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class)))
                .thenReturn(null, existing, null);
        String token = "Bearer " + VideoGatewayTokenUtils.create("g", props.getGatewaySecret());
        service.event(
                token,
                catalog(
                        java.util.List.of(
                                java.util.Map.of(
                                        "DeviceID", "34020000001320000001", "Name", "摄像头")),
                        2));
        service.event(
                token,
                catalog(
                        java.util.List.of(
                                java.util.Map.of(
                                        "DeviceID", "34020000001320000001", "Name", "新名称")),
                        2));
        assertEquals(1, store.get("catalog").getRecords().size());
        assertEquals(VideoOperation.State.PENDING, store.get("catalog").getState());
        service.event(
                token,
                catalog(
                        java.util.List.of(
                                java.util.Map.of(
                                        "DeviceID", "34020000001320000002", "Name", "第二通道")),
                        2));
        assertEquals(2, store.get("catalog").getRecords().size());
        assertEquals(VideoOperation.State.SUCCEEDED, store.get("catalog").getState());
        verify(channels, times(2))
                .insert(
                        any(
                                com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO
                                        .class));
    }

    @Test
    void foreignDeviceChannelCannotBeOverwrittenByCatalog() {
        pendingCatalog();
        var foreign =
                new com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO()
                        .setId(4L)
                        .setDeviceId(99L);
        foreign.setTenantId(8L);
        when(channels.selectOne(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class)))
                .thenReturn(foreign);
        var event =
                catalog(java.util.List.of(java.util.Map.of("DeviceID", "34020000001320000001")), 1);
        assertThrows(
                ServiceException.class,
                () ->
                        service.event(
                                "Bearer "
                                        + VideoGatewayTokenUtils.create(
                                                "g", props.getGatewaySecret()),
                                event));
        verify(channels, never())
                .update(any(), any(com.baomidou.mybatisplus.core.conditions.Wrapper.class));
        assertTrue(store.get("catalog").getRecords().isEmpty());
    }

    @Test
    void catalogMapsTypedFieldsAndPreservesNonCredentialSourceMetadata() {
        pendingCatalog();
        var fields = new java.util.LinkedHashMap<String, String>();
        fields.put("DeviceID", "34020000001320000001");
        fields.put("Name", "摄像头");
        fields.put("Manufacturer", "厂商");
        fields.put("CivilCode", "340200");
        fields.put("Longitude", "117.12");
        fields.put("PTZType", "1");
        fields.put("SafetyWay", "0");
        fields.put("Secrecy", "0");
        fields.put("Password", "不得留存");
        service.event(
                "Bearer " + VideoGatewayTokenUtils.create("g", props.getGatewaySecret()),
                catalog(java.util.List.of(fields), 1));
        var saved =
                org.mockito.ArgumentCaptor.forClass(
                        com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO.class);
        verify(channels).insert(saved.capture());
        assertEquals("厂商", saved.getValue().getManufacturer());
        assertEquals("340200", saved.getValue().getCivilCode());
        assertEquals(new java.math.BigDecimal("117.12"), saved.getValue().getLongitude());
        assertEquals(1, saved.getValue().getPtzType());
        assertEquals("0", saved.getValue().getSourceMetadata().get("SafetyWay"));
        assertFalse(saved.getValue().getSourceMetadata().containsKey("Password"));
    }
}

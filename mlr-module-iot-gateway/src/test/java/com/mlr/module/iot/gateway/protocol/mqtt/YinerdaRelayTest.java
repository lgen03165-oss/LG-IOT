package com.mlr.module.iot.gateway.protocol.mqtt;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.core.biz.IotDeviceCommonApi;
import com.mlr.module.iot.core.biz.dto.IotDeviceRespDTO;
import com.mlr.module.iot.core.mq.message.IotDeviceMessage;
import com.mlr.module.iot.core.mq.producer.IotDeviceMessageProducer;
import com.mlr.module.iot.gateway.protocol.mqtt.manager.IotMqttConnectionManager;
import com.mlr.protocol.yinerda.YinerdaDriver;
import io.vertx.mqtt.MqttEndpoint;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 仅使用模拟端点和合成报文，验证继电器准入、读写隔离和回执关联。 */
class YinerdaRelayTest {
    private static final String ID = "000000000000001";
    private static final String TOPIC = "dev2app/test_" + ID;
    private final IotMqttConfig.YinerdaConfig config = new IotMqttConfig.YinerdaConfig();
    private final IotDeviceCommonApi devices = mock(IotDeviceCommonApi.class);
    private final IotDeviceMessageProducer producer = mock(IotDeviceMessageProducer.class);
    private final IotMqttConnectionManager connections = new IotMqttConnectionManager();
    private final MqttEndpoint endpoint = mock(MqttEndpoint.class);
    private final YinerdaDriver driver = new YinerdaDriver();
    private final IotYinerdaMqttAdapter adapter =
            new IotYinerdaMqttAdapter(config, devices, producer, connections, "test", driver);
    private final IotDeviceRespDTO device = new IotDeviceRespDTO().setId(55L).setTenantId(1L)
            .setProductKey("SW1004M-10-V2").setDeviceName(ID).setProtocolType("mqtt").setAuthoritative(true);

    @BeforeEach
    void setup() {
        config.setEnabled(true);
        config.setAnonymousEnabled(true);
        config.setTenantId(1L);
        config.setDeviceNames(Set.of(ID));
        config.setTopicPrefix("test");
        config.setProductKey(device.getProductKey());
        when(devices.getDevice(any())).thenReturn(CommonResult.success(device));
        when(endpoint.clientIdentifier()).thenReturn(ID);
    }

    @Test
    void requireAuthoritativeIdentity() {
        config.setAnonymousEnabled(false);
        assertFalse(adapter.authenticate(endpoint));
        config.setAnonymousEnabled(true);
        config.setDeviceNames(Set.of());
        assertFalse(adapter.authenticate(endpoint));
        verifyNoInteractions(devices);
        config.setDeviceNames(Set.of(ID));
        device.setTenantId(2L);
        assertFalse(adapter.authenticate(endpoint));
        device.setTenantId(1L).setAuthoritative(false);
        assertFalse(adapter.authenticate(endpoint));
        assertNull(connections.getConnectionInfo(endpoint));
    }

    @Test
    void parseAllPropertiesAndRejectOtherTopics() {
        assertTrue(adapter.authenticate(endpoint));
        var info = connections.getConnectionInfo(endpoint);
        assertFalse(adapter.canSubscribe(info, "app2dev/#"));
        assertTrue(adapter.canSubscribe(info, "app2dev/test_" + ID));
        String sample = """
                {"cmd":"dup","did":7,"param":{"sw1":"1","sw2":0,"sw3":1,"sw4":1,
                "in1":1,"in2":0,"in3":1,"in4":0,"rssi":65,"unknown":8}}
                """;
        assertThrows(RuntimeException.class, () -> adapter.receive(endpoint, TOPIC + "0", sample));
        adapter.receive(endpoint, TOPIC, sample);
        var captured = ArgumentCaptor.forClass(IotDeviceMessage.class);
        verify(producer).sendDeviceMessage(captured.capture());
        var result = captured.getValue();
        assertEquals(55L, result.getDeviceId());
        assertEquals(1L, result.getTenantId());
        assertEquals("thing.property.post", result.getMethod());
        assertEquals(Map.of("sw1", 1, "sw2", 0, "sw3", 1, "sw4", 1,
                "in1", 1, "in2", 0, "in3", 1, "in4", 0, "rssi", 65), result.getParams());
        device.setTenantId(2L);
        assertThrows(RuntimeException.class, () -> adapter.receive(endpoint, TOPIC, sample));
        verifyNoMoreInteractions(producer);
    }

    @Test
    void identityAndRangeChecks() {
        assertEquals("thing.state.update", driver.receive(ID, Map.of("imei", ID, "cmd", "dreg", "did", "1")).getMethod());
        assertThrows(IllegalArgumentException.class,
                () -> driver.receive(ID, Map.of("imei", "0", "cmd", "dreg", "did", "1")));
        for (var invalid : List.of(Map.of("rssi", 101), Map.of("sw1", 2), Map.of("in2", -1), Map.of("in5", 0))) {
            assertThrows(IllegalArgumentException.class, () -> driver.receive(ID,
                    Map.of("cmd", "dup", "did", 9, "param", invalid)));
        }
        assertThrows(IllegalArgumentException.class, () -> driver.command("9", "thing.property.set", Map.of("in1", 1)));
        assertEquals("sset", driver.command("9", "thing.property.set", Map.of("sw1", "0")).get("cmd"));
    }

    @Test
    void writesDisabledAndReadsCorrelatedOnce() {
        assertTrue(adapter.authenticate(endpoint));
        var info = connections.getConnectionInfo(endpoint);
        var request = IotDeviceMessage.requestOf("7", "thing.property.get", List.of("sw1")).setDeviceId(55L).setTenantId(1L);
        assertThrows(RuntimeException.class, () -> adapter.send(info, request));
        info.setCommandSubscribed(true);
        assertThrows(RuntimeException.class, () -> adapter.send(info,
                IotDeviceMessage.requestOf("8", "thing.property.set", Map.of("sw1", 1)).setDeviceId(55L).setTenantId(1L)));
        assertTrue(info.getPendingCommands().isEmpty());
        adapter.send(info, request);
        assertThrows(RuntimeException.class, () -> adapter.send(info, request));
        adapter.receive(endpoint, TOPIC, """
                {"cmd":"ssetbck","did":7,"rst":0}
                """);
        verifyNoInteractions(producer);
        String ack = """
                {"cmd":"sgetbck","did":7,"rst":0,"param":{"sw1":0}}
                """;
        adapter.receive(endpoint, TOPIC, ack);
        adapter.receive(endpoint, TOPIC, ack);
        verify(producer, times(1)).sendDeviceMessage(any());
        assertTrue(info.getPendingCommands().isEmpty());
    }

    @Test
    void reconnectCannotConsumeOldCommand() {
        assertTrue(adapter.authenticate(endpoint));
        var old = connections.getConnectionInfo(endpoint);
        old.setCommandSubscribed(true);
        adapter.send(old, IotDeviceMessage.requestOf("7", "thing.property.get", List.of("sw1"))
                .setDeviceId(55L).setTenantId(1L));
        MqttEndpoint replacement = mock(MqttEndpoint.class);
        when(replacement.clientIdentifier()).thenReturn(ID);
        assertTrue(adapter.authenticate(replacement));
        connections.unregisterConnection(endpoint);
        assertThrows(RuntimeException.class, () -> adapter.requireCurrent(old));
        adapter.receive(replacement, TOPIC, """
                {"cmd":"sgetbck","did":7,"rst":0,"param":{"sw1":0}}
                """);
        verifyNoInteractions(producer);
    }
}

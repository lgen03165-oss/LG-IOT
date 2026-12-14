package com.mlr.module.iot.gateway.protocol.w610;

import com.mlr.module.iot.core.biz.dto.IotDeviceRespDTO;
import com.mlr.module.iot.core.mq.message.IotDeviceMessage;
import com.mlr.module.iot.core.mq.producer.IotDeviceMessageProducer;
import com.mlr.module.iot.gateway.config.IotGatewayProperties.ProtocolProperties;
import com.mlr.module.iot.core.biz.IotDeviceCommonApi;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.gateway.protocol.modbus.common.utils.IotModbusCommonUtils;
import com.mlr.module.iot.core.topic.state.IotDeviceStateUpdateReqDTO;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class W610TcpProtocolTest {
    @Test
    void disabledAndUnverifiedConfigurationCannotListen() {
        ProtocolProperties properties = configuration(18000);
        properties.getW610().setEnabled(false);
        W610TcpProtocol protocol = new W610TcpProtocol(properties, mock(IotDeviceCommonApi.class), mock(IotDeviceMessageProducer.class));
        protocol.start();
        assertFalse(protocol.isRunning());
        properties.getW610().setEnabled(true);
        properties.getW610().setTrustedIngressVerified(false);
        assertThrows(IllegalArgumentException.class, protocol::start);
    }

    @Test
    void actualLoopbackConnectionPollsAndPreservesIdentityAndRawFrame() throws Exception {
        int port;
        try (ServerSocket free = new ServerSocket(0)) { port = free.getLocalPort(); }
        ProtocolProperties properties = configuration(port);
        IotDeviceCommonApi devices = mock(IotDeviceCommonApi.class);
        IotDeviceRespDTO device = new IotDeviceRespDTO();
        device.setId(71L); device.setTenantId(27L); device.setProductKey("测试产品");
        device.setDeviceName("测试采集端"); device.setProtocolType("tcp");
        device.setAuthoritative(true);
        when(devices.getDevice(any())).thenAnswer(invocation -> {
            com.mlr.module.iot.core.biz.dto.IotDeviceGetReqDTO request = invocation.getArgument(0);
            assertTrue(request.getFresh()); assertEquals(27L, request.getTenantId());
            return CommonResult.success(device);
        });
        IotDeviceMessageProducer producer = mock(IotDeviceMessageProducer.class);
        W610TcpProtocol protocol = new W610TcpProtocol(properties, devices, producer);
        protocol.start();
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(3000);
            assertEquals("010400000014f005", HexFormat.of().formatHex(socket.getInputStream().readNBytes(8)));
            byte[] frame = W610SessionTest.response(1);
            socket.getOutputStream().write(frame, 0, 2);
            socket.getOutputStream().flush();
            socket.getOutputStream().write(frame, 2, frame.length - 2);
            ArgumentCaptor<IotDeviceMessage> captured = ArgumentCaptor.forClass(IotDeviceMessage.class);
            verify(producer, timeout(2000).atLeastOnce()).sendDeviceMessage(captured.capture());
            IotDeviceMessage reported = captured.getAllValues().stream().filter(m -> !"thing.state.update".equals(m.getMethod())).findFirst().orElseThrow();
            assertEquals(27L, reported.getTenantId());
            assertEquals(71L, reported.getDeviceId());
            assertTrue(reported.getData().toString().contains(HexFormat.of().formatHex(frame)));
            // 权威映射变更后关闭原会话，禁止继续使用旧租户。
            device.setTenantId(28L);
            socket.getOutputStream().write(frame);
            assertEquals(-1, socket.getInputStream().read());
            verify(producer, times(1)).sendDeviceMessage(argThat(message -> !"thing.state.update".equals(message.getMethod())));
        } finally { protocol.stop(); }
    }

    @Test
    void oldServerResponseWithoutAuthoritativeMarkerCannotStart() throws Exception {
        Fixture fixture = fixture();
        fixture.device.setAuthoritative(null);
        assertThrows(IllegalArgumentException.class, fixture.protocol::start);
        assertFalse(fixture.protocol.isRunning());
    }

    @Test
    void exceptionResponseIsPublishedAsDiagnosticBeforeDisconnect() throws Exception {
        Fixture fixture = fixture();
        fixture.protocol.start();
        try (Socket socket = connected(fixture.port)) {
            assertEquals(8, socket.getInputStream().readNBytes(8).length);
            byte[] frame = {1, (byte) 132, 2, 0, 0};
            int crc = IotModbusCommonUtils.calculateCrc16(frame, 3);
            frame[3] = (byte) crc; frame[4] = (byte) (crc >>> 8);
            socket.getOutputStream().write(frame);
            ArgumentCaptor<IotDeviceMessage> captured = ArgumentCaptor.forClass(IotDeviceMessage.class);
            verify(fixture.producer, timeout(2000).atLeastOnce()).sendDeviceMessage(captured.capture());
            IotDeviceMessage reported = captured.getAllValues().stream().filter(m -> !"thing.state.update".equals(m.getMethod())).findFirst().orElseThrow();
            assertEquals("thing.event.post", reported.getMethod());
            assertTrue(reported.getData().toString().contains(HexFormat.of().formatHex(frame)));
            assertTrue(reported.getData().toString().contains("exceptionCode=2"));
            assertNotNull(reported.getRequestId());
            assertEquals(-1, socket.getInputStream().read());
        } finally { fixture.protocol.stop(); }
    }

    @Test
    void timeoutDisconnectsAndRestartUsesNewSession() throws Exception {
        Fixture fixture = fixture();
        fixture.protocol.start();
        try (Socket socket = connected(fixture.port)) {
            assertEquals(8, socket.getInputStream().readNBytes(8).length);
            assertEquals(-1, socket.getInputStream().read());
            verifyNoInteractions(fixture.producer);
        } finally { fixture.protocol.stop(); }
        fixture.protocol.start();
        try (Socket socket = connected(fixture.port)) {
            assertEquals(8, socket.getInputStream().readNBytes(8).length);
            socket.getOutputStream().write(W610SessionTest.response(1));
            verify(fixture.producer, timeout(2000)).sendDeviceMessage(argThat(message -> !"thing.state.update".equals(message.getMethod())));
        } finally { fixture.protocol.stop(); }
    }

    @Test
    void blockingPublisherDoesNotBlockDuplicateConnectionRejection() throws Exception {
        Fixture fixture = fixture();
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        doAnswer(invocation -> {
            entered.countDown();
            assertTrue(release.await(5, TimeUnit.SECONDS));
            return null;
        }).when(fixture.producer).sendDeviceMessage(argThat(message -> !"thing.state.update".equals(message.getMethod())));
        fixture.protocol.start();
        try (Socket first = connected(fixture.port)) {
            assertEquals(8, first.getInputStream().readNBytes(8).length);
            first.getOutputStream().write(W610SessionTest.response(1));
            assertTrue(entered.await(2, TimeUnit.SECONDS));
            try (Socket duplicate = connected(fixture.port)) {
                duplicate.setSoTimeout(1000);
                assertEquals(-1, duplicate.getInputStream().read());
            }
        } finally { release.countDown(); fixture.protocol.stop(); }
    }

    private Socket connected(int port) throws Exception {
        Socket socket = new Socket("127.0.0.1", port);
        socket.setSoTimeout(3000);
        return socket;
    }

    @Test
    void stopDrainsStartedPublicationBeforeRestarting() throws Exception {
        Fixture fixture = fixture();
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicInteger publications = new AtomicInteger();
        doAnswer(invocation -> {
            if (publications.incrementAndGet() == 1) {
                entered.countDown(); assertTrue(release.await(5, TimeUnit.SECONDS));
            }
            return null;
        }).when(fixture.producer).sendDeviceMessage(argThat(message -> !"thing.state.update".equals(message.getMethod())));
        java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        fixture.protocol.start();
        try (Socket first = connected(fixture.port)) {
            first.getInputStream().readNBytes(8);
            first.getOutputStream().write(W610SessionTest.response(1));
            assertTrue(entered.await(2, TimeUnit.SECONDS));
            java.util.concurrent.Future<?> stopped = executor.submit(fixture.protocol::stop);
            assertThrows(java.util.concurrent.TimeoutException.class, () -> stopped.get(200, TimeUnit.MILLISECONDS));
            release.countDown(); stopped.get(3, TimeUnit.SECONDS);
            fixture.protocol.start();
            try (Socket restarted = connected(fixture.port)) {
                assertEquals(8, restarted.getInputStream().readNBytes(8).length);
                restarted.getOutputStream().write(W610SessionTest.response(1));
                verify(fixture.producer, timeout(2000).times(2)).sendDeviceMessage(argThat(message -> !"thing.state.update".equals(message.getMethod())));
            }
        } finally { release.countDown(); fixture.protocol.stop(); executor.shutdownNow(); }
    }

    @Test
    void pollIntervalIsNotDoubledByInitialAuthorityLookupDelay() throws Exception {
        Fixture fixture = fixture();
        AtomicInteger queries = new AtomicInteger();
        when(fixture.devices.getDevice(any())).thenAnswer(invocation -> {
            if (queries.incrementAndGet() == 2) Thread.sleep(200);
            return CommonResult.success(fixture.device);
        });
        fixture.protocol.start();
        try (Socket socket = connected(fixture.port)) {
            assertEquals(8, socket.getInputStream().readNBytes(8).length);
            socket.getOutputStream().write(W610SessionTest.response(1));
            verify(fixture.producer, timeout(1000)).sendDeviceMessage(argThat(message -> !"thing.state.update".equals(message.getMethod())));
            socket.setSoTimeout(1500);
            assertEquals(8, socket.getInputStream().readNBytes(8).length);
        } finally { fixture.protocol.stop(); }
    }

    @Test
    void closedConnectionKeepsReservationUntilBlockedPublicationFinishes() throws Exception {
        Fixture fixture = fixture();
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1), secondDone = new CountDownLatch(1);
        AtomicInteger publications = new AtomicInteger();
        java.util.List<String> completed = new java.util.concurrent.CopyOnWriteArrayList<>();
        doAnswer(invocation -> {
            int index = publications.incrementAndGet();
            if (index == 1) {
                entered.countDown();
                assertTrue(release.await(5, TimeUnit.SECONDS));
            }
            IotDeviceMessage message = invocation.getArgument(0);
            completed.add(message.getRequestId());
            if (index == 2) secondDone.countDown();
            return null;
        }).when(fixture.producer).sendDeviceMessage(argThat(message -> !"thing.state.update".equals(message.getMethod())));
        fixture.protocol.start();
        Socket replacement = null;
        try {
            try (Socket first = connected(fixture.port)) {
                first.getInputStream().readNBytes(8);
                first.getOutputStream().write(W610SessionTest.response(1));
                assertTrue(entered.await(2, TimeUnit.SECONDS));
                first.shutdownOutput();
                assertEquals(-1, first.getInputStream().read());
            }
            try (Socket early = connected(fixture.port)) {
                assertEquals(-1, early.getInputStream().read());
            }
            assertTrue(completed.isEmpty());
            release.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (System.nanoTime() < deadline) {
                Socket candidate = connected(fixture.port);
                if (candidate.getInputStream().readNBytes(8).length == 8) { replacement = candidate; break; }
                candidate.close();
            }
            assertNotNull(replacement);
            assertEquals(1, completed.size());
            replacement.getOutputStream().write(W610SessionTest.response(1));
            assertTrue(secondDone.await(2, TimeUnit.SECONDS));
            assertEquals(2, completed.size());
            assertNotEquals(completed.get(0), completed.get(1));
        } finally {
            release.countDown();
            if (replacement != null) replacement.close();
            fixture.protocol.stop();
        }
    }

    @Test
    void slowAuthorityLookupDoesNotOverlapAValidReadResponse() throws Exception {
        Fixture fixture = fixture(700);
        AtomicInteger queries = new AtomicInteger();
        when(fixture.devices.getDevice(any())).thenAnswer(invocation -> {
            int query = queries.incrementAndGet();
            // 使首次请求晚于周期起点发送；旧实现会在合法应答到达前再次占用工作状态。
            if (query == 2) Thread.sleep(800);
            if (query == 3) Thread.sleep(500);
            return CommonResult.success(fixture.device);
        });
        fixture.protocol.start();
        try (Socket socket = connected(fixture.port)) {
            assertEquals(8, socket.getInputStream().readNBytes(8).length);
            Thread.sleep(350);
            socket.getOutputStream().write(W610SessionTest.response(1));
            verify(fixture.producer, timeout(2000)).sendDeviceMessage(argThat(message -> !"thing.state.update".equals(message.getMethod())));
        } finally { fixture.protocol.stop(); }
    }

    @Test
    void closingDuringFreshLookupDiscardsOldResultWithoutRemovingReconnect() throws Exception {
        Fixture fixture = fixture();
        AtomicInteger queries = new AtomicInteger();
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        when(fixture.devices.getDevice(any())).thenAnswer(invocation -> {
            if (queries.incrementAndGet() == 3) {
                entered.countDown();
                assertTrue(release.await(5, TimeUnit.SECONDS));
            }
            return CommonResult.success(fixture.device);
        });
        fixture.protocol.start();
        Socket replacement = null;
        try {
            try (Socket first = connected(fixture.port)) {
                assertEquals(8, first.getInputStream().readNBytes(8).length);
                first.getOutputStream().write(W610SessionTest.response(1));
                assertTrue(entered.await(2, TimeUnit.SECONDS));
                first.shutdownOutput();
                assertEquals(-1, first.getInputStream().read());
            }
            // 客户端读到 EOF 时服务端的关闭回调可能仍排队，明确等到网关将旧连接标记为失效。
            long closeDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (fixture.protocol.getActiveConnections() != 0 && System.nanoTime() < closeDeadline) {
                Thread.sleep(5);
            }
            assertEquals(0, fixture.protocol.getActiveConnections());
            release.countDown();
            // 用真实握手探测原会话已清理，拒绝的重复连接不影响原映射。
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (System.nanoTime() < deadline) {
                Socket candidate = connected(fixture.port);
                if (candidate.getInputStream().readNBytes(8).length == 8) { replacement = candidate; break; }
                candidate.close();
            }
            assertNotNull(replacement);
            replacement.getOutputStream().write(W610SessionTest.response(1));
            verify(fixture.producer, timeout(2000)).sendDeviceMessage(argThat(message -> !"thing.state.update".equals(message.getMethod())));
            verify(fixture.producer, after(200).times(1)).sendDeviceMessage(argThat(message -> !"thing.state.update".equals(message.getMethod())));
            // 新会话仍存活，旧异步回调不得取消它的定时器或移除连接。
            assertEquals(8, replacement.getInputStream().readNBytes(8).length);
        } finally {
            release.countDown();
            if (replacement != null) replacement.close();
            fixture.protocol.stop();
        }
    }

    @Test
    void sharedConnectionSerializesSlavesAndPublishesOnlyMatchingDevice() throws Exception {
        int port;
        try (ServerSocket free = new ServerSocket(0)) { port = free.getLocalPort(); }
        ProtocolProperties properties = configuration(port);
        W610Config.Binding first = properties.getW610().getBindings().get(0);
        W610Config.Binding second = new W610Config.Binding();
        second.setConnectionKey(first.getConnectionKey()); second.setPeerHost(first.getPeerHost());
        second.setTenantId(27L); second.setDeviceId(72L); second.setProductKey("测试产品");
        second.setDeviceName("测试采集端乙"); second.setSlave(2); second.setPollIntervalMillis(1100);
        properties.getW610().setBindings(List.of(first, second));
        IotDeviceCommonApi devices = mock(IotDeviceCommonApi.class);
        when(devices.getDevice(any())).thenAnswer(invocation -> {
            com.mlr.module.iot.core.biz.dto.IotDeviceGetReqDTO request = invocation.getArgument(0);
            assertTrue(request.getFresh());
            return CommonResult.success(new IotDeviceRespDTO().setId(request.getId()).setTenantId(27L)
                    .setProductKey("测试产品").setDeviceName(request.getId() == 71L ? "测试采集端" : "测试采集端乙")
                    .setProtocolType("tcp").setAuthoritative(true));
        });
        IotDeviceMessageProducer producer = mock(IotDeviceMessageProducer.class);
        java.util.List<IotDeviceMessage> sent = new java.util.concurrent.CopyOnWriteArrayList<>();
        doAnswer(invocation -> { sent.add(invocation.getArgument(0)); return null; }).when(producer).sendDeviceMessage(any());
        W610TcpProtocol protocol = new W610TcpProtocol(properties, devices, producer);
        protocol.start();
        try (Socket socket = connected(port)) {
            assertEquals(1, socket.getInputStream().readNBytes(8)[0]);
            socket.getOutputStream().write("JRW610HEART".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            socket.setSoTimeout(100);
            assertThrows(java.net.SocketTimeoutException.class, () -> socket.getInputStream().read());
            assertTrue(sent.isEmpty());
            socket.getOutputStream().write(W610SessionTest.response(2));
            assertTrue(sent.isEmpty());
            byte[] firstAndHeartbeat = java.util.Arrays.copyOf(W610SessionTest.response(1), 48);
            firstAndHeartbeat[45] = 'J'; firstAndHeartbeat[46] = 'R'; firstAndHeartbeat[47] = 'W';
            socket.getOutputStream().write(firstAndHeartbeat);
            assertThrows(java.net.SocketTimeoutException.class, () -> socket.getInputStream().read());
            socket.getOutputStream().write("610HEART".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            socket.setSoTimeout(3000);
            assertEquals(2, socket.getInputStream().readNBytes(8)[0]);
            assertEquals(List.of(71L), sent.stream().filter(m -> "thing.property.post".equals(m.getMethod()))
                    .map(IotDeviceMessage::getDeviceId).toList());
            socket.getOutputStream().write(W610SessionTest.response(2));
            verify(producer, timeout(2000).atLeast(2)).sendDeviceMessage(argThat(message -> !"thing.state.update".equals(message.getMethod())));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            // 状态在属性之后单独投递，须等第二条上线事件完成再核对两类消息的完整顺序。
            while (sent.stream().filter(m -> "thing.state.update".equals(m.getMethod())).count() < 2
                    && System.nanoTime() < deadline) {
                Thread.sleep(10);
            }
            assertEquals(List.of(71L, 72L), sent.stream().filter(m -> "thing.property.post".equals(m.getMethod()))
                    .map(IotDeviceMessage::getDeviceId).toList());
            assertEquals(List.of(71L, 72L), sent.stream().filter(m -> "thing.state.update".equals(m.getMethod()))
                    .map(IotDeviceMessage::getDeviceId).toList());
        } finally { protocol.stop(); }
    }

    @Test
    void sharedConnectionRejectsConflictingPeerKeySlaveAndDevice() throws Exception {
        for (int conflict = 0; conflict < 4; conflict++) {
            Fixture fixture = fixture();
            W610Config.Binding second = share(fixture);
            switch (conflict) {
                case 0 -> second.setConnectionKey("另一连接");
                case 1 -> second.setPeerHost("127.0.0.2");
                case 2 -> second.setSlave(1);
                case 3 -> second.setDeviceId(71L);
            }
            assertThrows(IllegalArgumentException.class, fixture.protocol::start);
            assertFalse(fixture.protocol.isRunning());
        }
    }

    @Test
    void sharedConnectionBadCrcOrTimeoutClosesBothWithoutPublishingSecondDevice() throws Exception {
        for (boolean corrupt : new boolean[] {true, false}) {
            Fixture fixture = fixture();
            share(fixture);
            java.util.List<IotDeviceMessage> sent = new java.util.concurrent.CopyOnWriteArrayList<>();
            doAnswer(invocation -> { sent.add(invocation.getArgument(0)); return null; }).when(fixture.producer).sendDeviceMessage(any());
            fixture.protocol.start();
            try (Socket socket = connected(fixture.port)) {
                assertEquals(1, socket.getInputStream().readNBytes(8)[0]);
                socket.getOutputStream().write(W610SessionTest.response(1));
                assertEquals(2, socket.getInputStream().readNBytes(8)[0]);
                if (corrupt) {
                    byte[] frame = W610SessionTest.response(2); frame[5] ^= 1;
                    socket.getOutputStream().write(frame);
                }
                assertEquals(-1, socket.getInputStream().read());
            } finally { fixture.protocol.stop(); }
            assertEquals(List.of(71L), sent.stream().filter(m -> "thing.property.post".equals(m.getMethod()))
                    .map(IotDeviceMessage::getDeviceId).toList());
            assertEquals(List.of(71L, 71L), sent.stream().filter(m -> "thing.state.update".equals(m.getMethod()))
                    .map(IotDeviceMessage::getDeviceId).toList());
        }
    }

    @Test
    void sharedConnectionContinuesWithOtherSlaveAfterReconnect() throws Exception {
        Fixture fixture = fixture();
        W610Config.Binding second = share(fixture);
        fixture.properties.getW610().getBindings().get(0).setPollIntervalMillis(5000);
        second.setPollIntervalMillis(5000);
        fixture.protocol.start();
        try {
            try (Socket first = connected(fixture.port)) {
                assertEquals(1, first.getInputStream().readNBytes(8)[0]);
                assertEquals(-1, first.getInputStream().read());
            }
            // 从站一超时之后，新连接应先给仍未轮询的从站二机会。
            try (Socket reconnected = connected(fixture.port)) {
                assertEquals(2, reconnected.getInputStream().readNBytes(8)[0]);
                reconnected.getOutputStream().write(W610SessionTest.response(2));
                verify(fixture.producer, timeout(2000)).sendDeviceMessage(argThat(message ->
                        "thing.property.post".equals(message.getMethod()) && Long.valueOf(72L).equals(message.getDeviceId())));
            }
        } finally {
            fixture.protocol.stop();
        }
    }

    private W610Config.Binding share(Fixture fixture) {
        W610Config.Binding first = fixture.properties.getW610().getBindings().get(0);
        W610Config.Binding second = new W610Config.Binding();
        second.setConnectionKey(first.getConnectionKey()); second.setPeerHost(first.getPeerHost());
        second.setTenantId(27L); second.setDeviceId(72L); second.setProductKey("测试产品");
        second.setDeviceName("测试采集端乙"); second.setSlave(2); second.setPollIntervalMillis(1100);
        fixture.properties.getW610().setBindings(List.of(first, second));
        when(fixture.devices.getDevice(any())).thenAnswer(invocation -> {
            com.mlr.module.iot.core.biz.dto.IotDeviceGetReqDTO request = invocation.getArgument(0);
            assertTrue(request.getFresh()); assertEquals(27L, request.getTenantId());
            if (request.getId() == 71L) return CommonResult.success(fixture.device);
            return CommonResult.success(new IotDeviceRespDTO().setId(72L).setTenantId(27L)
                    .setProductKey("测试产品").setDeviceName("测试采集端乙").setProtocolType("tcp").setAuthoritative(true));
        });
        return second;
    }

    private Fixture fixture() throws Exception {
        return fixture(500);
    }

    private Fixture fixture(long requestTimeoutMillis) throws Exception {
        int port;
        try (ServerSocket free = new ServerSocket(0)) { port = free.getLocalPort(); }
        IotDeviceCommonApi devices = mock(IotDeviceCommonApi.class);
        IotDeviceRespDTO device = new IotDeviceRespDTO().setId(71L).setTenantId(27L)
                .setProductKey("测试产品").setDeviceName("测试采集端").setProtocolType("tcp").setAuthoritative(true);
        when(devices.getDevice(any())).thenReturn(CommonResult.success(device));
        IotDeviceMessageProducer producer = mock(IotDeviceMessageProducer.class);
        ProtocolProperties properties = configuration(port);
        properties.getW610().setRequestTimeoutMillis(requestTimeoutMillis);
        return new Fixture(port, device, devices, producer, new W610TcpProtocol(properties, devices, producer), properties);
    }

    /** 一次本地 TCP 连接验证所需的设备、消息和网关对象。 */
    @lombok.Value
    private static class Fixture {
        int port;
        IotDeviceRespDTO device;
        IotDeviceCommonApi devices;
        IotDeviceMessageProducer producer;
        W610TcpProtocol protocol;
        ProtocolProperties properties;
    }

    private ProtocolProperties configuration(int port) {
        ProtocolProperties properties = new ProtocolProperties();
        properties.setId("测试W610"); properties.setProtocol("tcp"); properties.setPort(port);
        W610Config config = new W610Config();
        config.setEnabled(true); config.setTrustedIngressVerified(true);
        config.setRequestTimeoutMillis(500);
        W610Config.Binding binding = new W610Config.Binding();
        binding.setConnectionKey("隔离测试连接"); binding.setPeerHost("127.0.0.1");
        binding.setTenantId(27L); binding.setDeviceId(71L); binding.setProductKey("测试产品");
        binding.setDeviceName("测试采集端"); binding.setSlave(1); binding.setPollIntervalMillis(1000);
        config.setBindings(List.of(binding)); properties.setW610(config);
        return properties;
    }

    /** 复现现场残尾加半帧，补读时原帧尾部和第二份应答可能同时到达。 */
    @Test
    void partialReadIsRepeatedOnceAndDeliveredOnce() throws Exception {
        Fixture fixture = fixture(1500);
        W610Config.Binding second = share(fixture);
        fixture.properties.getW610().setPartialReadRetry(true);
        fixture.properties.getW610().setResyncOnConnect(true);
        fixture.properties.getW610().getBindings().forEach(item -> item.setPollIntervalMillis(4000));
        fixture.protocol.start();
        try {
            try (Socket first = connected(fixture.port)) {
                byte[] request = first.getInputStream().readNBytes(8);
                assertEquals(1, request[0]);
                assertEquals(4, request[1]);
                byte[] frame = W610SessionTest.response(1);
                first.getOutputStream().write(new byte[14]);
                first.getOutputStream().write(frame, 0, 34);
                assertArrayEquals(request, first.getInputStream().readNBytes(8));
                byte[] tail = new byte[48];
                System.arraycopy(frame, 34, tail, 0, 11);
                System.arraycopy(frame, 0, tail, 11, 37);
                first.getOutputStream().write(tail);
                assertEquals(-1, first.getInputStream().read());
                var row = fixture.protocol.deviceStats().getFirst();
                assertEquals(1, row.getPolls());
                assertEquals(1, row.getReadRetries());
                assertEquals(1, row.getCompleteFrames());
                assertEquals(1, row.getRecoveredReads());
                assertEquals(1, row.getRecentPollIds().size());
                verify(fixture.producer, times(1)).sendDeviceMessage(argThat(m ->
                        "thing.property.post".equals(m.getMethod()) && row.getRecentPollIds().contains(m.getRequestId())
                        && Boolean.TRUE.equals(((java.util.Map<?, ?>) m.getData()).get("readRetried"))));
            }
            try (Socket next = connected(fixture.port)) {
                assertEquals(second.getSlave(), next.getInputStream().readNBytes(8)[0]);
                next.getOutputStream().write(W610SessionTest.response(2));
                verify(fixture.producer, timeout(2000)).sendDeviceMessage(argThat(m ->
                        "thing.property.post".equals(m.getMethod()) && Long.valueOf(72L).equals(m.getDeviceId())));
            }
        } finally {
            fixture.protocol.stop();
        }
    }

    @Test
    void partialReadDoesNotExtendDeadlineOrCarryAcrossConnections() throws Exception {
        Fixture fixture = fixture(900);
        fixture.properties.getW610().setPartialReadRetry(true);
        fixture.properties.getW610().getBindings().getFirst().setPollIntervalMillis(1200);
        fixture.protocol.start();
        byte[] frame = W610SessionTest.response(1);
        try {
            try (Socket first = connected(fixture.port)) {
                byte[] original = first.getInputStream().readNBytes(8);
                first.getOutputStream().write(frame, 0, 32);
                assertArrayEquals(original, first.getInputStream().readNBytes(8));
                assertEquals(-1, first.getInputStream().read());
                var row = fixture.protocol.deviceStats().getFirst();
                assertEquals(1, row.getReadRetries());
                assertEquals(1, row.getPollTimeouts());
                assertEquals(1, row.getPartialTimeouts());
                assertEquals(0, row.getRecoveredReads());
            }
            try (Socket next = connected(fixture.port)) {
                assertEquals(8, next.getInputStream().readNBytes(8).length);
                next.getOutputStream().write(frame, 32, frame.length - 32);
                assertEquals(-1, next.getInputStream().read());
            }
            verifyNoInteractions(fixture.producer);
        } finally {
            fixture.protocol.stop();
        }
    }

    @Test
    void silenceHeartbeatAndWrongSlaveDoNotTriggerRetry() throws Exception {
        for (var data : List.of(new byte[0], "JRW610HEART".getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                java.util.Arrays.copyOf(W610SessionTest.response(2), 31))) {
            Fixture fixture = fixture(800);
            fixture.properties.getW610().setPartialReadRetry(true);
            fixture.protocol.start();
            try (Socket socket = connected(fixture.port)) {
                assertEquals(8, socket.getInputStream().readNBytes(8).length);
                socket.getOutputStream().write(data);
                assertEquals(-1, socket.getInputStream().read());
                assertEquals(0, fixture.protocol.deviceStats().getFirst().getReadRetries());
                verifyNoInteractions(fixture.producer);
            } finally {
                fixture.protocol.stop();
            }
        }
    }

    @Test
    void originalCompletionDuringRetryAuthorizationSuppressesSecondWrite() throws Exception {
        Fixture fixture = fixture(1600);
        fixture.properties.getW610().setPartialReadRetry(true);
        fixture.properties.getW610().getBindings().getFirst().setPollIntervalMillis(5000);
        CountDownLatch checking = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicInteger queries = new AtomicInteger();
        when(fixture.devices.getDevice(any())).thenAnswer(call -> {
            if (queries.incrementAndGet() == 3) {
                checking.countDown();
                assertTrue(release.await(4, TimeUnit.SECONDS));
            }
            return CommonResult.success(fixture.device);
        });
        fixture.protocol.start();
        try (Socket socket = connected(fixture.port)) {
            assertEquals(8, socket.getInputStream().readNBytes(8).length);
            byte[] frame = W610SessionTest.response(1);
            socket.getOutputStream().write(frame, 0, 32);
            assertTrue(checking.await(2, TimeUnit.SECONDS));
            socket.getOutputStream().write(frame, 32, 13);
            verify(fixture.producer, timeout(1000)).sendDeviceMessage(argThat(m -> "thing.property.post".equals(m.getMethod())));
            release.countDown();
            socket.setSoTimeout(250);
            assertThrows(java.net.SocketTimeoutException.class, () -> socket.getInputStream().read());
            assertEquals(0, fixture.protocol.deviceStats().getFirst().getReadRetries());
        } finally {
            release.countDown();
            fixture.protocol.stop();
        }
    }

    @Test
    void offlineFirstDeviceCannotStarveOtherStation() throws Exception {
        Fixture fixture = fixture(500);
        share(fixture);
        fixture.protocol.start();
        try {
            fixture.device.setTenantId(99L);
            try (Socket first = connected(fixture.port)) {
                assertEquals(-1, first.getInputStream().read());
            }
            try (Socket next = connected(fixture.port)) {
                assertEquals(2, next.getInputStream().readNBytes(8)[0]);
            }
        } finally {
            fixture.protocol.stop();
        }
    }

    /** 同一站补读后主动断开，下一轮有效值续期，真正失联时只发布一次离线。 */
    @Test
    void recoveredReadingSurvivesReconnectButExpiresWithoutMoreData() throws Exception {
        Fixture fixture = fixture(900);
        fixture.properties.getW610().setPartialReadRetry(true);
        fixture.properties.getW610().getBindings().getFirst().setPollIntervalMillis(1200);
        fixture.protocol.start();
        try {
            for (int round = 0; round < 2; round++) {
                try (Socket socket = connected(fixture.port)) {
                    byte[] request = socket.getInputStream().readNBytes(8);
                    assertEquals(8, request.length);
                    byte[] frame = W610SessionTest.response(1);
                    socket.getOutputStream().write(frame, 0, 34);
                    assertArrayEquals(request, socket.getInputStream().readNBytes(8));
                    socket.getOutputStream().write(frame, 34, frame.length - 34);
                    assertEquals(-1, socket.getInputStream().read());
                }
            }
            // 等到第一轮的原有效期已经过去，第二轮仍然有效。
            verify(fixture.producer, after(2500).times(1)).sendDeviceMessage(argThat(
                    message -> "thing.state.update".equals(message.getMethod())));
            verify(fixture.producer, timeout(2500).times(2)).sendDeviceMessage(argThat(
                    message -> "thing.state.update".equals(message.getMethod())));
        } finally {
            fixture.protocol.stop();
        }
        ArgumentCaptor<IotDeviceMessage> captured = ArgumentCaptor.forClass(IotDeviceMessage.class);
        verify(fixture.producer, times(4)).sendDeviceMessage(captured.capture());
        assertEquals(List.of(1, 2), captured.getAllValues().stream()
                .filter(message -> "thing.state.update".equals(message.getMethod()))
                .map(message -> ((IotDeviceStateUpdateReqDTO) message.getParams()).getState())
                .toList());
    }
}

package com.mlr.module.iot.gateway.protocol.w610;

import com.mlr.module.iot.gateway.protocol.modbus.common.utils.IotModbusCommonUtils;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.HexFormat;
import static org.junit.jupiter.api.Assertions.*;

class W610SessionTest {
    @Test
    void slave74IsNotMistakenForHeartbeatEvenWhenFirstByteIsFragmented() {
        W610Session session = new W610Session(74);
        session.begin("从站74", 0, 100);
        byte[] frame = response(74);
        assertTrue(session.accept(Arrays.copyOfRange(frame, 0, 1), 1).isEmpty());
        assertEquals("从站74", session.accept(Arrays.copyOfRange(frame, 1, frame.length), 2).get(0).requestId());
    }
    @Test
    void heartbeatFragmentsDoNotCompleteReadOrRefreshOtherConnections() {
        W610Session first = new W610Session(1), second = new W610Session(1);
        first.begin("连接甲", 0, 100); second.begin("连接乙", 0, 100);
        assertTrue(first.accept("JRW610".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 1).isEmpty());
        assertTrue(first.accept("HEART".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 2).isEmpty());
        assertEquals("连接乙", second.accept(response(1), 3).get(0).requestId());
        assertEquals("连接甲", first.accept(response(1), 3).get(0).requestId());
    }

    @Test
    void exceptionResponsePreservesRawBytesWithoutPropertyValues() {
        W610Session session = new W610Session(2);
        session.begin("请求", 0, 100);
        byte[] frame = {2, (byte) 132, 2, 0, 0};
        int crc = IotModbusCommonUtils.calculateCrc16(frame, 3);
        frame[3] = (byte) crc; frame[4] = (byte) (crc >>> 8);
        var reading = session.accept(frame, 1).get(0);
        assertEquals(2, reading.exceptionCode());
        assertTrue(reading.properties().isEmpty());
    }

    @Test
    void unsupportedWrapperWriteAndTcpHeaderAreRejected() {
        for (byte[] frame : new byte[][] {{(byte) 214, 8}, {1, 6}, {0, 1, 0, 0, 0, 6}}) {
            W610Session session = new W610Session(1);
            session.begin("请求", 0, 100);
            assertThrows(IllegalArgumentException.class, () -> session.accept(frame, 1));
        }
    }
    @Test
    void fixedReadRequestsMatchExistingConfiguration() {
        assertEquals("010400000014f005", HexFormat.of().formatHex(new W610Session(1).begin("请求1", 0, 100)));
        assertEquals("020400000014f036", HexFormat.of().formatHex(new W610Session(2).begin("请求2", 0, 100)));
    }

    @Test
    void fragmentedFirstResponseRetainsExactUnsignedPrecision() {
        W610Session session = new W610Session(1);
        session.begin("请求", 0, 100);
        byte[] frame = response(1);
        assertTrue(session.accept(Arrays.copyOfRange(frame, 0, 2), 1).isEmpty());
        var result = session.accept(Arrays.copyOfRange(frame, 2, frame.length), 2).get(0);
        assertEquals("请求", result.requestId());
        assertEquals(new BigDecimal("4294967.295"), result.properties().get("totalWeight"));
        assertEquals(new BigDecimal("4294.967295"), result.properties().get("totalWeightTon"));
        assertEquals(HexFormat.of().formatHex(frame), result.rawHex());
    }

    @Test
    void alignsAfterSerialTailOnNewConnectionWithoutPublishingTail() {
        W610Session session = new W610Session(1, true);
        session.begin("原煤秤", 0, 3000);
        // 现场 TCP 首段从上一帧末尾开始，随后接上从站 1 的应答头。
        byte[] tail = HexFormat.of().parseHex("00000000000000005b82");
        byte[] frame = HexFormat.of().parseHex(
                "01042836c9717a002b31ec0000000000000000e999cfa2e999cfa2000000000000000000000000000000005b82");
        byte[] firstChunk = Arrays.copyOf(tail, 48);
        System.arraycopy(frame, 0, firstChunk, tail.length, firstChunk.length - tail.length);
        assertTrue(session.accept(firstChunk, 1).isEmpty());
        var readings = session.accept(Arrays.copyOfRange(frame, firstChunk.length - tail.length, frame.length), 2);
        assertEquals(1, readings.size());
        assertEquals("原煤秤", readings.get(0).requestId());
        assertEquals(new BigDecimal("919171.450"), readings.get(0).properties().get("totalWeight"));
        assertEquals(HexFormat.of().formatHex(frame), readings.get(0).rawHex());
        // 边界确认后仍严格拒绝坏帧，避免把后续错误静默吞掉。
        session.begin("下一次", 3, 3000);
        frame[5] ^= 1;
        assertThrows(IllegalArgumentException.class, () -> session.accept(frame, 4));
    }

    @Test
    void startupAlignmentDoesNotAcceptForeignSlaveOrUnboundedNoise() {
        W610Session session = new W610Session(1, true);
        session.begin("从站一", 0, 3000);
        byte[] foreign = response(2);
        byte[] bytes = new byte[foreign.length + 3];
        System.arraycopy(foreign, 0, bytes, 3, foreign.length);
        assertTrue(session.accept(bytes, 1).isEmpty());
        assertTrue(session.hasPending());
        assertEquals("从站一", session.accept(response(1), 2).get(0).requestId());

        W610Session noise = new W610Session(1, true);
        noise.begin("有界同步", 0, 3000);
        assertThrows(IllegalArgumentException.class, () -> noise.accept(new byte[120], 1));
    }

    @Test
    void duplicateUnsolicitedAndForeignSlaveCannotCompleteRequest() {
        W610Session session = new W610Session(1);
        session.begin("请求", 0, 100);
        assertTrue(session.accept(response(2), 1).isEmpty());
        byte[] frame = response(1);
        byte[] pair = new byte[frame.length * 2];
        System.arraycopy(frame, 0, pair, 0, frame.length);
        System.arraycopy(frame, 0, pair, frame.length, frame.length);
        assertEquals(1, session.accept(pair, 2).size());
        assertTrue(session.accept(frame, 3).isEmpty());
    }

    @Test
    void badCrcAndTimeoutRequireNewConnection() {
        W610Session session = new W610Session(1);
        session.begin("请求", 0, 100);
        byte[] frame = response(1);
        frame[5] ^= 1;
        assertThrows(IllegalArgumentException.class, () -> session.accept(frame, 1));
        assertThrows(IllegalStateException.class, () -> session.begin("后续", 2, 100));
        W610Session timeout = new W610Session(1);
        timeout.begin("超时", 0, 100);
        assertThrows(IllegalStateException.class, () -> timeout.accept(response(1), 100));
        assertThrows(IllegalStateException.class, () -> timeout.begin("后续", 101, 100));
    }

    @Test
    void preciseD609PrefixSupportsEveryFragmentBoundaryAndHeartbeat() {
        byte[] frame = response(1);
        byte[] wrapped = new byte[frame.length + 2];
        wrapped[0] = (byte) 214; wrapped[1] = 9;
        System.arraycopy(frame, 0, wrapped, 2, frame.length);
        for (int split = 1; split < wrapped.length; split++) {
            W610Session session = new W610Session(1);
            session.begin("包头拆分", 0, 100);
            assertTrue(session.accept(Arrays.copyOfRange(wrapped, 0, split), 1).isEmpty());
            assertEquals("包头拆分", session.accept(Arrays.copyOfRange(wrapped, split, wrapped.length), 2).get(0).requestId());
        }
    }

    @Test
    void wrappedResponseAndHeartbeatCoalescingPreservePendingSlave() {
        W610Session session = new W610Session(1);
        session.begin("从站一", 0, 100);
        byte[] heartbeat = "JRW610HEART".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        byte[] first = response(1);
        byte[] wrapped = new byte[heartbeat.length * 2 + first.length + 2];
        System.arraycopy(heartbeat, 0, wrapped, 0, heartbeat.length);
        wrapped[heartbeat.length] = (byte) 214; wrapped[heartbeat.length + 1] = 9;
        System.arraycopy(first, 0, wrapped, heartbeat.length + 2, first.length);
        System.arraycopy(heartbeat, 0, wrapped, heartbeat.length + 2 + first.length, heartbeat.length);
        assertEquals("从站一", session.accept(wrapped, 1).get(0).requestId());
        assertEquals("020400000014f036", HexFormat.of().formatHex(session.begin(2, "从站二", 2, 100)));
        assertTrue(session.accept(response(1), 3).isEmpty());
        assertEquals("从站二", session.accept(response(2), 4).get(0).requestId());
        assertThrows(IllegalArgumentException.class, () -> session.accept(new byte[] {0, 1, 4}, 5));
    }

    @Test
    void slave214IsNotMistakenForD609Prefix() {
        W610Session session = new W610Session(214);
        session.begin("从站214", 0, 100);
        byte[] frame = response(214);
        assertTrue(session.accept(Arrays.copyOfRange(frame, 0, 1), 1).isEmpty());
        assertEquals("从站214", session.accept(Arrays.copyOfRange(frame, 1, frame.length), 2).get(0).requestId());
    }

    static byte[] response(int slave) {
        byte[] frame = new byte[45];
        frame[0] = (byte) slave; frame[1] = 4; frame[2] = 40;
        Arrays.fill(frame, 3, 7, (byte) 255);
        int crc = IotModbusCommonUtils.calculateCrc16(frame, 43);
        frame[43] = (byte) crc; frame[44] = (byte) (crc >>> 8);
        return frame;
    }

    @Test
    void onlyExactReadRequestsWithPartialMatchingHeaderQualify() {
        var driver = new com.mlr.protocol.w610.W610Driver();
        for (int function : new int[]{3, 4}) {
            try (var session = driver.withReadWindow(function, 12, 2).openSession(2, true)) {
                byte[] request = session.begin(2, "补读", 0, 3000);
                assertFalse(session.canRetryPartialRead(request));
                session.accept(new byte[]{(byte) 214, 9, 2, (byte) function, 4, 0}, 1);
                assertTrue(session.canRetryPartialRead(request));
                for (int index = 0; index < request.length; index++) {
                    byte[] changed = request.clone();
                    changed[index] ^= 1;
                    assertFalse(session.canRetryPartialRead(changed));
                }
                assertThrows(IllegalStateException.class, () -> session.checkTimeout(3000));
                assertFalse(session.canRetryPartialRead(request));
            }
        }
        assertThrows(IllegalArgumentException.class, () -> driver.withReadWindow(6, 0, 1));
    }
}

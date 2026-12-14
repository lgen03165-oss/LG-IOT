package com.mlr.module.iot.protocol.sdk;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 解析出的单条完整应答，异常应答保留异常码及原帧。 */
public final class ProtocolFrame {

    private final int slave;
    private final int function;
    private final Map<String, BigDecimal> properties;
    private final String rawHex;
    private final Integer exceptionCode;
    private final byte[] registers;

    /** 建立只读应答快照，保持注册的属性顺序。 */
    public ProtocolFrame(int slave, int function, Map<String, BigDecimal> properties, String rawHex,
                         Integer exceptionCode) {
        this(slave, function, properties, rawHex, exceptionCode, new byte[0]);
    }

    /** 建立包含已校验寄存器数据的只读应答快照。 */
    public ProtocolFrame(int slave, int function, Map<String, BigDecimal> properties, String rawHex,
                         Integer exceptionCode, byte[] registers) {
        this.slave = slave;
        this.function = function;
        this.properties = Collections.unmodifiableMap(new LinkedHashMap<>(properties));
        this.rawHex = rawHex;
        this.exceptionCode = exceptionCode;
        this.registers = registers.clone();
    }

    public int getSlave() {
        return slave;
    }

    public int getFunction() {
        return function;
    }

    public Map<String, BigDecimal> getProperties() {
        return properties;
    }

    public String getRawHex() {
        return rawHex;
    }

    /** 返回已核验的寄存器数据副本。无寄存器的帧返回空数组。 */
    public byte[] getRegisters() {
        return registers.clone();
    }

    public Integer getExceptionCode() {
        return exceptionCode;
    }
}

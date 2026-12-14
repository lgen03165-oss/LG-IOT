package com.mlr.module.iot.dal.dataobject.device;

import com.mlr.framework.tenant.core.db.TenantBaseDO;
import com.mlr.module.iot.core.enums.modbus.IotModbusFrameFormatEnum;
import com.mlr.module.iot.core.enums.modbus.IotModbusModeEnum;
import com.mlr.module.iot.dal.dataobject.product.IotProductDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * IoT 设备 Modbus 连接配置 DO
 *
 * @author 芋道源码
 */
@TableName("iot_device_modbus_config")
@KeySequence("iot_device_modbus_config_seq")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IotDeviceModbusConfigDO extends TenantBaseDO {

    /**
     * 主键
     */
    @TableId
    private Long id;
    /**
     * 产品编号
     *
     * 关联 {@link IotProductDO#getId()}
     */
    private Long productId;
    /**
     * 设备编号
     *
     * 关联 {@link IotDeviceDO#getId()}
     */
    private Long deviceId;

    /** 配置跟随现有设备归属，新写入的 托管链路绑定必须填写。 */
    private Long deptId;

    /**
     * Modbus 服务器 IP 地址
     */
    private String ip;
    /**
     * Modbus 服务器端口
     */
    private Integer port;
    /**
     * 从站地址
     */
    private Integer slaveId;
    /**
     * 连接超时时间，单位：毫秒
     */
    private Integer timeout;
    /**
     * 重试间隔，单位：毫秒
     */
    private Integer retryInterval;
    /**
     * 模式
     *
     * @see IotModbusModeEnum
     */
    private Integer mode;
    /**
     * 数据帧格式
     *
     * @see IotModbusFrameFormatEnum
     */
    private Integer frameFormat;
    /**
     * 状态
     *
     * 枚举 {@link com.mlr.framework.common.enums.CommonStatusEnum}
     */
    private Integer status;

    /** 同一个接入网关下的 TCP 链路标识。 */
    private String connectionKey;

    /** 经现场确认的 TCP 链路源 IPv4。 */
    private String peerHost;

    /** 设备轮询周期，单位毫秒。 */
    private Long pollIntervalMillis;

    /** 来源地址内的首包前缀，留空时独占该地址。 */
    private String prefixHex;

    /** 仅在注册包模式下消费一次前缀。 */
    private Boolean stripPrefix;

    /** 主动上报不下发轮询，旧版本空值按轮询处理。 */
    private Boolean pushMode;
}

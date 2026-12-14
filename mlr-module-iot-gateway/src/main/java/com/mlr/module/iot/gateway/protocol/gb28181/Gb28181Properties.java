package com.mlr.module.iot.gateway.protocol.gb28181;

import lombok.Data;
import lombok.ToString;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** 国标视频接入配置，默认关闭；开启前必须填写本平台编码和独立 RPC 密钥。 */
@Data
@ConfigurationProperties(prefix = "mlr.iot.gateway.gb28181")
public class Gb28181Properties {
    /** 是否开启监听。 */
    private boolean enabled;
    /** 关闭 REGISTER 响应的 Date 头，避免设备通过该响应校时。 */
    private boolean disableDateHeader;
    /** 网关唯一标识。 */
    private String gatewayId = "video-gateway-1";
    /** 本地监听地址。 */
    private String bindAddress = "127.0.0.1";
    /** 公布给设备的信令地址。 */
    private String advertisedAddress = "127.0.0.1";
    /** SIP UDP/TCP 共用端口，与旧 WVP 隔离。 */
    private int port = 15060;
    /** 本平台 20 位国标编码。 */
    private String serverId;
    /** Digest 域，与服务端独立配置一致。 */
    private String realm;
    /** 可信视频 RPC 独立密钥，至少 32 字节。 */
    @ToString.Exclude
    private String rpcSecret;
    /** 挑战有效期，秒。 */
    private int nonceSeconds = 60;
    /** 命令等待期限，秒。 */
    private int commandTimeoutSeconds = 30;
    /** 目录、录像等分片响应的首片等待时长，秒。大目录设备首片可能很慢。 */
    private int firstFragmentSeconds = 120;
    /** 分片之间的空闲等待时长，秒。每收到一片顺延这么久。 */
    private int fragmentIdleSeconds = 10;
    /** 分片响应的总时长上限，秒。超过即结束等待并按超时处理。 */
    private int fragmentMaxSeconds = 1800;
    /**
     * 是否允许已注册设备更换来源地址后继续心跳。
     *
     * <p>默认关闭：心跳报文没有鉴权，允许换源意味着任何能伪造该设备编码的来源都可以把登记地址改到自己身上，
     * 后续的点播、云台会被发往伪造地址。原 WVP 不校验来源，等于始终开启。
     *
     * <p>设备经 NAT 且公网端口会变化时可以打开，代价是上述风险；关闭时设备只需重新注册即可恢复，
     * 注册带摘要鉴权，安全性不依赖来源地址。
     */
    private boolean allowAddressChange = false;
    /** 启动时是否从业务服务恢复本网关的注册登记，避免网关重启后设备心跳被拒。 */
    private boolean restoreRegistrations = true;
    /** 单个 XML 最大字节数。 */
    private int maxXmlBytes = 1048576;
    /** 单次目录/录像查询最大条数。 */
    private int maxItems = 10000;
    /** 注册设备容量上限。 */
    private int maxDevices = 10000;
    /** 录像本地时间使用的时区。 */
    private String timeZone = "Asia/Shanghai";
}

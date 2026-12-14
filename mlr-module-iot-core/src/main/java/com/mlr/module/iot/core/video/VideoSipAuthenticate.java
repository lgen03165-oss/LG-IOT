package com.mlr.module.iot.core.video;

import lombok.Data;
import lombok.ToString;

/** 网关已核验 nonce 和报文来源后提交的摘要；密码仅在服务端使用。 */
@Data
@ToString(onlyExplicitlyIncluded = true)
public class VideoSipAuthenticate {
    /** 网关实例标识，与可信 JWT subject 一致。 */
    private String gatewayId;
    /** 20 位父设备国标编码。 */
    private String gbDeviceId;
    /** Digest 用户名，必须等于设备编码。 */
    private String username;
    /** Digest 域。 */
    private String realm;
    /** 网关签发的一次挑战。 */
    private String nonce;
    /** 实际请求 URI，与摘要 URI 完全相同。 */
    private String uri;
    /** 请求方法，注册固定 REGISTER。 */
    private String method;
    /** 客户端摘要，禁止日志输出。 */
    private String response;
    /** 摘要算法，仅支持 MD5。 */
    private String algorithm;
    /** 保护等级：auth 或未提供的旧设备模式。 */
    private String qop;
    /** nonce 使用次数，十六进制八位。 */
    private String nc;
    /** 客户端 nonce。 */
    private String cnonce;
    /** 信令传输方式 UDP 或 TCP，取自实际监听通道。 */
    private String transport;
    /** 实际收包来源地址，不取设备在 Via 中自报的地址。 */
    private String remoteHost;
    /** 实际收包来源端口。 */
    private Integer remotePort;
    /** 设备请求的注册有效期，秒。 */
    private Integer expires;
    /** 设备到达的本平台地址，供设备档案记录。 */
    private String localHost;
}

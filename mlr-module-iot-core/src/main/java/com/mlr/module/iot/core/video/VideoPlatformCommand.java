package com.mlr.module.iot.core.video;

import lombok.Data;

/**
 * 服务端发往网关的级联命令。
 *
 * <p>注册密码不随命令下发：网关收到上级的 401 挑战后回调服务端计算摘要，密码始终留在服务端。
 */
@Data
public class VideoPlatformCommand {

    /**
     * 命令类型。
     *
     * <p>REGISTER 向上级注册、UNREGISTER 注销、KEEPALIVE 保活、MESSAGE 发送 XML 报文（目录应答、
     * 目录变化通知、设备信息应答、告警上报等）、INVITE_ANSWER 应答上级的点播请求、BYE 结束向上级的推流。
     */
    public enum Type {
        REGISTER,
        UNREGISTER,
        KEEPALIVE,
        MESSAGE,
        INVITE_ANSWER,
        BYE
    }

    /** 独立请求标识，用于幂等与结果关联。 */
    private String requestId;
    /** 目标网关实例。 */
    private String gatewayId;
    /** 级联配置所属租户。 */
    private Long tenantId;
    /** 级联配置主键。 */
    private Long platformId;
    /** 命令类型。 */
    private Type type;
    /** 上级平台 20 位国标编码。 */
    private String serverGbId;
    /** 上级平台国标域。 */
    private String serverGbDomain;
    /** 上级平台信令地址。 */
    private String serverHost;
    /** 上级平台信令端口。 */
    private Integer serverPort;
    /** 本平台在该上级中的 20 位国标编码。 */
    private String localGbId;
    /** 信令传输方式 UDP 或 TCP。 */
    private String transport;
    /** 注册用户名，为空时使用本平台国标编码。 */
    private String username;
    /** 注册有效期，秒；注销为 0。 */
    private Integer expires;
    /** 与上级交互的字符集。 */
    private String charset;
    /** 已由服务端组装并转义的 XML 报文体，仅 MESSAGE 使用。 */
    private String body;
    /** 上级请求的标识，应答类命令必须原样带回。 */
    private String inviteId;
    /** 应答上级点播时的 SDP，由服务端按媒体节点信息组装。 */
    private String sdp;
    /** 应答状态码，成功为 200，失败按具体原因给出 4xx/5xx。 */
    private Integer statusCode;
}

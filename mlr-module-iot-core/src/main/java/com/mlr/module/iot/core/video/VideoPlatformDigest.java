package com.mlr.module.iot.core.video;

import lombok.Data;

/**
 * 向上级平台注册时的摘要计算请求与结果。
 *
 * <p>注册密码只存在于服务端：网关把上级返回的挑战参数交给服务端计算摘要，拿回可直接填入报文的结果，
 * 网关全程不接触密码。
 */
@Data
public class VideoPlatformDigest {

    /** 网关实例。 */
    private String gatewayId;
    /** 级联配置主键。 */
    private Long platformId;
    /** 上级返回的认证域。 */
    private String realm;
    /** 上级返回的一次挑战。 */
    private String nonce;
    /** 保护等级，上级未给出时为空。 */
    private String qop;
    /** nonce 使用次数，十六进制八位。 */
    private String nc;
    /** 客户端 nonce。 */
    private String cnonce;
    /** 请求方法，注册为 REGISTER。 */
    private String method;
    /** 请求 URI。 */
    private String uri;
    /** 摘要算法，仅支持 MD5。 */
    private String algorithm;
    /** 计算结果：摘要响应值，由服务端回填。 */
    private String response;
    /** 计算结果：注册用户名，由服务端回填。 */
    private String username;
}

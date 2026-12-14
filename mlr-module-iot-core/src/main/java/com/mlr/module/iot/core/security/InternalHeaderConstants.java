package com.mlr.module.iot.core.security;

/**
 * 内部身份请求头常量
 *
 * <p>职责说明：统一网关、Feign 调用方和业务服务使用的内部身份请求头名称与验签标记。
 *
 * <p>设计说明：外部入口必须移除这些请求头，只有可信内部调用方可以重新签发。
 *
 * @author MLR Team
 */
public final class InternalHeaderConstants {

    /** 登录用户时间戳请求头。 */
    public static final String LOGIN_USER_TIMESTAMP_HEADER = "X-Mlr-Login-User-Ts";

    /** 登录用户签名请求头。 */
    public static final String LOGIN_USER_SIGNATURE_HEADER = "X-Mlr-Login-User-Sign";

    /** 登录用户已验签的请求属性。 */
    public static final String LOGIN_USER_VERIFIED_ATTRIBUTE = "mlr.internal.login-user-verified";

    /** RPC 调用方自报服务编号，仅作审计声明；共享密钥不能证明具体是哪一个服务。 */
    public static final String RPC_SERVICE_ID_HEADER = "X-Mlr-Rpc-Service";

    /** RPC 集群成员签名时间戳请求头。 */
    public static final String RPC_SERVICE_TIMESTAMP_HEADER = "X-Mlr-Rpc-Ts";

    /** RPC 集群成员签名请求头。 */
    public static final String RPC_SERVICE_SIGNATURE_HEADER = "X-Mlr-Rpc-Sign";

    /** RPC 集群成员签名已验证的请求属性。 */
    public static final String RPC_SERVICE_VERIFIED_ATTRIBUTE = "mlr.internal.rpc-service-verified";

    private InternalHeaderConstants() {
    }
}

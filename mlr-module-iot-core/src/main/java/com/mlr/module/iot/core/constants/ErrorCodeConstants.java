package com.mlr.module.iot.core.constants;

/**
 * 本模块既有稳定异常码、错误响应和校验消息的唯一常量入口。
 * <p>保留原码值与文案；HTTP状态、异常类型和恢复语义由原边界维护。
 * 仅依赖JDK，字符串常量也适用于校验注解的编译期引用。</p>
 */
public final class ErrorCodeConstants {
    private ErrorCodeConstants() {}

    public static final String INTERNAL_AUTH_IS_ENFORCE_SECRET_VALID_MESSAGE = "ENFORCE 模式要求内部身份共享密钥至少 32 个 UTF-8 字节";
    public static final String INTERNAL_AUTH_IS_SELF_AUTHENTICATED_RPC_PATHS_VALID_MESSAGE = "内部身份 self-authenticated-rpc-paths 只能是 /rpc-api/ 下至少三级的规范化精确前缀，且不得覆盖令牌端点";
    public static final String INTERNAL_AUTH_MAX_SKEW_MILLIS_MESSAGE = "内部身份请求头最大时钟偏差不能为空";
    public static final String INTERNAL_AUTH_MAX_SKEW_MILLIS_MESSAGE_2 = "内部身份请求头最大时钟偏差必须大于 0";
    public static final String INTERNAL_AUTH_MODE_MESSAGE = "内部身份请求头认证模式不能为空";
    public static final String INTERNAL_HEADER_SIGNER_DECODE_PATH_SEGMENT_ONCE_MESSAGE = "RPC 请求路径段包含非法分隔符";
    public static final String INTERNAL_HEADER_SIGNER_DECODE_PATH_SEGMENT_ONCE_MESSAGE_2 = "RPC 请求路径包含不完整百分号编码";
    public static final String INTERNAL_HEADER_SIGNER_DECODE_PATH_SEGMENT_ONCE_MESSAGE_3 = "RPC 请求路径包含非法百分号编码";
    public static final String INTERNAL_HEADER_SIGNER_DECODE_PATH_SEGMENT_ONCE_MESSAGE_4 = "RPC 请求路径编码不得改变段边界";
    public static final String INTERNAL_HEADER_SIGNER_DECODE_PATH_SEGMENT_ONCE_MESSAGE_5 = "RPC 请求路径不是合法 UTF-8 编码";
    public static final String INTERNAL_HEADER_SIGNER_NORMALIZE_RPC_URI_MESSAGE = "RPC 请求路径不能为空";
    public static final String INTERNAL_HEADER_SIGNER_NORMALIZE_RPC_URI_MESSAGE_2 = "RPC 请求路径不属于当前应用 context path";
    public static final String INTERNAL_HEADER_SIGNER_NORMALIZE_RPC_URI_MESSAGE_3 = "RPC 请求路径越过根目录";
    public static final String INTERNAL_HEADER_SIGNER_RPC_PAYLOAD_MESSAGE = "RPC 集群成员签名参数不能为空";
    public static final String INTERNAL_HEADER_SIGNER_SIGN_MESSAGE = "内部请求头签名参数不能为空";
    public static final String INTERNAL_HEADER_SIGNER_SIGN_MESSAGE_2 = "当前运行环境不支持 HmacSHA256";

    public static final String IOT_DEVICE_AUTH_REQ_DTO_CLIENT_ID_MESSAGE = "客户端 ID 不能为空";
    public static final String IOT_DEVICE_AUTH_REQ_DTO_PASSWORD_MESSAGE = "密码不能为空";
    public static final String IOT_DEVICE_AUTH_REQ_DTO_USERNAME_MESSAGE = "用户名不能为空";
    public static final String IOT_DEVICE_IDENTITY_DEVICE_NAME_MESSAGE = "设备名称不能为空";
    public static final String IOT_DEVICE_IDENTITY_PRODUCT_KEY_MESSAGE = "产品标识不能为空";
    public static final String IOT_DEVICE_MESSAGE_UTILS_IS_UPSTREAM_MESSAGE_MESSAGE = "无法识别的消息方法：";
    public static final String IOT_DEVICE_REGISTER_REQ_DTO_SIGN_MESSAGE = "签名不能为空";
    public static final String IOT_DEVICE_TOPO_ADD_REQ_DTO_SUB_DEVICES_MESSAGE = "子设备认证信息列表不能为空";
    public static final String IOT_DEVICE_TOPO_DELETE_REQ_DTO_SUB_DEVICES_MESSAGE = "子设备标识列表不能为空";
    public static final String IOT_KAFKA_MESSAGE_BUS_POST_MESSAGE = "发送 Kafka 消息失败，topic(%s) message(%s)";
    public static final String IOT_KAFKA_MESSAGE_BUS_REGISTER_MESSAGE = "类型(%s) 需要设置消息类型";
    public static final String IOT_MESSAGE_BUS_PROPERTIES_TYPE_MESSAGE = "IoT 消息总线类型不能为空";
    public static final String IOT_REDIS_MESSAGE_BUS_CONFIGURATION_ON_MESSAGE_MESSAGE = "不应该调用！！！";
    public static final String IOT_SECURITY_PROPERTIES_INTERNAL_AUTH_MESSAGE = "内部身份请求头认证配置不能为空";
    public static final String IOT_SECURITY_PROPERTIES_MOCK_ENABLE_MESSAGE = "mock 模式的开关不能为空";
    public static final String IOT_SECURITY_PROPERTIES_MOCK_SECRET_MESSAGE = "mock 模式的密钥不能为空";
    public static final String IOT_SECURITY_PROPERTIES_TOKEN_HEADER_MESSAGE = "Token Header 不能为空";
    public static final String IOT_SECURITY_PROPERTIES_TOKEN_PARAMETER_MESSAGE = "Token Parameter 不能为空";
    public static final String IOT_SUB_DEVICE_REGISTER_FULL_REQ_DTO_GATEWAY_DEVICE_NAME_MESSAGE = "网关设备名称不能为空";
    public static final String IOT_SUB_DEVICE_REGISTER_FULL_REQ_DTO_GATEWAY_PRODUCT_KEY_MESSAGE = "网关产品标识不能为空";
    public static final String IOT_SUB_DEVICE_REGISTER_FULL_REQ_DTO_SUB_DEVICES_MESSAGE = "子设备注册列表不能为空";

    public static final String VIDEO_GATEWAY_TOKEN_UTILS_KEY_MESSAGE = "视频 RPC 密钥至少 32 字节";
    public static final String VIDEO_GATEWAY_TOKEN_UTILS_VALIDATE_GATEWAY_ID_MESSAGE = "视频网关标识无效";
    public static final String VIDEO_GATEWAY_TOKEN_UTILS_VERIFY_MESSAGE = "视频网关令牌无效";
    public static final String VIDEO_STREAM_IDENTIFICATION_RESOLVE_MESSAGE = "码流档位无效";
    public static final String VIDEO_STREAM_IDENTIFICATION_RESOLVE_MESSAGE_2 = "厂商码流属性尚未配置";

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotDeviceMessageUtilsIsUpstreamMessageMessage(String value0) {
        return IOT_DEVICE_MESSAGE_UTILS_IS_UPSTREAM_MESSAGE_MESSAGE + value0;
    }

    // 补齐校验注解默认值及错误分类消费者。
    public static final String RPC_SERVICE_AUTHENTICATION_FILTER_DO_FILTER_INTERNAL_MESSAGE = "RPC 请求路径无法安全解析";
    public static final String RPC_SERVICE_AUTHENTICATION_FILTER_DO_FILTER_INTERNAL_MESSAGE_2 = "Invalid RPC cluster member signature";
}

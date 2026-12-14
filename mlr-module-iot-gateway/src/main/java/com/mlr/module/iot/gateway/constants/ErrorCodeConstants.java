package com.mlr.module.iot.gateway.constants;

/**
 * 本模块既有稳定异常码、错误响应和校验消息的唯一常量入口。
 * <p>保留原码值与文案；HTTP状态、异常类型和恢复语义由原边界维护。
 * 仅依赖JDK，字符串常量也适用于校验注解的编译期引用。</p>
 */
public final class ErrorCodeConstants {
    private ErrorCodeConstants() {}

    public static final String CODEC_CONFIG_TYPE_MESSAGE = "拆包类型不能为空";

    public static final String GB28181_GATEWAY_EVENT_MESSAGE = "视频业务端未接受事件";
    public static final String GB28181_GATEWAY_PLATFORM_EVENT_MESSAGE = "视频业务端未接受级联事件";
    public static final String GB28181_GATEWAY_POST_MESSAGE = "视频业务端响应为空";

    public static final String GB_PLATFORM_CLIENT_ANSWER_MESSAGE = "上级请求已过期";
    public static final String GB_PLATFORM_CLIENT_BYE_MESSAGE = "没有可结束的级联媒体会话";
    public static final String GB_PLATFORM_CLIENT_COMMAND_MESSAGE = "级联命令无效";
    public static final String GB_PLATFORM_CLIENT_COMMAND_MESSAGE_2 = "级联会话不存在";
    public static final String GB_PLATFORM_CLIENT_REGISTER_MESSAGE = "上级平台摘要计算失败";
    public static final String GB_PLATFORM_CLIENT_SEND_MESSAGE_MESSAGE = "级联报文体为空";
    public static final String GB_SIP_ENGINE_ANSWER_DEVICE_INVITE_MESSAGE = "设备点播已过期";
    public static final String GB_SIP_ENGINE_ANSWER_DEVICE_INVITE_MESSAGE_2 = "设备点播归属不符";
    public static final String GB_SIP_ENGINE_COMMAND_MESSAGE = "视频命令无效或网关已停止";
    public static final String GB_SIP_ENGINE_COMMAND_MESSAGE_2 = "设备未注册或命令归属不符";
    public static final String GB_SIP_ENGINE_COMMAND_MESSAGE_3 = "视频命令队列已满";
    public static final String GB_SIP_ENGINE_COMMAND_MESSAGE_4 = "通道国标编码无效";
    public static final String GB_SIP_ENGINE_COMMAND_MESSAGE_5 = "媒体会话无效或重复";
    public static final String GB_SIP_ENGINE_COMMAND_MESSAGE_6 = "订阅有效期无效";
    public static final String GB_SIP_ENGINE_COMMAND_MESSAGE_7 = "不支持的 MESSAGE 命令";
    public static final String GB_SIP_ENGINE_COMMAND_MESSAGE_8 = "视频信令发送失败";
    public static final String GB_SIP_ENGINE_DEVICE_ID_MESSAGE = "设备身份无效";
    public static final String GB_SIP_ENGINE_PLATFORM_COMMAND_MESSAGE = "网关已停止";
    public static final String GB_SIP_ENGINE_PLATFORM_COMMAND_MESSAGE_2 = "级联命令归属不符";
    public static final String GB_SIP_ENGINE_PLATFORM_COMMAND_MESSAGE_3 = "级联命令发送失败";
    public static final String GB_SIP_ENGINE_PLAYBACK_CONTROL_MESSAGE = "缺少媒体会话标识";
    public static final String GB_SIP_ENGINE_PLAYBACK_CONTROL_MESSAGE_2 = "找不到媒体对话";
    public static final String GB_SIP_ENGINE_PLAYBACK_CONTROL_MESSAGE_3 = "对话归属无效";
    public static final String GB_SIP_ENGINE_PLAYBACK_CONTROL_MESSAGE_4 = "不支持的回放控制动作";
    public static final String GB_SIP_ENGINE_PROCESS_RESPONSE_MESSAGE = "INVITE 缺少对话";
    public static final String GB_SIP_ENGINE_PTZ_MESSAGE = "云台编码无效";
    public static final String GB_SIP_ENGINE_PTZ_MESSAGE_2 = "云台校验和无效";
    public static final String GB_SIP_ENGINE_READ_ANSWER_MESSAGE = "SDP 缺失或过长";
    public static final String GB_SIP_ENGINE_READ_ANSWER_MESSAGE_2 = "设备 SDP 目标与认证来源不一致";
    public static final String GB_SIP_ENGINE_SCALE_MESSAGE = "倍速无效";
    public static final String GB_SIP_ENGINE_SCALE_MESSAGE_2 = "倍速超出范围";
    public static final String GB_SIP_ENGINE_SDP_MESSAGE = "RTP 参数无效";
    public static final String GB_SIP_ENGINE_SDP_MESSAGE_2 = "厂商码流属性无效";
    public static final String GB_SIP_ENGINE_SDP_MESSAGE_3 = "RTP 传输模式无效";
    public static final String GB_SIP_ENGINE_SDP_MESSAGE_4 = "回放起止时间无效";
    public static final String GB_SIP_ENGINE_SDP_MESSAGE_5 = "下载倍速无效";
    public static final String GB_SIP_ENGINE_SECONDS_MESSAGE = "拖动位置无效";
    public static final String GB_SIP_ENGINE_SOURCE_MESSAGE = "缺少可信报文来源";
    public static final String GB_SIP_ENGINE_SOURCE_MESSAGE_2 = "未知监听来源";
    public static final String GB_SIP_ENGINE_SOURCE_MESSAGE_3 = "Via 传输与监听通道不一致";
    public static final String GB_SIP_ENGINE_START_MESSAGE = "国标平台编码、域或监听配置无效";
    public static final String GB_XML_CODEC_BASIC_PARAM_MESSAGE = "设备基本参数为空";
    public static final String GB_XML_CODEC_COLLECT_MESSAGE = "XML 字段过多";
    public static final String GB_XML_CODEC_CONTROL_MESSAGE = "不支持的设备控制类型";
    public static final String GB_XML_CODEC_NUMBER_MESSAGE = "设备控制参数无效";
    public static final String GB_XML_CODEC_NUMBER_MESSAGE_2 = "设备控制参数超出范围";
    public static final String GB_XML_CODEC_PARSE_MESSAGE = "XML 大小无效";
    public static final String GB_XML_CODEC_PARSE_MESSAGE_2 = "XML 必要字段无效";
    public static final String GB_XML_CODEC_TEXT_MESSAGE = "XML 字段过长";

    public static final String IOT_BINARY_SERIALIZER_DESERIALIZE_MESSAGE = "待解码数据不能为空";
    public static final String IOT_BINARY_SERIALIZER_DESERIALIZE_MESSAGE_2 = "数据包长度不足";
    public static final String IOT_BINARY_SERIALIZER_DESERIALIZE_MESSAGE_3 = "无效的协议魔术字: ";
    public static final String IOT_BINARY_SERIALIZER_DESERIALIZE_MESSAGE_4 = "不支持的协议版本: ";
    public static final String IOT_BINARY_SERIALIZER_DESERIALIZE_MESSAGE_5 = "无效的消息类型: ";
    public static final String IOT_BINARY_SERIALIZER_DESERIALIZE_MESSAGE_6 = "消息长度不匹配，期望: ";
    public static final String IOT_BINARY_SERIALIZER_DESERIALIZE_MESSAGE_7 = ", 实际: ";
    public static final String IOT_BINARY_SERIALIZER_DESERIALIZE_MESSAGE_8 = "二进制消息解码失败: ";
    public static final String IOT_BINARY_SERIALIZER_SERIALIZE_MESSAGE = "消息不能为空";
    public static final String IOT_BINARY_SERIALIZER_SERIALIZE_MESSAGE_2 = "二进制消息编码失败: ";
    public static final String IOT_CAMERA_HTTP_HANDLER_DECODE_IMAGE_MESSAGE = "图片大小错误";
    public static final String IOT_CAMERA_HTTP_HANDLER_DECODE_IMAGE_MESSAGE_2 = "图片格式错误";
    public static final String IOT_CAMERA_HTTP_HANDLER_DECODE_IMAGE_MESSAGE_3 = "图片内容错误";
    public static final String IOT_CAMERA_HTTP_HANDLER_DECODE_TEXT_MESSAGE = "车牌编码错误";
    public static final String IOT_CAMERA_HTTP_HANDLER_REGISTER_MESSAGE = "相机入口必须指定租户";
    public static final String IOT_COAP_ABSTRACT_HANDLER_GET_DEVICE_NAME_MESSAGE = "子类需要实现 getDeviceName 方法";
    public static final String IOT_COAP_ABSTRACT_HANDLER_GET_PRODUCT_KEY_MESSAGE = "子类需要实现 getProductKey 方法";
    public static final String IOT_COAP_AUTH_HANDLER_HANDLE0_MESSAGE = "请求体不能为空";
    public static final String IOT_COAP_AUTH_HANDLER_HANDLE0_MESSAGE_2 = "clientId 不能为空";
    public static final String IOT_COAP_AUTH_HANDLER_HANDLE0_MESSAGE_3 = "username 不能为空";
    public static final String IOT_COAP_AUTH_HANDLER_HANDLE0_MESSAGE_4 = "password 不能为空";
    public static final String IOT_COAP_AUTH_HANDLER_HANDLE0_MESSAGE_5 = "设备信息不能为空";
    public static final String IOT_COAP_AUTH_HANDLER_HANDLE0_MESSAGE_6 = "生成 token 不能为空";
    public static final String IOT_COAP_CONFIG_ACK_TIMEOUT_MS_MESSAGE = "ACK 超时时间不能为空";
    public static final String IOT_COAP_CONFIG_ACK_TIMEOUT_MS_MESSAGE_2 = "ACK 超时时间必须大于 100 毫秒";
    public static final String IOT_COAP_CONFIG_MAX_MESSAGE_SIZE_MESSAGE = "最大消息大小不能为空";
    public static final String IOT_COAP_CONFIG_MAX_MESSAGE_SIZE_MESSAGE_2 = "最大消息大小必须大于 64 字节";
    public static final String IOT_COAP_CONFIG_MAX_RETRANSMIT_MESSAGE = "最大重传次数不能为空";
    public static final String IOT_COAP_CONFIG_MAX_RETRANSMIT_MESSAGE_2 = "最大重传次数必须大于等于 0";
    public static final String IOT_COAP_PROTOCOL_IOT_COAP_PROTOCOL_MESSAGE = "CoAP 协议配置（coap）不能为空";
    public static final String IOT_COAP_REGISTER_HANDLER_HANDLE0_MESSAGE = "productKey 不能为空";
    public static final String IOT_COAP_REGISTER_HANDLER_HANDLE0_MESSAGE_2 = "deviceName 不能为空";
    public static final String IOT_COAP_REGISTER_HANDLER_HANDLE0_MESSAGE_3 = "sign 不能为空";
    public static final String IOT_COAP_REGISTER_SUB_HANDLER_HANDLE0_MESSAGE = "请求参数不能为空";
    public static final String IOT_COAP_REGISTER_SUB_HANDLER_HANDLE0_MESSAGE_2 = "params 不能为空";
    public static final String IOT_DEVICE_API_IMPL_DO_POST_MESSAGE = "请求结果不能为空";
    public static final String IOT_DEVICE_MESSAGE_SERVICE_IMPL_SERIALIZE_DEVICE_MESSAGE_MESSAGE = "设备序列化类型不能为空";
    public static final String IOT_DEVICE_MESSAGE_SERVICE_IMPL_SERIALIZE_DEVICE_MESSAGE_MESSAGE_2 = "序列化器({}) 不存在";
    public static final String IOT_DEVICE_SERVICE_IMPL_LOAD_MESSAGE = "设备({}) 不能为空";
    public static final String IOT_DEVICE_SERVICE_IMPL_LOAD_MESSAGE_2 = "设备({}/{}) 不能为空";
    public static final String IOT_EMQX_CONFIG_CLEAN_SESSION_MESSAGE = "是否启用 Clean Session 不能为空";
    public static final String IOT_EMQX_CONFIG_CONNECT_TIMEOUT_SECONDS_MESSAGE = "连接超时时间不能小于 1 秒";
    public static final String IOT_EMQX_CONFIG_KEEP_ALIVE_INTERVAL_SECONDS_MESSAGE = "心跳间隔不能为空";
    public static final String IOT_EMQX_CONFIG_KEEP_ALIVE_INTERVAL_SECONDS_MESSAGE_2 = "心跳间隔不能小于 1 秒";
    public static final String IOT_EMQX_CONFIG_MAX_INFLIGHT_QUEUE_MESSAGE = "最大未确认消息队列大小不能为空";
    public static final String IOT_EMQX_CONFIG_MAX_INFLIGHT_QUEUE_MESSAGE_2 = "最大未确认消息队列大小不能小于 1";
    public static final String IOT_EMQX_CONFIG_MQTT_CLIENT_ID_MESSAGE = "MQTT 客户端 ID 不能为空";
    public static final String IOT_EMQX_CONFIG_MQTT_HOST_MESSAGE = "MQTT 服务器地址不能为空";
    public static final String IOT_EMQX_CONFIG_MQTT_PASSWORD_MESSAGE = "MQTT 密码不能为空";
    public static final String IOT_EMQX_CONFIG_MQTT_PORT_MESSAGE = "MQTT 服务器端口不能为空";
    public static final String IOT_EMQX_CONFIG_MQTT_QOS_MESSAGE = "MQTT QoS 不能为空";
    public static final String IOT_EMQX_CONFIG_MQTT_QOS_MESSAGE_2 = "MQTT QoS 不能小于 0";
    public static final String IOT_EMQX_CONFIG_MQTT_QOS_MESSAGE_3 = "MQTT QoS 不能大于 2";
    public static final String IOT_EMQX_CONFIG_MQTT_SSL_MESSAGE = "MQTT 是否开启 SSL 不能为空";
    public static final String IOT_EMQX_CONFIG_MQTT_TOPICS_MESSAGE = "MQTT 主题不能为空";
    public static final String IOT_EMQX_CONFIG_MQTT_USERNAME_MESSAGE = "MQTT 用户名不能为空";
    public static final String IOT_EMQX_CONFIG_RECONNECT_DELAY_MS_MESSAGE = "重连延迟时间不能为空";
    public static final String IOT_EMQX_CONFIG_RECONNECT_DELAY_MS_MESSAGE_2 = "重连延迟时间不能小于 0 毫秒";
    public static final String IOT_EMQX_CONFIG_TRUST_ALL_MESSAGE = "是否信任所有 SSL 证书不能为空";
    public static final String IOT_EMQX_PROTOCOL_CREATE_MQTT_CLIENT_MESSAGE = "遗嘱消息主题(emqx.will.topic)不能为空";
    public static final String IOT_EMQX_PROTOCOL_CREATE_MQTT_CLIENT_MESSAGE_2 = "遗嘱消息内容(emqx.will.payload)不能为空";
    public static final String IOT_EMQX_PROTOCOL_IOT_EMQX_PROTOCOL_MESSAGE = "协议实例配置不能为空";
    public static final String IOT_EMQX_PROTOCOL_IOT_EMQX_PROTOCOL_MESSAGE_2 = "EMQX 协议配置（emqx）不能为空";
    public static final String IOT_EMQX_PROTOCOL_IOT_EMQX_PROTOCOL_MESSAGE_3 = "MQTT 连接超时时间(emqx.connect-timeout-seconds)不能为空";
    public static final String IOT_EMQX_PROTOCOL_START_HTTP_SERVER_MESSAGE = "EMQX HTTP SSL 证书路径(emqx.http.ssl-cert-path)不能为空";
    public static final String IOT_EMQX_PROTOCOL_START_HTTP_SERVER_MESSAGE_2 = "EMQX HTTP SSL 私钥路径(emqx.http.ssl-key-path)不能为空";
    public static final String IOT_EMQX_PROTOCOL_START_HTTP_SERVER_MESSAGE_3 = "HTTP Hook 服务启动失败";
    public static final String IOT_EMQX_PROTOCOL_START_MQTT_CLIENT_MESSAGE = "MQTT Client 启动失败: 连接 Broker 失败";
    public static final String IOT_HTTP_ABSTRACT_HANDLER_BEFORE_HANDLE_MESSAGE = "token 不能为空";
    public static final String IOT_HTTP_AUTH_HANDLER_HANDLE0_MESSAGE = "生成 token 不能为空位";
    public static final String IOT_JSON_SERIALIZER_DESERIALIZE_MESSAGE = "消息解码失败";
    public static final String IOT_LEGACY_HTTP_HANDLER_DECODE_MESSAGE = "属性与事件仅支持 JSON";
    public static final String IOT_LEGACY_HTTP_HANDLER_DECODE_MESSAGE_2 = "缺少 JSON 报文";
    public static final String IOT_LEGACY_HTTP_HANDLER_DECODE_MESSAGE_3 = "缺少属性";
    public static final String IOT_LEGACY_HTTP_HANDLER_DECODE_MESSAGE_4 = "缺少事件数据";
    public static final String IOT_LEGACY_HTTP_HANDLER_VALIDATE_CONFIGURATION_MESSAGE = "旧 HTTP 兼容必须登记设备";
    public static final String IOT_LEGACY_HTTP_HANDLER_VALIDATE_CONFIGURATION_MESSAGE_2 = "旧 HTTP 绑定必须完整且路径和设备编号不能重复";
    public static final String IOT_MESSAGE_SERIALIZER_MANAGER_CREATE_SERIALIZER_MESSAGE = "未知的序列化类型：";
    public static final String IOT_MODBUS_TCP_CLIENT_CONFIG_CONFIG_REFRESH_INTERVAL_MESSAGE = "配置刷新间隔不能为空";
    public static final String IOT_MODBUS_TCP_CLIENT_CONFIG_CONFIG_REFRESH_INTERVAL_MESSAGE_2 = "配置刷新间隔不能小于 1 秒";
    public static final String IOT_MODBUS_TCP_CLIENT_POLL_SCHEDULER_POLL_TASK_MESSAGE = "设备 {} 没有配置 slaveId";
    public static final String IOT_MODBUS_TCP_CLIENT_PROTOCOL_IOT_MODBUS_TCP_CLIENT_PROTOCOL_MESSAGE = "Modbus TCP Client 协议配置（modbusTcpClient）不能为空";
    public static final String IOT_MODBUS_TCP_CLIENT_UTILS_CREATE_READ_REQUEST_MESSAGE = "不支持的功能码: ";
    public static final String IOT_MODBUS_TCP_CLIENT_UTILS_READ_MESSAGE = "Modbus 读取失败 [slaveId=%d, identifier=%s, functionCode=%d, address=%d, count=%d]";
    public static final String IOT_MODBUS_TCP_CLIENT_UTILS_WRITE_MESSAGE = "功能码 ";
    public static final String IOT_MODBUS_TCP_CLIENT_UTILS_WRITE_MESSAGE_2 = " 不支持写操作";
    public static final String IOT_MODBUS_TCP_CLIENT_UTILS_WRITE_MESSAGE_3 = "Modbus 写入失败 [slaveId=%d, identifier=%s, address=%d]";
    public static final String IOT_MODBUS_TCP_SERVER_CONFIG_CUSTOM_FUNCTION_CODE_MESSAGE = "自定义功能码不能为空";
    public static final String IOT_MODBUS_TCP_SERVER_CONFIG_CUSTOM_FUNCTION_CODE_MESSAGE_2 = "自定义功能码不能小于 65";
    public static final String IOT_MODBUS_TCP_SERVER_CONFIG_CUSTOM_FUNCTION_CODE_MESSAGE_3 = "自定义功能码不能大于 72";
    public static final String IOT_MODBUS_TCP_SERVER_CONFIG_REQUEST_CLEANUP_INTERVAL_MESSAGE = "请求清理间隔不能为空";
    public static final String IOT_MODBUS_TCP_SERVER_CONFIG_REQUEST_TIMEOUT_MESSAGE = "请求超时时间不能为空";
    public static final String IOT_MODBUS_TCP_SERVER_DOWNSTREAM_HANDLER_WRITE_PROPERTY_MESSAGE = "连接帧格式不能为空";
    public static final String IOT_MODBUS_TCP_SERVER_POLL_SCHEDULER_POLL_POINT_MESSAGE = "设备 {} 的帧格式不能为空";
    public static final String IOT_MODBUS_TCP_SERVER_POLL_SCHEDULER_POLL_POINT_MESSAGE_2 = "设备 {} 的 slaveId 不能为空";
    public static final String IOT_MODBUS_TCP_SERVER_PROTOCOL_IOT_MODBUS_TCP_SERVER_PROTOCOL_MESSAGE = "Modbus TCP Server 协议配置（modbusTcpServer）不能为空";
    public static final String IOT_MODBUS_TCP_SERVER_PROTOCOL_START_TCP_SERVER_MESSAGE = "[startTcpServer][TCP Server 启动失败]";
    public static final String IOT_MODBUS_TCP_SERVER_UPSTREAM_HANDLER_HANDLE_AUTH_MESSAGE = "认证参数不能为空";
    public static final String IOT_MODBUS_TCP_SERVER_UPSTREAM_HANDLER_HANDLE_AUTH_MESSAGE_2 = "解析设备信息失败";
    public static final String IOT_MODBUS_TCP_SERVER_UPSTREAM_HANDLER_HANDLE_AUTH_MESSAGE_3 = "设备不存在";
    public static final String IOT_MODBUS_TCP_SERVER_UPSTREAM_HANDLER_HANDLE_CUSTOM_FRAME_MESSAGE = "自定义 FC 数据解析失败";
    public static final String IOT_MQTT_CONFIG_MAX_MESSAGE_SIZE_MESSAGE = "最大消息大小不能小于 1024 字节";
    public static final String IOT_MQTT_DOWNSTREAM_HANDLER_HANDLE_MESSAGE = "消息编码结果不能为空";
    public static final String IOT_MQTT_DOWNSTREAM_HANDLER_HANDLE_MESSAGE_2 = "消息方法不能为空";
    public static final String IOT_MQTT_DOWNSTREAM_HANDLER_HANDLE_MESSAGE_3 = "主题不能为空";
    public static final String IOT_MQTT_DOWNSTREAM_HANDLER_HANDLE_MESSAGE_4 = "下行消息发送失败";
    public static final String IOT_MQTT_PROTOCOL_IOT_MQTT_PROTOCOL_MESSAGE = "MQTT 协议配置（mqtt）不能为空";
    public static final String IOT_MQTT_UPSTREAM_HANDLER_HANDLE_BUSINESS_REQUEST_MESSAGE = "产品 Key 不能为空";
    public static final String IOT_MQTT_UPSTREAM_HANDLER_HANDLE_BUSINESS_REQUEST_MESSAGE_2 = "设备名称不能为空";
    public static final String IOT_MQTT_UPSTREAM_HANDLER_HANDLE_BUSINESS_REQUEST_MESSAGE_3 = "无法获取连接信息";
    public static final String IOT_PROTOCOL_MANAGER_CREATE_PROTOCOL_MESSAGE = "[createProtocol][协议实例 %s 的协议类型 %s 暂不支持]";
    public static final String IOT_TCP_CONFIG_KEEP_ALIVE_TIMEOUT_MS_MESSAGE = "心跳超时时间不能为空";
    public static final String IOT_TCP_CONFIG_KEEP_ALIVE_TIMEOUT_MS_MESSAGE_2 = "心跳超时时间必须大于 1000 毫秒";
    public static final String IOT_TCP_CONFIG_MAX_CONNECTIONS_MESSAGE = "最大连接数不能为空";
    public static final String IOT_TCP_CONFIG_MAX_CONNECTIONS_MESSAGE_2 = "最大连接数必须大于 0";
    public static final String IOT_TCP_CONNECTION_MANAGER_REGISTER_CONNECTION_MESSAGE = "连接数已达上限: ";
    public static final String IOT_TCP_DELIMITER_FRAME_CODEC_CREATE_DECODE_PARSER_MESSAGE = "[createDecodeParser][解析异常]";
    public static final String IOT_TCP_DELIMITER_FRAME_CODEC_IOT_TCP_DELIMITER_FRAME_CODEC_MESSAGE = "delimiter 不能为空";
    public static final String IOT_TCP_FIXED_LENGTH_FRAME_CODEC_ENCODE_MESSAGE = "数据长度 %d 超过固定长度 %d";
    public static final String IOT_TCP_FIXED_LENGTH_FRAME_CODEC_IOT_TCP_FIXED_LENGTH_FRAME_CODEC_MESSAGE = "fixedLength 不能为空";
    public static final String IOT_TCP_FRAME_CODEC_FACTORY_CREATE_MESSAGE = "CodecConfig 不能为空";
    public static final String IOT_TCP_FRAME_CODEC_FACTORY_CREATE_MESSAGE_2 = "不支持的 CodecType 类型：";
    public static final String IOT_TCP_LENGTH_FIELD_FRAME_CODEC_CREATE_DECODE_PARSER_MESSAGE = "[createDecodeParser][帧长度异常，length: %d, frameBodyLength: %d]";
    public static final String IOT_TCP_LENGTH_FIELD_FRAME_CODEC_CREATE_DECODE_PARSER_MESSAGE_2 = "[createDecodeParser][消息体不能为空]";
    public static final String IOT_TCP_LENGTH_FIELD_FRAME_CODEC_IOT_TCP_LENGTH_FIELD_FRAME_CODEC_MESSAGE = "lengthFieldOffset 不能为空";
    public static final String IOT_TCP_LENGTH_FIELD_FRAME_CODEC_IOT_TCP_LENGTH_FIELD_FRAME_CODEC_MESSAGE_2 = "lengthFieldLength 不能为空";
    public static final String IOT_TCP_LENGTH_FIELD_FRAME_CODEC_IOT_TCP_LENGTH_FIELD_FRAME_CODEC_MESSAGE_3 = "lengthAdjustment 不能为空";
    public static final String IOT_TCP_LENGTH_FIELD_FRAME_CODEC_IOT_TCP_LENGTH_FIELD_FRAME_CODEC_MESSAGE_4 = "initialBytesToStrip 不能为空";
    public static final String IOT_TCP_LENGTH_FIELD_FRAME_CODEC_READ_LENGTH_MESSAGE = "不支持的长度字段长度: ";
    public static final String IOT_TCP_PROTOCOL_IOT_TCP_PROTOCOL_MESSAGE = "TCP 协议配置（tcp）不能为空";
    public static final String IOT_TCP_PROTOCOL_IOT_TCP_PROTOCOL_MESSAGE_2 = "TCP 拆包配置（tcp.codec）不能为空";
    public static final String IOT_TCP_PROTOCOL_IOT_TCP_PROTOCOL_MESSAGE_3 = "不支持的序列化类型：";
    public static final String IOT_TCP_UPSTREAM_HANDLER_HANDLE_REGISTER_REQUEST_MESSAGE = "注册参数不能为空";
    public static final String IOT_TCP_UPSTREAM_HANDLER_IOT_TCP_UPSTREAM_HANDLER_MESSAGE = "TCP FrameCodec 必须配置";
    public static final String IOT_TCP_UPSTREAM_HANDLER_IOT_TCP_UPSTREAM_HANDLER_MESSAGE_2 = "消息序列化器必须配置";
    public static final String IOT_TCP_UPSTREAM_HANDLER_IOT_TCP_UPSTREAM_HANDLER_MESSAGE_3 = "连接管理器不能为空";
    public static final String IOT_UDP_CONFIG_MAX_SESSIONS_MESSAGE = "最大会话数不能为空";
    public static final String IOT_UDP_CONFIG_MAX_SESSIONS_MESSAGE_2 = "最大会话数必须大于 0";
    public static final String IOT_UDP_CONFIG_RECEIVE_BUFFER_SIZE_MESSAGE = "接收缓冲区大小不能为空";
    public static final String IOT_UDP_CONFIG_RECEIVE_BUFFER_SIZE_MESSAGE_2 = "接收缓冲区大小必须大于 1024 字节";
    public static final String IOT_UDP_CONFIG_SEND_BUFFER_SIZE_MESSAGE = "发送缓冲区大小不能为空";
    public static final String IOT_UDP_CONFIG_SEND_BUFFER_SIZE_MESSAGE_2 = "发送缓冲区大小必须大于 1024 字节";
    public static final String IOT_UDP_CONFIG_SESSION_TIMEOUT_MS_MESSAGE = "会话超时时间不能为空";
    public static final String IOT_UDP_CONFIG_SESSION_TIMEOUT_MS_MESSAGE_2 = "会话超时时间必须大于 1000 毫秒";
    public static final String IOT_UDP_PROTOCOL_IOT_UDP_PROTOCOL_MESSAGE = "UDP 协议配置（udp）不能为空";
    public static final String IOT_UDP_SESSION_MANAGER_REGISTER_SESSION_MESSAGE = "会话数已达上限: ";
    public static final String IOT_UDP_UPSTREAM_HANDLER_IOT_UDP_UPSTREAM_HANDLER_MESSAGE = "会话管理器不能为空";
    public static final String IOT_WEB_SOCKET_CONFIG_IDLE_TIMEOUT_SECONDS_MESSAGE = "空闲超时时间不能为空";
    public static final String IOT_WEB_SOCKET_CONFIG_MAX_FRAME_SIZE_MESSAGE = "最大帧大小不能为空";
    public static final String IOT_WEB_SOCKET_CONFIG_PATH_MESSAGE = "WebSocket 路径不能为空";
    public static final String IOT_WEB_SOCKET_PROTOCOL_IOT_WEB_SOCKET_PROTOCOL_MESSAGE = "WebSocket 协议配置（websocket）不能为空";
    public static final String IOT_WEB_SOCKET_UPSTREAM_HANDLER_PROCESS_MESSAGE_MESSAGE = "消息反序列化失败";
    public static final String IOT_WEB_SOCKET_UPSTREAM_HANDLER_PROCESS_MESSAGE_MESSAGE_2 = "method 不能为空";

    public static final String PROTOCOL_PROPERTIES_ENABLED_MESSAGE = "是否启用不能为空";
    public static final String PROTOCOL_PROPERTIES_ID_MESSAGE = "协议实例 ID 不能为空";
    public static final String PROTOCOL_PROPERTIES_PORT_MESSAGE = "服务端口不能为空";
    public static final String PROTOCOL_PROPERTIES_PROTOCOL_MESSAGE = "协议类型不能为空";

    public static final String RPC_PROPERTIES_CONNECT_TIMEOUT_MESSAGE = "连接超时时间不能为空";
    public static final String RPC_PROPERTIES_READ_TIMEOUT_MESSAGE = "读取超时时间不能为空";
    public static final String RPC_PROPERTIES_URL_MESSAGE = "主程序 API 地址不能为空";

    public static final String SSL_CONFIG_SSL_CERT_PATH_MESSAGE = "SSL 证书路径不能为空";
    public static final String SSL_CONFIG_SSL_KEY_PATH_MESSAGE = "SSL 私钥路径不能为空";
    public static final String SSL_CONFIG_SSL_MESSAGE = "是否启用 SSL 不能为空";

    public static final String TOKEN_PROPERTIES_EXPIRATION_MESSAGE = "令牌有效期不能为空";
    public static final String TOKEN_PROPERTIES_SECRET_MESSAGE = "密钥不能为空";

    public static final String W610_SESSION_ACCEPT_MESSAGE = "接收缓存超限";
    public static final String W610_SESSION_ACCEPT_MESSAGE_2 = "未知心跳帧";
    public static final String W610_SESSION_ACCEPT_MESSAGE_3 = "不是受支持的 RTU 读应答";
    public static final String W610_SESSION_ACCEPT_MESSAGE_4 = "应答必须包含 20 个寄存器";
    public static final String W610_SESSION_ACCEPT_MESSAGE_5 = "CRC 校验失败";
    public static final String W610_SESSION_BEGIN_MESSAGE = "已有请求或未完成帧，禁止重叠轮询";
    public static final String W610_SESSION_BEGIN_MESSAGE_2 = "请求编号和超时必须有效";
    public static final String W610_SESSION_ENSURE_LIVE_MESSAGE = "会话已失效，必须重新连接";
    public static final String W610_SESSION_ENSURE_LIVE_MESSAGE_2 = "读请求超时，必须重新连接";
    public static final String W610_SESSION_W610_SESSION_MESSAGE = "从站地址必须在 1 至 247 之间";
    public static final String W610_TCP_PROTOCOL_RESOLVE_MESSAGE = "W610 租户、设备、产品与 TCP 协议必须匹配权威设备信息";
    public static final String W610_TCP_PROTOCOL_VALIDATE_CONFIGURATION_MESSAGE = "W610 必须核实受控入口、设备映射和请求超时";
    public static final String W610_TCP_PROTOCOL_VALIDATE_CONFIGURATION_MESSAGE_2 = "W610 连接映射不得重复或使用未核实的周期";

    public static final String WILL_QOS_MESSAGE = "遗嘱消息 QoS 不能小于 0";
    public static final String WILL_QOS_MESSAGE_2 = "遗嘱消息 QoS 不能大于 2";

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotModbusTcpClientUtilsWriteMessage(String value0) {
        return IOT_MODBUS_TCP_CLIENT_UTILS_WRITE_MESSAGE + value0 + IOT_MODBUS_TCP_CLIENT_UTILS_WRITE_MESSAGE_2;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotModbusTcpClientUtilsCreateReadRequestMessage(String value0) {
        return IOT_MODBUS_TCP_CLIENT_UTILS_CREATE_READ_REQUEST_MESSAGE + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotModbusTcpClientUtilsCreateReadRequestMessage2(String value0) {
        return IOT_MODBUS_TCP_CLIENT_UTILS_CREATE_READ_REQUEST_MESSAGE + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotModbusTcpClientUtilsCreateReadRequestMessage3(String value0) {
        return IOT_MODBUS_TCP_CLIENT_UTILS_CREATE_READ_REQUEST_MESSAGE + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotTcpProtocolIotTcpProtocolMessage3(String value0) {
        return IOT_TCP_PROTOCOL_IOT_TCP_PROTOCOL_MESSAGE_3 + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotTcpFrameCodecFactoryCreateMessage2(String value0) {
        return IOT_TCP_FRAME_CODEC_FACTORY_CREATE_MESSAGE_2 + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotTcpLengthFieldFrameCodecReadLengthMessage(String value0) {
        return IOT_TCP_LENGTH_FIELD_FRAME_CODEC_READ_LENGTH_MESSAGE + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotTcpLengthFieldFrameCodecReadLengthMessage2(String value0) {
        return IOT_TCP_LENGTH_FIELD_FRAME_CODEC_READ_LENGTH_MESSAGE + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotTcpConnectionManagerRegisterConnectionMessage(String value0) {
        return IOT_TCP_CONNECTION_MANAGER_REGISTER_CONNECTION_MESSAGE + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotTcpProtocolIotTcpProtocolMessage32(String value0) {
        return IOT_TCP_PROTOCOL_IOT_TCP_PROTOCOL_MESSAGE_3 + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotUdpSessionManagerRegisterSessionMessage(String value0) {
        return IOT_UDP_SESSION_MANAGER_REGISTER_SESSION_MESSAGE + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotTcpProtocolIotTcpProtocolMessage33(String value0) {
        return IOT_TCP_PROTOCOL_IOT_TCP_PROTOCOL_MESSAGE_3 + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotMessageSerializerManagerCreateSerializerMessage(String value0) {
        return IOT_MESSAGE_SERIALIZER_MANAGER_CREATE_SERIALIZER_MESSAGE + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotBinarySerializerSerializeMessage2(String value0) {
        return IOT_BINARY_SERIALIZER_SERIALIZE_MESSAGE_2 + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotBinarySerializerDeserializeMessage3(String value0) {
        return IOT_BINARY_SERIALIZER_DESERIALIZE_MESSAGE_3 + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotBinarySerializerDeserializeMessage4(String value0) {
        return IOT_BINARY_SERIALIZER_DESERIALIZE_MESSAGE_4 + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotBinarySerializerDeserializeMessage5(String value0) {
        return IOT_BINARY_SERIALIZER_DESERIALIZE_MESSAGE_5 + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotBinarySerializerDeserializeMessage6(String value0, String value1) {
        return IOT_BINARY_SERIALIZER_DESERIALIZE_MESSAGE_6 + value0 + IOT_BINARY_SERIALIZER_DESERIALIZE_MESSAGE_7 + value1;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotBinarySerializerDeserializeMessage8(String value0) {
        return IOT_BINARY_SERIALIZER_DESERIALIZE_MESSAGE_8 + value0;
    }

    // 补齐校验注解默认值及错误分类消费者。
    public static final String IOT_COAP_UPSTREAM_HANDLER_HANDLE0_MESSAGE = "method 不匹配";

    // 补齐校验注解默认值及错误分类消费者。
    public static final String GB_SIP_ENGINE_COMMAND_MESSAGE_9 = "信令构建或发送失败";
    public static final String GB_SIP_ENGINE_PROCESS_RESPONSE_MESSAGE_2 = "设备拒绝信令";
    public static final String GB_SIP_ENGINE_PROCESS_RESPONSE_MESSAGE_3 = "信令响应处理失败";

    // 补齐校验注解默认值及错误分类消费者。
    public static final String IOT_CAMERA_HTTP_HANDLER_HANDLE_MESSAGE = "相机未登记";
    public static final String IOT_CAMERA_HTTP_HANDLER_HANDLE_MESSAGE_2 = "相机认证失败";
    public static final String IOT_CAMERA_HTTP_HANDLER_HANDLE_MESSAGE_3 = "相机旧协议身份不符";
    public static final String IOT_CAMERA_HTTP_HANDLER_HANDLE_MESSAGE_4 = "无法确认相机归属";
    public static final String IOT_CAMERA_HTTP_HANDLER_HANDLE_MESSAGE_5 = "图片暂时无法受理";
    public static final String IOT_CAMERA_HTTP_HANDLER_HANDLE_MESSAGE_6 = "相机报文格式错误";
    public static final String IOT_CAMERA_HTTP_HANDLER_HANDLE_MESSAGE_7 = "消息暂时无法受理";

    // 补齐校验注解默认值及错误分类消费者。
    public static final String IOT_LEGACY_HTTP_HANDLER_HANDLE_MESSAGE = "设备路径未登记";
    public static final String IOT_LEGACY_HTTP_HANDLER_HANDLE_MESSAGE_2 = "设备认证失败";
    public static final String IOT_LEGACY_HTTP_HANDLER_HANDLE_MESSAGE_3 = "无法确认设备归属";
    public static final String IOT_LEGACY_HTTP_HANDLER_HANDLE_MESSAGE_4 = "设备绑定已失效";
    public static final String IOT_LEGACY_HTTP_HANDLER_HANDLE_MESSAGE_5 = "旧协议报文格式错误";

    // 补齐校验注解默认值及错误分类消费者。
    public static final String IOT_MQTT_UPSTREAM_HANDLER_HANDLE_BUSINESS_REQUEST_MESSAGE_4 = "产品 Key 不匹配";
    public static final String IOT_MQTT_UPSTREAM_HANDLER_HANDLE_BUSINESS_REQUEST_MESSAGE_5 = "设备名称不匹配";

    // 补齐校验注解默认值及错误分类消费者。
    public static final String IOT_TCP_UPSTREAM_HANDLER_HANDLE_BUSINESS_REQUEST_MESSAGE = "设备未认证，无法处理业务消息";

    // 补齐校验注解默认值及错误分类消费者。
    public static final String IOT_UDP_UPSTREAM_HANDLER_HANDLE_BUSINESS_REQUEST_MESSAGE = "请先进行认证";
    public static final String IOT_UDP_UPSTREAM_HANDLER_HANDLE_BUSINESS_REQUEST_MESSAGE_2 = "token 无效或已过期";

    // 补齐校验注解默认值及错误分类消费者。
    public static final String CONNECTION_START_MESSAGE = "连接异常";
    public static final String CONNECTION_START_MESSAGE_2 = "拆包或应答校验失败";
    public static final String CONNECTION_START_MESSAGE_3 = "请求超时";
    public static final String CONNECTION_POLL_MESSAGE = "权威绑定查询失败";
    public static final String CONNECTION_POLL_MESSAGE_2 = "读请求发送失败";
    public static final String CONNECTION_POLL_MESSAGE_3 = "轮询状态无效";
}

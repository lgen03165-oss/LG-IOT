package com.mlr.module.iot.constants;

/**
 * 本模块既有稳定异常码、错误响应和校验消息的唯一常量入口。
 * <p>保留原码值与文案；HTTP状态、异常类型和恢复语义由原边界维护。
 * 仅依赖JDK，字符串常量也适用于校验注解的编译期引用。</p>
 */
public final class ErrorCodeConstants {
    private ErrorCodeConstants() {}

    public static final String IOT_ALERT_CONFIG_MAPPER_SELECT_LIST_BY_SCENE_RULE_ID_AND_STATUS_MESSAGE = "scene_rule_ids";
    public static final String IOT_ALERT_CONFIG_SAVE_REQ_VO_LEVEL_MESSAGE = "告警级别不能为空";
    public static final String IOT_ALERT_CONFIG_SAVE_REQ_VO_NAME_MESSAGE = "配置名称不能为空";
    public static final String IOT_ALERT_CONFIG_SAVE_REQ_VO_RECEIVE_TYPES_MESSAGE = "接收的类型数组不能为空";
    public static final String IOT_ALERT_CONFIG_SAVE_REQ_VO_RECEIVE_USER_IDS_MESSAGE = "接收的用户编号数组不能为空";
    public static final String IOT_ALERT_CONFIG_SAVE_REQ_VO_SCENE_RULE_IDS_MESSAGE = "关联的场景联动规则编号数组不能为空";
    public static final String IOT_ALERT_CONFIG_SAVE_REQ_VO_STATUS_MESSAGE = "配置状态不能为空";
    public static final String IOT_ALERT_RECORD_PROCESS_REQ_VO_ID_MESSAGE = "记录编号不能为空";
    public static final String IOT_ALERT_RECORD_SERVICE_SCENE_RULE_ID_MESSAGE = "场景规则编号不能为空";
    public static final String IOT_CAMERA_IMAGE_SERVICE_UPLOAD_MESSAGE = "图片上传必须指定目标租户与相机";
    public static final String IOT_CAMERA_IMAGE_SERVICE_UPLOAD_MESSAGE_2 = "目标租户相机不存在";
    public static final String IOT_CAMERA_IMAGE_SERVICE_UPLOAD_MESSAGE_3 = "相机产品不存在或已停用HTTP协议";
    public static final String IOT_CAMERA_IMAGE_SERVICE_UPLOAD_MESSAGE_4 = "相机接入配置未启用或不匹配";
    public static final String IOT_CAMERA_IMAGE_SERVICE_VALIDATE_MESSAGE = "相机图片大小必须在1字节至5MiB之间";
    public static final String IOT_CAMERA_IMAGE_SERVICE_VALIDATE_MESSAGE_2 = "相机图片必须为有效JPEG或PNG";
    public static final String IOT_CAMERA_IMAGE_SERVICE_VALIDATE_MESSAGE_3 = "相机图片仅支持JPEG或PNG";
    public static final String IOT_CAMERA_IMAGE_SERVICE_VALIDATE_MESSAGE_4 = "相机图片尺寸超过限制或图像无效";
    public static final String IOT_CAMERA_IMAGE_SERVICE_VALIDATE_MESSAGE_5 = "相机图片内容损坏或不受支持";
    public static final String IOT_DATA_RULE_CACHEABLE_ACTION_EXECUTE_MESSAGE = "类型({})不匹配";
    public static final String IOT_DATA_RULE_MAPPER_SELECT_LIST_BY_SINK_ID_MESSAGE = "sink_ids";
    public static final String IOT_DATA_RULE_SAVE_REQ_VO_NAME_MESSAGE = "数据流转规则名称不能为空";
    public static final String IOT_DATA_RULE_SAVE_REQ_VO_SINK_IDS_MESSAGE = "数据目的编号数组不能为空";
    public static final String IOT_DATA_RULE_SAVE_REQ_VO_SOURCE_CONFIGS_MESSAGE = "数据源配置数组不能为空";
    public static final String IOT_DATA_RULE_SAVE_REQ_VO_STATUS_MESSAGE = "数据流转规则状态不能为空";
    public static final String IOT_DATA_SINK_SAVE_REQ_VO_CONFIG_MESSAGE = "数据目的配置不能为空";
    public static final String IOT_DATA_SINK_SAVE_REQ_VO_NAME_MESSAGE = "数据目的名称不能为空";
    public static final String IOT_DATA_SINK_SAVE_REQ_VO_STATUS_MESSAGE = "数据目的状态不能为空";
    public static final String IOT_DATA_SINK_SAVE_REQ_VO_TYPE_MESSAGE = "数据目的类型不能为空";
    public static final String IOT_DEVICE_AUTH_INFO_RESP_VO_CLIENT_ID_MESSAGE = "客户端 ID 不能为空";
    public static final String IOT_DEVICE_AUTH_INFO_RESP_VO_PASSWORD_MESSAGE = "密码不能为空";
    public static final String IOT_DEVICE_AUTH_INFO_RESP_VO_USERNAME_MESSAGE = "用户名不能为空";
    public static final String IOT_DEVICE_BIND_GATEWAY_REQ_VO_GATEWAY_ID_MESSAGE = "网关设备编号不能为空";
    public static final String IOT_DEVICE_BIND_GATEWAY_REQ_VO_SUB_IDS_MESSAGE = "子设备编号列表不能为空";
    public static final String IOT_DEVICE_BY_PRODUCT_KEY_AND_NAMES_REQ_VO_DEVICE_NAMES_MESSAGE = "设备名称列表不能为空";
    public static final String IOT_DEVICE_BY_PRODUCT_KEY_AND_NAMES_REQ_VO_PRODUCT_KEY_MESSAGE = "产品标识不能为空";
    public static final String IOT_DEVICE_GROUP_SAVE_REQ_VO_NAME_MESSAGE = "分组名字不能为空";
    public static final String IOT_DEVICE_GROUP_SAVE_REQ_VO_STATUS_MESSAGE = "分组状态不能为空";
    public static final String IOT_DEVICE_IMPORT_EXCEL_VO_DEVICE_NAME_MESSAGE = "设备名称不能为空";
    public static final String IOT_DEVICE_MAPPER_SELECT_PAGE_MESSAGE = "group_ids";
    public static final String IOT_DEVICE_MESSAGE_PAGE_REQ_VO_DEVICE_ID_MESSAGE = "设备编号不能为空";
    public static final String IOT_DEVICE_MESSAGE_PAGE_REQ_VO_TIMES_MESSAGE = "请选择时间范围";
    public static final String IOT_DEVICE_MESSAGE_SEND_REQ_VO_METHOD_MESSAGE = "请求方法不能为空";
    public static final String IOT_DEVICE_MESSAGE_SERVICE_IMPL_HANDLE_UPSTREAM_DEVICE_MESSAGE0_MESSAGE = "设备状态不能为空";
    public static final String IOT_DEVICE_MODBUS_CONFIG_SAVE_REQ_VO_SLAVE_ID_MESSAGE = "从站地址不能为空";
    public static final String IOT_DEVICE_MODBUS_CONFIG_SAVE_REQ_VO_STATUS_MESSAGE = "状态不能为空";
    public static final String IOT_DEVICE_MODBUS_CONFIG_SERVICE_IMPL_SAVE_DEVICE_MODBUS_CONFIG_MESSAGE = "产品不存在";
    public static final String IOT_DEVICE_MODBUS_CONFIG_SERVICE_IMPL_VALIDATE_MODBUS_CONFIG_BY_PROTOCOL_TYPE_MESSAGE = "Client 模式下，IP 地址不能为空";
    public static final String IOT_DEVICE_MODBUS_CONFIG_SERVICE_IMPL_VALIDATE_MODBUS_CONFIG_BY_PROTOCOL_TYPE_MESSAGE_2 = "Client 模式下，端口不能为空";
    public static final String IOT_DEVICE_MODBUS_CONFIG_SERVICE_IMPL_VALIDATE_MODBUS_CONFIG_BY_PROTOCOL_TYPE_MESSAGE_3 = "Client 模式下，连接超时时间不能为空";
    public static final String IOT_DEVICE_MODBUS_CONFIG_SERVICE_IMPL_VALIDATE_MODBUS_CONFIG_BY_PROTOCOL_TYPE_MESSAGE_4 = "Client 模式下，重试间隔不能为空";
    public static final String IOT_DEVICE_MODBUS_CONFIG_SERVICE_IMPL_VALIDATE_MODBUS_CONFIG_BY_PROTOCOL_TYPE_MESSAGE_5 = "Server 模式下，工作模式不能为空";
    public static final String IOT_DEVICE_MODBUS_CONFIG_SERVICE_IMPL_VALIDATE_MODBUS_CONFIG_BY_PROTOCOL_TYPE_MESSAGE_6 = "Server 模式下，数据帧格式不能为空";
    public static final String IOT_DEVICE_MODBUS_POINT_SAVE_REQ_VO_BYTE_ORDER_MESSAGE = "字节序不能为空";
    public static final String IOT_DEVICE_MODBUS_POINT_SAVE_REQ_VO_FUNCTION_CODE_MESSAGE = "Modbus 功能码不能为空";
    public static final String IOT_DEVICE_MODBUS_POINT_SAVE_REQ_VO_RAW_DATA_TYPE_MESSAGE = "原始数据类型不能为空";
    public static final String IOT_DEVICE_MODBUS_POINT_SAVE_REQ_VO_REGISTER_ADDRESS_MESSAGE = "寄存器起始地址不能为空";
    public static final String IOT_DEVICE_MODBUS_POINT_SAVE_REQ_VO_THING_MODEL_ID_MESSAGE = "物模型属性编号不能为空";
    public static final String IOT_DEVICE_PROPERTY_CONTROLLER_GET_LATEST_DEVICE_PROPERTIES_MESSAGE = "设备不存在";
    public static final String IOT_DEVICE_PROPERTY_CONTROLLER_GET_LATEST_DEVICE_PROPERTIES_MESSAGE_2 = "属性不能为空";
    public static final String IOT_DEVICE_PROPERTY_HISTORY_LIST_REQ_VO_IDENTIFIER_MESSAGE = "属性标识符不能为空";
    public static final String IOT_DEVICE_SAVE_REQ_VO_LATITUDE_MESSAGE = "纬度范围为 -90 到 90";
    public static final String IOT_DEVICE_SAVE_REQ_VO_LONGITUDE_MESSAGE = "经度范围为 -180 到 180";
    public static final String IOT_DEVICE_SERVICE_IMPL_VALIDATE_CAMERA_EXTERNAL_ID_MESSAGE = "该租户已存在相同外部编号的启用HTTP相机";
    public static final String IOT_DEVICE_UPDATE_GROUP_REQ_VO_GROUP_IDS_MESSAGE = "分组编号列表不能为空";
    public static final String IOT_DEVICE_UPDATE_GROUP_REQ_VO_IDS_MESSAGE = "设备编号列表不能为空";
    public static final String IOT_HTTP_CAMERA_CONFIG_CAMERA_MESSAGE = "HTTP相机配置必须是JSON对象";
    public static final String IOT_HTTP_CAMERA_CONFIG_NORMALIZE_MESSAGE = "相机配置损坏，请修复原始配置后再保存";
    public static final String IOT_HTTP_CAMERA_CONFIG_NORMALIZE_MESSAGE_2 = "HTTP相机配置字段必须为字符串：";
    public static final String IOT_HTTP_CAMERA_CONFIG_NORMALIZE_MESSAGE_3 = "HTTP相机启用状态必须为布尔值";
    public static final String IOT_HTTP_CAMERA_CONFIG_NORMALIZE_MESSAGE_4 = "不支持的HTTP相机适配器";
    public static final String IOT_HTTP_CAMERA_CONFIG_NORMALIZE_MESSAGE_5 = "不支持的HTTP相机认证方式";
    public static final String IOT_HTTP_CAMERA_CONFIG_NORMALIZE_MESSAGE_6 = "HTTP相机外部编号须为1至128位字母、数字、下划线或连字符";
    public static final String IOT_HTTP_CAMERA_CONFIG_NORMALIZE_MESSAGE_7 = "HTTP相机来源必须是IP地址";
    public static final String IOT_HTTP_CAMERA_CONFIG_NORMALIZE_MESSAGE_8 = "HTTP相机令牌长度必须为16至256字符";
    public static final String IOT_HTTP_CAMERA_CONFIG_PARSE_MESSAGE = "设备配置必须是JSON对象";
    public static final String IOT_HTTP_DATA_SINK_ACTION_EXECUTE_MESSAGE = "配置({})不能为空";
    public static final String IOT_OTA_FIRMWARE_CREATE_REQ_VO_FILE_URL_MESSAGE = "固件文件 URL 不能为空";
    public static final String IOT_OTA_FIRMWARE_CREATE_REQ_VO_NAME_MESSAGE = "固件名称不能为空";
    public static final String IOT_OTA_FIRMWARE_CREATE_REQ_VO_PRODUCT_ID_MESSAGE = "产品编号不能为空";
    public static final String IOT_OTA_FIRMWARE_CREATE_REQ_VO_VERSION_MESSAGE = "版本号不能为空";
    public static final String IOT_OTA_FIRMWARE_SERVICE_IMPL_CREATE_OTA_FIRMWARE_MESSAGE = "计算文件签名失败: ";
    public static final String IOT_OTA_FIRMWARE_UPDATE_REQ_VO_ID_MESSAGE = "固件编号不能为空";
    public static final String IOT_OTA_TASK_CREATE_REQ_VO_DEVICE_SCOPE_MESSAGE = "升级范围不能为空";
    public static final String IOT_OTA_TASK_CREATE_REQ_VO_NAME_MESSAGE = "任务名称不能为空";
    public static final String IOT_OTA_TASK_RECORD_SERVICE_IMPL_PUSH_OTA_TASK_RECORD_MESSAGE = "更新设备记录({})状态失败";
    public static final String IOT_OTA_TASK_RECORD_SERVICE_IMPL_UPDATE_OTA_RECORD_PROGRESS_MESSAGE = "version 不能为空";
    public static final String IOT_OTA_TASK_RECORD_SERVICE_IMPL_UPDATE_OTA_RECORD_PROGRESS_MESSAGE_2 = "status 不能为空";
    public static final String IOT_OTA_TASK_RECORD_SERVICE_IMPL_UPDATE_OTA_RECORD_PROGRESS_MESSAGE_3 = "status 状态不正确";
    public static final String IOT_OTA_TASK_RECORD_SERVICE_IMPL_UPDATE_OTA_RECORD_PROGRESS_MESSAGE_4 = "progress 不能为空";
    public static final String IOT_OTA_TASK_RECORD_SERVICE_IMPL_UPDATE_OTA_RECORD_PROGRESS_MESSAGE_5 = "progress 必须在 0-100 之间";
    public static final String IOT_OTA_TASK_SERVICE_IMPL_VALIDATE_OTA_TASK_DEVICE_SCOPE_MESSAGE = "不支持的设备范围：";
    public static final String IOT_PRODUCT_CATEGORY_SAVE_REQ_VO_NAME_MESSAGE = "分类名字不能为空";
    public static final String IOT_PRODUCT_CATEGORY_SAVE_REQ_VO_STATUS_MESSAGE = "分类状态不能为空";
    public static final String IOT_PRODUCT_SAVE_REQ_VO_CATEGORY_ID_MESSAGE = "产品分类编号不能为空";
    public static final String IOT_PRODUCT_SAVE_REQ_VO_DEVICE_TYPE_MESSAGE = "设备类型不能为空";
    public static final String IOT_PRODUCT_SAVE_REQ_VO_NAME_MESSAGE = "产品名称不能为空";
    public static final String IOT_PRODUCT_SAVE_REQ_VO_PROTOCOL_TYPE_MESSAGE = "协议类型不能为空";
    public static final String IOT_PRODUCT_SAVE_REQ_VO_REGISTER_ENABLED_MESSAGE = "是否开启动态注册不能为空";
    public static final String IOT_PRODUCT_SAVE_REQ_VO_SERIALIZE_TYPE_MESSAGE = "序列化类型不能为空";
    public static final String IOT_REDIS_RULE_ACTION_EXECUTE_MESSAGE = "不支持的 Redis 数据结构类型: ";
    public static final String IOT_SCENE_RULE_SAVE_REQ_VO_ACTIONS_MESSAGE = "执行器数组不能为空";
    public static final String IOT_SCENE_RULE_SAVE_REQ_VO_NAME_MESSAGE = "场景名称不能为空";
    public static final String IOT_SCENE_RULE_SAVE_REQ_VO_STATUS_MESSAGE = "场景状态不能为空";
    public static final String IOT_SCENE_RULE_SAVE_REQ_VO_TRIGGERS_MESSAGE = "触发器数组不能为空";
    public static final String IOT_SCENE_RULE_TIME_HELPER_PARSE_TIME_MESSAGE = "时间字符串不能为空";
    public static final String IOT_SCENE_RULE_TIME_HELPER_PARSE_TIME_MESSAGE_2 = "时间格式长度不正确，期望 HH:mm 或 HH:mm:ss 格式";
    public static final String IOT_SCENE_RULE_TIME_HELPER_PARSE_TIME_MESSAGE_3 = "时间格式无效: ";
    public static final String IOT_SCENE_RULE_UPDATE_STATUS_REQ_VO_ID_MESSAGE = "场景联动编号不能为空";
    public static final String IOT_TCP_CLIENT_SEND_MESSAGE_MESSAGE = "TCP 客户端未连接";
    public static final String IOT_TCP_DATA_RULE_ACTION_INIT_PRODUCER_MESSAGE = "TCP 服务器地址不能为空";
    public static final String IOT_TCP_DATA_RULE_ACTION_INIT_PRODUCER_MESSAGE_2 = "TCP 服务器端口无效";
    public static final String IOT_THING_MODEL_SAVE_REQ_VO_IDENTIFIER_MESSAGE = "功能标识不能为空";
    public static final String IOT_THING_MODEL_SAVE_REQ_VO_NAME_MESSAGE = "功能名称不能为空";
    public static final String IOT_THING_MODEL_SAVE_REQ_VO_PRODUCT_ID_MESSAGE = "产品ID不能为空";
    public static final String IOT_THING_MODEL_SAVE_REQ_VO_TYPE_MESSAGE = "功能类型不能为空";
    public static final String IOT_TIMESERIES_CONFIGURATION_IOT_TIMESERIES_CONFIGURATION_MESSAGE = "配置 {} 的值({}) 不支持，只能是 {} 或 {}";
    public static final String IOT_TIMESERIES_CONFIGURATION_PROPERTY_PREFIX_MESSAGE = "mlr.iot.timeseries";
    public static final String IOT_TIMESERIES_CONFIGURATION_PROPERTY_TYPE_MESSAGE = ".type";
    public static final String IOT_TIMESERIES_CONFIGURATION_TYPE_POSTGRESQL_MESSAGE = "postgresql";
    public static final String IOT_TIMESERIES_CONFIGURATION_TYPE_TDENGINE_MESSAGE = "tdengine";
    public static final String IOT_WEB_SOCKET_CLIENT_CONNECT_MESSAGE = "WebSocket 连接超时或失败，服务器地址: ";
    public static final String IOT_WEB_SOCKET_CLIENT_SEND_MESSAGE_MESSAGE = "WebSocket 客户端未连接";
    public static final String IOT_WEB_SOCKET_CLIENT_SEND_MESSAGE_MESSAGE_2 = "WebSocket 发送消息失败，消息队列已满或连接已关闭";
    public static final String IOT_WEB_SOCKET_DATA_RULE_ACTION_INIT_PRODUCER_MESSAGE = "WebSocket 服务器地址不能为空";
    public static final String IOT_WEB_SOCKET_DATA_RULE_ACTION_INIT_PRODUCER_MESSAGE_2 = "WebSocket 服务器地址必须以 ws:// 或 wss:// 开头";
    public static final String IOT_WEB_SOCKET_DATA_RULE_ACTION_RECONNECT_WITH_LOCK_MESSAGE = "获取 WebSocket 重连锁超时，服务器: ";
    public static final String IOT_WEB_SOCKET_DATA_RULE_ACTION_RECONNECT_WITH_LOCK_MESSAGE_2 = "获取 WebSocket 重连锁被中断，服务器: ";

    public static final String IO_TDEVICE_API_IMPL_GET_CAMERA_DEVICE_MESSAGE = "相机查询必须指定目标租户与外部编号";
    public static final String IO_TDEVICE_API_IMPL_GET_CAMERA_DEVICE_MESSAGE_2 = "相机身份配置损坏";
    public static final String IO_TDEVICE_API_IMPL_GET_CAMERA_DEVICE_MESSAGE_3 = "相机身份配置失效";
    public static final String IO_TDEVICE_API_IMPL_GET_CAMERA_DEVICE_MESSAGE_4 = "相机外部编号不唯一";
    public static final String IO_TDEVICE_API_IMPL_GET_CAMERA_DEVICE_MESSAGE_5 = "相机产品配置失效";
    public static final String IO_TDEVICE_API_IMPL_GET_DEVICE_MESSAGE = "权威设备查询必须指定目标租户，并提供设备编号或产品标识与设备名";
    public static final String IO_TDEVICE_API_IMPL_REQUIRE_VERIFIED_CAMERA_GATEWAY_MESSAGE = "相机RPC必须通过内部签名验证";
    public static final String IO_TDEVICE_API_IMPL_REQUIRE_VERIFIED_CAMERA_GATEWAY_MESSAGE_2 = "相机RPC仅允许设备网关调用";

    public static final String POSTGRES_DEVICE_PROPERTY_STORE_WRITE_VALUE_MESSAGE = "属性值无法序列化为 JSON：";

    public static final String SOURCE_CONFIG_METHOD_MESSAGE = "消息方法不能为空";

    public static final String THING_MODEL_ARRAY_DATA_SPECS_CHILD_DATA_TYPE_MESSAGE = "数组元素的数据类型不能为空";
    public static final String THING_MODEL_ARRAY_DATA_SPECS_CHILD_DATA_TYPE_MESSAGE_2 = "数组元素的数据类型必须为：struct、int、float、double 或 text";
    public static final String THING_MODEL_ARRAY_DATA_SPECS_SIZE_MESSAGE = "数组元素个数不能为空";
    public static final String THING_MODEL_BOOL_OR_ENUM_DATA_SPECS_NAME_MESSAGE = "枚举项的名称不能为空";
    public static final String THING_MODEL_BOOL_OR_ENUM_DATA_SPECS_NAME_MESSAGE_2 = "枚举项的名称只能包含中文、大小写英文字母、数字、下划线和短划线，必须以中文、英文字母或数字开头，长度不超过 20 个字符";
    public static final String THING_MODEL_BOOL_OR_ENUM_DATA_SPECS_VALUE_MESSAGE = "枚举值不能为空";
    public static final String THING_MODEL_DATE_OR_TEXT_DATA_SPECS_LENGTH_MESSAGE = "数据长度不能超过 2048";
    public static final String THING_MODEL_EVENT_IDENTIFIER_MESSAGE = "事件标识符不能为空";
    public static final String THING_MODEL_EVENT_IDENTIFIER_MESSAGE_2 = "事件标识符只能由字母、数字和下划线组成，必须以字母开头，长度不超过 32 个字符";
    public static final String THING_MODEL_EVENT_NAME_MESSAGE = "事件名称不能为空";
    public static final String THING_MODEL_EVENT_TYPE_MESSAGE = "事件类型不能为空";
    public static final String THING_MODEL_NUMERIC_DATA_SPEC_MAX_MESSAGE = "最大值不能为空";
    public static final String THING_MODEL_NUMERIC_DATA_SPEC_MAX_MESSAGE_2 = "最大值必须为数值类型";
    public static final String THING_MODEL_NUMERIC_DATA_SPEC_MIN_MESSAGE = "最小值不能为空";
    public static final String THING_MODEL_NUMERIC_DATA_SPEC_MIN_MESSAGE_2 = "最小值必须为数值类型";
    public static final String THING_MODEL_NUMERIC_DATA_SPEC_STEP_MESSAGE = "步长不能为空";
    public static final String THING_MODEL_NUMERIC_DATA_SPEC_STEP_MESSAGE_2 = "步长必须为数值类型";
    public static final String THING_MODEL_PARAM_DATA_TYPE_MESSAGE = "数据类型不能为空";
    public static final String THING_MODEL_PARAM_DIRECTION_MESSAGE = "参数方向不能为空";
    public static final String THING_MODEL_PARAM_IDENTIFIER_MESSAGE = "参数标识符不能为空";
    public static final String THING_MODEL_PARAM_IDENTIFIER_MESSAGE_2 = "参数标识符只能由字母、数字和下划线组成，必须以字母开头，长度不超过 32 个字符";
    public static final String THING_MODEL_PARAM_NAME_MESSAGE = "参数名称不能为空";
    public static final String THING_MODEL_PROPERTY_ACCESS_MODE_MESSAGE = "操作类型不能为空";
    public static final String THING_MODEL_PROPERTY_IDENTIFIER_MESSAGE = "属性标识符只能由字母、数字和下划线组成，必须以字母开头，长度不超过 32 个字符";
    public static final String THING_MODEL_PROPERTY_NAME_MESSAGE = "属性名称不能为空";
    public static final String THING_MODEL_SERVICE_CALL_TYPE_MESSAGE = "调用类型不能为空";
    public static final String THING_MODEL_SERVICE_IDENTIFIER_MESSAGE = "服务标识符不能为空";
    public static final String THING_MODEL_SERVICE_IDENTIFIER_MESSAGE_2 = "服务标识符只能由字母、数字和下划线组成，必须以字母开头，长度不超过 32 个字符";
    public static final String THING_MODEL_SERVICE_NAME_MESSAGE = "服务名称不能为空";
    public static final String THING_MODEL_STRUCT_DATA_SPECS_CHILD_DATA_TYPE_MESSAGE = "数据类型必须为：int、float、double、text、date、enum、bool";

    public static final String VIDEO_ALARM_SERVICE_IMPL_IN_TENANT_MESSAGE = "告警缺少可信租户";
    public static final String VIDEO_CHANNEL_SAVE_REQ_VO_SOURCE_CHANNEL_ID_MESSAGE = "国标编码必须为20位数字";
    public static final String VIDEO_MEDIA_HOOK_API_FILE_MESSAGE = "缺少媒体节点编码";
    public static final String VIDEO_MEDIA_HOOK_API_FILE_MESSAGE_2 = "缺少文件凭据";
    public static final String VIDEO_MEDIA_HOOK_API_FILE_MESSAGE_3 = "文件凭据重复";
    public static final String VIDEO_MEDIA_HOOK_API_FILE_MESSAGE_4 = "缺少文件类型";
    public static final String VIDEO_MEDIA_HOOK_API_KEEPALIVE_MESSAGE = "回调认证失败";
    public static final String VIDEO_MEDIA_HOOK_API_NOT_FOUND_MESSAGE = "回调认证失败或来源不可用";
    public static final String VIDEO_MEDIA_HOOK_API_OK_MESSAGE = "success";
    public static final String VIDEO_MEDIA_HOOK_API_PLAY_MESSAGE = "播放授权无效或已结束";
    public static final String VIDEO_MEDIA_HOOK_API_PUBLISH_MESSAGE = "推流未登记或鉴权失败";
    public static final String VIDEO_MEDIA_HOOK_API_RECORD_MP4_MESSAGE = "回调认证或录像入库失败";
    public static final String VIDEO_MEDIA_HOOK_API_STREAM_MESSAGE = "回调认证或会话校验失败";
    public static final String VIDEO_RECORD_CONTROLLER_DATES_MESSAGE = "年月不能为空";
    public static final String VIDEO_RECORD_CONTROLLER_SEEK_MESSAGE = "拖动位置不能为空";
    public static final String VIDEO_RECORD_CONTROLLER_SPEED_MESSAGE = "倍速不能为空";
    public static final String VIDEO_RECORD_FILE_ACCESS_SERVICE_VERSION_MESSAGE = "当前运行环境不支持文件摘要";
    public static final String VIDEO_RECORD_WINDOW_INVALID_MESSAGE = "录像时间范围或通道编号无效";
    public static final String VIDEO_RECORD_WINDOW_UNAVAILABLE_MESSAGE = "录像索引暂无法核验";
    public static final String VIDEO_RECORD_METADATA_CHANGED_MESSAGE = "录像索引已变更，请刷新后重试";
    public static final String VIDEO_EXACT_CLIP_UNAVAILABLE_MESSAGE = "当前录像无法生成指定时段的片段";
    public static final String VIDEO_EXACT_CLIP_EXPIRED_MESSAGE = "录像片段已失效，请重新生成";
    public static final String VIDEO_EXACT_CLIP_BUSY_MESSAGE = "录像片段生成繁忙，请稍后重试";
    public static final String VIDEO_RECORD_TASK_RECOVERY_RECOVER_CLAIMED_MESSAGE = "录像任务认领身份不一致";
    public static final String VIDEO_RECORD_TASK_SERVICE_DIGEST_MESSAGE = "运行环境缺少 SHA-256";
    public static final String VIDEO_RUNTIME_CONFIGURATION_API_GET_CONFIGURATION_MESSAGE = "运行配置回查必须通过内部签名验证";
    public static final String VIDEO_RUNTIME_CONFIGURATION_API_GET_CONFIGURATION_MESSAGE_2 = "运行配置回查仅允许设备网关调用";
    public static final String VIDEO_RUNTIME_CONTROLLER_PERMISSION_MESSAGE = "无权访问此视频操作";
    public static final String VIDEO_RUNTIME_RESOURCE_GUARD_LOCKED_MESSAGE = "视频资源操作失败";
    public static final String VIDEO_SNAPSHOT_SERVICE_CAPTURE_ALARM_MESSAGE = "文件服务未返回有效地址";

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatPostgresDevicePropertyStoreWriteValueMessage(String value0) {
        return POSTGRES_DEVICE_PROPERTY_STORE_WRITE_VALUE_MESSAGE + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotTimeseriesConfigurationPropertyTypeMessage(String value0) {
        return value0 + IOT_TIMESERIES_CONFIGURATION_PROPERTY_TYPE_MESSAGE;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotHttpCameraConfigNormalizeMessage2(String value0) {
        return IOT_HTTP_CAMERA_CONFIG_NORMALIZE_MESSAGE_2 + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotOtaFirmwareServiceImplCreateOtaFirmwareMessage(String value0) {
        return IOT_OTA_FIRMWARE_SERVICE_IMPL_CREATE_OTA_FIRMWARE_MESSAGE + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotOtaTaskServiceImplValidateOtaTaskDeviceScopeMessage(String value0) {
        return IOT_OTA_TASK_SERVICE_IMPL_VALIDATE_OTA_TASK_DEVICE_SCOPE_MESSAGE + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotRedisRuleActionExecuteMessage(String value0) {
        return IOT_REDIS_RULE_ACTION_EXECUTE_MESSAGE + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotRedisRuleActionExecuteMessage2(String value0) {
        return IOT_REDIS_RULE_ACTION_EXECUTE_MESSAGE + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotWebSocketDataRuleActionReconnectWithLockMessage(String value0) {
        return IOT_WEB_SOCKET_DATA_RULE_ACTION_RECONNECT_WITH_LOCK_MESSAGE + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotWebSocketDataRuleActionReconnectWithLockMessage2(String value0) {
        return IOT_WEB_SOCKET_DATA_RULE_ACTION_RECONNECT_WITH_LOCK_MESSAGE_2 + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotWebSocketClientConnectMessage(String value0) {
        return IOT_WEB_SOCKET_CLIENT_CONNECT_MESSAGE + value0;
    }

    /** 保持原异常消息格式；动态内容由调用方按原顺序转换。 */
    public static String formatIotSceneRuleTimeHelperParseTimeMessage3(String value0) {
        return IOT_SCENE_RULE_TIME_HELPER_PARSE_TIME_MESSAGE_3 + value0;
    }

    // 补齐校验注解默认值及错误分类消费者。
    public static final String IOT_OTA_FIRMWARE_CREATE_REQ_VO_VALIDATION_MESSAGE = "固件文件 URL 格式错误";

    // 补齐校验注解默认值及错误分类消费者。
    public static final String IOT_PRODUCT_SAVE_REQ_VO_VALIDATION_MESSAGE = "设备类型必须是 {value}";
    public static final String IOT_PRODUCT_SAVE_REQ_VO_VALIDATION_MESSAGE_2 = "联网方式必须是 {value}";
    public static final String IOT_PRODUCT_SAVE_REQ_VO_VALIDATION_MESSAGE_3 = "协议类型必须是 {value}";
    public static final String IOT_PRODUCT_SAVE_REQ_VO_VALIDATION_MESSAGE_4 = "序列化类型必须是 {value}";

    // 补齐校验注解默认值及错误分类消费者。
    public static final String IOT_SCENE_RULE_UPDATE_STATUS_REQ_VO_VALIDATION_MESSAGE = "修改状态必须是 {value}";

    // 补齐校验注解默认值及错误分类消费者。
    public static final String IOT_STATISTICS_DEVICE_MESSAGE_REQ_VO_VALIDATION_MESSAGE = "时间间隔类型，必须是 {value}";

    // 补齐校验注解默认值及错误分类消费者。
    public static final String VIDEO_BROADCAST_SERVICE_DEVICE_INVITE_MESSAGE = "音频发送失败";
    public static final String VIDEO_BROADCAST_SERVICE_RELEASE_MESSAGE = "音频停止发送失败，需人工确认媒体节点";

    // 补齐校验注解默认值及错误分类消费者。
    public static final String VIDEO_PLATFORM_RUNTIME_SERVICE_DRIVE_SEND_MESSAGE = "本地取流超时";
    public static final String VIDEO_PLATFORM_RUNTIME_SERVICE_DRIVE_SEND_MESSAGE_2 = "本地取流失败";
    public static final String VIDEO_PLATFORM_RUNTIME_SERVICE_DRIVE_SEND_MESSAGE_3 = "向上级发送媒体失败";
    public static final String VIDEO_PLATFORM_RUNTIME_SERVICE_DRIVE_RECEIVE_MESSAGE = "上级音频转发设备失败";

    // 补齐校验注解默认值及错误分类消费者。
    public static final String VIDEO_RUNTIME_SERVICE_START_ON_STREAM_MESSAGE = "信令或媒体请求失败";
    public static final String VIDEO_RUNTIME_SERVICE_REUSE_MESSAGE = "媒体节点确认流已不存在";
    public static final String VIDEO_RUNTIME_SERVICE_RAW_PTZ_MESSAGE = "设备指令发送失败";
    public static final String VIDEO_RUNTIME_SERVICE_DEVICE_CONFIG_MESSAGE = "设备配置下发失败";
    public static final String VIDEO_RUNTIME_SERVICE_SIP_RESULT_MESSAGE = "设备信令处理失败";
    public static final String VIDEO_RUNTIME_SERVICE_SIP_RESULT_MESSAGE_2 = "媒体收流参数校正失败";
    public static final String VIDEO_RUNTIME_SERVICE_SIP_RESULT_MESSAGE_3 = "设备媒体地址与登记来源不一致";
    public static final String VIDEO_RUNTIME_SERVICE_SIP_RESULT_MESSAGE_4 = "媒体连接失败";
    public static final String VIDEO_RUNTIME_SERVICE_SIP_RESULT_MESSAGE_5 = "设备未给出对讲收流地址";
    public static final String VIDEO_RUNTIME_SERVICE_MEDIA_HOOK_MESSAGE = "媒体流已中断";
    public static final String VIDEO_RUNTIME_SERVICE_RTP_TIMEOUT_HOOK_MESSAGE = "设备未在规定时间内推流";
    public static final String VIDEO_RUNTIME_SERVICE_READY_MESSAGE = "下载 MP4 开录未确认";
    public static final String VIDEO_RUNTIME_SERVICE_FAIL_MESSAGE = "设备下载会话失败";
    public static final String VIDEO_RUNTIME_SERVICE_STOP_OUTBOUND_SEND_MESSAGE = "向外发流停止失败，需人工确认媒体节点";
    public static final String VIDEO_RUNTIME_SERVICE_CHECK_NODES_MESSAGE = "媒体节点已离线";
    public static final String VIDEO_RUNTIME_SERVICE_SWEEP_MESSAGE = "视频操作超时";
    public static final String VIDEO_RUNTIME_SERVICE_RECONCILE_DOWNLOAD_TASK_MESSAGE = "助手结果授权尚未闭环";
    public static final String VIDEO_RUNTIME_SERVICE_RECONCILE_DOWNLOAD_TASK_MESSAGE_2 = "任务未启动，未发送外部取流";
    public static final String VIDEO_RUNTIME_SERVICE_RECONCILE_DOWNLOAD_TASK_MESSAGE_3 = "媒体会话缺失，外部副作用待核验";
    public static final String VIDEO_RUNTIME_SERVICE_RECONCILE_DOWNLOAD_TASK_MESSAGE_4 = "最终切片封口尚未核验";

    // 补齐校验注解默认值及错误分类消费者。
    public static final String VIDEO_THIRD_PARTY_RTP_SERVICE_STOP_SEND_MESSAGE = "停止发送失败，需人工确认媒体节点";

    // 补齐校验注解默认值及错误分类消费者。
    public static final String FAILED = "FAILED";
    public static final String VIDEO_SNAPSHOT_SERVICE_CAPTURE_ALARM_MESSAGE_2 = "缺少可信接收时间";
    public static final String EXPIRED = "EXPIRED";
    public static final String VIDEO_SNAPSHOT_SERVICE_CAPTURE_ALARM_MESSAGE_3 = "排队超过现场图等待期限";
    public static final String NO_LIVE_STREAM = "NO_LIVE_STREAM";
    public static final String VIDEO_SNAPSHOT_SERVICE_CAPTURE_ALARM_MESSAGE_4 = "通道当前没有可用实时流";
    public static final String VIDEO_SNAPSHOT_SERVICE_CAPTURE_ALARM_MESSAGE_5 = "媒体节点未返回有效图片";
    public static final String VIDEO_SNAPSHOT_SERVICE_CAPTURE_ALARM_MESSAGE_6 = "截图期间实时流代次已失效";
    public static final String SUCCESS = "SUCCESS";
    public static final String VIDEO_SNAPSHOT_SERVICE_CAPTURE_ALARM_MESSAGE_7 = "现场图截取失败";
    public static final String REJECTED = "REJECTED";
    public static final String VIDEO_SNAPSHOT_SERVICE_REJECT_ALARM_CAPTURE_MESSAGE = "现场图任务队列已满或服务正在退出";
    public static final String VIDEO_SNAPSHOT_SERVICE_EXPIRE_PENDING_ALARMS_MESSAGE = "现场图任务超过期限，未重新抓图";

    // 补齐校验注解默认值及错误分类消费者。
    public static final String RECORD_TASK_TENANT_DISABLED = "RECORD_TASK_TENANT_DISABLED";
    public static final String RECORD_TASK_RECOVERY_FAILED = "RECORD_TASK_RECOVERY_FAILED";
}

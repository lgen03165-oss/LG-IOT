package com.mlr.module.iot.gateway.enums;

import com.mlr.framework.common.exception.ErrorCode;

/**
 * iot gateway 错误码枚举类
 * <p>
 * iot 系统，使用 1-051-000-000 段
 */
public interface ErrorCodeConstants {

    // ========== 设备认证 1-050-001-000 ============
    ErrorCode DEVICE_AUTH_FAIL = new ErrorCode(1_051_001_000, "设备鉴权失败"); // 对应阿里云 20000
    ErrorCode DEVICE_TOKEN_EXPIRED = new ErrorCode(1_051_001_002, "token 失效。需重新调用 auth 进行鉴权，获取token"); // 对应阿里云 20001

    // ========== 设备信息 1-050-002-000 ============
    ErrorCode DEVICE_NOT_EXISTS = new ErrorCode(1_051_002_001, "设备({}/{}) 不存在");

    // ========== 银尔达专用 MQTT 1-051-003 ==========
    ErrorCode YINERDA_ACCESS_DENIED = new ErrorCode(1_051_003_001, "银尔达设备接入已关闭、未登记或归属不匹配");
    ErrorCode YINERDA_TOPIC_DENIED = new ErrorCode(1_051_003_002, "银尔达设备主题或消息租户不匹配");
    ErrorCode YINERDA_PAYLOAD_INVALID = new ErrorCode(1_051_003_003, "银尔达报文结构、标识或属性值无效");
    ErrorCode YINERDA_COMMAND_DENIED = new ErrorCode(1_051_003_004, "银尔达命令或写入属性不受支持");
    ErrorCode YINERDA_SEND_FAILED = new ErrorCode(1_051_003_005, "银尔达下行消息发送失败");
    String YINERDA_EXECUTION_SUCCESS = "设备执行成功";
    String YINERDA_EXECUTION_FAILED = "设备执行失败";

}

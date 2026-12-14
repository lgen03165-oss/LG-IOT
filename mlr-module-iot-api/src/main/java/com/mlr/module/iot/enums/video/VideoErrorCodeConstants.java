package com.mlr.module.iot.enums.video;

import com.mlr.framework.common.exception.ErrorCode;

/** 视频基础管理统一业务错误码，使用独立 1-050-100 段。 */
public interface VideoErrorCodeConstants {
    /** 视频设备不存在。 */
    ErrorCode DEVICE_NOT_EXISTS = new ErrorCode(1_050_100_000, "视频设备不存在");
    /** 设备仍有活动通道，不能删除。 */
    ErrorCode DEVICE_IN_USE = new ErrorCode(1_050_100_001, "设备仍有活动通道，不能删除");
    /** 媒体节点不存在或不可关联。 */
    ErrorCode DEVICE_INVALID_PARENT = new ErrorCode(1_050_100_002, "媒体节点不存在或不可关联");
    /** 视频通道不存在。 */
    ErrorCode CHANNEL_NOT_EXISTS = new ErrorCode(1_050_100_003, "视频通道不存在");
    /** 通道仍有录像索引，不能删除。 */
    ErrorCode CHANNEL_IN_USE = new ErrorCode(1_050_100_004, "通道仍有录像索引，不能删除");
    /** 关联对象不存在、已删除或类型不匹配。 */
    ErrorCode CHANNEL_INVALID_PARENT = new ErrorCode(1_050_100_005, "关联对象不存在、已删除或类型不匹配");
    /** 媒体节点不存在。 */
    ErrorCode MEDIA_SERVER_NOT_EXISTS = new ErrorCode(1_050_100_006, "媒体节点不存在");
    /** 媒体节点仍被设备或录像索引引用。 */
    ErrorCode MEDIA_SERVER_IN_USE = new ErrorCode(1_050_100_007, "媒体节点仍被设备或录像索引引用");
    /** 视频组织不存在。 */
    ErrorCode ORGANIZATION_NOT_EXISTS = new ErrorCode(1_050_100_008, "视频组织不存在");
    /** 组织仍有子组织或通道引用。 */
    ErrorCode ORGANIZATION_IN_USE = new ErrorCode(1_050_100_009, "组织仍有子组织或通道引用");
    /** 上级组织不存在或类型不匹配。 */
    ErrorCode ORGANIZATION_INVALID_PARENT = new ErrorCode(1_050_100_010, "上级组织不存在或类型不匹配");
    /** 录像计划不存在。 */
    ErrorCode RECORD_PLAN_NOT_EXISTS = new ErrorCode(1_050_100_011, "录像计划不存在");
    /** 录像计划仍被通道引用。 */
    ErrorCode RECORD_PLAN_IN_USE = new ErrorCode(1_050_100_012, "录像计划仍被通道引用");
    /** 录像时段重叠或边界无效。 */
    ErrorCode SLOT_OVERLAP = new ErrorCode(1_050_100_013, "录像时段重叠或边界无效");
    /** 录像索引不存在。 */
    ErrorCode RECORD_NOT_EXISTS = new ErrorCode(1_050_100_014, "录像索引不存在");
    /** 编码或关联关系已存在。 */
    ErrorCode CODE_EXISTS = new ErrorCode(1_050_100_015, "编码或关联关系已存在");
    /** 视频配置参数无效。 */
    ErrorCode INVALID_ARGUMENT = new ErrorCode(1_050_100_016, "视频配置参数无效");
    /** 组织不能挂到自身或后代。 */
    ErrorCode ORGANIZATION_CYCLE = new ErrorCode(1_050_100_017, "组织不能挂到自身或后代");
    ErrorCode VIDEO_RUNTIME_DISABLED = new ErrorCode(1_050_100_020, "视频运行能力未启用或配置不完整");
    ErrorCode VIDEO_RUNTIME_UNAVAILABLE = new ErrorCode(1_050_100_021, "设备未注册或媒体节点不可用");
    ErrorCode VIDEO_OPERATION_NOT_EXISTS = new ErrorCode(1_050_100_022, "视频操作不存在或已过期");
    ErrorCode VIDEO_GATEWAY_UNAUTHORIZED = new ErrorCode(1_050_100_023, "视频网关认证失败");
    ErrorCode VIDEO_MEDIA_FAILED = new ErrorCode(1_050_100_024, "媒体节点请求失败");
    ErrorCode VIDEO_RUNTIME_BUSY = new ErrorCode(1_050_100_025, "视频操作数量已达上限");
    /** 视频告警记录不存在。 */
    ErrorCode VIDEO_ALARM_NOT_EXISTS = new ErrorCode(1_050_100_026, "视频告警记录不存在");
    /** 上级级联平台不存在。 */
    ErrorCode PLATFORM_NOT_EXISTS = new ErrorCode(1_050_100_027, "上级平台不存在");
    /** 上级平台仍有共享通道或组织，不能删除。 */
    ErrorCode PLATFORM_IN_USE = new ErrorCode(1_050_100_028, "上级平台仍有共享资源，不能删除");
    /** 推流来源不存在。 */
    ErrorCode STREAM_PUSH_NOT_EXISTS = new ErrorCode(1_050_100_029, "推流来源不存在");
    /** 拉流代理不存在。 */
    ErrorCode STREAM_PROXY_NOT_EXISTS = new ErrorCode(1_050_100_030, "拉流代理不存在");
    /** 设备当前不支持该操作。 */
    ErrorCode VIDEO_OPERATION_UNSUPPORTED = new ErrorCode(1_050_100_031, "设备当前不支持该操作");
    /** 旧客户端不支持观看续约，必须刷新后使用独立租约接口。 */
    ErrorCode VIDEO_VIEWER_CLIENT_UPGRADE_REQUIRED = new ErrorCode(1_050_100_032, "视频页面版本已更新，请刷新页面后重新打开预览");
    /** 能力未验证时拒绝新的明确码流，保留已有使用者。 */
    ErrorCode VIDEO_STREAM_PROFILE_UNVERIFIED = new ErrorCode(1_050_100_033, "设备码流及并发能力尚未验证，保留当前画面");
    /** 未知厂商参数不能猜测为通用主子码流。 */
    ErrorCode VIDEO_STREAM_PROFILE_UNSUPPORTED = new ErrorCode(1_050_100_034, "设备尚未配置可识别的码流参数，保留当前画面");

    /** 页面码流切换不能隐式改变录像清晰度。 */
    ErrorCode VIDEO_RECORD_PROFILE_UNSUPPORTED = new ErrorCode(1_050_100_035, "当前没有稳定默认码流可供录像，请先打开默认画面");

    /** 云录像文件入口尚未完成配置或访问验收。 */
    ErrorCode VIDEO_RECORD_FILE_ACCESS_UNAVAILABLE = new ErrorCode(1_050_100_036, "录像文件访问暂不可用，请联系管理员完成配置");

    /** 仅旧云文件流控制需要升级，设备历史回放控制不受影响。 */
    ErrorCode VIDEO_RECORD_PLAYER_UPGRADE_REQUIRED = new ErrorCode(1_050_100_037, "录像播放方式已更新，请刷新页面后使用播放器拖动和倍速");

    /** 云打包任务归属及最终文件访问尚未完成授权验证。 */
    ErrorCode VIDEO_RECORD_PACKAGE_UNAVAILABLE = new ErrorCode(1_050_100_038, "录像打包下载暂不可用，请联系管理员");
    /** 活动或待对账任务仍持有输入，禁止文件删除。 */
    ErrorCode VIDEO_RECORD_TASK_INPUT_HELD = new ErrorCode(1_050_100_039, "录像正被下载任务使用，请等待任务结束并完成清理");

    ErrorCode VIDEO_SNAPSHOT_STORAGE_UNAVAILABLE = new ErrorCode(1_050_100_040, "截图保存或读取失败，请重试");
    ErrorCode VIDEO_TALK_RESOURCE_BUSY = new ErrorCode(1_050_100_041, "设备对讲正被占用或尚未结束，请稍后重试");
    ErrorCode VIDEO_CHANNEL_AUDIO_OUTPUT_ONLY = new ErrorCode(1_050_100_042, "该通道仅支持音频输出");
    /** 旧会话仍占有流名，或媒体探测期间会话已切换，客户端须保留其余观看租约。 */
    ErrorCode VIDEO_STREAM_TRANSITION = new ErrorCode(1_050_100_043, "通道播放会话正在切换，请稍后重新打开预览");
}

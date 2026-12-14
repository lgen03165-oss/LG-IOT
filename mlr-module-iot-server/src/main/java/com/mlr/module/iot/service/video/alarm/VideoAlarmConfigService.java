package com.mlr.module.iot.service.video.alarm;

import com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmConfigSaveReqVO;
import com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmSettingsRespVO;
import jakarta.validation.Valid;

/** 视频告警策略，业务范围来自当前可信租户。 */
public interface VideoAlarmConfigService {
    /** 查询两级开关与当前管理员的配置范围。 */
    VideoAlarmSettingsRespVO getSettings();

    /** 管理员仅能保存当前租户或经平台身份核验的全局设置。 */
    void update(boolean platform, @Valid VideoAlarmConfigSaveReqVO request);

    /** 设备上报只读取开关，不依赖后台操作员身份。 */
    VideoAlarmSettingsRespVO currentPolicy();
}

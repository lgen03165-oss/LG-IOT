package com.mlr.module.iot.controller.admin.video.alarm;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmConfigSaveReqVO;
import com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmSettingsRespVO;
import com.mlr.module.iot.service.video.alarm.VideoAlarmConfigService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import static com.mlr.framework.common.pojo.CommonResult.success;

/** 视频告警管理入口，普通告警处置员不能变更接收及保留策略。 */
@RestController
@Validated
@RequestMapping("/iot/video/alarm/config")
@Tag(name = "管理后台 - 视频告警配置")
public class VideoAlarmConfigController {
    private static final String MANAGE = "@ss.hasPermission('iot:video-alarm:query') "
            + "&& @ss.hasPermission('iot:video-alarm:handle') && @ss.hasAnyRoles('super_admin','tenant_admin')";

    @Resource private VideoAlarmConfigService service;

    /** 读取当前租户和平台两级配置。 */
    @GetMapping("/get")
    @Operation(summary = "获取视频告警配置")
    @PreAuthorize(MANAGE)
    public CommonResult<VideoAlarmSettingsRespVO> get() {
        return success(service.getSettings());
    }

    /** 独立保存当前租户配置，不接受外部租户编号。 */
    @PutMapping("/update")
    @Operation(summary = "更新当前租户的视频告警配置")
    @PreAuthorize(MANAGE)
    public CommonResult<Boolean> update(@Valid @RequestBody VideoAlarmConfigSaveReqVO request) {
        service.update(false, request);
        return success(true);
    }

    /** 跨租户影响的总开关仅限平台租户超级管理员。 */
    @PutMapping("/platform/update")
    @Operation(summary = "更新平台视频告警配置")
    @PreAuthorize(MANAGE + " && @ss.hasRole('super_admin')")
    public CommonResult<Boolean> updatePlatform(@Valid @RequestBody VideoAlarmConfigSaveReqVO request) {
        service.update(true, request);
        return success(true);
    }
}

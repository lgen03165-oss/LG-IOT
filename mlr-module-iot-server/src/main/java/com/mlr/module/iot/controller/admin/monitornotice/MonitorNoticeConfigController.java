package com.mlr.module.iot.controller.admin.monitornotice;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.controller.admin.monitornotice.vo.MonitorNoticeRespVO;
import com.mlr.module.iot.controller.admin.monitornotice.vo.MonitorNoticeSaveReqVO;
import com.mlr.module.iot.enums.notice.MonitorNoticeTarget;
import com.mlr.module.iot.service.notice.MonitorNoticeConfigService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static com.mlr.framework.common.pojo.CommonResult.success;

/** 设备行操作共用的通知设置入口，权限随对象类型使用已有的档案查询与修改权限。 */
@Validated
@RestController
@RequestMapping("/iot/monitor-notice/config")
public class MonitorNoticeConfigController {
    @Resource private MonitorNoticeConfigService configs;

    /** 读取设置，含该设备可选择的上报属性。 */
    @GetMapping("/get")
    @Operation(summary = "查看设备监管通知设置")
    @PreAuthorize("@ss.hasPermission(#targetType.permission('query'))")
    public CommonResult<MonitorNoticeRespVO> get(@RequestParam("targetType") MonitorNoticeTarget targetType,
                                                 @Positive @RequestParam("targetId") Long targetId) {
        return success(configs.get(targetType, targetId));
    }

    /** 完整保存或清空渠道，仅在状态和数据此后发生变化时投递。 */
    @PutMapping("/save")
    @Operation(summary = "保存设备监管通知设置")
    @PreAuthorize("@ss.hasPermission(#config.targetType.permission('update'))")
    public CommonResult<Boolean> save(@Valid @RequestBody MonitorNoticeSaveReqVO config) {
        configs.save(config);
        return success(true);
    }
}

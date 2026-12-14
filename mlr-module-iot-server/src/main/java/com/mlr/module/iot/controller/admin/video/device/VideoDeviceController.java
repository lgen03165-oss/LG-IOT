package com.mlr.module.iot.controller.admin.video.device;

import java.util.List;

import com.mlr.module.iot.service.notice.MonitorNoticeConfigService;

import com.mlr.module.iot.enums.notice.MonitorNoticeTarget;
import com.mlr.module.iot.controller.admin.video.device.vo.VideoDeviceAccessRespVO;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.security.core.service.SecurityFrameworkService;
import java.util.Map;
import com.mlr.module.iot.controller.admin.video.device.vo.*;
import com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO;
import com.mlr.module.iot.controller.admin.video.vo.VideoDepartmentSaveReqVO;
import com.mlr.module.iot.service.video.VideoDepartmentService;
import com.mlr.module.iot.service.video.device.VideoDeviceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.core.env.Environment;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import static com.mlr.framework.common.pojo.CommonResult.success;
/** 视频设备管理接口，响应不包含鉴权凭据。 */
@Tag(name = "管理后台 - 视频设备")
@RestController
@RequestMapping("/iot/video/device")
@Validated
public class VideoDeviceController {
    @Resource private MonitorNoticeConfigService monitorNotices;
    @Resource private VideoDeviceService service;
    @Resource private VideoDepartmentService departments;
    @Resource private Environment environment;
    @Resource private SecurityFrameworkService security;

    /** 返回设备接入用的公开信令参数，注册及内部鉴权口令不出接口。 */
    @GetMapping("/access-info")
    @Operation(summary = "查看国标设备接入信息")
    @PreAuthorize("@ss.hasPermission('iot:video-device:query')")
    public CommonResult<VideoDeviceAccessRespVO> getAccessInfo() {
        String prefix = "mlr.iot.gateway.gb28181.";
        return success(new VideoDeviceAccessRespVO(
                environment.getProperty(prefix + "enabled", Boolean.class, false),
                environment.getProperty(prefix + "server-id"),
                environment.getProperty(prefix + "realm"),
                environment.getProperty(prefix + "advertised-address"),
                environment.getProperty(prefix + "port", Integer.class)));
    }

    /** 国标设备配置所需的公开参数。 */
    /** 新增配置。 */
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(requestEnable = false)
    @PostMapping("/create")
    @Operation(summary = "新增视频设备")
    @PreAuthorize("@ss.hasPermission('iot:video-device:create')")
    public CommonResult<Long> create(@Valid @RequestBody VideoDeviceSaveReqVO req) {
        return success(service.createDevice(req));
    }
    /** 更新配置。 */
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(requestEnable = false)
    @PutMapping("/update")
    @Operation(summary = "修改视频设备")
    @PreAuthorize("@ss.hasPermission('iot:video-device:update')")
    public CommonResult<Boolean> update(@Valid @RequestBody VideoDeviceSaveReqVO req) {
        service.updateDevice(req); return success(true);
    }
    /** 行内修改媒体传输模式，供下一次取流使用。 */
    @PutMapping("/stream-mode")
    @PreAuthorize("@ss.hasPermission('iot:video-device:update')")
    public CommonResult<Boolean> streamMode(@RequestParam Long id, @RequestParam String mode) {
        service.updateStreamMode(id, mode);
        return success(true);
    }

    /** 保存订阅期望配置，受理结果不表示设备已确认。 */
    @PutMapping("/subscription")
    @PreAuthorize("@ss.hasPermission('iot:video-device:update')")
    public CommonResult<Boolean> subscription(@RequestParam Long id, @RequestParam String kind,
                                               @RequestParam Boolean enabled) {
        service.updateSubscription(id, kind, enabled);
        return success(true);
    }

    /** 设置设备的 System 部门归属，供仓储视频目录按数据范围使用。 */
    @PutMapping("/department")
    @Operation(summary = "设置视频设备所属部门")
    @PreAuthorize("@ss.hasPermission('iot:video-device:update')")
    public CommonResult<Boolean> updateDepartment(@Valid @RequestBody VideoDepartmentSaveReqVO req) {
        departments.updateDeviceDepartment(req.getId(), req.getDeptId());
        return success(true);
    }

    /** 删除未被引用的配置。 */
    @DeleteMapping("/delete")
    @Operation(summary = "删除视频设备")
    @PreAuthorize("@ss.hasPermission('iot:video-device:delete')")
    public CommonResult<Boolean> delete(@RequestParam("id") Long id) {
        service.deleteDevice(id); return success(true);
    }
    /** 获取不含密钥的详情。 */
    @GetMapping("/get")
    @Operation(summary = "查看视频设备")
    @PreAuthorize("@ss.hasPermission('iot:video-device:query')")
    public CommonResult<VideoDeviceRespVO> get(@RequestParam("id") Long id) {
        return success(VideoDeviceRespVO.from(service.getDevice(id)));
    }
    /** 分页读取，亦供关联选择使用。 */
    @GetMapping("/page")
    @Operation(summary = "分页查询视频设备")
    @PreAuthorize("@ss.hasPermission('iot:video-device:query')")
    public CommonResult<PageResult<VideoDeviceRespVO>> page(@Valid VideoDevicePageReqVO req) {
        PageResult<VideoDeviceDO> page = service.getDevicePage(req);
        var rows = page.getList().stream().map(VideoDeviceRespVO::from).toList();
        var types = monitorNotices.getTypes(MonitorNoticeTarget.VIDEO_DEVICE,
                rows.stream().map(VideoDeviceRespVO::getId).toList());
        rows.forEach(row -> row.setNoticeTypes(types.getOrDefault(row.getId(), List.of())));
        // 通道数量属于通道查询权限，批量统计当前页设备，避免逐台访问数据库。
        if (!rows.isEmpty() && security.hasPermission("iot:video-channel:query")) {
            Map<Long, Long> counts = service.countVisibleChannels(rows.stream().map(VideoDeviceRespVO::getId).toList());
            rows.forEach(row -> row.setChannelCount(counts.getOrDefault(row.getId(), 0L)));
        }
        return success(new PageResult<>(rows, page.getTotal()));
    }
}

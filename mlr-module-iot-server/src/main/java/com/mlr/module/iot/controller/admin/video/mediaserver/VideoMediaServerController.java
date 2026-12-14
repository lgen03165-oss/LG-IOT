package com.mlr.module.iot.controller.admin.video.mediaserver;

import static com.mlr.framework.common.pojo.CommonResult.success;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.tenant.core.aop.TenantIgnore;
import com.mlr.module.iot.controller.admin.video.mediaserver.vo.VideoMediaServerPageReqVO;
import com.mlr.module.iot.controller.admin.video.mediaserver.vo.VideoMediaServerRespVO;
import com.mlr.module.iot.controller.admin.video.mediaserver.vo.VideoMediaServerSaveReqVO;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.annotation.Resource;
import jakarta.validation.Valid;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/**
 * 平台管理 - 媒体节点。
 *
 * <p>媒体节点是全平台共享的基础设施，只有平台管理员可以维护；租户侧只通过
 * {@link VideoMediaServerSimpleController} 读取可选节点。响应一律不回显媒体密钥。
 */
@Tag(name = "平台管理 - 视频媒体节点")
@RestController
@RequestMapping("/iot/platform/video-media-server")
@TenantIgnore
@Validated
public class VideoMediaServerController {

    @Resource private VideoMediaServerService service;
    @Resource private VideoRuntimeService runtime;

    /** 返回全平台 SSRC 号段的汇总，不返回设备或会话明细。 */
    @GetMapping("/ssrc/usage")
    @Operation(summary = "查看国标 SSRC 用量")
    @PreAuthorize("@ss.hasPermission('iot:platform:video-media-server:query')")
    public CommonResult<VideoRuntimeService.SsrcUsage> getSsrcUsage() {
        return success(runtime.getSsrcUsage());
    }

    /** 重试国标媒体会话清理，只回收已确认释放的资源。 */
    @PostMapping("/ssrc/reclaim")
    @Operation(summary = "回收国标 SSRC")
    @PreAuthorize("@ss.hasPermission('iot:platform:video-media-server:query')"
            + " && @ss.hasPermission('iot:platform:video-media-server:update')")
    public CommonResult<VideoRuntimeService.SsrcReclaimResult> reclaimSsrc() {
        return success(runtime.reclaimSsrc());
    }

    /** 新增配置。 */
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(requestEnable = false)
    @PostMapping("/create")
    @Operation(summary = "新增媒体节点")
    @PreAuthorize("@ss.hasPermission('iot:platform:video-media-server:create')")
    public CommonResult<Long> create(@Valid @RequestBody VideoMediaServerSaveReqVO req) {
        return success(service.createMediaServer(req));
    }

    /** 更新配置。 */
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(requestEnable = false)
    @PutMapping("/update")
    @Operation(summary = "修改媒体节点")
    @PreAuthorize("@ss.hasPermission('iot:platform:video-media-server:update')")
    public CommonResult<Boolean> update(@Valid @RequestBody VideoMediaServerSaveReqVO req) {
        service.updateMediaServer(req);
        return success(true);
    }

    /** 删除未被任何租户引用的配置。 */
    @DeleteMapping("/delete")
    @Operation(summary = "删除媒体节点")
    @PreAuthorize("@ss.hasPermission('iot:platform:video-media-server:delete')")
    public CommonResult<Boolean> delete(@RequestParam("id") Long id) {
        service.deleteMediaServer(id);
        return success(true);
    }

    /** 获取不含密钥的详情。 */
    @GetMapping("/get")
    @Operation(summary = "查看媒体节点")
    @PreAuthorize("@ss.hasPermission('iot:platform:video-media-server:query')")
    public CommonResult<VideoMediaServerRespVO> get(@RequestParam("id") Long id) {
        return success(VideoMediaServerRespVO.from(service.getMediaServer(id)));
    }

    /** 分页读取。 */
    @GetMapping("/page")
    @Operation(summary = "分页查询媒体节点")
    @PreAuthorize("@ss.hasPermission('iot:platform:video-media-server:query')")
    public CommonResult<PageResult<VideoMediaServerRespVO>> page(
            @Valid VideoMediaServerPageReqVO req) {
        PageResult<VideoMediaServerDO> page = service.getMediaServerPage(req);
        return success(
                new PageResult<>(
                        page.getList().stream().map(VideoMediaServerRespVO::from).toList(),
                        page.getTotal()));
    }
}

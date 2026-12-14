package com.mlr.module.iot.controller.admin.video.organization;
import com.mlr.framework.common.pojo.*;
import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.module.iot.controller.admin.video.organization.vo.*;
import com.mlr.module.iot.service.video.organization.VideoOrganizationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import static com.mlr.framework.common.pojo.CommonResult.success;
/** 视频组织管理入口。 */
@Tag(name="管理后台 - 视频组织")
@RestController @Validated @RequestMapping("/iot/video/organization")
public class VideoOrganizationController {
    @Resource private VideoOrganizationService service;
    @io.swagger.v3.oas.annotations.Operation(summary="分页查询")
    @GetMapping("/page") @PreAuthorize("@ss.hasPermission('iot:video-organization:query')")
    public CommonResult<PageResult<VideoOrganizationRespVO>> page(@Valid VideoOrganizationPageReqVO req) {
        return success(BeanUtils.toBean(service.page(req), VideoOrganizationRespVO.class));
    }
    @io.swagger.v3.oas.annotations.Operation(summary="查看详情")
    @GetMapping("/get") @PreAuthorize("@ss.hasPermission('iot:video-organization:query')")
    public CommonResult<VideoOrganizationRespVO> get(@RequestParam("id") Long id) { return success(BeanUtils.toBean(service.get(id), VideoOrganizationRespVO.class)); }
    @io.swagger.v3.oas.annotations.Operation(summary="新增")
    @PostMapping("/create") @PreAuthorize("@ss.hasPermission('iot:video-organization:create')")
    public CommonResult<Long> create(@Valid @RequestBody VideoOrganizationSaveReqVO req) { return success(service.create(req)); }
    @io.swagger.v3.oas.annotations.Operation(summary="修改")
    @PutMapping("/update") @PreAuthorize("@ss.hasPermission('iot:video-organization:update')")
    public CommonResult<Boolean> update(@Valid @RequestBody VideoOrganizationSaveReqVO req) { service.update(req); return success(true); }
    @io.swagger.v3.oas.annotations.Operation(summary="删除")
    @DeleteMapping("/delete") @PreAuthorize("@ss.hasPermission('iot:video-organization:delete')")
    public CommonResult<Boolean> delete(@RequestParam("id") Long id) { service.delete(id); return success(true); }
    @io.swagger.v3.oas.annotations.Operation(summary="关联选择列表")
    @GetMapping("/simple-list") @PreAuthorize("@ss.hasPermission('iot:video-organization:query')")
    public CommonResult<List<VideoOrganizationRespVO>> simpleList(@RequestParam(value="kind", required=false) String kind) {
        return success(BeanUtils.toBean(service.simpleList(kind), VideoOrganizationRespVO.class));
    }

    /** 树的一层：上级为空取根层，逐层展开不一次拉整棵树。 */
    @GetMapping("/children")
    @Operation(summary = "查询下级组织")
    @PreAuthorize("@ss.hasPermission('iot:video-organization:query')")
    public CommonResult<java.util.List<VideoOrganizationRespVO>> children(
            @RequestParam String kind, @RequestParam(required = false) Long parentId) {
        return success(service.children(kind, parentId).stream()
                .map(item -> com.mlr.framework.common.util.object.BeanUtils.toBean(item, VideoOrganizationRespVO.class))
                .toList());
    }

    /** 从根到本节点的路径，用于面包屑。 */
    @GetMapping("/path")
    @Operation(summary = "查询组织路径")
    @PreAuthorize("@ss.hasPermission('iot:video-organization:query')")
    public CommonResult<java.util.List<VideoOrganizationRespVO>> path(@RequestParam Long id) {
        return success(service.path(id).stream()
                .map(item -> com.mlr.framework.common.util.object.BeanUtils.toBean(item, VideoOrganizationRespVO.class))
                .toList());
    }

    /** 批量挂接通道；组织主键留空表示解除挂接。 */
    @PostMapping("/mount")
    @Operation(summary = "批量挂接或解除通道")
    @PreAuthorize("@ss.hasPermission('iot:video-organization:update')")
    public CommonResult<Integer> mount(
            @RequestParam String kind,
            @RequestParam(required = false) Long organizationId,
            @RequestBody java.util.List<Long> channelIds) {
        return success(service.mountChannels(kind, organizationId, channelIds));
    }

    /** 按设备批量挂接：设备下全部通道一起处理。 */
    @PostMapping("/mount-device")
    @Operation(summary = "按设备批量挂接或解除")
    @PreAuthorize("@ss.hasPermission('iot:video-organization:update')")
    public CommonResult<Integer> mountByDevice(
            @RequestParam String kind,
            @RequestParam(required = false) Long organizationId,
            @RequestParam Long deviceId) {
        return success(service.mountByDevice(kind, organizationId, deviceId));
    }

    /** 从通道上报值补建组织节点：区划按编码逐级补，分组按业务分组编码补。 */
    @PostMapping("/sync-from-channel")
    @Operation(summary = "从通道上报值补建组织")
    @PreAuthorize("@ss.hasPermission('iot:video-organization:create')")
    public CommonResult<Integer> syncFromChannel(@RequestParam String kind) {
        return success("REGION".equals(kind) ? service.syncRegionsFromChannels() : service.syncGroupsFromChannels());
    }
}

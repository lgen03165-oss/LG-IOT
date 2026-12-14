package com.mlr.module.iot.controller.admin.video.recordplan;
import com.mlr.framework.common.pojo.*;
import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.module.iot.controller.admin.video.recordplan.vo.*;
import com.mlr.module.iot.service.video.recordplan.VideoRecordPlanService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import static com.mlr.framework.common.pojo.CommonResult.success;
/** 录像计划管理入口。 */
@Tag(name="管理后台 - 录像计划")
@RestController @Validated @RequestMapping("/iot/video/record-plan")
public class VideoRecordPlanController {
    @Resource private VideoRecordPlanService service;
    @io.swagger.v3.oas.annotations.Operation(summary="分页查询")
    @GetMapping("/page") @PreAuthorize("@ss.hasPermission('iot:video-record-plan:query')")
    public CommonResult<PageResult<VideoRecordPlanRespVO>> page(@Valid VideoRecordPlanPageReqVO req) {
        return success(BeanUtils.toBean(service.page(req), VideoRecordPlanRespVO.class));
    }
    @io.swagger.v3.oas.annotations.Operation(summary="查看详情")
    @GetMapping("/get") @PreAuthorize("@ss.hasPermission('iot:video-record-plan:query')")
    public CommonResult<VideoRecordPlanRespVO> get(@RequestParam("id") Long id) { return success(service.detail(id)); }
    @io.swagger.v3.oas.annotations.Operation(summary="新增")
    @PostMapping("/create") @PreAuthorize("@ss.hasPermission('iot:video-record-plan:create')")
    public CommonResult<Long> create(@Valid @RequestBody VideoRecordPlanSaveReqVO req) { return success(service.create(req)); }
    @io.swagger.v3.oas.annotations.Operation(summary="修改")
    @PutMapping("/update") @PreAuthorize("@ss.hasPermission('iot:video-record-plan:update')")
    public CommonResult<Boolean> update(@Valid @RequestBody VideoRecordPlanSaveReqVO req) { service.update(req); return success(true); }
    @io.swagger.v3.oas.annotations.Operation(summary="删除")
    @DeleteMapping("/delete") @PreAuthorize("@ss.hasPermission('iot:video-record-plan:delete')")
    public CommonResult<Boolean> delete(@RequestParam("id") Long id) { service.delete(id); return success(true); }
    @io.swagger.v3.oas.annotations.Operation(summary="通道关联录像计划")
    @PostMapping("/link") @PreAuthorize("@ss.hasPermission('iot:video-record-plan:update')")
    public CommonResult<Integer> link(@Valid @RequestBody VideoRecordPlanLinkReqVO req) {
        return success(service.link(req));
    }
    @io.swagger.v3.oas.annotations.Operation(summary="分页查询计划下的通道")
    @GetMapping("/channel/list") @PreAuthorize("@ss.hasPermission('iot:video-record-plan:query')")
    public CommonResult<PageResult<com.mlr.module.iot.controller.admin.video.channel.vo.VideoChannelRespVO>>
            channelList(@RequestParam("planId") Long planId,
                        @RequestParam(value = "hasLink", required = false) Boolean hasLink,
                        @Valid com.mlr.module.iot.controller.admin.video.channel.vo.VideoChannelPageReqVO req) {
        return success(BeanUtils.toBean(service.channelPage(planId, hasLink, req),
                com.mlr.module.iot.controller.admin.video.channel.vo.VideoChannelRespVO.class));
    }
    @io.swagger.v3.oas.annotations.Operation(summary="关联选择列表")
    @GetMapping("/simple-list") @PreAuthorize("@ss.hasPermission('iot:video-record-plan:query')")
    public CommonResult<List<VideoRecordPlanRespVO>> simpleList() {
        return success(BeanUtils.toBean(service.simpleList(), VideoRecordPlanRespVO.class));
    }
}

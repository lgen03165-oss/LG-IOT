package com.mlr.module.iot.controller.admin.video.platform;

import static com.mlr.framework.common.pojo.CommonResult.success;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.module.iot.controller.admin.video.platform.vo.VideoPlatformChannelRespVO;
import com.mlr.module.iot.controller.admin.video.platform.vo.VideoPlatformOrganizationRespVO;
import com.mlr.module.iot.controller.admin.video.platform.vo.VideoPlatformPageReqVO;
import com.mlr.module.iot.controller.admin.video.platform.vo.VideoPlatformRespVO;
import com.mlr.module.iot.controller.admin.video.platform.vo.VideoPlatformSaveReqVO;
import com.mlr.module.iot.dal.dataobject.video.platform.VideoPlatformDO;
import com.mlr.module.iot.service.video.platform.VideoPlatformService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.annotation.Resource;
import jakarta.validation.Valid;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 国标级联上级平台管理与通道共享；响应不回显注册密码。 */
@Tag(name = "管理后台 - 国标级联平台")
@RestController
@Validated
@RequestMapping("/iot/video/platform")
public class VideoPlatformController {

    @Resource
    private VideoPlatformService service;

    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(requestEnable = false)
    @PostMapping("/create")
    @Operation(summary = "新增上级平台")
    @PreAuthorize("@ss.hasPermission('iot:video-platform:create')")
    public CommonResult<Long> create(@Valid @RequestBody VideoPlatformSaveReqVO req) {
        return success(service.createPlatform(req));
    }

    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(requestEnable = false)
    @PutMapping("/update")
    @Operation(summary = "修改上级平台")
    @PreAuthorize("@ss.hasPermission('iot:video-platform:update')")
    public CommonResult<Boolean> update(@Valid @RequestBody VideoPlatformSaveReqVO req) {
        service.updatePlatform(req);
        return success(true);
    }

    @DeleteMapping("/delete")
    @Operation(summary = "删除上级平台")
    @PreAuthorize("@ss.hasPermission('iot:video-platform:delete')")
    public CommonResult<Boolean> delete(@RequestParam("id") Long id) {
        service.deletePlatform(id);
        return success(true);
    }

    @GetMapping("/get")
    @Operation(summary = "查看上级平台")
    @PreAuthorize("@ss.hasPermission('iot:video-platform:query')")
    public CommonResult<VideoPlatformRespVO> get(@RequestParam("id") Long id) {
        return success(VideoPlatformRespVO.from(service.getPlatform(id)));
    }

    @GetMapping("/page")
    @Operation(summary = "分页查询上级平台")
    @PreAuthorize("@ss.hasPermission('iot:video-platform:query')")
    public CommonResult<PageResult<VideoPlatformRespVO>> page(@Valid VideoPlatformPageReqVO req) {
        PageResult<VideoPlatformDO> page = service.getPlatformPage(req);
        return success(
                new PageResult<>(
                        page.getList().stream().map(VideoPlatformRespVO::from).toList(),
                        page.getTotal()));
    }

    @PostMapping("/channel/share")
    @Operation(summary = "共享通道给上级平台")
    @PreAuthorize("@ss.hasPermission('iot:video-platform:share')")
    public CommonResult<Boolean> shareChannels(
            @RequestParam("platformId") Long platformId, @RequestBody List<Long> channelIds) {
        service.shareChannels(platformId, channelIds);
        return success(true);
    }

    @PostMapping("/channel/unshare")
    @Operation(summary = "取消共享通道")
    @PreAuthorize("@ss.hasPermission('iot:video-platform:share')")
    public CommonResult<Boolean> unshareChannels(
            @RequestParam("platformId") Long platformId, @RequestBody List<Long> channelIds) {
        service.unshareChannels(platformId, channelIds);
        return success(true);
    }

    @GetMapping("/channel/list")
    @Operation(summary = "查询平台共享通道")
    @PreAuthorize("@ss.hasPermission('iot:video-platform:query')")
    public CommonResult<List<VideoPlatformChannelRespVO>> listChannels(
            @RequestParam("platformId") Long platformId) {
        return success(BeanUtils.toBean(service.listSharedChannels(platformId), VideoPlatformChannelRespVO.class));
    }

    @PostMapping("/organization/share")
    @Operation(summary = "共享分组或区域给上级平台")
    @PreAuthorize("@ss.hasPermission('iot:video-platform:share')")
    public CommonResult<Boolean> shareOrganizations(
            @RequestParam("platformId") Long platformId, @RequestBody List<Long> organizationIds) {
        service.shareOrganizations(platformId, organizationIds);
        return success(true);
    }

    @PostMapping("/organization/unshare")
    @Operation(summary = "取消共享分组或区域")
    @PreAuthorize("@ss.hasPermission('iot:video-platform:share')")
    public CommonResult<Boolean> unshareOrganizations(
            @RequestParam("platformId") Long platformId, @RequestBody List<Long> organizationIds) {
        service.unshareOrganizations(platformId, organizationIds);
        return success(true);
    }

    @GetMapping("/organization/list")
    @Operation(summary = "查询平台共享分组与区域")
    @PreAuthorize("@ss.hasPermission('iot:video-platform:query')")
    public CommonResult<List<VideoPlatformOrganizationRespVO>> listOrganizations(
            @RequestParam("platformId") Long platformId) {
        return success(BeanUtils.toBean(
                service.listSharedOrganizations(platformId), VideoPlatformOrganizationRespVO.class));
    }
}

package com.mlr.module.iot.controller.admin.video.channel;

import java.util.List;

import com.mlr.module.iot.service.notice.MonitorNoticeConfigService;

import com.mlr.module.iot.enums.notice.MonitorNoticeTarget;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.controller.admin.video.channel.vo.*;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.controller.admin.video.vo.VideoDepartmentSaveReqVO;
import com.mlr.module.iot.service.video.VideoDepartmentService;
import com.mlr.module.iot.service.video.channel.VideoChannelService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import static com.mlr.framework.common.pojo.CommonResult.success;
/** 视频通道管理接口，响应不包含鉴权凭据。 */
@Tag(name = "管理后台 - 视频通道")
@RestController
@RequestMapping("/iot/video/channel")
@Validated
public class VideoChannelController {
    @Resource private MonitorNoticeConfigService monitorNotices;
    @Resource private VideoChannelService service;
    @Resource private VideoDepartmentService departments;
    @Resource private com.mlr.module.iot.service.video.snapshot.VideoSnapshotService snapshots;
    @Resource private com.mlr.module.iot.service.video.runtime.VideoRuntimeStore runtimeStore;
    @Resource private com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties runtimeProperties;
    @Resource private com.mlr.module.iot.service.video.snapshot.VideoSnapshotAccess snapshotAccess;

    private VideoChannelRespVO response(VideoChannelDO channel) {
        var item = VideoChannelRespVO.from(channel);
        item.setSnapshotUrl(snapshotAccess.url(channel.getSnapshotUrl(), "CHANNEL", channel.getId()));
        item.setAppTalkSupported(Boolean.TRUE.equals(channel.getEnableBroadcast()) && Boolean.TRUE.equals(channel.getHasAudio())
                && runtimeProperties.getMobileTalkVerifiedResources().containsKey(channel.getId()));
        // 类型0表示设备未上报；已实测的控制能力不应因此丢失，明确固定类型仍不开放。
        item.setAppPtzSupported(java.util.Set.of(0, 1, 2, 4).contains(channel.getPtzType() == null ? 0 : channel.getPtzType())
                && runtimeProperties.getMobilePtzVerifiedChannels().contains(channel.getId()));
        return item;
    }

    /** 当前正在播的通道主键；页面据此显示「正在播」而不必逐个查会话。 */
    private java.util.Set<Long> streamingChannels() {
        java.util.Set<Long> ids = new java.util.HashSet<>();
        Long tenantId = com.mlr.framework.tenant.core.context.TenantContextHolder.getRequiredTenantId();
        for (var op : runtimeStore.operations()) {
            if (op.media()
                    && op.getState() == com.mlr.module.iot.service.video.runtime.VideoOperation.State.READY
                    && java.util.Objects.equals(op.getTenantId(), tenantId)
                    && op.getChannelId() != null) ids.add(op.getChannelId());
        }
        return ids;
    }
    /** 新增配置。 */
    @PostMapping("/create")
    @Operation(summary = "新增视频通道")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:create')")
    public CommonResult<Long> create(@Valid @RequestBody VideoChannelSaveReqVO req) {
        return success(service.createChannel(req));
    }
    /** 更新配置。 */
    /** 调整国标通道归属，保留原通道编号及引用。 */
    @PutMapping("/bind-gb")
    @Operation(summary = "绑定国标设备通道")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:update')")
    public CommonResult<Boolean> bindGb(@Valid @RequestBody VideoChannelGbBindingReqVO req) {
        service.bindGb(req);
        return success(true);
    }

    @PutMapping("/update")
    @Operation(summary = "修改视频通道")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:update')")
    public CommonResult<Boolean> update(@Valid @RequestBody VideoChannelSaveReqVO req) {
        service.updateChannel(req); return success(true);
    }
    /** 设置通道的 System 部门归属，供仓储视频目录按数据范围使用。 */
    @PutMapping("/department")
    @Operation(summary = "设置视频通道所属部门")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:update')")
    public CommonResult<Boolean> updateDepartment(@Valid @RequestBody VideoDepartmentSaveReqVO req) {
        departments.updateChannelDepartment(req.getId(), req.getDeptId());
        return success(true);
    }

    /** 删除未被引用的配置。 */
    @DeleteMapping("/delete")
    @Operation(summary = "删除视频通道")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:delete')")
    public CommonResult<Boolean> delete(@RequestParam("id") Long id) {
        service.deleteChannel(id); return success(true);
    }
    /** 获取不含密钥的详情。 */
    @GetMapping("/get")
    @Operation(summary = "查看视频通道")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:query')")
    public CommonResult<VideoChannelRespVO> get(@RequestParam("id") Long id) {
        return success(response(service.getChannel(id)));
    }
    /** 分页读取，亦供关联选择使用。 */
    @GetMapping("/page")
    @Operation(summary = "分页查询视频通道")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:query')")
    public CommonResult<PageResult<VideoChannelRespVO>> page(@Valid VideoChannelPageReqVO req) {
        PageResult<VideoChannelDO> page = service.getChannelPage(req);
        var types = monitorNotices.getTypes(MonitorNoticeTarget.VIDEO_CHANNEL,
                page.getList().stream().map(VideoChannelDO::getId).toList());
        java.util.Set<Long> streaming = streamingChannels();
        return success(new PageResult<>(
                page.getList().stream()
                        .map(row -> {
                            VideoChannelRespVO item = response(row);
                            item.setStreaming(streaming.contains(row.getId()));
                            item.setNoticeTypes(types.getOrDefault(row.getId(), List.of()));
                            return item;
                        })
                        .toList(),
                page.getTotal()));
    }

    /** 子目录通道：目录树按国标编码组织，按上级编码展开下一层。 */
    @GetMapping("/children")
    @Operation(summary = "查询子目录通道")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:query')")
    public CommonResult<java.util.List<VideoChannelRespVO>> children(@RequestParam String parentCode) {
        return success(service.getChildren(parentCode).stream().map(this::response).toList());
    }

    /** 设备上报的原始值：对外覆盖层改过之后，用它核对原始内容。 */
    @GetMapping("/source")
    @Operation(summary = "查看通道的设备上报原值")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:query')")
    public CommonResult<java.util.Map<String, Object>> source(@RequestParam Long id) {
        VideoChannelDO channel = service.getChannel(id);
        java.util.Map<String, Object> values = new java.util.LinkedHashMap<>();
        values.put("sourceChannelId", channel.getSourceChannelId());
        values.put("name", channel.getName());
        values.put("manufacturer", channel.getManufacturer());
        values.put("model", channel.getModel());
        values.put("owner", channel.getOwner());
        values.put("civilCode", channel.getCivilCode());
        values.put("block", channel.getBlock());
        values.put("address", channel.getAddress());
        values.put("parentChannelCode", channel.getParentChannelCode());
        values.put("businessGroupId", channel.getBusinessGroupId());
        values.put("ptzType", channel.getPtzType());
        values.put("longitude", channel.getLongitude());
        values.put("latitude", channel.getLatitude());
        values.put("metadata", channel.getSourceMetadata());
        return success(values);
    }

    /** 修改通道音频开关，使用和编辑通道相同的权限及数据范围。 */
    @PutMapping("/audio")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:update')")
    public CommonResult<Boolean> audio(@RequestParam Long id, @RequestParam Boolean enabled) {
        service.updateAudio(id, enabled);
        return success(true);
    }

    /** 批量设置码流类型；值为空表示重置为设备默认。 */
    @PutMapping("/stream-identification")
    @Operation(summary = "批量设置通道码流类型")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:update')")
    public CommonResult<Boolean> streamIdentification(
            @RequestParam java.util.List<Long> ids,
            @RequestParam(required = false) String streamIdentification) {
        service.updateStreamIdentification(ids, streamIdentification);
        return success(true);
    }

    /** 对指定设备下可见通道设置码流属性，省略属性时恢复设备默认。 */
    @PutMapping("/device-stream-identification")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:update')")
    public CommonResult<Integer> deviceStreamIdentification(
            @RequestParam Long deviceId, @RequestParam(required = false) String streamIdentification) {
        return success(service.updateDeviceStreamIdentification(deviceId, streamIdentification));
    }

    /** 编辑对外覆盖值；设备上报的原值不变。 */
    @PutMapping("/override")
    @Operation(summary = "编辑通道对外覆盖值")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:update')")
    public CommonResult<Boolean> override(@Valid @RequestBody VideoChannelOverrideReqVO req) {
        service.updateOverride(req);
        return success(true);
    }

    /** 重置对外覆盖值，回退到设备上报值。 */
    @PutMapping("/override/reset")
    @Operation(summary = "重置通道对外覆盖值")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:update')")
    public CommonResult<Boolean> resetOverride(@RequestParam Long id, @RequestParam(required = false) java.util.Set<String> fields) {
        service.resetOverride(id, fields);
        return success(true);
    }

    /** 挂接异常的通道：挂接指向的组织已经不在了，在组织树里看不见。 */
    @GetMapping("/broken-mount")
    @Operation(summary = "查询挂接异常的通道")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:query')")
    public CommonResult<java.util.List<VideoChannelRespVO>> brokenMount(@RequestParam String kind) {
        return success(service.getBrokenMounts(kind).stream().map(VideoChannelRespVO::from).toList());
    }

    /** 清理挂接异常：置空失效的挂接，通道本身保留。 */
    @PostMapping("/broken-mount/clean")
    @Operation(summary = "清理挂接异常的通道")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:update')")
    public CommonResult<Integer> cleanBrokenMount(@RequestParam String kind) {
        return success(service.cleanBrokenMounts(kind));
    }

    /** 设备与通道数量概览。 */
    @GetMapping("/statistics")
    @Operation(summary = "设备与通道数量概览")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:query')")
    public CommonResult<java.util.Map<String, Long>> statistics() {
        return success(service.statistics());
    }

    /** 国标编码字典：行业、设备类型与网络标识。 */
    @GetMapping("/gb-code/dict")
    @Operation(summary = "国标编码字典")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:query')")
    public CommonResult<java.util.Map<String, java.util.Map<String, String>>> codeDict() {
        return success(java.util.Map.of(
                "industry", com.mlr.module.iot.enums.video.VideoGbCodeConstants.INDUSTRY,
                "deviceType", com.mlr.module.iot.enums.video.VideoGbCodeConstants.DEVICE_TYPE,
                "network", com.mlr.module.iot.enums.video.VideoGbCodeConstants.NETWORK));
    }

    /** 生成下一个可用的 20 位国标编码。 */
    @GetMapping("/gb-code/next")
    @Operation(summary = "生成下一个国标编码")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:create')")
    public CommonResult<String> nextCode(
            @RequestParam String centerCode,
            @RequestParam String industry,
            @RequestParam String deviceType,
            @RequestParam String network) {
        return success(service.nextGbCode(centerCode, industry, deviceType, network));
    }

    /** 给通道截一张封面：要求通道当前正在播，不在播不自动拉流。 */
    @PostMapping("/snapshot")
    @Operation(summary = "截取通道封面")
    @PreAuthorize("@ss.hasPermission('iot:video-channel:preview')")
    public CommonResult<String> snapshot(@RequestParam Long id) {
        return success(snapshotAccess.url(snapshots.captureChannel(id), "CHANNEL", id));
    }
}

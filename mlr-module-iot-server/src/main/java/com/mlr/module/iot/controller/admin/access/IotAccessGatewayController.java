package com.mlr.module.iot.controller.admin.access;

import com.mlr.module.iot.controller.admin.access.vo.IotAccessDeploymentRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessImpactRespVO;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessDecodeReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessDecodeRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessGatewayRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessGatewaySaveReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessPageReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessPublishReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessReleaseRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessRollbackReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessRouteRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessStatusRespVO;
import com.mlr.module.iot.service.access.IotAccessService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.mlr.framework.common.pojo.CommonResult.success;

/** 管理接入网关并将配置变更交给接入服务。 */
@Tag(name = "管理后台 - IoT接入网关")
@RestController
@RequestMapping("/iot/access/gateway")
public class IotAccessGatewayController {

    @Resource
    private IotAccessService service;

    /** 创建接入网关。 */
    @PostMapping("/create")
    @PreAuthorize("@ss.hasPermission('iot:access-gateway:create')")
    public CommonResult<Long> create(@Valid @RequestBody IotAccessGatewaySaveReqVO req) {
        return success(service.createGateway(req));
    }

    /** 保存接入网关草稿。 */
    @PutMapping("/update")
    @PreAuthorize("@ss.hasPermission('iot:access-gateway:update')")
    public CommonResult<Boolean> update(@Valid @RequestBody IotAccessGatewaySaveReqVO req) {
        service.updateGateway(req);
        return success(true);
    }

    /** 删除未被使用的接入网关。 */
    @DeleteMapping("/delete")
    @PreAuthorize("@ss.hasPermission('iot:access-gateway:delete')")
    public CommonResult<Boolean> delete(@RequestParam("id") Long id) {
        service.deleteGateway(id);
        return success(true);
    }

    /** 查询接入网关详情。 */
    @GetMapping("/get")
    @PreAuthorize("@ss.hasPermission('iot:access-gateway:query')")
    public CommonResult<IotAccessGatewayRespVO> get(@RequestParam("id") Long id) {
        return success(service.getGateway(id));
    }

    /** 获取已有配置，供关联选择器或列表显示名称。 */
    @GetMapping("/list")
    @PreAuthorize("@ss.hasPermission('iot:access-gateway:query')")
    public CommonResult<List<IotAccessGatewayRespVO>> list() {
        return success(service.listGateway());
    }

    /** 分页查询当前企业的接入网关。 */
    @GetMapping("/page")
    @PreAuthorize("@ss.hasPermission('iot:access-gateway:query')")
    public CommonResult<PageResult<IotAccessGatewayRespVO>> page(@Valid IotAccessPageReqVO req) {
        return success(service.pageGateway(req));
    }

    /** 发布草稿，网关节点随后加载快照。 */
    @PostMapping("/publish")
    @PreAuthorize("@ss.hasPermission('iot:access-gateway:update')")
    public CommonResult<Long> publish(@Valid @RequestBody IotAccessPublishReqVO req) {
        return success(service.publish(req.getId(), req.getEnabled(), req.getFingerprint()));
    }

    /** 恢复历史快照并登记新的发布。 */
    @PostMapping("/rollback")
    @PreAuthorize("@ss.hasPermission('iot:access-gateway:update')")
    public CommonResult<Long> rollback(@Valid @RequestBody IotAccessRollbackReqVO req) {
        return success(service.rollback(req.getId(), req.getReleaseId()));
    }

    /** 列出最近的接入网关历史发布。 */
    @GetMapping("/releases")
    @PreAuthorize("@ss.hasPermission('iot:access-gateway:query')")
    public CommonResult<List<IotAccessReleaseRespVO>> releases(@RequestParam("id") Long id) {
        return success(service.listReleases(id));
    }

    /** 按需读取同一网关的完整快照。 */
    @GetMapping("/release")
    @PreAuthorize("@ss.hasPermission('iot:access-gateway:query')")
    public CommonResult<IotAccessReleaseRespVO> release(@RequestParam("id") Long id,
                                                        @RequestParam("releaseId") Long releaseId) {
        return success(service.getRelease(id, releaseId));
    }

    /** 返回目标版本、实际运行版本和最近应用结果。 */
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(responseEnable = false)
    @GetMapping("/status")
    @PreAuthorize("@ss.hasPermission('iot:access-gateway:query')")
    public CommonResult<IotAccessStatusRespVO> status(@RequestParam("id") Long id) {
        return success(service.getStatus(id));
    }

    /** 使用选定版本离线解码报文，不连接现场设备。 */
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(requestEnable = false, responseEnable = false)
    @PostMapping("/decode")
    @PreAuthorize("@ss.hasPermission('iot:access-gateway:query')")
    public CommonResult<IotAccessDecodeRespVO> decode(@Valid @RequestBody IotAccessDecodeReqVO req) {
        return success(service.decode(req));
    }

    /** 按设备数据范围预览已保存的路由，避免运维手工拼接产品和网关配置。 */
    @GetMapping("/routes")
    @PreAuthorize("@ss.hasPermission('iot:access-gateway:query') and @ss.hasPermission('iot:device:query')")
    public CommonResult<List<IotAccessRouteRespVO>> routes(@RequestParam("id") Long id) {
        return success(service.previewRoutes(id));
    }

    /** 发布前核对将应用和移除的设备。 */
    @GetMapping("/impact")
    @PreAuthorize("@ss.hasPermission('iot:access-gateway:update')")
    public CommonResult<IotAccessImpactRespVO> impact(@RequestParam("id") Long id) {
        return success(service.impact(id));
    }

    /** 配置文件中的入口仅供查看，不提供任何控制动作。 */
    @GetMapping("/deployments")
    @PreAuthorize("@ss.hasPermission('iot:access-gateway:query') and @ss.hasPermission('iot:device:query')")
    public CommonResult<List<IotAccessDeploymentRespVO>> deployments() {
        return success(service.deployments());
    }
}

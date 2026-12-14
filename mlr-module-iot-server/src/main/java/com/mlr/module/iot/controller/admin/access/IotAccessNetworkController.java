package com.mlr.module.iot.controller.admin.access;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessPageReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessNetworkRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessNetworkSaveReqVO;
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

/** 管理网络组件并将配置变更交给接入服务。 */
@Tag(name = "管理后台 - IoT网络组件")
@RestController
@RequestMapping("/iot/access/network")
public class IotAccessNetworkController {

    @Resource
    private IotAccessService service;

    /** 创建网络组件。 */
    @PostMapping("/create")
    @PreAuthorize("@ss.hasPermission('iot:access-network:create')")
    public CommonResult<Long> create(@Valid @RequestBody IotAccessNetworkSaveReqVO req) {
        return success(service.createNetwork(req));
    }

    /** 保存网络组件草稿。 */
    @PutMapping("/update")
    @PreAuthorize("@ss.hasPermission('iot:access-network:update')")
    public CommonResult<Boolean> update(@Valid @RequestBody IotAccessNetworkSaveReqVO req) {
        service.updateNetwork(req);
        return success(true);
    }

    /** 删除未被使用的网络组件。 */
    @DeleteMapping("/delete")
    @PreAuthorize("@ss.hasPermission('iot:access-network:delete')")
    public CommonResult<Boolean> delete(@RequestParam("id") Long id) {
        service.deleteNetwork(id);
        return success(true);
    }

    /** 查询网络组件详情。 */
    @GetMapping("/get")
    @PreAuthorize("@ss.hasPermission('iot:access-network:query')")
    public CommonResult<IotAccessNetworkRespVO> get(@RequestParam("id") Long id) {
        return success(service.getNetwork(id));
    }

    /** 获取已有配置，供关联选择器或列表显示名称。 */
    @GetMapping("/list")
    @PreAuthorize("@ss.hasPermission('iot:access-network:query')")
    public CommonResult<List<IotAccessNetworkRespVO>> list() {
        return success(service.listNetwork());
    }

    /** 分页查询当前企业的网络组件。 */
    @GetMapping("/page")
    @PreAuthorize("@ss.hasPermission('iot:access-network:query')")
    public CommonResult<PageResult<IotAccessNetworkRespVO>> page(@Valid IotAccessPageReqVO req) {
        return success(service.pageNetwork(req));
    }
}

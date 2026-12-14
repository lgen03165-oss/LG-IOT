package com.mlr.module.iot.controller.admin.access;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessDepartmentSaveReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessDeviceRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessDeviceSaveReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessProductRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessProductSaveReqVO;
import com.mlr.module.iot.service.access.IotAccessService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static com.mlr.framework.common.pojo.CommonResult.success;

/** 为现有产品和设备详情提供接入配置。 */
@Tag(name = "管理后台 - IoT 产品设备接入")
@RestController
@RequestMapping("/iot/access")
public class IotAccessBindingController {

    @Resource
    private IotAccessService service;

    /** 查询产品已保存的接入关系。 */
    @GetMapping("/product/get")
    @PreAuthorize("@ss.hasPermission('iot:product:query')")
    public CommonResult<IotAccessProductRespVO> getProduct(@RequestParam("id") Long id) {
        return success(service.getProduct(id));
    }

    /** 确认历史产品及其未登记设备的首次部门归属。 */
    @PutMapping("/product/department")
    @PreAuthorize("@ss.hasPermission('iot:product:update') and @ss.hasAnyRoles('super_admin', 'tenant_admin')")
    public CommonResult<Boolean> registerDepartment(@Valid @RequestBody IotAccessDepartmentSaveReqVO req) {
        service.registerDepartment(req.getId(), req.getDeptId());
        return success(true);
    }

    /** 保存产品的接入网关引用。 */
    @PutMapping("/product/save")
    @PreAuthorize("@ss.hasPermission('iot:product:update')")
    public CommonResult<Boolean> saveProduct(@Valid @RequestBody IotAccessProductSaveReqVO req) {
        service.saveProduct(req);
        return success(true);
    }

    /** 读取设备的已保存串行链路配置。 */
    @GetMapping("/device/get")
    @PreAuthorize("@ss.hasPermission('iot:device:query')")
    public CommonResult<IotAccessDeviceRespVO> getDevice(@RequestParam("id") Long id) {
        return success(service.getDevice(id));
    }

    /** 解除单台设备的草稿绑定，保留档案和已有发布。 */
    @DeleteMapping("/device/binding")
    @PreAuthorize("@ss.hasPermission('iot:device:update')")
    public CommonResult<Boolean> unbindDevice(@RequestParam("id") Long id) {
        service.unbindDevice(id);
        return success(true);
    }

    /** 将接入参数保存到现有 Modbus 配置。 */
    @PutMapping("/device/save")
    @PreAuthorize("@ss.hasPermission('iot:device:update')")
    public CommonResult<Boolean> saveDevice(@Valid @RequestBody IotAccessDeviceSaveReqVO req) {
        service.saveDevice(req);
        return success(true);
    }
}

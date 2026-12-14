package com.mlr.module.iot.controller.admin.access;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessPageReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessMqttDecodeReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessMqttDecodeRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessProtocolRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessProtocolSaveReqVO;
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

/** 管理协议版本并将配置变更交给接入服务。 */
@Tag(name = "管理后台 - IoT协议版本")
@RestController
@RequestMapping("/iot/access/protocol")
public class IotAccessProtocolController {

    @Resource
    private IotAccessService service;

    /** 创建协议版本。 */
    @PostMapping("/create")
    @PreAuthorize("@ss.hasPermission('iot:access-protocol:create')")
    public CommonResult<Long> create(@Valid @RequestBody IotAccessProtocolSaveReqVO req) {
        return success(service.createProtocol(req));
    }

    /** 保存协议版本草稿。 */
    @PutMapping("/update")
    @PreAuthorize("@ss.hasPermission('iot:access-protocol:update')")
    public CommonResult<Boolean> update(@Valid @RequestBody IotAccessProtocolSaveReqVO req) {
        service.updateProtocol(req);
        return success(true);
    }

    /** 删除未被使用的协议版本。 */
    @DeleteMapping("/delete")
    @PreAuthorize("@ss.hasPermission('iot:access-protocol:delete')")
    public CommonResult<Boolean> delete(@RequestParam("id") Long id) {
        service.deleteProtocol(id);
        return success(true);
    }

    /** 查询协议版本详情。 */
    @GetMapping("/get")
    @PreAuthorize("@ss.hasPermission('iot:access-protocol:query')")
    public CommonResult<IotAccessProtocolRespVO> get(@RequestParam("id") Long id) {
        return success(service.getProtocol(id));
    }

    /** 获取已有配置，供关联选择器或列表显示名称。 */
    @GetMapping("/list")
    @PreAuthorize("@ss.hasPermission('iot:access-protocol:query')")
    public CommonResult<List<IotAccessProtocolRespVO>> list() {
        return success(service.listProtocol());
    }

    /** 分页查询当前企业的协议版本。 */
    @GetMapping("/page")
    @PreAuthorize("@ss.hasPermission('iot:access-protocol:query')")
    public CommonResult<PageResult<IotAccessProtocolRespVO>> page(@Valid IotAccessPageReqVO req) {
        return success(service.pageProtocol(req));
    }

    /** 试解析单条报文，不在访问日志记录设备标识和报文。 */
    @PostMapping("/decode-mqtt")
    @PreAuthorize("@ss.hasPermission('iot:access-protocol:query')")
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(requestEnable = false, responseEnable = false)
    public CommonResult<IotAccessMqttDecodeRespVO> decodeMqtt(@Valid @RequestBody IotAccessMqttDecodeReqVO req) {
        return success(service.decodeMqtt(req));
    }
}

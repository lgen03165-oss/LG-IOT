package com.mlr.module.iot.api.device;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjUtil;
import cn.hutool.core.util.StrUtil;
import com.mlr.framework.common.enums.RpcConstants;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.framework.tenant.core.aop.TenantIgnore;
import com.mlr.module.iot.framework.tenant.IotTenantUtils;
import com.mlr.module.iot.core.biz.IotDeviceCommonApi;
import com.mlr.module.iot.core.biz.dto.*;
import com.mlr.module.iot.core.topic.auth.IotDeviceRegisterReqDTO;
import com.mlr.module.iot.core.topic.auth.IotDeviceRegisterRespDTO;
import com.mlr.module.iot.core.topic.auth.IotSubDeviceRegisterRespDTO;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceDO;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceModbusConfigDO;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceModbusPointDO;
import com.mlr.module.iot.dal.dataobject.product.IotProductDO;
import com.mlr.module.iot.service.device.IotDeviceModbusConfigService;
import com.mlr.module.iot.service.device.IotDeviceModbusPointService;
import com.mlr.module.iot.service.device.IotDeviceService;
import com.mlr.module.iot.service.product.IotProductService;
import jakarta.annotation.Resource;
import jakarta.annotation.security.PermitAll;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.mlr.framework.common.pojo.CommonResult.success;
import static com.mlr.framework.common.util.collection.CollectionUtils.convertSet;

/**
 * IoT 设备 API 实现类
 *
 * @author haohao
 */
@RestController
@Validated
@Primary // 保证优先匹配，因为 mlr-iot-gateway 也有 IotDeviceCommonApi 的实现，并且也可能会被 biz 引入
public class IoTDeviceApiImpl implements IotDeviceCommonApi {

    @Resource
    private IotDeviceService deviceService;
    @Resource
    private com.mlr.module.iot.service.device.IotCameraImageService cameraImageService;
    @Resource
    private IotProductService productService;
    @Resource
    @Lazy // 延迟加载，解决循环依赖
    private IotDeviceModbusConfigService modbusConfigService;
    @Resource
    @Lazy // 延迟加载，解决循环依赖
    private IotDeviceModbusPointService modbusPointService;

    @org.springframework.web.bind.annotation.ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    public org.springframework.http.ResponseEntity<CommonResult<?>> cameraRpcAccessError(org.springframework.web.server.ResponseStatusException ex) {
        return org.springframework.http.ResponseEntity.status(ex.getStatusCode()).body(CommonResult.error(ex.getStatusCode().value(), ex.getReason()));
    }

    @org.springframework.web.bind.annotation.ExceptionHandler(IllegalArgumentException.class)
    public org.springframework.http.ResponseEntity<CommonResult<?>> cameraRpcValidationError(IllegalArgumentException ex) {
        return org.springframework.http.ResponseEntity.badRequest().body(CommonResult.error(com.mlr.framework.common.exception.enums.GlobalErrorCodeConstants.BAD_REQUEST.getCode(), ex.getMessage()));
    }

    private static void requireVerifiedCameraGateway() {
        jakarta.servlet.http.HttpServletRequest request = com.mlr.framework.web.core.util.WebFrameworkUtils.getRequest();
        if (request == null || !Boolean.TRUE.equals(request.getAttribute(com.mlr.module.iot.core.security.InternalHeaderConstants.RPC_SERVICE_VERIFIED_ATTRIBUTE))) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.UNAUTHORIZED, ErrorCodeConstants.IO_TDEVICE_API_IMPL_REQUIRE_VERIFIED_CAMERA_GATEWAY_MESSAGE);
        }
        if (!"iot-gateway".equals(request.getHeader(com.mlr.module.iot.core.security.InternalHeaderConstants.RPC_SERVICE_ID_HEADER))) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN, ErrorCodeConstants.IO_TDEVICE_API_IMPL_REQUIRE_VERIFIED_CAMERA_GATEWAY_MESSAGE_2);
        }
    }

    @Override
    @PostMapping(RpcConstants.RPC_API_PREFIX + "/iot/device/camera-images")
    @PermitAll
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(requestEnable = false, responseEnable = false)
    public CommonResult<IotCameraImageUploadRespDTO> uploadCameraImages(@RequestBody IotCameraImageUploadReqDTO req) {
        requireVerifiedCameraGateway();
        return success(cameraImageService.upload(req));
    }

    @Override
    @PostMapping(RpcConstants.RPC_API_PREFIX + "/iot/device/camera-get")
    @PermitAll
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(responseEnable = false)
    public CommonResult<IotDeviceRespDTO> getCameraDevice(@RequestBody IotCameraDeviceGetReqDTO req) {
        requireVerifiedCameraGateway();
        if (req.getTenantId() == null || req.getTenantId() <= 0 || StrUtil.isBlank(req.getExternalId())) throw new IllegalArgumentException(ErrorCodeConstants.IO_TDEVICE_API_IMPL_GET_CAMERA_DEVICE_MESSAGE);
        try {
            return success(IotTenantUtils.execute(req.getTenantId(), () -> {
            IotDeviceDO match = null;
            for (IotDeviceDO device : deviceService.getDeviceListByCondition(null, null)) {
                if (!req.getTenantId().equals(device.getTenantId())) continue;
                cn.hutool.json.JSONObject camera;
                try { camera = com.mlr.module.iot.service.device.IotHttpCameraConfig.camera(device.getConfig()); }
                catch (IllegalArgumentException e) {
                    if (req.getExternalId().equals(device.getDeviceName())) {
                        throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.UNAUTHORIZED, ErrorCodeConstants.IO_TDEVICE_API_IMPL_GET_CAMERA_DEVICE_MESSAGE_2);
                    }
                    continue;
                }
                if (camera == null || !req.getExternalId().equals(camera.getStr("externalId"))) continue;
                if (!Boolean.TRUE.equals(camera.getBool("enabled")) || !"ipnc-v1".equals(camera.getStr("adapter"))) {
                    throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.UNAUTHORIZED, ErrorCodeConstants.IO_TDEVICE_API_IMPL_GET_CAMERA_DEVICE_MESSAGE_3);
                }
                if (match != null) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.UNAUTHORIZED, ErrorCodeConstants.IO_TDEVICE_API_IMPL_GET_CAMERA_DEVICE_MESSAGE_4);
                match = device;
            }
            if (match == null) return null;
            IotProductDO product = productService.getProduct(match.getProductId());
            if (product == null || !req.getTenantId().equals(product.getTenantId()) || !"http".equalsIgnoreCase(product.getProtocolType())) {
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.UNAUTHORIZED, ErrorCodeConstants.IO_TDEVICE_API_IMPL_GET_CAMERA_DEVICE_MESSAGE_5);
            }
            return BeanUtils.toBean(match, IotDeviceRespDTO.class).setProtocolType(product.getProtocolType()).setSerializeType(product.getSerializeType()).setAuthoritative(true);
            }));
        } catch (RuntimeException exception) {
            // 租户执行器会包装查询异常；还原受控拒绝，避免变成系统错误并打印配置。
            if (exception.getCause() instanceof org.springframework.web.server.ResponseStatusException denied) throw denied;
            throw exception;
        }
    }

    @Override
    @PostMapping(RpcConstants.RPC_API_PREFIX + "/iot/device/auth")
    @PermitAll
    public CommonResult<Boolean> authDevice(@RequestBody IotDeviceAuthReqDTO authReqDTO) {
        return success(deviceService.authDevice(authReqDTO));
    }

    @Override
    @PostMapping(RpcConstants.RPC_API_PREFIX + "/iot/device/get") // 特殊：方便调用，暂时使用 POST，实际更推荐 GET
    @PermitAll
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(responseEnable = false)
    public CommonResult<IotDeviceRespDTO> getDevice(@RequestBody IotDeviceGetReqDTO getReqDTO) {
        if (Boolean.TRUE.equals(getReqDTO.getFresh())) {
            boolean byName = getReqDTO.getId() == null;
            if (getReqDTO.getTenantId() == null || getReqDTO.getTenantId() <= 0
                    || (byName && (getReqDTO.getProductKey() == null || getReqDTO.getProductKey().isBlank()
                    || getReqDTO.getDeviceName() == null || getReqDTO.getDeviceName().isBlank()))) {
                throw new IllegalArgumentException(ErrorCodeConstants.IO_TDEVICE_API_IMPL_GET_DEVICE_MESSAGE);
            }
            return success(IotTenantUtils.execute(getReqDTO.getTenantId(), () -> {
                IotDeviceDO device;
                if (byName) {
                    // MQTT 首次认证只有产品标识和设备名。只接受目标租户中唯一且与产品档案一致的设备。
                    var matches = deviceService.getDeviceListByProductKeyAndNames(
                            getReqDTO.getProductKey(), java.util.List.of(getReqDTO.getDeviceName()));
                    if (matches.size() != 1) return null;
                    device = matches.getFirst();
                    if (!getReqDTO.getProductKey().equals(device.getProductKey())
                            || !getReqDTO.getDeviceName().equals(device.getDeviceName())) return null;
                } else {
                    device = deviceService.getDevice(getReqDTO.getId());
                }
                if (device == null || !getReqDTO.getTenantId().equals(device.getTenantId())) return null;
                IotProductDO product = productService.getProduct(device.getProductId());
                if (product == null || !getReqDTO.getTenantId().equals(product.getTenantId())
                        || (byName && !getReqDTO.getProductKey().equals(product.getProductKey()))) return null;
                return BeanUtils.toBean(device, IotDeviceRespDTO.class)
                        .setConfig(byName ? null : com.mlr.module.iot.service.device.IotHttpCameraConfig.redact(device.getConfig()))
                        .setProtocolType(product.getProtocolType()).setSerializeType(product.getSerializeType())
                        .setAuthoritative(true);
            }));
        }
        IotDeviceDO device = getReqDTO.getId() != null ? deviceService.getDeviceFromCache(getReqDTO.getId())
                : deviceService.getDeviceFromCache(getReqDTO.getProductKey(), getReqDTO.getDeviceName());
        return success(BeanUtils.toBean(device, IotDeviceRespDTO.class, deviceDTO -> {
            deviceDTO.setConfig(null);
            IotProductDO product = productService.getProductFromCache(deviceDTO.getProductId());
            if (product != null) {
                deviceDTO.setProtocolType(product.getProtocolType()).setSerializeType(product.getSerializeType());
            }
        }));
    }

    @Override
    @PostMapping(RpcConstants.RPC_API_PREFIX + "/iot/modbus/config-list")
    @PermitAll
    @TenantIgnore
    public CommonResult<List<IotModbusDeviceConfigRespDTO>> getModbusDeviceConfigList(
            @RequestBody IotModbusDeviceConfigListReqDTO listReqDTO) {
        // 1. 获取 Modbus 连接配置
        List<IotDeviceModbusConfigDO> configList = modbusConfigService.getDeviceModbusConfigList(listReqDTO);
        if (CollUtil.isEmpty(configList)) {
            return success(new ArrayList<>());
        }

        // 2. 组装返回结果
        Set<Long> deviceIds = convertSet(configList, IotDeviceModbusConfigDO::getDeviceId);
        Map<Long, IotDeviceDO> deviceMap = deviceService.getDeviceMap(deviceIds);
        Map<Long, List<IotDeviceModbusPointDO>> pointMap = modbusPointService.getEnabledDeviceModbusPointMapByDeviceIds(deviceIds);
        Map<Long, IotProductDO> productMap = productService.getProductMap(convertSet(deviceMap.values(), IotDeviceDO::getProductId));
        List<IotModbusDeviceConfigRespDTO> result = new ArrayList<>(configList.size());
        for (IotDeviceModbusConfigDO config : configList) {
            // 3.1 获取设备信息
            IotDeviceDO device = deviceMap.get(config.getDeviceId());
            if (device == null) {
                continue;
            }
            // 3.2 按 protocolType 筛选（如果非空）
            if (StrUtil.isNotEmpty(listReqDTO.getProtocolType())) {
                IotProductDO product = productMap.get(device.getProductId());
                if (product == null || ObjUtil.notEqual(listReqDTO.getProtocolType(), product.getProtocolType())) {
                    continue;
                }
            }
            // 3.3 获取启用的点位列表
            List<IotDeviceModbusPointDO> pointList = pointMap.get(config.getDeviceId());
            if (CollUtil.isEmpty(pointList)) {
                continue;
            }

            // 3.4 构建 IotModbusDeviceConfigRespDTO 对象
            IotModbusDeviceConfigRespDTO configDTO = BeanUtils.toBean(config, IotModbusDeviceConfigRespDTO.class, o ->
                    o.setProductKey(device.getProductKey()).setDeviceName(device.getDeviceName())
                            .setPoints(BeanUtils.toBean(pointList, IotModbusPointRespDTO.class)));
            result.add(configDTO);
        }
        return success(result);
    }

    @Override
    @PostMapping(RpcConstants.RPC_API_PREFIX + "/iot/device/register")
    @PermitAll
    public CommonResult<IotDeviceRegisterRespDTO> registerDevice(@RequestBody IotDeviceRegisterReqDTO reqDTO) {
        return success(deviceService.registerDevice(reqDTO));
    }

    @Override
    @PostMapping(RpcConstants.RPC_API_PREFIX + "/iot/device/register-sub")
    @PermitAll
    public CommonResult<List<IotSubDeviceRegisterRespDTO>> registerSubDevices(@RequestBody IotSubDeviceRegisterFullReqDTO reqDTO) {
        return success(deviceService.registerSubDevices(reqDTO));
    }

}

package com.mlr.module.iot.service.device;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import cn.hutool.core.lang.Assert;
import cn.hutool.core.util.StrUtil;
import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.module.iot.controller.admin.device.vo.modbus.IotDeviceModbusConfigSaveReqVO;
import com.mlr.module.iot.core.biz.dto.IotModbusDeviceConfigListReqDTO;
import com.mlr.module.iot.core.enums.IotProtocolTypeEnum;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceDO;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceModbusConfigDO;
import com.mlr.module.iot.dal.dataobject.product.IotProductDO;
import com.mlr.module.iot.dal.mysql.device.IotDeviceModbusConfigMapper;
import com.mlr.module.iot.dal.mysql.device.IotDeviceMapper;
import com.mlr.module.iot.service.product.IotProductService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.util.List;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.ErrorCodeConstants.ACCESS_CONFIG_INVALID;
import static com.mlr.module.iot.enums.ErrorCodeConstants.DEVICE_NOT_EXISTS;

/**
 * IoT 设备 Modbus 连接配置 Service 实现类
 *
 * @author 芋道源码
 */
@Service
@Validated
public class IotDeviceModbusConfigServiceImpl implements IotDeviceModbusConfigService {

    @Resource
    private IotDeviceModbusConfigMapper modbusConfigMapper;

    @Resource
    private IotDeviceMapper deviceMapper;
    @Resource
    private IotProductService productService;

    @Override
    @Transactional
    public void saveDeviceModbusConfig(IotDeviceModbusConfigSaveReqVO saveReqVO) {
        // 1.1 校验设备存在
        IotDeviceDO device = deviceMapper.selectForUpdate(saveReqVO.getDeviceId());
        if (device == null) {
            throw exception(DEVICE_NOT_EXISTS);
        }
        // 1.2 根据产品 protocolType 条件校验
        IotProductDO product = productService.getProduct(device.getProductId());
        Assert.notNull(product, ErrorCodeConstants.IOT_DEVICE_MODBUS_CONFIG_SERVICE_IMPL_SAVE_DEVICE_MODBUS_CONFIG_MESSAGE);
        validateModbusConfigByProtocolType(saveReqVO, product.getProtocolType());

        // 2. 根据数据库中是否已有配置，决定是新增还是更新
        IotDeviceModbusConfigDO existConfig = modbusConfigMapper.selectByDeviceId(saveReqVO.getDeviceId());
        if (existConfig != null && existConfig.getConnectionKey() != null) {
            throw exception(ACCESS_CONFIG_INVALID, "托管链路和站号请在设备接入页维护");
        }
        if (existConfig == null) {
            IotDeviceModbusConfigDO modbusConfig = BeanUtils.toBean(saveReqVO, IotDeviceModbusConfigDO.class);
            modbusConfig.setDeptId(device.getDeptId());
            modbusConfigMapper.insert(modbusConfig);
        } else {
            IotDeviceModbusConfigDO updateObj = BeanUtils.toBean(saveReqVO, IotDeviceModbusConfigDO.class,
                    o -> o.setId(existConfig.getId()));
            modbusConfigMapper.updateById(updateObj);
        }
    }

    @Override
    public IotDeviceModbusConfigDO getDeviceModbusConfig(Long id) {
        return modbusConfigMapper.selectById(id);
    }

    @Override
    public IotDeviceModbusConfigDO getDeviceModbusConfigByDeviceId(Long deviceId) {
        return modbusConfigMapper.selectByDeviceId(deviceId);
    }

    @Override
    public List<IotDeviceModbusConfigDO> getDeviceModbusConfigList(IotModbusDeviceConfigListReqDTO listReqDTO) {
        return modbusConfigMapper.selectList(listReqDTO);
    }

    private void validateModbusConfigByProtocolType(IotDeviceModbusConfigSaveReqVO saveReqVO, String protocolType) {
        IotProtocolTypeEnum protocolTypeEnum = IotProtocolTypeEnum.of(protocolType);
        if (protocolTypeEnum == null) {
            return;
        }
        if (protocolTypeEnum == IotProtocolTypeEnum.MODBUS_TCP_CLIENT) {
            Assert.isTrue(StrUtil.isNotEmpty(saveReqVO.getIp()), ErrorCodeConstants.IOT_DEVICE_MODBUS_CONFIG_SERVICE_IMPL_VALIDATE_MODBUS_CONFIG_BY_PROTOCOL_TYPE_MESSAGE);
            Assert.notNull(saveReqVO.getPort(), ErrorCodeConstants.IOT_DEVICE_MODBUS_CONFIG_SERVICE_IMPL_VALIDATE_MODBUS_CONFIG_BY_PROTOCOL_TYPE_MESSAGE_2);
            Assert.notNull(saveReqVO.getTimeout(), ErrorCodeConstants.IOT_DEVICE_MODBUS_CONFIG_SERVICE_IMPL_VALIDATE_MODBUS_CONFIG_BY_PROTOCOL_TYPE_MESSAGE_3);
            Assert.notNull(saveReqVO.getRetryInterval(), ErrorCodeConstants.IOT_DEVICE_MODBUS_CONFIG_SERVICE_IMPL_VALIDATE_MODBUS_CONFIG_BY_PROTOCOL_TYPE_MESSAGE_4);
        } else if (protocolTypeEnum == IotProtocolTypeEnum.MODBUS_TCP_SERVER) {
            Assert.notNull(saveReqVO.getMode(), ErrorCodeConstants.IOT_DEVICE_MODBUS_CONFIG_SERVICE_IMPL_VALIDATE_MODBUS_CONFIG_BY_PROTOCOL_TYPE_MESSAGE_5);
            Assert.notNull(saveReqVO.getFrameFormat(), ErrorCodeConstants.IOT_DEVICE_MODBUS_CONFIG_SERVICE_IMPL_VALIDATE_MODBUS_CONFIG_BY_PROTOCOL_TYPE_MESSAGE_6);
        }
    }

}

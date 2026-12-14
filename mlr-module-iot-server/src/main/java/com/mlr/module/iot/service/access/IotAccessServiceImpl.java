package com.mlr.module.iot.service.access;

import com.mlr.module.iot.controller.admin.access.vo.IotAccessDeploymentRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessImpactRespVO;
import com.mlr.module.iot.protocol.sdk.MqttProtocolDriver;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.google.common.net.InetAddresses;
import com.mlr.framework.common.enums.UserTypeEnum;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.common.util.json.JsonUtils;
import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.framework.datapermission.core.enterprise.EnterpriseContext;
import com.mlr.framework.datapermission.core.rule.dept.DeptDataPermissionRule;
import com.mlr.framework.datapermission.core.util.DataPermissionUtils;
import com.mlr.framework.security.core.service.SecurityFrameworkService;
import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessDecodeReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessDecodeRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessDeviceRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessDeviceSaveReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessGatewayRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessGatewaySaveReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessNetworkRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessNetworkSaveReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessPageReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessPointRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessProductRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessProductSaveReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessMqttDecodeReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessMqttDecodeRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessProtocolRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessProtocolSaveReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessReleaseRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessRouteRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessStatusRespVO;
import com.mlr.module.iot.core.biz.IotAccessPointMapper;
import com.mlr.module.iot.core.biz.IotAccessRoutes;
import com.mlr.module.iot.core.biz.dto.IotAccessArtifactDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessBindingDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessDeviceStatsDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessPointDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeConfigDTO;
import com.mlr.module.iot.core.enums.IotDeviceMessageMethodEnum;
import com.mlr.module.iot.dal.dataobject.access.IotAccessGatewayDO;
import com.mlr.module.iot.dal.dataobject.access.IotAccessNetworkDO;
import com.mlr.module.iot.dal.dataobject.access.IotAccessProtocolDO;
import com.mlr.module.iot.dal.dataobject.access.IotAccessReleaseDO;
import com.mlr.module.iot.dal.dataobject.access.IotAccessRuntimeStatusDO;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceDO;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceMessageDO;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceModbusConfigDO;
import com.mlr.module.iot.dal.dataobject.product.IotProductDO;
import com.mlr.module.iot.dal.dataobject.thingmodel.IotThingModelDO;
import com.mlr.module.iot.dal.mysql.access.IotAccessDeviceClaimMapper;
import com.mlr.module.iot.dal.mysql.access.IotAccessGatewayMapper;
import com.mlr.module.iot.dal.mysql.access.IotAccessLegacyBindingMapper;
import com.mlr.module.iot.dal.mysql.access.IotAccessNetworkMapper;
import com.mlr.module.iot.dal.mysql.access.IotAccessNodeLeaseMapper;
import com.mlr.module.iot.dal.mysql.access.IotAccessProtocolMapper;
import com.mlr.module.iot.dal.mysql.access.IotAccessReleaseMapper;
import com.mlr.module.iot.dal.mysql.access.IotAccessRuntimeStatusMapper;
import com.mlr.module.iot.dal.mysql.device.IotDeviceMapper;
import com.mlr.module.iot.dal.mysql.device.IotDeviceModbusConfigMapper;
import com.mlr.module.iot.dal.mysql.product.IotProductMapper;
import com.mlr.module.iot.dal.mysql.thingmodel.IotThingModelMapper;
import com.mlr.module.iot.dal.timeseries.postgresql.mapper.IotDeviceMessagePgMapper;
import com.mlr.module.iot.enums.thingmodel.IotThingModelTypeEnum;
import com.mlr.module.iot.protocol.sdk.LoadedProtocol;
import com.mlr.module.iot.protocol.sdk.ProtocolArtifactLoader;
import com.mlr.module.iot.protocol.sdk.ProtocolDriver;
import com.mlr.module.iot.protocol.sdk.ProtocolFrame;
import com.mlr.module.system.api.dept.DeptApi;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.validation.annotation.Validated;
import tools.jackson.core.type.TypeReference;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.Inet4Address;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static com.mlr.framework.common.exception.enums.GlobalErrorCodeConstants.FORBIDDEN;
import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.core.biz.IotAccessRuntimeApi.LOCAL_LEASE_MILLIS;
import static com.mlr.module.iot.enums.ErrorCodeConstants.ACCESS_ARTIFACT_INVALID;
import static com.mlr.module.iot.enums.ErrorCodeConstants.ACCESS_CONFIG_INVALID;
import static com.mlr.module.iot.enums.ErrorCodeConstants.ACCESS_CONFIG_IN_USE;
import static com.mlr.module.iot.enums.ErrorCodeConstants.ACCESS_CONFIG_MISSING;
import static com.mlr.module.iot.enums.ErrorCodeConstants.ACCESS_DECODE_INVALID;
import static com.mlr.module.system.enums.permission.RoleCodeEnum.SUPER_ADMIN;
import static com.mlr.module.system.enums.permission.RoleCodeEnum.TENANT_ADMIN;

/** 维护配置及不可变发布快照，运行节点独立报告配置应用结果。 */
@Service
@Validated
@Slf4j
public class IotAccessServiceImpl implements IotAccessService {

    @Resource
    private IotDeploymentProperties deployment;

    private static final long DEFAULT_TIMEOUT = 3000L;

    @Resource
    private IotAccessNetworkMapper networkMapper;

    @Resource
    private IotAccessProtocolMapper protocolMapper;

    @Resource
    private IotAccessGatewayMapper gatewayMapper;

    @Resource
    private IotAccessReleaseMapper releaseMapper;

    @Resource
    private IotAccessDeviceClaimMapper deviceClaimMapper;

    @Resource
    private IotAccessLegacyBindingMapper legacyBindingMapper;

    @Resource
    private IotAccessNodeLeaseMapper leases;

    @Resource
    private IotAccessRuntimeStatusMapper statusMapper;

    @Resource
    private IotDeviceMapper deviceMapper;

    @Resource
    private ObjectProvider<IotDeviceMessagePgMapper> messageMappers;

    @Resource
    private IotDeviceModbusConfigMapper modbusMapper;

    @Resource
    private IotProductMapper productMapper;

    @Resource
    private IotThingModelMapper thingModelMapper;

    @Resource
    private EnterpriseContext enterpriseContext;

    @Resource
    private DeptDataPermissionRule dataPermission;

    @Resource
    private TransactionTemplate transactionTemplate;

    @Resource
    private DeptApi deptApi;

    @Resource
    private SecurityFrameworkService security;

    @Value("${mlr.iot.access.artifact-directory:${MLR_IOT_PROTOCOL_ARTIFACT_DIRECTORY:/opt/mlr/iot-protocols}}")
    private String artifactDirectory;

    @Override
    @Transactional
    public Long createNetwork(IotAccessNetworkSaveReqVO req) {
        validateHost(req.getHost());
        IotAccessNetworkDO row = BeanUtils.toBean(req, IotAccessNetworkDO.class);
        row.setId(null);
        row.setNodeCode(req.getNodeCode().toLowerCase(Locale.ROOT));
        row.setDeptId(ownedDepartment());
        networkMapper.insert(row);
        return row.getId();
    }

    @Override
    @Transactional
    public void updateNetwork(IotAccessNetworkSaveReqVO req) {
        // 和发布保持先网关、后网络的锁顺序，监听地址变化也需提示重新发布。
        var affected = gatewayMapper.selectList(IotAccessGatewayDO::getNetworkId, req.getId()).stream()
                .map(IotAccessGatewayDO::getId).sorted().map(this::lockGateway).toList();
        IotAccessNetworkDO current = lockNetwork(req.getId());
        validateHost(req.getHost());
        String node = req.getNodeCode().toLowerCase(Locale.ROOT);
        // 已发布入口固定节点和端口。监听地址保存在快照中，可通过下一次发布修正。
        if (usedNetwork(current.getId()) && (!node.equals(current.getNodeCode())
                || !Objects.equals(req.getPort(), current.getPort())
                || !req.getTransport().equals(current.getTransport()))) {
            throw exception(ACCESS_CONFIG_IN_USE);
        }
        IotAccessNetworkDO update = BeanUtils.toBean(req, IotAccessNetworkDO.class);
        update.setNodeCode(node);
        networkMapper.updateById(update);
        if (!Objects.equals(current.getHost(), req.getHost()) || !Objects.equals(current.getEnabled(), req.getEnabled())) {
            affected.forEach(item -> markDraft(item.getId()));
        }
    }

    @Override
    @Transactional
    public void deleteNetwork(Long id) {
        lockNetwork(id);
        if (gatewayMapper.selectCount(IotAccessGatewayDO::getNetworkId, id) > 0) {
            throw exception(ACCESS_CONFIG_IN_USE);
        }
        networkMapper.deleteById(id);
    }

    @Override
    public IotAccessNetworkRespVO getNetwork(Long id) {
        return BeanUtils.toBean(require(networkMapper.selectById(id)), IotAccessNetworkRespVO.class);
    }

    @Override
    public List<IotAccessNetworkRespVO> listNetwork() {
        return BeanUtils.toBean(networkMapper.selectOptions(), IotAccessNetworkRespVO.class);
    }

    @Override
    public PageResult<IotAccessNetworkRespVO> pageNetwork(IotAccessPageReqVO req) {
        return BeanUtils.toBean(networkMapper.selectPage(req), IotAccessNetworkRespVO.class);
    }

    @Override
    @Transactional
    public Long createProtocol(IotAccessProtocolSaveReqVO req) {
        IotAccessProtocolDO row = BeanUtils.toBean(req, IotAccessProtocolDO.class);
        row.setId(null);
        row.setSha256(req.getSha256().toLowerCase(Locale.ROOT));
        row.setDeptId(ownedDepartment());
        protocolMapper.insert(row);
        return row.getId();
    }

    @Override
    @Transactional
    public void updateProtocol(IotAccessProtocolSaveReqVO req) {
        IotAccessProtocolDO current = lockProtocol(req.getId());
        // 制品坐标与摘要组成版本身份，修订代码通过新建协议版本下发。
        if (!req.getTransport().equals(current.getTransport())
                || !req.getDriverKey().equals(current.getDriverKey()) || !req.getVersion().equals(current.getVersion())
                || !req.getArtifactKey().equals(current.getArtifactKey())
                || !req.getSha256().equalsIgnoreCase(current.getSha256())) {
            throw exception(ACCESS_CONFIG_INVALID, "协议制品发生变化，请登记新的协议版本");
        }
        IotAccessProtocolDO update = new IotAccessProtocolDO();
        update.setId(current.getId());
        update.setName(req.getName());
        update.setEnabled(req.getEnabled());
        protocolMapper.updateById(update);
    }

    @Override
    @Transactional
    public void deleteProtocol(Long id) {
        IotAccessProtocolDO protocol = lockProtocol(id);
        // 删除涉及完整租户引用，权限判定仍由有部门范围的协议行锁完成。
        Long references = DataPermissionUtils.executeIgnore(() -> gatewayMapper.selectCount(
                new LambdaQueryWrapper<IotAccessGatewayDO>().eq(IotAccessGatewayDO::getProtocolId, id)
                        .eq(IotAccessGatewayDO::getTenantId, protocol.getTenantId())));
        if (references > 0 || DataPermissionUtils.executeIgnore(() -> productMapper.selectCount(
                new LambdaQueryWrapper<IotProductDO>().eq(IotProductDO::getTenantId, protocol.getTenantId())
                        .eq(IotProductDO::getAccessProtocolId, id))) > 0) {
            throw exception(ACCESS_CONFIG_IN_USE);
        }
        protocolMapper.deleteById(id);
    }

    @Override
    public IotAccessProtocolRespVO getProtocol(Long id) {
        return BeanUtils.toBean(require(protocolMapper.selectById(id)), IotAccessProtocolRespVO.class);
    }

    @Override
    public List<IotAccessProtocolRespVO> listProtocol() {
        return BeanUtils.toBean(protocolMapper.selectOptions(), IotAccessProtocolRespVO.class);
    }

    @Override
    public PageResult<IotAccessProtocolRespVO> pageProtocol(IotAccessPageReqVO req) {
        return BeanUtils.toBean(protocolMapper.selectPage(req), IotAccessProtocolRespVO.class);
    }

    @Override
    @Transactional
    public Long createGateway(IotAccessGatewaySaveReqVO req) {
        IotAccessNetworkDO network = lockNetwork(req.getNetworkId());
        requireTcpProtocol(lockProtocol(req.getProtocolId()));
        requireDepartment(network.getDeptId());
        IotAccessGatewayDO row = gatewayDraft(req);
        row.setId(null);
        row.setDeptId(network.getDeptId());
        gatewayMapper.insert(row);
        return row.getId();
    }

    @Override
    @Transactional
    public void updateGateway(IotAccessGatewaySaveReqVO req) {
        IotAccessGatewayDO current = lockGateway(req.getId());
        lockNetwork(req.getNetworkId());
        requireTcpProtocol(lockProtocol(req.getProtocolId()));
        // 网关与网络组件同部门，历史快照和旧监听的归属随网关固定。
        if (!Objects.equals(current.getNetworkId(), req.getNetworkId())) {
            throw exception(ACCESS_CONFIG_INVALID, "请在目标网络组件下创建接入网关");
        }
        IotAccessGatewayDO update = gatewayDraft(req);
        update.setDraftPending(true);
        gatewayMapper.updateById(update);
    }

    @Override
    @Transactional
    public void deleteGateway(Long id) {
        IotAccessGatewayDO gateway = lockGateway(id);
        if (gateway.getActiveReleaseId() != null || productMapper.selectCount(IotProductDO::getAccessGatewayId, id) > 0) {
            throw exception(ACCESS_CONFIG_IN_USE);
        }
        gatewayMapper.deleteById(id);
    }

    @Override
    public IotAccessGatewayRespVO getGateway(Long id) {
        return gatewayViews(List.of(require(gatewayMapper.selectById(id)))).getFirst();
    }

    @Override
    public List<IotAccessGatewayRespVO> listGateway() {
        return gatewayViews(gatewayMapper.selectOptions());
    }

    @Override
    public PageResult<IotAccessGatewayRespVO> pageGateway(IotAccessPageReqVO req) {
        PageResult<IotAccessGatewayDO> page = gatewayMapper.selectPage(req);
        List<IotAccessGatewayRespVO> views = gatewayViews(page.getList());
        fillOverview(views);
        return new PageResult<>(views, page.getTotal());
    }

    private List<IotAccessGatewayRespVO> gatewayViews(List<IotAccessGatewayDO> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, IotAccessNetworkDO> networks = networkMapper.selectByIds(rows.stream().map(IotAccessGatewayDO::getNetworkId)
                .collect(Collectors.toSet())).stream().collect(Collectors.toMap(IotAccessNetworkDO::getId,
                        item -> item));
        Map<Long, String> protocols = protocolMapper.selectByIds(rows.stream().map(IotAccessGatewayDO::getProtocolId)
                .collect(Collectors.toSet())).stream().collect(Collectors.toMap(IotAccessProtocolDO::getId,
                        IotAccessProtocolDO::getName));
        return BeanUtils.toBean(rows, IotAccessGatewayRespVO.class, row -> {
            IotAccessNetworkDO network = networks.get(row.getNetworkId());
            if (network != null) {
                row.setNetworkName(network.getName());
                row.setPort(network.getPort());
                row.setNodeCode(network.getNodeCode());
            }
            row.setProtocolName(protocols.get(row.getProtocolId()));
        });
    }

    @Override
    public Long publish(Long id, Boolean expectedEnabled, String fingerprint) {
        IotAccessGatewayDO preview = require(gatewayMapper.selectById(id));
        confirmIntent(preview, expectedEnabled);
        Long checkedProtocolId = preview.getProtocolId();
        IotAccessRuntimeConfigDTO checked = Boolean.TRUE.equals(expectedEnabled) ? draft(preview) : null;
        if (checked != null) {
            validateArtifact(checked);
        }
        // 读文件和装载驱动已经完成，在事务内复核草稿与协议身份后再生成快照。
        return transactionTemplate.execute(status -> {
            IotAccessGatewayDO gateway = lockGateway(id);
            confirmIntent(gateway, expectedEnabled);
            if (!Objects.equals(gateway.getProtocolId(), checkedProtocolId)) {
                throw exception(ACCESS_CONFIG_INVALID, "协议版本已经修改，请刷新并重新发布");
            }
            IotAccessNetworkDO network = lockNetwork(gateway.getNetworkId());
            validateAvailable(network.getId(), gateway.getId());
            if (!Objects.equals(fingerprint, fingerprint(gateway, checked))) {
                throw exception(ACCESS_CONFIG_INVALID, "草稿或运行版本已变化，请重新核对影响范围");
            }
            if (Boolean.TRUE.equals(gateway.getEnabled())) {
                // 按协议编号加锁，避免多产品混合网关并发发布时交叉等待。
                IotAccessRuntimeConfigDTO current = snapshot(gateway, network, true);
                if (!Boolean.TRUE.equals(network.getEnabled()) || !current.equals(checked)) {
                    throw exception(ACCESS_CONFIG_INVALID, "网络未启用或草稿已变化，请刷新后重新发布");
                }
                return saveRelease(gateway, current, false);
            }
            // 停用发布保留入口归属及历史版本，节点确认停止后才释放设备。
            IotAccessRuntimeConfigDTO config = gateway.getActiveReleaseId() == null
                    ? snapshot(gateway, network, true)
                    : readRelease(gateway, gateway.getActiveReleaseId());
            config.setEnabled(false);
            config.setBindings(List.of());
            return saveRelease(gateway, config, false);
        });
    }

    @Override
    public Long rollback(Long id, Long releaseId) {
        IotAccessGatewayDO preview = require(gatewayMapper.selectById(id));
        IotAccessRuntimeConfigDTO original = readRelease(preview, releaseId);
        if (Boolean.TRUE.equals(original.getEnabled())) {
            validateArtifact(original);
        }
        return transactionTemplate.execute(status -> {
            IotAccessGatewayDO gateway = lockGateway(id);
            IotAccessNetworkDO network = lockNetwork(gateway.getNetworkId());
            validateAvailable(network.getId(), gateway.getId());
            if (Boolean.TRUE.equals(original.getEnabled())) {
                validateRollbackBindings(gateway, original.getBindings());
            }
            return saveRelease(gateway, original, true);
        });
    }

    private void validateRollbackBindings(IotAccessGatewayDO gateway, List<IotAccessBindingDTO> bindings) {
        if (bindings.isEmpty()) {
            throw exception(ACCESS_CONFIG_INVALID, "历史快照没有可恢复的设备");
        }
        Set<Long> deviceIds = bindings.stream().map(IotAccessBindingDTO::getDeviceId).collect(Collectors.toSet());
        Map<Long, IotDeviceDO> devices = deviceMapper.selectByIds(deviceIds).stream()
                .collect(Collectors.toMap(IotDeviceDO::getId, item -> item));
        if (devices.size() != deviceIds.size()) {
            throw exception(ACCESS_CONFIG_INVALID, "历史快照中的设备归属已经变化");
        }
        Set<Long> productIds = devices.values().stream().map(IotDeviceDO::getProductId).collect(Collectors.toSet());
        Map<Long, IotProductDO> products = productMapper.selectByIds(productIds).stream()
                .collect(Collectors.toMap(IotProductDO::getId, item -> item));
        Set<Long> checked = new HashSet<>();
        for (IotAccessBindingDTO binding : bindings) {
            IotDeviceDO device = ownDevice(devices.get(binding.getDeviceId()));
            IotProductDO product = ownProduct(products.get(device.getProductId()));
            if (!Objects.equals(device.getTenantId(), binding.getTenantId())
                    || !Objects.equals(device.getDeviceName(), binding.getDeviceName())
                    || !Objects.equals(product.getProductKey(), binding.getProductKey())
                    || !Objects.equals(product.getAccessGatewayId(), gateway.getId())) {
                throw exception(ACCESS_CONFIG_INVALID, "历史快照中的设备归属已经变化");
            }
            if (checked.add(product.getId())) {
                validateMappings(product, binding.getMappings());
            }
        }
    }

    private static void confirmIntent(IotAccessGatewayDO gateway, Boolean expectedEnabled) {
        if (!Objects.equals(gateway.getEnabled(), expectedEnabled)) {
            throw exception(ACCESS_CONFIG_INVALID, "网关启用状态已修改，请刷新后重新确认发布");
        }
    }

    @Override
    public List<IotAccessReleaseRespVO> listReleases(Long id) {
        IotAccessGatewayDO gateway = require(gatewayMapper.selectById(id));
        return BeanUtils.toBean(releaseMapper.selectRecent(id), IotAccessReleaseRespVO.class,
                item -> item.setActive(Objects.equals(item.getId(), gateway.getActiveReleaseId())));
    }

    @Override
    public IotAccessReleaseRespVO getRelease(Long id, Long releaseId) {
        IotAccessGatewayDO gateway = require(gatewayMapper.selectById(id));
        return BeanUtils.toBean(requireRelease(gateway, releaseId), IotAccessReleaseRespVO.class,
                info -> info.setActive(Objects.equals(info.getId(), gateway.getActiveReleaseId())));
    }

    @Override
    public IotAccessStatusRespVO getStatus(Long id) {
        IotAccessGatewayDO gateway = require(gatewayMapper.selectById(id));
        if (gateway.getActiveReleaseId() == null) {
            return null;
        }
        IotAccessRuntimeStatusDO status = statusMapper.selectOne(IotAccessRuntimeStatusDO::getGatewayId, id);
        IotAccessStatusRespVO result = status == null ? new IotAccessStatusRespVO()
                : BeanUtils.toBean(status, IotAccessStatusRespVO.class);
        if (status == null || !Objects.equals(status.getReleaseId(), gateway.getActiveReleaseId())) {
            result.setStatus("PENDING");
            result.setError(null);
            result.setNodeCode(readRelease(gateway, gateway.getActiveReleaseId()).getNodeCode());
        }
        result.setReleaseId(gateway.getActiveReleaseId());
        if (status != null) {
            result.setUpdatedAt(status.getUpdateTime());
            // 失败或等待新版本时也可能仍显示旧连接，所有状态统一判断时效。
            if (!fresh(status)) {
                result.setStatus("STALE");
                result.setActiveConnections(null);
            } else if (status.getDeviceStats() != null && status.getAppliedReleaseId() != null
                    && security.hasPermission("iot:device:query")) {
                List<IotAccessDeviceStatsDTO> stats = JsonUtils.parseObject(status.getDeviceStats(),
                        new TypeReference<List<IotAccessDeviceStatsDTO>>() { });
                if (!stats.isEmpty()) {
                    Map<Long, IotDeviceDO> visible = deviceMapper.selectByIds(stats.stream()
                                    .map(IotAccessDeviceStatsDTO::getDeviceId).toList()).stream()
                            .filter(row -> row.getDeptId() != null && enterpriseContext.requireDepartments().contains(row.getDeptId())
                                    && dataPermission.hasDeptPermission(row.getDeptId()))
                            .collect(Collectors.toMap(IotDeviceDO::getId, row -> row));
                    IotAccessRuntimeConfigDTO applied = readRelease(gateway, status.getAppliedReleaseId());
                    Map<Long, IotAccessBindingDTO> byDevice = applied.getBindings().stream()
                            .collect(Collectors.toMap(IotAccessBindingDTO::getDeviceId, row -> row));
                    // 网关运维权限不包含原始设备报文和时序消息查询权限。
                    boolean messages = security.hasPermission("iot:device:message-query");
                    Map<Long, Long> times = messages ? lastPropertyTimes(gateway.getTenantId(), visible.keySet()) : Map.of();
                    List<IotAccessDeviceStatsDTO> rows = new ArrayList<>();
                    for (IotAccessDeviceStatsDTO entry : stats) {
                        Long deviceId = entry.getDeviceId();
                        IotAccessBindingDTO binding = byDevice.get(deviceId);
                        if (binding == null || !visible.containsKey(deviceId)) {
                            continue;
                        }
                        entry.setDeviceName(visible.get(deviceId).getDeviceName());
                        entry.setDriverKey(artifactFor(applied, binding).getDriverKey());
                        entry.setConnectionKey(binding.getConnectionKey());
                        entry.setSlave(Boolean.TRUE.equals(binding.getPushMode()) ? null : binding.getSlave());
                        if (!messages) {
                            entry.setRawHex(null);
                        }
                        entry.setStoredAt(times.get(deviceId));
                        rows.add(entry);
                    }
                    fillStoredPolls(gateway.getTenantId(), rows, messages);
                    result.setDevices(rows);
                }
            }
        }
        return result;
    }

    @Override
    public IotAccessProductRespVO getProduct(Long id) {
        IotProductDO product = require(productMapper.selectById(id));
        IotAccessProductRespVO result = new IotAccessProductRespVO();
        result.setId(id);
        result.setDeptId(product.getDeptId());
        if (product.getDeptId() == null) {
            // 未知企业归属只向租户管理员展示补登入口，普通接入数据继续受部门约束。
            if (!canRegisterDepartment()) {
                throw exception(FORBIDDEN);
            }
            ownedDepartment();
            result.setDepartmentPending(true);
            return result;
        }
        ownProduct(product);
        result.setDepartmentPending(canRegisterDepartment()
                && deviceMapper.selectCount(new LambdaQueryWrapper<IotDeviceDO>()
                        .eq(IotDeviceDO::getProductId, id).isNull(IotDeviceDO::getDeptId)) > 0);
        result.setGatewayId(product.getAccessGatewayId());
        result.setAccessProtocolId(product.getAccessProtocolId());
        result.setReadFunction(product.getReadFunction());
        result.setReadStart(product.getReadStart());
        result.setReadCount(product.getReadCount());
        result.setMappings(readMappings(product).stream().map(point -> {
            IotAccessPointRespVO view = new IotAccessPointRespVO();
            view.setIdentifier(point.getIdentifier());
            view.setRegisterAddress(point.getRegisterAddress());
            view.setDataType(point.getDataType());
            view.setByteOrder(point.getByteOrder());
            view.setScale(point.getScale().toPlainString());
            return view;
        }).toList());
        List<IotDeviceDO> devices = deviceMapper.selectList(new LambdaQueryWrapper<IotDeviceDO>()
                .select(IotDeviceDO::getId, IotDeviceDO::getDeptId).eq(IotDeviceDO::getProductId, id)
                .in(IotDeviceDO::getDeptId, enterpriseContext.requireDepartments())).stream()
                .filter(device -> dataPermission.hasDeptPermission(device.getDeptId())).toList();
        if (!devices.isEmpty()) {
            Set<Long> deviceIds = devices.stream().map(IotDeviceDO::getId).collect(Collectors.toSet());
            modbusMapper.selectList(new LambdaQueryWrapper<IotDeviceModbusConfigDO>()
                    .in(IotDeviceModbusConfigDO::getDeviceId, deviceIds)
                    .isNotNull(IotDeviceModbusConfigDO::getConnectionKey)
                    .orderByAsc(IotDeviceModbusConfigDO::getDeviceId).last("LIMIT 1"))
                    .stream().findFirst().ifPresent(config -> result.setSampleDeviceId(config.getDeviceId()));
        }
        return result;
    }

    @Override
    public void registerDepartment(Long productId, Long deptId) {
        if (!canRegisterDepartment()) {
            throw exception(FORBIDDEN);
        }
        requireDepartment(deptId);
        // 先向 System 验证部门有效，再开启本地锁事务。
        deptApi.validateDeptList(List.of(deptId)).checkError();
        transactionTemplate.executeWithoutResult(status -> {
            IotProductDO product = require(productMapper.selectForUpdate(productId));
            if (product.getDeptId() != null) {
                requireDepartment(product.getDeptId());
                if (!deptId.equals(product.getDeptId())) {
                    throw exception(ACCESS_CONFIG_INVALID, "产品已有归属，只能为未登记设备补齐原部门");
                }
            } else {
                productMapper.update(new LambdaUpdateWrapper<IotProductDO>().eq(IotProductDO::getId, productId)
                        .set(IotProductDO::getDeptId, deptId));
            }
            deviceMapper.update(new LambdaUpdateWrapper<IotDeviceDO>().eq(IotDeviceDO::getProductId, productId)
                    .isNull(IotDeviceDO::getDeptId).set(IotDeviceDO::getDeptId, deptId));
            // Modbus 归属从设备继承，已有其他部门的设备和配置继续保留。
            List<Long> deviceIds = deviceMapper.selectList(new LambdaQueryWrapper<IotDeviceDO>()
                    .select(IotDeviceDO::getId).eq(IotDeviceDO::getProductId, productId)
                    .eq(IotDeviceDO::getDeptId, deptId)).stream().map(IotDeviceDO::getId).toList();
            if (!deviceIds.isEmpty()) {
                modbusMapper.update(new LambdaUpdateWrapper<IotDeviceModbusConfigDO>()
                        .in(IotDeviceModbusConfigDO::getDeviceId, deviceIds)
                        .isNull(IotDeviceModbusConfigDO::getDeptId).set(IotDeviceModbusConfigDO::getDeptId, deptId));
            }
        });
    }

    private boolean canRegisterDepartment() {
        var user = SecurityFrameworkUtils.getLoginUser();
        return user != null && UserTypeEnum.ADMIN.getValue().equals(user.getUserType())
                && !SecurityFrameworkUtils.skipPermissionCheck()
                && Objects.equals(TenantContextHolder.getRequiredTenantId(), user.getTenantId())
                && security.hasAnyRoles(SUPER_ADMIN.getCode(), TENANT_ADMIN.getCode());
    }

    @Override
    @Transactional
    public void saveProduct(IotAccessProductSaveReqVO req) {
        IotProductDO product = ownProduct(productMapper.selectForUpdate(req.getId()));
        // 换绑从固定顺序取得网关行锁，两个产品同时对调网关时也保持相同加锁顺序。
        java.util.stream.Stream.of(product.getAccessGatewayId(), req.getGatewayId()).filter(Objects::nonNull)
                .distinct().sorted().forEach(this::markDraft);
        List<IotAccessPointDTO> mappings = List.of();
        if (req.getGatewayId() != null) {
            if (!"tcp".equalsIgnoreCase(product.getProtocolType())) {
                throw exception(ACCESS_CONFIG_INVALID, "当前接入网关仅支持 TCP 产品");
            }
            if (req.getAccessProtocolId() != null) {
                requireTcpProtocol(lockProtocol(req.getAccessProtocolId()));
            }
            mappings = req.getMappings() == null ? List.of() : req.getMappings();
            validateMappings(product, mappings);
            Integer function = req.getReadFunction();
            Integer start = req.getReadStart();
            Integer count = req.getReadCount();
            if (function != null || start != null || count != null) {
                if (function == null || (function != 3 && function != 4) || start == null || count == null
                        || count < 1 || count > 125 || start < 0 || start > 65536 - count || mappings.isEmpty()) {
                    throw exception(ACCESS_CONFIG_INVALID, "自定义只读范围须选择 03 或 04、有效地址和点位映射");
                }
                for (IotAccessPointDTO point : mappings) {
                    if (point.getRegisterAddress() + point.getByteOrder().length() / 2 > count) {
                        throw exception(ACCESS_CONFIG_INVALID, "点位偏移和数据宽度超出自定义读取范围");
                    }
                }
            }
        }
        // 显式 set 支持解除网关绑定和清空产品点位，并保留原有协议字段供旧调用方使用。
        productMapper.update(new LambdaUpdateWrapper<IotProductDO>().eq(IotProductDO::getId, product.getId())
                .set(IotProductDO::getAccessGatewayId, req.getGatewayId())
                .set(IotProductDO::getAccessProtocolId, req.getGatewayId() == null ? null : req.getAccessProtocolId())
                .set(IotProductDO::getReadFunction, req.getGatewayId() == null ? null : req.getReadFunction())
                .set(IotProductDO::getReadStart, req.getGatewayId() == null ? null : req.getReadStart())
                .set(IotProductDO::getReadCount, req.getGatewayId() == null ? null : req.getReadCount())
                .set(IotProductDO::getAccessMapping, mappings.isEmpty() ? null : JsonUtils.toJsonString(mappings)));
    }

    @Override
    public IotAccessDeviceRespVO getDevice(Long id) {
        ownDevice(deviceMapper.selectById(id));
        IotDeviceModbusConfigDO config = modbusMapper.selectByDeviceId(id);
        IotAccessDeviceRespVO result = config == null ? new IotAccessDeviceRespVO()
                : BeanUtils.toBean(config, IotAccessDeviceRespVO.class);
        result.setId(id);
        if (config != null) {
            if (Boolean.TRUE.equals(config.getPushMode())) {
                result.setPollIntervalMillis(null);
            } else {
                result.setSlave(config.getSlaveId());
            }
        }
        return result;
    }

    @Override
    @Transactional
    public void unbindDevice(Long id) {
        IotProductDO product = lockDeviceProduct(id);
        IotDeviceDO device = ownDevice(deviceMapper.selectForUpdate(id));
        if (product.getAccessGatewayId() != null) {
            markDraft(product.getAccessGatewayId());
        }
        // 仅移除托管链路的草稿字段。共用站号和普通 Modbus 连接保持可用，运行占用由发布回执释放。
        modbusMapper.update(new LambdaUpdateWrapper<IotDeviceModbusConfigDO>()
                .eq(IotDeviceModbusConfigDO::getDeviceId, device.getId())
                .isNotNull(IotDeviceModbusConfigDO::getConnectionKey)
                .set(IotDeviceModbusConfigDO::getConnectionKey, null)
                .set(IotDeviceModbusConfigDO::getPeerHost, null)
                .set(IotDeviceModbusConfigDO::getPrefixHex, null)
                .set(IotDeviceModbusConfigDO::getStripPrefix, false)
                .set(IotDeviceModbusConfigDO::getPushMode, false)
                .set(IotDeviceModbusConfigDO::getPollIntervalMillis, null));
    }

    private IotProductDO lockDeviceProduct(Long deviceId) {
        IotDeviceDO device = ownDevice(deviceMapper.selectById(deviceId));
        // 固定产品、设备、网关的加锁顺序，防止产品换绑后旧网关锁保护不到新草稿。
        return ownProduct(productMapper.selectForUpdate(device.getProductId()));
    }

    @Override
    @Transactional
    public void saveDevice(IotAccessDeviceSaveReqVO req) {
        IotProductDO product = lockDeviceProduct(req.getId());
        IotDeviceDO device = ownDevice(deviceMapper.selectForUpdate(req.getId()));
        if (product.getAccessGatewayId() == null) {
            throw exception(ACCESS_CONFIG_INVALID, "请先在设备所属产品选择接入网关");
        }
        IotAccessGatewayDO gateway = markDraft(product.getAccessGatewayId());
        boolean push = Boolean.TRUE.equals(req.getPushMode());
        String prefix = req.getPrefixHex() == null ? "" : req.getPrefixHex().toUpperCase(Locale.ROOT);
        if (prefix.isEmpty() && Boolean.TRUE.equals(req.getStripPrefix())) {
            throw exception(ACCESS_CONFIG_INVALID, "选择注册包识别时必须填写首包内容");
        }
        if (!push && (req.getSlave() == null || req.getPollIntervalMillis() == null
                || req.getPollIntervalMillis() <= gateway.getRequestTimeoutMillis())) {
            throw exception(ACCESS_CONFIG_INVALID, "轮询需要站号，且轮询间隔必须大于网关超时");
        }
        if (!InetAddresses.isInetAddress(req.getPeerHost())
                || !(InetAddresses.forString(req.getPeerHost()) instanceof Inet4Address)) {
            throw exception(ACCESS_CONFIG_INVALID, "链路来源必须填写现场确认的 IPv4 地址");
        }
        // 复用现有 Modbus 配置行，原有普通 Modbus 的连接模式、端口和超时字段继续保留。
        IotDeviceModbusConfigDO config = modbusMapper.selectByDeviceId(device.getId());
        IotDeviceModbusConfigDO changes = new IotDeviceModbusConfigDO();
        changes.setConnectionKey(req.getConnectionKey());
        changes.setPeerHost(req.getPeerHost());
        changes.setPushMode(push);
        changes.setPrefixHex(prefix);
        changes.setStripPrefix(Boolean.TRUE.equals(req.getStripPrefix()));
        // 主动上报不使用普通 Modbus 站号，避免覆盖共用配置。
        if (!push) {
            changes.setSlaveId(req.getSlave());
            changes.setPollIntervalMillis(req.getPollIntervalMillis());
        }
        changes.setDeptId(device.getDeptId());
        if (config == null) {
            changes.setProductId(product.getId());
            changes.setDeviceId(device.getId());
            changes.setStatus(0);
            modbusMapper.insert(changes);
        } else {
            changes.setId(config.getId());
            modbusMapper.updateById(changes);
        }
    }

    @Override
    public IotAccessDecodeRespVO decode(IotAccessDecodeReqVO req) {
        IotAccessGatewayDO gateway = require(gatewayMapper.selectById(req.getId()));
        IotDeviceDO device = ownDevice(deviceMapper.selectById(req.getDeviceId()));
        requireDepartment(gateway.getDeptId());
        IotAccessRuntimeConfigDTO config;
        if ("DRAFT".equals(req.getSource())) {
            config = draft(gateway);
        } else {
            Long version = gateway.getActiveReleaseId();
            if ("HISTORY".equals(req.getSource())) {
                version = req.getReleaseId();
            } else if ("RUNNING".equals(req.getSource())) {
                // 实际运行版本仅依赖有效回执，不读取时序表，也不因新目标尚未生效而误用新配置。
                IotAccessRuntimeStatusDO status = statusMapper.selectOne(
                        IotAccessRuntimeStatusDO::getGatewayId, gateway.getId());
                version = fresh(status) && !"STOPPED".equals(status.getStatus()) ? status.getAppliedReleaseId() : null;
            }
            if (version == null) {
                throw exception(ACCESS_CONFIG_INVALID, "所选版本尚未发布或没有有效运行回执");
            }
            config = readRelease(gateway, version);
            if (!Boolean.TRUE.equals(config.getEnabled())) {
                throw exception(ACCESS_CONFIG_INVALID, "停用版本没有设备绑定");
            }
        }
        IotAccessBindingDTO binding = config.getBindings().stream()
                .filter(item -> Objects.equals(item.getDeviceId(), device.getId())
                        && Objects.equals(item.getTenantId(), device.getTenantId()))
                .findFirst().orElseThrow(() -> exception(ACCESS_CONFIG_INVALID, "该版本未绑定试解析设备"));
        byte[] bytes;
        try {
            bytes = HexFormat.of().parseHex(req.getRawHex().replaceAll("\\s+", ""));
            if (bytes.length == 0) {
                throw exception(ACCESS_DECODE_INVALID);
            }
        } catch (IllegalArgumentException e) {
            throw exception(ACCESS_DECODE_INVALID);
        }
        try (LoadedProtocol loaded = loadArtifact(artifactFor(config, binding))) {
            ProtocolDriver driver = validateDriver(loaded, binding);
            List<ProtocolFrame> frames = driver.decode(bytes).getFrames();
            if (frames.size() != 1 || (!driver.isPush() && frames.getFirst().getSlave() != binding.getSlave())) {
                throw exception(ACCESS_DECODE_INVALID);
            }
            ProtocolFrame frame = frames.getFirst();
            IotAccessDecodeRespVO result = BeanUtils.toBean(frame, IotAccessDecodeRespVO.class);
            if (driver.isPush() && frame.getSlave() == 0) {
                result.setSlave(null);
            }
            result.setRegistersHex(HexFormat.of().formatHex(frame.getRegisters()));
            result.setReleaseId(config.getReleaseId());
            result.setDriverKey(driver.getDriverKey());
            result.setParserVersion(driver.getParserVersion());
            if (frame.getExceptionCode() == null) {
                result.setProperties(IotAccessPointMapper.map(
                        frame.getRegisters(), binding.getMappings(), frame.getProperties()));
            }
            return result;
        } catch (IllegalArgumentException e) {
            throw exception(ACCESS_DECODE_INVALID);
        } catch (IOException e) {
            throw exception(ACCESS_ARTIFACT_INVALID);
        }
    }


    private IotAccessRuntimeConfigDTO draft(IotAccessGatewayDO gateway) {
        IotAccessNetworkDO network = require(networkMapper.selectById(gateway.getNetworkId()));
        requireDepartment(network.getDeptId());
        // 试解析不要求开启监听，使用已保存草稿生成临时快照。
        gateway.setEnabled(true);
        return snapshot(gateway, network, false);
    }

    private IotAccessRuntimeConfigDTO snapshot(IotAccessGatewayDO gateway, IotAccessNetworkDO network,
                                               boolean lock) {
        if (!"tcp".equals(network.getTransport())) {
            throw exception(ACCESS_CONFIG_INVALID, "当前接入运行节点仅支持 TCP");
        }
        List<IotProductDO> products = Boolean.TRUE.equals(gateway.getEnabled())
                ? productMapper.selectList(IotProductDO::getAccessGatewayId, gateway.getId()) : List.of();
        Set<Long> ids = new java.util.TreeSet<>();
        ids.add(gateway.getProtocolId());
        products.stream().map(IotProductDO::getAccessProtocolId).filter(Objects::nonNull).forEach(ids::add);
        Map<Long, IotAccessProtocolDO> protocols = new HashMap<>();
        for (Long id : ids) {
            IotAccessProtocolDO row = lock ? lockProtocol(id) : require(protocolMapper.selectById(id));
            requireTcpProtocol(row);
            requireDepartment(row.getDeptId());
            if (Boolean.TRUE.equals(gateway.getEnabled()) && !Boolean.TRUE.equals(row.getEnabled())) {
                throw exception(ACCESS_CONFIG_INVALID, "请先启用协议 " + row.getName());
            }
            protocols.put(id, row);
        }
        IotAccessProtocolDO protocol = protocols.get(gateway.getProtocolId());
        IotAccessRuntimeConfigDTO config = new IotAccessRuntimeConfigDTO();
        config.setGatewayId(gateway.getId());
        config.setName(gateway.getName());
        config.setEnabled(gateway.getEnabled());
        config.setNodeCode(network.getNodeCode());
        config.setTransport(network.getTransport());
        config.setHost(network.getHost());
        config.setPort(network.getPort());
        setArtifact(config, protocol);
        config.setRequestTimeoutMillis(gateway.getRequestTimeoutMillis());
        config.setResyncOnConnect(gateway.getResyncOnConnect());
        config.setPartialReadRetry(Boolean.TRUE.equals(gateway.getPartialReadRetry()));
        config.setBindings(Boolean.TRUE.equals(gateway.getEnabled()) ? bindings(gateway, products, protocols) : List.of());
        return config;
    }

    private static void setArtifact(IotAccessRuntimeConfigDTO config, IotAccessProtocolDO protocol) {
        config.setDriverKey(protocol.getDriverKey());
        config.setVersion(protocol.getVersion());
        config.setArtifactKey(protocol.getArtifactKey());
        config.setSha256(protocol.getSha256());
    }

    private List<IotAccessBindingDTO> bindings(IotAccessGatewayDO gateway, List<IotProductDO> selected,
                                                Map<Long, IotAccessProtocolDO> protocols) {
        Map<Long, IotProductDO> products = selected.stream().collect(Collectors.toMap(IotProductDO::getId, item -> item));
        if (products.isEmpty()) {
            throw exception(ACCESS_CONFIG_INVALID, "至少绑定一个产品和设备后再发布");
        }
        Map<Long, List<IotAccessPointDTO>> productMappings = new HashMap<>();
        for (IotProductDO product : products.values()) {
            ownProduct(product);
            List<IotAccessPointDTO> mappings = readMappings(product);
            validateMappings(product, mappings);
            productMappings.put(product.getId(), mappings);
        }
        Map<Long, IotDeviceDO> devices = deviceMapper.selectList(new LambdaQueryWrapper<IotDeviceDO>()
                        .in(IotDeviceDO::getProductId, products.keySet())).stream()
                .collect(Collectors.toMap(IotDeviceDO::getId, item -> item));
        if (devices.isEmpty()) {
            throw exception(ACCESS_CONFIG_INVALID, "至少配置一台设备的接入链路");
        }
        List<IotDeviceModbusConfigDO> rows = modbusMapper.selectList(new LambdaQueryWrapper<IotDeviceModbusConfigDO>()
                .in(IotDeviceModbusConfigDO::getDeviceId, devices.keySet())
                .isNotNull(IotDeviceModbusConfigDO::getConnectionKey)
                .orderByAsc(IotDeviceModbusConfigDO::getDeviceId));
        if (rows.isEmpty()) {
            throw exception(ACCESS_CONFIG_INVALID, "至少配置一台设备的接入链路");
        }
        IotAccessRoutes routes = new IotAccessRoutes();
        List<IotAccessBindingDTO> bindings = new ArrayList<>();
        for (IotDeviceModbusConfigDO row : rows) {
            IotDeviceDO device = ownDevice(devices.get(row.getDeviceId()));
            IotProductDO product = products.get(device.getProductId());
            boolean push = Boolean.TRUE.equals(row.getPushMode());
            if (row.getPeerHost() == null || (!push && (row.getSlaveId() == null || row.getPollIntervalMillis() == null
                    || row.getPollIntervalMillis() <= gateway.getRequestTimeoutMillis()))
                    || !"tcp".equalsIgnoreCase(product.getProtocolType())) {
                throw exception(ACCESS_CONFIG_INVALID, "设备 " + device.getDeviceName() + " 的接入参数无效");
            }
            String link = row.getConnectionKey();
            String source = row.getPeerHost();
            IotAccessBindingDTO binding = new IotAccessBindingDTO();
            Long override = product.getAccessProtocolId();
            IotAccessProtocolDO protocol = protocols.get(override == null ? gateway.getProtocolId() : override);
            if (override != null) {
                binding.setArtifact(BeanUtils.toBean(protocol, IotAccessArtifactDTO.class));
            }
            binding.setReadFunction(product.getReadFunction());
            binding.setReadStart(product.getReadStart());
            binding.setReadCount(product.getReadCount());
            binding.setPrefixHex(row.getPrefixHex());
            binding.setStripPrefix(Boolean.TRUE.equals(row.getStripPrefix()));
            binding.setPushMode(push);
            try {
                routes.register(source, row.getPrefixHex(), binding.getStripPrefix(), link,
                        protocol.getArtifactKey() + "/" + protocol.getSha256() + "/" + product.getReadFunction() + "/"
                                + product.getReadStart() + "/" + product.getReadCount(), push, push ? 0 : row.getSlaveId());
            } catch (IllegalArgumentException failure) {
                throw exception(ACCESS_CONFIG_INVALID, failure.getMessage());
            }
            binding.setConnectionKey(link);
            binding.setPeerHost(source);
            binding.setTenantId(device.getTenantId());
            binding.setDeviceId(device.getId());
            binding.setProductKey(product.getProductKey());
            binding.setDeviceName(device.getDeviceName());
            binding.setSlave(push ? 0 : row.getSlaveId());
            binding.setPollIntervalMillis(push ? 0L : row.getPollIntervalMillis());
            binding.setMappings(productMappings.get(product.getId()));
            bindings.add(binding);
        }
        return bindings;
    }

    private Long saveRelease(IotAccessGatewayDO gateway, IotAccessRuntimeConfigDTO config, boolean restoring) {
        IotAccessReleaseDO row = new IotAccessReleaseDO();
        row.setGatewayId(gateway.getId());
        row.setDeptId(gateway.getDeptId());
        // 版本由数据库分配。快照中的运行版本由读取方以发布记录的主键填充。
        config.setReleaseId(null);
        config.setLastAppliedReleaseId(null);
        config.setFallback(null);
        List<Long> previouslyDeclared = gateway.getLastAppliedReleaseId() == null
                ? legacyBindingMapper.listPortDevices(config.getNodeCode(), config.getPort()) : List.of();
        if (Boolean.TRUE.equals(config.getEnabled())) {
            validateHost(config.getHost());
            Set<Long> ids = config.getBindings().stream().map(IotAccessBindingDTO::getDeviceId)
                    .collect(Collectors.toSet());
            if (!ids.containsAll(previouslyDeclared)) {
                throw exception(ACCESS_CONFIG_INVALID, "首次接管须包含原 YAML 入口的全部设备");
            }
            reserveDevices(gateway, config, ids);
        } else if (!previouslyDeclared.isEmpty()) {
            throw exception(ACCESS_CONFIG_INVALID, "原 YAML 入口仍负责采集，请先完成接管");
        }
        row.setSnapshot(JsonUtils.toJsonString(config));
        releaseMapper.insert(row);
        IotAccessGatewayDO update = new IotAccessGatewayDO();
        update.setId(gateway.getId());
        update.setActiveReleaseId(row.getId());
        // 回退只切换运行快照，不能把原草稿标成已发布。
        update.setDraftPending(restoring);
        gatewayMapper.updateById(update);
        return row.getId();
    }

    private void reserveDevices(IotAccessGatewayDO gateway, IotAccessRuntimeConfigDTO config, Set<Long> ids) {
        // 固定设备加锁顺序，并与旧 YAML 设备登记串行，避免检查后被另一节点抢先启动。
        for (Long deviceId : ids.stream().sorted().toList()) {
            legacyBindingMapper.lockDevice(deviceId);
            if (legacyBindingMapper.hasLegacyConflict(deviceId, config.getNodeCode(), config.getPort())) {
                throw exception(ACCESS_CONFIG_INVALID, "设备仍由旧 YAML 入口采集，请先在原节点和端口完成接管");
            }
            if (deviceClaimMapper.reserve(deviceId, gateway.getTenantId(), gateway.getId()) != 1) {
                throw exception(ACCESS_CONFIG_INVALID, "设备仍由其他网关采集，请先确认原网关已停止对应采集");
            }
        }
    }

    private IotAccessReleaseDO requireRelease(IotAccessGatewayDO gateway, Long releaseId) {
        IotAccessReleaseDO release = require(releaseMapper.selectById(releaseId));
        if (!Objects.equals(release.getGatewayId(), gateway.getId())) {
            throw exception(ACCESS_CONFIG_MISSING);
        }
        return release;
    }

    private IotAccessRuntimeConfigDTO readRelease(IotAccessGatewayDO gateway, Long releaseId) {
        IotAccessReleaseDO release = requireRelease(gateway, releaseId);
        IotAccessRuntimeConfigDTO config = JsonUtils.parseObject(release.getSnapshot(), IotAccessRuntimeConfigDTO.class);
        config.setReleaseId(release.getId());
        return config;
    }

    private static IotAccessRuntimeConfigDTO artifactFor(IotAccessRuntimeConfigDTO config, IotAccessBindingDTO binding) {
        if (binding.getArtifact() == null) {
            return config;
        }
        IotAccessRuntimeConfigDTO artifact = BeanUtils.toBean(binding.getArtifact(), IotAccessRuntimeConfigDTO.class);
        artifact.setGatewayId(config.getGatewayId());
        return artifact;
    }

    private void validateArtifact(IotAccessRuntimeConfigDTO config) {
        // 一种制品只预检一次，匹配模式和点位范围由插件声明，不在平台枚举驱动名称。
        Map<IotAccessArtifactDTO, List<IotAccessBindingDTO>> groups = new HashMap<>();
        groups.put(BeanUtils.toBean(config, IotAccessArtifactDTO.class), new ArrayList<>());
        for (IotAccessBindingDTO binding : config.getBindings()) {
            IotAccessRuntimeConfigDTO selected = artifactFor(config, binding);
            groups.computeIfAbsent(BeanUtils.toBean(selected, IotAccessArtifactDTO.class),
                    ignored -> new ArrayList<>()).add(binding);
        }
        for (var group : groups.entrySet()) {
            IotAccessRuntimeConfigDTO artifact = BeanUtils.toBean(group.getKey(), IotAccessRuntimeConfigDTO.class);
            artifact.setGatewayId(config.getGatewayId());
            try (LoadedProtocol loaded = loadArtifact(artifact)) {
                // 所有产品覆盖默认协议时，默认包也必须与 TCP 监听兼容。
                if (loaded.getDriver() instanceof MqttProtocolDriver) {
                    throw exception(ACCESS_CONFIG_INVALID, "TCP 网关不能发布 MQTT 制品");
                }
                for (IotAccessBindingDTO binding : group.getValue()) {
                    validateDriver(loaded, binding);
                }
            } catch (IOException e) {
                throw exception(ACCESS_ARTIFACT_INVALID);
            }
        }
    }

    private ProtocolDriver validateDriver(LoadedProtocol loaded, IotAccessBindingDTO binding) {
        ProtocolDriver driver;
        try {
            driver = binding.getReadFunction() == null ? loaded.getDriver() : loaded.getDriver()
                    .withReadWindow(binding.getReadFunction(), binding.getReadStart(), binding.getReadCount());
        } catch (IllegalArgumentException failure) {
            throw exception(ACCESS_CONFIG_INVALID, failure.getMessage());
        }
        if (driver instanceof MqttProtocolDriver) {
            throw exception(ACCESS_CONFIG_INVALID, "MQTT 制品请使用 MQTT 接入监听，不能绑定 TCP 网关");
        }
        if (driver.isPush() != Boolean.TRUE.equals(binding.getPushMode())) {
            throw exception(ACCESS_CONFIG_INVALID, "设备 " + binding.getDeviceName() + " 的采集方式与协议包不一致");
        }
        if (binding.getMappings() != null && binding.getMappings().stream().anyMatch(point ->
                point.getRegisterAddress() + point.getByteOrder().length() / 2 > driver.registerCount())) {
            throw exception(ACCESS_CONFIG_INVALID, "配置点位超出驱动提供的寄存器范围");
        }
        return driver;
    }

    private LoadedProtocol loadArtifact(IotAccessRuntimeConfigDTO config) {
        try {
            return new ProtocolArtifactLoader(Path.of(artifactDirectory))
                    .load(config.getArtifactKey(), config.getSha256(), config.getDriverKey(), config.getVersion());
        } catch (IOException | RuntimeException e) {
            log.warn("[接入管理][制品加载失败 网关={} 制品={} 版本={}]", config.getGatewayId(),
                    config.getArtifactKey(), config.getVersion(), e);
            throw exception(ACCESS_ARTIFACT_INVALID);
        }
    }

    private List<IotAccessPointDTO> readMappings(IotProductDO product) {
        if (product.getAccessMapping() == null || product.getAccessMapping().isBlank()) {
            return List.of();
        }
        return JsonUtils.parseObject(product.getAccessMapping(), new TypeReference<List<IotAccessPointDTO>>() { });
    }

    private void validateMappings(IotProductDO product, List<IotAccessPointDTO> mappings) {
        if (mappings == null || mappings.isEmpty()) {
            return;
        }
        if (mappings.size() > 64) {
            throw exception(ACCESS_CONFIG_INVALID, "产品点位映射最多配置 64 项");
        }
        Set<String> numericAttributes = thingModelMapper
                .selectListByProductIdAndType(product.getId(), IotThingModelTypeEnum.PROPERTY.getType()).stream()
                .filter(item -> item.getProperty() != null && item.getProperty().getDataType() != null
                        && Set.of("int", "long", "float", "double").contains(item.getProperty().getDataType()))
                .map(IotThingModelDO::getIdentifier).collect(Collectors.toSet());
        Set<String> identifiers = new HashSet<>();
        for (IotAccessPointDTO point : mappings) {
            if (point == null || !numericAttributes.contains(point.getIdentifier())
                    || !identifiers.add(point.getIdentifier()) || !isValidPoint(point)) {
                throw exception(ACCESS_CONFIG_INVALID, "产品点位重复、目标属性无效或换算参数无效");
            }
        }
    }

    private static boolean isValidPoint(IotAccessPointDTO point) {
        String type = point.getDataType();
        String order = point.getByteOrder();
        Integer address = point.getRegisterAddress();
        BigDecimal scale = point.getScale();
        if (type == null || order == null || address == null || address < 0 || scale == null
                || scale.scale() > 12 || scale.abs().compareTo(BigDecimal.valueOf(1_000_000_000L)) > 0) {
            return false;
        }
        return switch (type) {
            case "uint16", "int16" -> address <= 65535 && Set.of("AB", "BA").contains(order);
            case "uint32", "int32" -> address <= 65534 && Set.of("ABCD", "BADC", "CDAB", "DCBA").contains(order);
            default -> false;
        };
    }

    private void validateAvailable(Long networkId, Long gatewayId) {
        // 一期网络组件绑定唯一已发布网关，停用后保留原入口归属，避免重启时重新启用旧监听。
        for (IotAccessGatewayDO other : gatewayMapper.selectList(IotAccessGatewayDO::getNetworkId, networkId)) {
            if (!Objects.equals(other.getId(), gatewayId) && other.getActiveReleaseId() != null) {
                throw exception(ACCESS_CONFIG_IN_USE);
            }
        }
    }

    private boolean usedNetwork(Long networkId) {
        return gatewayMapper.selectList(IotAccessGatewayDO::getNetworkId, networkId).stream()
                .anyMatch(gateway -> gateway.getActiveReleaseId() != null);
    }

    private IotAccessGatewayDO gatewayDraft(IotAccessGatewaySaveReqVO req) {
        IotAccessGatewayDO row = BeanUtils.toBean(req, IotAccessGatewayDO.class);
        row.setRequestTimeoutMillis(req.getRequestTimeoutMillis() == null ? DEFAULT_TIMEOUT : req.getRequestTimeoutMillis());
        row.setResyncOnConnect(req.getResyncOnConnect() == null || req.getResyncOnConnect());
        row.setPartialReadRetry(Boolean.TRUE.equals(req.getPartialReadRetry()));
        return row;
    }

    private IotAccessNetworkDO lockNetwork(Long id) {
        IotAccessNetworkDO row = require(networkMapper.selectOne(new LambdaQueryWrapper<IotAccessNetworkDO>()
                .eq(IotAccessNetworkDO::getId, id).last("FOR UPDATE")));
        requireDepartment(row.getDeptId());
        return row;
    }

    // 在保存和发布时均限制传输类型，避免通过直接提交编号绕过选择器。
    private static void requireTcpProtocol(IotAccessProtocolDO protocol) {
        if (!"tcp".equals(protocol.getTransport())) {
            throw exception(ACCESS_CONFIG_INVALID, "TCP 网关仅支持 TCP 协议包");
        }
    }

    private IotAccessProtocolDO lockProtocol(Long id) {
        IotAccessProtocolDO row = require(protocolMapper.selectOne(new LambdaQueryWrapper<IotAccessProtocolDO>()
                .eq(IotAccessProtocolDO::getId, id).last("FOR UPDATE")));
        requireDepartment(row.getDeptId());
        return row;
    }

    // 变更绑定与标记待发布在同一事务中完成。换绑时新旧两个网关均需重新发布。
    private IotAccessGatewayDO markDraft(Long id) {
        IotAccessGatewayDO gateway = lockGateway(id);
        if (!Boolean.TRUE.equals(gateway.getDraftPending())) {
            gatewayMapper.update(new LambdaUpdateWrapper<IotAccessGatewayDO>()
                    .eq(IotAccessGatewayDO::getId, id).set(IotAccessGatewayDO::getDraftPending, true));
        }
        return gateway;
    }

    private IotAccessGatewayDO lockGateway(Long id) {
        IotAccessGatewayDO row = require(gatewayMapper.selectOne(new LambdaQueryWrapper<IotAccessGatewayDO>()
                .eq(IotAccessGatewayDO::getId, id).last("FOR UPDATE")));
        requireDepartment(row.getDeptId());
        return row;
    }

    private Long ownedDepartment() {
        long deptId = enterpriseContext.requireScope().deptId();
        requireDepartment(deptId);
        return deptId;
    }

    private IotProductDO ownProduct(IotProductDO product) {
        IotProductDO row = require(product);
        requireDepartment(row.getDeptId());
        return row;
    }

    private IotDeviceDO ownDevice(IotDeviceDO device) {
        IotDeviceDO row = require(device);
        requireDepartment(row.getDeptId());
        return row;
    }

    private void requireDepartment(Long deptId) {
        if (deptId == null || !enterpriseContext.requireDepartments().contains(deptId)
                || !dataPermission.hasDeptPermission(deptId)) {
            throw exception(FORBIDDEN);
        }
    }

    private static void validateHost(String host) {
        if (!InetAddresses.isInetAddress(host)) {
            throw exception(ACCESS_CONFIG_INVALID, "网络组件监听地址必须填写有效 IPv4");
        }
        var address = InetAddresses.forString(host);
        if (!(address instanceof Inet4Address) || address.isLoopbackAddress()
                || address.isLinkLocalAddress() || address.isMulticastAddress()) {
            throw exception(ACCESS_CONFIG_INVALID, "监听地址须为设备可达的 IPv4，容器部署填写 0.0.0.0");
        }
    }

    private static <T> T require(T result) {
        if (result == null) {
            throw exception(ACCESS_CONFIG_MISSING);
        }
        return result;
    }

    private Map<Long, Long> lastPropertyTimes(Long tenantId, Set<Long> ids) {
        // TDengine 部署不加载 PostgreSQL 消息 Mapper，不把消息投递时间冒充入库时间。
        IotDeviceMessagePgMapper mapper = messageMappers.getIfAvailable();
        if (mapper == null || ids.isEmpty()) {
            return Map.of();
        }
        return mapper.selectLastPropertyTimes(tenantId, ids, IotDeviceMessageMethodEnum.PROPERTY_POST.getMethod())
                .stream().collect(Collectors.toMap(IotDeviceMessageDO::getDeviceId, IotDeviceMessageDO::getTs));
    }

    @Override
    public List<IotAccessRouteRespVO> previewRoutes(Long id) {
        IotAccessGatewayDO gateway = require(gatewayMapper.selectById(id));
        requireDepartment(gateway.getDeptId());
        IotAccessRuntimeConfigDTO config = draft(gateway);
        Map<Long, IotDeviceDO> sources = new HashMap<>();
        Map<Long, IotProductDO> products = new HashMap<>();
        if (security.hasPermission("iot:product:query") && !config.getBindings().isEmpty()) {
            deviceMapper.selectByIds(config.getBindings().stream().map(IotAccessBindingDTO::getDeviceId).toList())
                    .forEach(device -> sources.put(device.getId(), device));
            if (!sources.isEmpty()) {
                productMapper.selectByIds(sources.values().stream().map(IotDeviceDO::getProductId).collect(Collectors.toSet()))
                        .forEach(product -> products.put(product.getId(), product));
            }
        }
        return config.getBindings().stream().map(binding -> {
            IotAccessRouteRespVO row = BeanUtils.toBean(binding, IotAccessRouteRespVO.class);
            IotAccessRuntimeConfigDTO selected = artifactFor(config, binding);
            IotDeviceDO source = sources.get(binding.getDeviceId());
            IotProductDO product = source == null ? null : products.get(source.getProductId());
            if (product != null && Objects.equals(product.getProductKey(), binding.getProductKey())) {
                row.setProductId(product.getId());
                row.setProductName(product.getName());
            }
            row.setPort(config.getPort());
            row.setDriverKey(selected.getDriverKey());
            row.setVersion(selected.getVersion());
            if (Boolean.TRUE.equals(binding.getPushMode())) {
                row.setSlave(null);
            }
            return row;
        }).toList();
    }

    private boolean fresh(IotAccessRuntimeStatusDO status) {
        return status != null && status.getInstanceId() != null && status.getUpdateTime() != null
                && !status.getUpdateTime().isBefore(LocalDateTime.now().minus(LOCAL_LEASE_MILLIS, ChronoUnit.MILLIS))
                && leases.isCurrent(status.getNodeCode(), status.getInstanceId());
    }

    @Override
    public IotAccessMqttDecodeRespVO decodeMqtt(IotAccessMqttDecodeReqVO req) {
        IotAccessProtocolDO protocol = require(protocolMapper.selectById(req.getId()));
        requireDepartment(protocol.getDeptId());
        if (!"mqtt".equals(protocol.getTransport())) {
            throw exception(ACCESS_CONFIG_INVALID, "请选择 MQTT 类型的协议版本");
        }
        IotAccessRuntimeConfigDTO artifact = new IotAccessRuntimeConfigDTO();
        setArtifact(artifact, protocol);
        // 使用与网关相同的摘要校验和驱动，不走设备认证、消息总线或任何下行通道。
        try (LoadedProtocol loaded = loadArtifact(artifact)) {
            if (!(loaded.getDriver() instanceof MqttProtocolDriver driver)) {
                throw exception(ACCESS_CONFIG_INVALID, "该协议不支持 MQTT 报文试解析");
            }
            Map<String, Object> body = JsonUtils.getObjectMapper().readValue(req.getPayload(),
                    new TypeReference<Map<String, Object>>() { });
            var result = BeanUtils.toBean(driver.receive(req.getDevice(), body), IotAccessMqttDecodeRespVO.class);
            result.setParserVersion(driver.getParserVersion());
            return result;
        } catch (IllegalArgumentException | tools.jackson.core.JacksonException invalid) {
            throw exception(ACCESS_CONFIG_INVALID, "请检查设备标识、JSON 格式和协议属性范围");
        } catch (IOException failure) {
            throw exception(ACCESS_ARTIFACT_INVALID);
        }
    }

    /** 仅对有消息权限的可见设备核对入库，内部轮询编号不会发送到页面。 */
    private void fillStoredPolls(Long tenantId, List<IotAccessDeviceStatsDTO> rows, boolean messages) {
        IotDeviceMessagePgMapper mapper = messages ? messageMappers.getIfAvailable() : null;
        List<IotAccessDeviceStatsDTO> samples = new ArrayList<>();
        for (IotAccessDeviceStatsDTO row : rows) {
            // 清除运行回执可能携带的值，入库数只以时序数据库为准。
            row.setStoredPolls(null);
            row.setSampledPolls(null);
            if (mapper != null && row.getRecentPollIds() != null && !row.getRecentPollIds().isEmpty()) {
                samples.add(row);
            }
        }
        for (int start = 0; start < samples.size(); start += 64) {
            var batch = samples.subList(start, Math.min(start + 64, samples.size()));
            Map<Long, Integer> counts = mapper.countStoredPolls(tenantId, batch,
                            IotDeviceMessageMethodEnum.PROPERTY_POST.getMethod()).stream()
                    .collect(Collectors.toMap(IotAccessDeviceStatsDTO::getDeviceId, IotAccessDeviceStatsDTO::getStoredPolls));
            for (var row : batch) {
                row.setSampledPolls(row.getRecentPollIds().size());
                row.setStoredPolls(counts.getOrDefault(row.getDeviceId(), 0));
            }
        }
        rows.forEach(row -> row.setRecentPollIds(null));
    }

    /** 网关列表只汇总有权查看的设备和真实入库记录，不回传原始报文或轮询编号。 */
    private void fillOverview(List<IotAccessGatewayRespVO> views) {
        if (views.isEmpty()) {
            return;
        }
        var statuses = statusMapper.selectList(new LambdaQueryWrapper<IotAccessRuntimeStatusDO>()
                .in(IotAccessRuntimeStatusDO::getGatewayId, views.stream().map(IotAccessGatewayRespVO::getId).toList()));
        var byGateway = statuses.stream().collect(Collectors.toMap(IotAccessRuntimeStatusDO::getGatewayId, item -> item));
        var nodes = statuses.stream().map(IotAccessRuntimeStatusDO::getNodeCode).collect(Collectors.toSet());
        List<String> live = nodes.isEmpty() ? List.of() : leases.activeInstances(nodes);
        boolean devices = security.hasPermission("iot:device:query");
        Map<Long, List<IotAccessDeviceStatsDTO>> grouped = new HashMap<>();
        for (IotAccessGatewayRespVO view : views) {
            var status = byGateway.get(view.getId());
            if (view.getActiveReleaseId() == null) {
                continue;
            }
            if (status == null || !Objects.equals(status.getReleaseId(), view.getActiveReleaseId())) {
                view.setRuntimeStatus("PENDING");
            } else if (status.getInstanceId() == null || !live.contains(status.getInstanceId())
                    || status.getUpdateTime() == null
                    || status.getUpdateTime().isBefore(LocalDateTime.now().minus(LOCAL_LEASE_MILLIS, ChronoUnit.MILLIS))) {
                view.setRuntimeStatus("STALE");
            } else {
                view.setRuntimeStatus(status.getStatus());
                view.setAppliedReleaseId(status.getAppliedReleaseId());
                if (devices && status.getAppliedReleaseId() != null && status.getDeviceStats() != null) {
                    grouped.put(view.getId(), JsonUtils.parseObject(status.getDeviceStats(),
                            new TypeReference<List<IotAccessDeviceStatsDTO>>() { }));
                }
            }
        }
        Set<Long> ids = grouped.values().stream().flatMap(List::stream).map(IotAccessDeviceStatsDTO::getDeviceId)
                .collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return;
        }
        var departments = enterpriseContext.requireDepartments();
        Map<Long, IotDeviceDO> visible = deviceMapper.selectByIds(ids).stream()
                .filter(device -> device.getDeptId() != null && departments.contains(device.getDeptId())
                        && dataPermission.hasDeptPermission(device.getDeptId()))
                .collect(Collectors.toMap(IotDeviceDO::getId, device -> device));
        boolean messages = security.hasPermission("iot:device:message-query");
        Long tenant = TenantContextHolder.getRequiredTenantId();
        var times = messages ? lastPropertyTimes(tenant, visible.keySet()) : Map.<Long, Long>of();
        fillStoredPolls(tenant, grouped.values().stream().flatMap(List::stream)
                .filter(row -> visible.containsKey(row.getDeviceId())).toList(), messages);
        for (var view : views) {
            if (!grouped.containsKey(view.getId())) {
                continue;
            }
            var rows = grouped.get(view.getId()).stream().filter(row -> visible.containsKey(row.getDeviceId())).toList();
            view.setDeviceCount(rows.size());
            view.setOnlineCount((int) rows.stream().filter(row -> Objects.equals(visible.get(row.getDeviceId()).getState(), 1)).count());
            view.setStoredAt(rows.stream().map(row -> times.get(row.getDeviceId())).filter(Objects::nonNull)
                    .max(Long::compare).orElse(null));
            if (messages && rows.stream().anyMatch(row -> row.getSampledPolls() != null)) {
                view.setSampledPolls(rows.stream().map(IotAccessDeviceStatsDTO::getSampledPolls)
                        .filter(Objects::nonNull).mapToInt(Integer::intValue).sum());
                view.setStoredPolls(rows.stream().map(IotAccessDeviceStatsDTO::getStoredPolls)
                        .filter(Objects::nonNull).mapToInt(Integer::intValue).sum());
            }
        }
    }

    /** 摘要绑定快照和新旧版本。发布事务内再次核对，拒绝跨页面的陈旧确认。 */
    static String fingerprint(IotAccessGatewayDO gateway, IotAccessRuntimeConfigDTO draft) {
        String source = gateway.getId() + "/" + gateway.getActiveReleaseId() + "/" + gateway.getLastAppliedReleaseId()
                + "/" + gateway.getEnabled() + "/" + gateway.getUpdateTime()
                + "/" + (draft == null ? "stop" : JsonUtils.toJsonString(draft));
        return org.apache.commons.codec.digest.DigestUtils.sha256Hex(source);
    }

    @Override
    public IotAccessImpactRespVO impact(Long id) {
        IotAccessGatewayDO gateway = require(gatewayMapper.selectById(id));
        requireDepartment(gateway.getDeptId());
        IotAccessNetworkDO network = require(networkMapper.selectById(gateway.getNetworkId()));
        requireDepartment(network.getDeptId());
        var config = Boolean.TRUE.equals(gateway.getEnabled()) ? draft(gateway) : null;
        var result = new IotAccessImpactRespVO();
        result.setEnabled(gateway.getEnabled());
        result.setPort(network.getPort());
        result.setNodeOnline(!leases.activeInstances(Set.of(network.getNodeCode())).isEmpty());
        result.setFingerprint(fingerprint(gateway, config));
        if (security.hasPermission("iot:device:query")) {
            Set<Long> included = config == null ? Set.of() : config.getBindings().stream()
                    .map(IotAccessBindingDTO::getDeviceId).collect(Collectors.toSet());
            Set<Long> removed = new HashSet<>();
            java.util.stream.Stream.of(gateway.getActiveReleaseId(), gateway.getLastAppliedReleaseId())
                    .filter(Objects::nonNull).distinct().forEach(version -> readRelease(gateway, version).getBindings()
                            .forEach(binding -> removed.add(binding.getDeviceId())));
            removed.removeAll(included);
            Set<Long> affected = new HashSet<>(included);
            affected.addAll(removed);
            var departments = enterpriseContext.requireDepartments();
            List<IotDeviceDO> visible = affected.isEmpty() ? List.of() : deviceMapper.selectByIds(affected).stream()
                    .filter(item -> item.getDeptId() != null && departments.contains(item.getDeptId())
                            && dataPermission.hasDeptPermission(item.getDeptId())).toList();
            result.setIncluded(visible.stream().filter(item -> included.contains(item.getId()))
                    .map(IotDeviceDO::getDeviceName).sorted().toList());
            result.setRemoved(visible.stream().filter(item -> removed.contains(item.getId()))
                    .map(IotDeviceDO::getDeviceName).sorted().toList());
        }
        return result;
    }

    @Override
    public List<IotAccessDeploymentRespVO> deployments() {
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        Map<Long, IotAccessDeploymentRespVO> rows = new HashMap<>();
        for (var listener : deployment.getProtocols()) {
            var serial = listener.getW610();
            if (!listener.isEnabled() || !"tcp".equals(listener.getProtocol()) || serial == null || !serial.isEnabled()) {
                continue;
            }
            for (var station : serial.getBindings()) {
                if (tenantId.equals(station.getTenantId()) && station.getDeviceId() != null) {
                    var row = new IotAccessDeploymentRespVO();
                    row.setPort(listener.getPort());
                    row.setSlave(station.getSlave());
                    row.setDeviceId(station.getDeviceId());
                    rows.put(station.getDeviceId(), row);
                }
            }
        }
        if (rows.isEmpty()) {
            return List.of();
        }
        // 存量设备无部门时沿用产品补登权限，不能向普通岗位泄露未归属档案。
        boolean admin = canRegisterDepartment();
        var departments = enterpriseContext.requireDepartments();
        java.util.function.Predicate<Long> allowed = dept -> dept == null ? admin
                : departments.contains(dept) && dataPermission.hasDeptPermission(dept);
        var devices = deviceMapper.selectByIds(rows.keySet()).stream()
                .filter(item -> tenantId.equals(item.getTenantId()) && allowed.test(item.getDeptId())).toList();
        if (devices.isEmpty()) {
            return List.of();
        }
        var products = productMapper.selectByIds(devices.stream().map(IotDeviceDO::getProductId).collect(Collectors.toSet()))
                .stream().filter(item -> tenantId.equals(item.getTenantId()) && allowed.test(item.getDeptId()))
                .collect(Collectors.toMap(IotProductDO::getId, item -> item));
        var visible = devices.stream().filter(device -> products.containsKey(device.getProductId())).toList();
        var times = security.hasPermission("iot:device:message-query")
                ? lastPropertyTimes(tenantId, visible.stream().map(IotDeviceDO::getId).collect(Collectors.toSet()))
                : Map.<Long, Long>of();
        boolean productAccess = security.hasPermission("iot:product:query");
        return visible.stream().map(device -> {
            var row = rows.get(device.getId());
            var product = products.get(device.getProductId());
            row.setDepartmentPending(device.getDeptId() == null || product.getDeptId() == null);
            row.setDeviceName(device.getDeviceName());
            row.setNickname(device.getNickname());
            row.setState(device.getState());
            row.setStoredAt(times.get(device.getId()));
            if (productAccess) {
                row.setProductId(product.getId());
                row.setProductName(product.getName());
            }
            return row;
        }).sorted(java.util.Comparator.comparing(IotAccessDeploymentRespVO::getDeviceId)).toList();
    }
}

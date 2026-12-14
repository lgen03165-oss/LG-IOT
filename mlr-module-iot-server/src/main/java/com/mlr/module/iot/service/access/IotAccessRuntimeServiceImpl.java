package com.mlr.module.iot.service.access;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mlr.framework.common.util.json.JsonUtils;
import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.framework.datapermission.core.annotation.DataPermission;
import com.mlr.framework.tenant.core.aop.TenantIgnore;
import com.mlr.module.iot.core.biz.dto.IotAccessBindingDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessLegacyDeviceDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeConfigDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeSnapshotDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeStatusDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeSyncDTO;
import com.mlr.module.iot.dal.dataobject.access.IotAccessGatewayDO;
import com.mlr.module.iot.dal.dataobject.access.IotAccessNetworkDO;
import com.mlr.module.iot.dal.dataobject.access.IotAccessReleaseDO;
import com.mlr.module.iot.dal.dataobject.access.IotAccessRuntimeStatusDO;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceDO;
import com.mlr.module.iot.dal.mysql.access.IotAccessDeviceClaimMapper;
import com.mlr.module.iot.dal.mysql.access.IotAccessGatewayMapper;
import com.mlr.module.iot.dal.mysql.access.IotAccessLegacyBindingMapper;
import com.mlr.module.iot.dal.mysql.access.IotAccessNetworkMapper;
import com.mlr.module.iot.dal.mysql.access.IotAccessNodeLeaseMapper;
import com.mlr.module.iot.dal.mysql.access.IotAccessReleaseMapper;
import com.mlr.module.iot.dal.mysql.access.IotAccessRuntimeStatusMapper;
import com.mlr.module.iot.dal.mysql.device.IotDeviceMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.core.biz.IotAccessRuntimeApi.LEASE_MILLIS;
import static com.mlr.module.iot.enums.ErrorCodeConstants.ACCESS_CONFIG_INVALID;

/** 使用部署节点和历史快照约束系统级运行读取及服务回执。 */
@Service
public class IotAccessRuntimeServiceImpl implements IotAccessRuntimeService {

    private static final Pattern NODE_CODE = Pattern.compile("[A-Za-z0-9_.-]{1,64}");
    private static final Pattern INSTANCE_ID = Pattern.compile(
            "[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}");
    private static final Set<String> STATUS_CODES = Set.of("APPLIED", "FAILED", "STOPPED");

    @Resource
    private IotAccessNetworkMapper networkMapper;

    @Resource
    private IotAccessGatewayMapper gatewayMapper;

    @Resource
    private IotAccessReleaseMapper releaseMapper;

    @Resource
    private IotAccessRuntimeStatusMapper statusMapper;

    @Resource
    private IotAccessDeviceClaimMapper claims;

    @Resource
    private IotAccessNodeLeaseMapper leases;

    @Resource
    private IotAccessLegacyBindingMapper legacyBindings;

    @Resource
    private IotDeviceMapper devices;

    @Override
    @TenantIgnore
    @DataPermission(enable = false)
    @Transactional
    public IotAccessRuntimeSnapshotDTO synchronize(IotAccessRuntimeSyncDTO request) {
        String node = normalizeNode(request.getNodeCode());
        String instance = validateInstance(request.getInstanceId());
        if (leases.acquire(node, instance, LEASE_MILLIS) != 1) {
            return null;
        }
        Map<Long, IotAccessLegacyDeviceDTO> legacyDevices = indexLegacyDevices(request.getLegacyDevices());
        List<IotAccessRuntimeConfigDTO> published = readPublished(node);
        Set<Integer> retired = published.stream().filter(config -> config.getLastAppliedReleaseId() != null)
                .map(IotAccessRuntimeConfigDTO::getPort).collect(Collectors.toSet());
        IotAccessRuntimeSnapshotDTO result = new IotAccessRuntimeSnapshotDTO();
        result.setPublished(published);
        result.setAllowedLegacyPorts(synchronizeLegacy(node, legacyDevices, retired));
        return result;
    }

    private static Map<Long, IotAccessLegacyDeviceDTO> indexLegacyDevices(List<IotAccessLegacyDeviceDTO> bindings) {
        if (bindings == null) {
            throw exception(ACCESS_CONFIG_INVALID, "旧 YAML 设备清单为空");
        }
        Map<Long, IotAccessLegacyDeviceDTO> indexed = new HashMap<>();
        for (IotAccessLegacyDeviceDTO item : bindings) {
            if (item == null || item.getDeviceId() == null || item.getDeviceId() <= 0
                    || item.getTenantId() == null || item.getTenantId() < 0 || item.getPort() == null
                    || item.getPort() < 1 || item.getPort() > 65535
                    || indexed.putIfAbsent(item.getDeviceId(), item) != null) {
                throw exception(ACCESS_CONFIG_INVALID, "旧 YAML 设备清单中的设备归属或监听端口无效");
            }
        }
        return indexed;
    }

    private Set<Integer> synchronizeLegacy(String node, Map<Long, IotAccessLegacyDeviceDTO> bindings,
                                           Set<Integer> retired) {
        // 真实设备租户用于防止旧 YAML 中错填的设备编号占用其他租户的采集归属。
        Set<Long> desiredIds = bindings.values().stream().filter(item -> !retired.contains(item.getPort()))
                .map(IotAccessLegacyDeviceDTO::getDeviceId).collect(Collectors.toSet());
        Map<Long, Long> owners = desiredIds.isEmpty() ? Map.of() : devices.selectByIds(desiredIds).stream()
                .collect(Collectors.toMap(IotDeviceDO::getId, IotDeviceDO::getTenantId));
        // 租约保证旧进程不会继续轮询。未配置或平台已接管的端口可释放旧归属。
        Set<Long> keys = new TreeSet<>(legacyBindings.listNodeDevices(node));
        keys.addAll(desiredIds);
        Set<Integer> allowed = new HashSet<>();
        Set<Integer> blocked = new HashSet<>();
        for (Long id : keys) {
            legacyBindings.lockDevice(id);
            IotAccessLegacyDeviceDTO binding = bindings.get(id);
            if (binding == null || retired.contains(binding.getPort())) {
                legacyBindings.remove(id, node);
            } else if (!Objects.equals(owners.get(id), binding.getTenantId())) {
                legacyBindings.remove(id, node);
                blocked.add(binding.getPort());
            } else if (legacyBindings.hasPublishedConflict(id, node, binding.getPort())
                    || legacyBindings.register(id, node, binding.getPort()) != 1) {
                blocked.add(binding.getPort());
            } else {
                allowed.add(binding.getPort());
            }
        }
        allowed.removeAll(blocked);
        return allowed;
    }

    private List<IotAccessRuntimeConfigDTO> readPublished(String node) {
        // 监听属于部署节点，可包含该节点获准承载的多个租户；只下发明确发布的快照。
        List<IotAccessNetworkDO> networks = networkMapper.selectList(IotAccessNetworkDO::getNodeCode, node);
        if (networks.isEmpty()) {
            return List.of();
        }
        List<Long> ids = networks.stream().map(IotAccessNetworkDO::getId).toList();
        List<IotAccessGatewayDO> gateways = gatewayMapper.selectList(new LambdaQueryWrapper<IotAccessGatewayDO>()
                .in(IotAccessGatewayDO::getNetworkId, ids).isNotNull(IotAccessGatewayDO::getActiveReleaseId));
        if (gateways.isEmpty()) {
            return List.of();
        }
        Set<Long> published = gateways.stream()
                .flatMap(gateway -> Stream.of(gateway.getActiveReleaseId(), gateway.getLastAppliedReleaseId()))
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, IotAccessReleaseDO> versions = releaseMapper.selectByIds(published).stream()
                .collect(Collectors.toMap(IotAccessReleaseDO::getId, Function.identity()));
        // 缺失快照不能被解释成网关删除，否则同步会误停正在运行的监听。
        return gateways.stream().map(gateway -> {
            IotAccessRuntimeConfigDTO config = publishedWithFallback(gateway, versions, node);
            if (config == null) {
                throw exception(ACCESS_CONFIG_INVALID, "目标版本与网关或部署节点不匹配");
            }
            return config;
        }).toList();
    }

    @Override
    @TenantIgnore
    public boolean releaseLease(IotAccessRuntimeSyncDTO request) {
        return leases.release(normalizeNode(request.getNodeCode()), validateInstance(request.getInstanceId())) == 1;
    }

    @Override
    @TenantIgnore
    @DataPermission(enable = false)
    @Transactional
    public boolean report(IotAccessRuntimeStatusDTO report) {
        String node = normalizeNode(report.getNodeCode());
        if (leases.lockCurrent(node, validateInstance(report.getInstanceId())) == null) {
            return false;
        }
        if (report.getGatewayId() == null || report.getReleaseId() == null
                || report.getStatus() == null || !STATUS_CODES.contains(report.getStatus())
                || report.getActiveConnections() == null || report.getActiveConnections() < 0) {
            throw exception(ACCESS_CONFIG_INVALID, "运行回执参数无效");
        }
        // 与发布使用同一行锁，延迟到达的旧版本回执不会覆盖新版本目标。
        IotAccessGatewayDO gateway = gatewayMapper.selectOne(new LambdaQueryWrapper<IotAccessGatewayDO>()
                .eq(IotAccessGatewayDO::getId, report.getGatewayId()).last("FOR UPDATE"));
        if (gateway == null || !Objects.equals(gateway.getActiveReleaseId(), report.getReleaseId())) {
            return false;
        }
        IotAccessRuntimeConfigDTO target = snapshot(gateway, releaseMapper.selectById(report.getReleaseId()), node);
        IotAccessRuntimeConfigDTO running = Objects.equals(report.getReleaseId(), report.getAppliedReleaseId())
                ? target : report.getAppliedReleaseId() == null ? null
                : snapshot(gateway, releaseMapper.selectById(report.getAppliedReleaseId()), node);
        if (target == null || (report.getAppliedReleaseId() != null && running == null)) {
            return false;
        }
        boolean applied = "APPLIED".equals(report.getStatus());
        boolean stopped = "STOPPED".equals(report.getStatus());
        if ((applied && !(Boolean.TRUE.equals(target.getEnabled())
                        && Objects.equals(report.getReleaseId(), report.getAppliedReleaseId())))
                || (stopped && (Boolean.TRUE.equals(target.getEnabled())
                    || (report.getAppliedReleaseId() != null
                        && !Objects.equals(report.getAppliedReleaseId(), target.getReleaseId()))
                    || report.getActiveConnections() != 0))) {
            throw exception(ACCESS_CONFIG_INVALID, "运行回执与目标版本的状态不一致");
        }
        IotAccessRuntimeStatusDO status = BeanUtils.toBean(report, IotAccessRuntimeStatusDO.class);
        // 仅持久化实际运行快照中的设备，不接受跨租户或其他网关的诊断信息。
        if (report.getDevices() != null && !report.getDevices().isEmpty()) {
            if (running == null || !Boolean.TRUE.equals(running.getEnabled())) {
                return false;
            }
            Set<Long> allowed = running.getBindings().stream()
                    .filter(item -> Objects.equals(item.getTenantId(), gateway.getTenantId()))
                    .map(IotAccessBindingDTO::getDeviceId).collect(Collectors.toSet());
            for (var item : report.getDevices()) {
                if (item == null || !allowed.remove(item.getDeviceId())
                        || (item.getRawHex() != null && item.getRawHex().length() > 4096)
                        || !validPollIds(item.getRecentPollIds())) {
                    return false;
                }
            }
            status.setDeviceStats(JsonUtils.toJsonString(report.getDevices()));
        }
        status.setNodeCode(node);
        status.setTenantId(gateway.getTenantId());
        status.setDeptId(gateway.getDeptId());
        String error = status.getError();
        if (error != null && error.length() > 512) {
            status.setError(error.substring(0, 512));
        }
        // 完成全部设备和版本校验后才能释放旧版本的设备占用。
        if ((applied || stopped) && !Objects.equals(gateway.getLastAppliedReleaseId(), target.getReleaseId())) {
            persistApplied(gateway, target, applied);
        }
        statusMapper.upsert(status);
        return true;
    }

    private void persistApplied(IotAccessGatewayDO gateway, IotAccessRuntimeConfigDTO target, boolean enabled) {
        IotAccessGatewayDO update = new IotAccessGatewayDO();
        update.setId(gateway.getId());
        update.setLastAppliedReleaseId(target.getReleaseId());
        gatewayMapper.updateById(update);
        // 只有当前发布已确认替换或关闭旧监听，才允许其他网关占用旧设备。
        List<Long> retained = enabled ? target.getBindings().stream().map(IotAccessBindingDTO::getDeviceId).toList()
                : List.of();
        claims.releaseExcept(gateway.getTenantId(), gateway.getId(), retained);
    }

    private static IotAccessRuntimeConfigDTO publishedWithFallback(IotAccessGatewayDO gateway,
                                                                   Map<Long, IotAccessReleaseDO> versions,
                                                                   String node) {
        IotAccessRuntimeConfigDTO target = snapshot(gateway, versions.get(gateway.getActiveReleaseId()), node);
        Long lastApplied = gateway.getLastAppliedReleaseId();
        if (target != null && lastApplied != null && !Objects.equals(target.getReleaseId(), lastApplied)) {
            target.setFallback(snapshot(gateway, versions.get(lastApplied), node));
        }
        return target;
    }

    private static IotAccessRuntimeConfigDTO snapshot(IotAccessGatewayDO gateway, IotAccessReleaseDO release,
                                                       String node) {
        if (release == null || !Objects.equals(release.getGatewayId(), gateway.getId())
                || !Objects.equals(release.getTenantId(), gateway.getTenantId())) {
            return null;
        }
        IotAccessRuntimeConfigDTO dto = JsonUtils.parseObject(release.getSnapshot(), IotAccessRuntimeConfigDTO.class);
        if (!node.equals(dto.getNodeCode()) || !Objects.equals(dto.getGatewayId(), gateway.getId())) {
            return null;
        }
        dto.setReleaseId(release.getId());
        dto.setLastAppliedReleaseId(gateway.getLastAppliedReleaseId());
        return dto;
    }

    private static String validateInstance(String instance) {
        if (instance == null || !INSTANCE_ID.matcher(instance).matches()) {
            throw exception(ACCESS_CONFIG_INVALID, "接入节点实例标识无效");
        }
        return instance;
    }

    private static String normalizeNode(String nodeCode) {
        if (nodeCode == null || !NODE_CODE.matcher(nodeCode).matches()) {
            throw exception(ACCESS_CONFIG_INVALID, "部署节点标识无效");
        }
        return nodeCode.toLowerCase(Locale.ROOT);
    }

    @Override
    @TenantIgnore
    public boolean renewLease(IotAccessRuntimeSyncDTO request) {
        return leases.renew(normalizeNode(request.getNodeCode()), validateInstance(request.getInstanceId()),
                LEASE_MILLIS) == 1;
    }

    /** 限制单设备诊断样本大小，拒绝重复编号和非法请求编号。 */
    private static boolean validPollIds(java.util.List<String> ids) {
        if (ids == null) return true;
        if (ids.size() > 32 || new java.util.HashSet<>(ids).size() != ids.size()) return false;
        return ids.stream().allMatch(id -> id != null
                && id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"));
    }
}

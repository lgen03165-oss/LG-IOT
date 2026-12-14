package com.mlr.module.iot.gateway.protocol.access;

import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.module.iot.core.biz.IotAccessRuntimeApi;
import com.mlr.module.iot.core.biz.IotDeviceCommonApi;
import com.mlr.module.iot.core.biz.dto.IotAccessArtifactDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessBindingDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessLegacyDeviceDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeConfigDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeSnapshotDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeStatusDTO;
import com.mlr.module.iot.core.biz.dto.IotAccessRuntimeSyncDTO;
import com.mlr.module.iot.core.mq.producer.IotDeviceMessageProducer;
import com.mlr.module.iot.gateway.config.IotGatewayProperties;
import com.mlr.module.iot.gateway.protocol.w610.W610Config;
import com.mlr.module.iot.gateway.protocol.w610.W610TcpProtocol;
import com.mlr.module.iot.protocol.sdk.LoadedProtocol;
import com.mlr.module.iot.protocol.sdk.ProtocolArtifactLoader;
import com.mlr.module.iot.protocol.sdk.ProtocolDriver;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static com.mlr.module.iot.core.biz.IotAccessRuntimeApi.LEASE_MILLIS;
import static com.mlr.module.iot.core.biz.IotAccessRuntimeApi.LOCAL_LEASE_MILLIS;

/** 协议网关的发布配置协调器。每个节点串行应用快照，失败时恢复原监听。 */
@Slf4j
public final class IotPublishedAccessRuntime {

    // 使用请求发出时的单调时钟，额外预留 10 秒给在途轮询与网络传输。
    private static final long LOCAL_LEASE_NANOS = TimeUnit.MILLISECONDS.toNanos(LOCAL_LEASE_MILLIS);

    private final IotAccessRuntimeApi api;
    private final IotDeviceCommonApi devices;
    private final IotDeviceMessageProducer producer;
    private final String nodeCode;
    private final long refreshMillis;
    private final boolean enforceDeployedPorts;
    private final Set<Integer> allowedTcpPorts;
    private final ProtocolArtifactLoader loader;

    private final Map<Long, ActiveListener> active = new HashMap<>();
    private final Map<Long, Long> stoppedReleases = new HashMap<>();
    // 失败的候选尚有监听资源时保留它，清理完之前不再尝试绑定该端口。
    private final Map<Integer, ActiveListener> pendingCleanup = new HashMap<>();
    private final Map<Integer, W610TcpProtocol> legacy = new HashMap<>();
    private final Map<Integer, Long> claimedLegacy = new HashMap<>();
    private final Set<Integer> retiredLegacy = new HashSet<>();
    private final Map<Long, IotAccessLegacyDeviceDTO> legacyDevices = new HashMap<>();
    private volatile String instanceId;
    private final Object leaseLock = new Object();
    // 异步回执只保留每个网关的最新观测，避免慢请求形成无界队列。
    private final Map<Long, IotAccessRuntimeStatusDTO> pendingReports = new ConcurrentHashMap<>();
    private volatile long leaseDeadlineNanos;
    private volatile long leaseWallDeadlineMillis;
    private volatile boolean leaseGranted;
    private ScheduledExecutorService scheduler;
    private volatile boolean running;
    private boolean initialSnapshotLoaded;

    /** 绑定本进程的发布节点和受信任制品目录。节点标识为空时沿用 YAML 配置。 */
    public IotPublishedAccessRuntime(IotGatewayProperties.AccessRuntimeProperties properties, IotAccessRuntimeApi api,
                                     IotDeviceCommonApi devices, IotDeviceMessageProducer producer) {
        this.api = api;
        this.devices = devices;
        this.producer = producer;
        String configuredNode = properties.getNodeCode();
        nodeCode = configuredNode == null ? "" : configuredNode.strip().toLowerCase(Locale.ROOT);
        refreshMillis = Math.min(properties.getRefreshInterval().toMillis(), LEASE_MILLIS / 4);
        enforceDeployedPorts = properties.isEnforceDeployedPorts();
        List<Integer> configuredPorts = properties.getAllowedTcpPorts();
        allowedTcpPorts = configuredPorts == null ? Set.of() : Set.copyOf(configuredPorts);
        if (refreshMillis <= 0) {
            throw new IllegalArgumentException("接入配置刷新周期必须大于零");
        }
        loader = new ProtocolArtifactLoader(Path.of(properties.getArtifactDirectory()));
    }

    /**
     * 启动时先读取一次发布快照，确保已有停用或迁移配置时不会先开放旧 YAML 端口。
     * 节点启用数据库管理后，首次读取失败须等待刷新，避免误开此前停用的旧入口。
     */
    public synchronized void start(List<W610TcpProtocol> legacyListeners) {
        if (nodeCode.isEmpty()) {
            legacyListeners.forEach(this::startLegacyIfUnclaimed);
            return;
        }
        if (running) {
            return;
        }
        for (W610TcpProtocol listener : legacyListeners) {
            if (!listener.isEnabledByConfiguration()) {
                continue;
            }
            if (legacy.putIfAbsent(listener.getPort(), listener) != null) {
                throw new IllegalArgumentException("启用平台接管时，旧 W610 配置只能为每个 TCP 端口登记一个监听");
            }
            listener.requireSessionPermission(this::hasLease);
            for (W610Config.Binding binding : listener.getConfiguredBindings()) {
                IotAccessLegacyDeviceDTO device = new IotAccessLegacyDeviceDTO();
                device.setDeviceId(binding.getDeviceId());
                device.setTenantId(binding.getTenantId());
                device.setPort(listener.getPort());
                if (device.getDeviceId() == null || device.getTenantId() == null
                        || legacyDevices.putIfAbsent(device.getDeviceId(), device) != null) {
                    throw new IllegalArgumentException("旧 W610 设备归属缺失或被多个绑定使用");
                }
            }
        }
        running = true;
        // 同步、续期和上报分开调度，制品预检或慢回执不阻塞租约心跳。
        scheduler = Executors.newScheduledThreadPool(3, operation -> {
            Thread thread = new Thread(operation, "iot-access-runtime");
            thread.setDaemon(true);
            return thread;
        });
        scheduler.scheduleWithFixedDelay(this::renewSafely, refreshMillis, refreshMillis, TimeUnit.MILLISECONDS);
        scheduler.scheduleWithFixedDelay(this::flushReports, 0, 500, TimeUnit.MILLISECONDS);
        refreshSafely();
        scheduler.scheduleWithFixedDelay(this::refreshSafely, refreshMillis, refreshMillis, TimeUnit.MILLISECONDS);
    }

    /** 与配置刷新串行启动旧监听，避免同步期间两个入口竞争同一 TCP 端口。 */
    private void startLegacyIfUnclaimed(W610TcpProtocol listener) {
        if ((nodeCode.isEmpty() || (initialSnapshotLoaded && hasLease()))
                && !retiredLegacy.contains(listener.getPort()) && !claimedLegacy.containsKey(listener.getPort())
                && !listener.isRunning()) {
            try {
                listener.start();
            } catch (RuntimeException | LinkageError failure) {
                if (nodeCode.isEmpty()) {
                    throw failure;
                }
                log.error("[接入运行][启动旧 W610 入口 {} 失败]", listener.getId(), failure);
            }
        }
    }

    /** 停止刷新，等待已登记的连接退出后释放动态协议制品。 */
    public synchronized void stop() {
        running = false;
        initialSnapshotLoaded = false;
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
        List.copyOf(active.keySet()).forEach(this::retire);
        List.copyOf(pendingCleanup.keySet()).forEach(this::finishCleanupSafely);
        legacy.values().forEach(IotPublishedAccessRuntime::stopLegacySafely);
        leaseGranted = false;
        if (instanceId != null && active.isEmpty() && pendingCleanup.isEmpty()
                && legacy.values().stream().noneMatch(W610TcpProtocol::hasListenerResources)) {
            // 优雅退出时连接已排空，可以立即让下一实例接管。
            IotAccessRuntimeSyncDTO lease = new IotAccessRuntimeSyncDTO();
            lease.setNodeCode(nodeCode);
            lease.setInstanceId(instanceId);
            try {
                api.releaseLease(lease).checkError();
            } catch (RuntimeException failure) {
                log.warn("[接入运行][节点 {} 提前释放租约失败，等待租约自然过期]", nodeCode, failure);
            }
        }
        instanceId = null;
        stoppedReleases.clear();
        pendingReports.clear();
        legacy.clear();
        legacyDevices.clear();
        claimedLegacy.clear();
        retiredLegacy.clear();
    }

    private boolean hasLease() {
        // 双时钟防止宿主机挂起后仅按单调时钟误判租约仍有效。
        return nodeCode.isEmpty() || (leaseGranted && System.nanoTime() - leaseDeadlineNanos < 0
                && System.currentTimeMillis() < leaseWallDeadlineMillis);
    }

    private boolean drainExpiredLease() {
        synchronized (leaseLock) {
            leaseGranted = false;
            pendingReports.clear();
        }
        initialSnapshotLoaded = false;
        List.copyOf(active.keySet()).forEach(this::retire);
        List.copyOf(pendingCleanup.keySet()).forEach(this::finishCleanupSafely);
        legacy.values().forEach(IotPublishedAccessRuntime::stopLegacySafely);
        if (!active.isEmpty() || !pendingCleanup.isEmpty()
                || legacy.values().stream().anyMatch(W610TcpProtocol::hasListenerResources)) {
            return false;
        }
        stoppedReleases.clear();
        claimedLegacy.clear();
        retiredLegacy.clear();
        return true;
    }

    private static void stopLegacySafely(W610TcpProtocol listener) {
        try {
            stopLegacy(listener);
        } catch (RuntimeException | LinkageError failure) {
            log.error("[接入运行][关闭旧 W610 入口 {} 失败]", listener.getId(), failure);
        }
    }

    private void refreshSafely() {
        try {
            refresh();
        } catch (RuntimeException | LinkageError failure) {
            // 周期任务不能因单轮异常被调度器永久取消。
            log.error("[接入运行][节点 {} 刷新失败]", nodeCode, failure);
        }
    }

    private synchronized void refresh() {
        if (!running) {
            return;
        }
        if (!hasLease() && (leaseGranted || initialSnapshotLoaded || !active.isEmpty() || !pendingCleanup.isEmpty()
                || legacy.values().stream().anyMatch(W610TcpProtocol::hasListenerResources))) {
            instanceId = null;
            if (!drainExpiredLease()) {
                return;
            }
        }
        if (instanceId == null) {
            instanceId = UUID.randomUUID().toString();
        }
        IotAccessRuntimeSyncDTO request = new IotAccessRuntimeSyncDTO();
        request.setNodeCode(nodeCode);
        request.setInstanceId(instanceId);
        request.setLegacyDevices(List.copyOf(legacyDevices.values()));
        long deadline = System.nanoTime() + LOCAL_LEASE_NANOS;
        long wallDeadline = System.currentTimeMillis() + LOCAL_LEASE_MILLIS;
        IotAccessRuntimeSnapshotDTO snapshot;
        try {
            snapshot = api.synchronize(request).getCheckedData();
            if (snapshot == null || System.nanoTime() - deadline >= 0 || System.currentTimeMillis() >= wallDeadline) {
                drainExpiredLease();
                return;
            }
            if (snapshot.getAllowedLegacyPorts() == null || snapshot.getPublished() == null
                    || snapshot.getPublished().stream().anyMatch(config -> config.getGatewayId() == null
                            || config.getReleaseId() == null || !nodeCode.equals(config.getNodeCode()))) {
                throw new IllegalArgumentException("发布快照缺少有效的节点或版本标识");
            }
        } catch (RuntimeException failure) {
            log.warn("[接入运行][节点 {} 快照同步失败，仅持有有效租约时保留原监听]", nodeCode, failure);
            return;
        }
        // 同步请求跨过上一个本地期限时，先彻底排空旧连接，恢复轮询须重新建立会话。
        if (leaseGranted && !hasLease() && !drainExpiredLease()) {
            return;
        }
        synchronized (leaseLock) {
            // 续期请求可能先于慢同步返回，不能回拨已确认的截止时间。
            if (!leaseGranted || deadline - leaseDeadlineNanos > 0) {
                leaseDeadlineNanos = deadline;
                leaseWallDeadlineMillis = wallDeadline;
            }
            leaseGranted = true;
        }
        List<IotAccessRuntimeConfigDTO> published = snapshot.getPublished();
        Set<Integer> allowedLegacyPorts = snapshot.getAllowedLegacyPorts();
        legacy.forEach((port, listener) -> {
            if (!allowedLegacyPorts.contains(port)) {
                stopLegacy(listener);
            }
        });
        Set<Long> expected = published.stream().map(IotAccessRuntimeConfigDTO::getGatewayId).collect(Collectors.toSet());
        active.keySet().stream().filter(id -> !expected.contains(id)).toList().forEach(this::retire);
        stoppedReleases.keySet().retainAll(expected);
        Set<Integer> expectedPorts = published.stream().map(IotAccessRuntimeConfigDTO::getPort)
                .collect(Collectors.toSet());
        pendingCleanup.keySet().stream().filter(port -> !expectedPorts.contains(port)).toList()
                .forEach(this::finishCleanupSafely);
        // 后端已确认接管的入口在重启后仍保持旧 YAML 退役。
        published.stream().filter(config -> config.getLastAppliedReleaseId() != null
                        && legacy.containsKey(config.getPort()))
                .forEach(config -> retiredLegacy.add(config.getPort()));
        // 先释放已经停用的端口，再应用新的监听版本。
        published.stream().sorted(Comparator.comparing(config -> Boolean.TRUE.equals(config.getEnabled())))
                .forEach(this::apply);
        initialSnapshotLoaded = true;
        legacy.forEach((port, listener) -> {
            if (allowedLegacyPorts.contains(port)) {
                startLegacyIfUnclaimed(listener);
            }
        });
    }

    private void apply(IotAccessRuntimeConfigDTO target) {
        if (!hasLease()) {
            return;
        }
        try {
            validateTarget(target);
            validateLegacyTakeover(target);
            if (target.getPort() != null && legacy.containsKey(target.getPort())) {
                // 收到发布记录即锁定迁移端口，冷启动失败时不得重新开启旧 YAML 白名单。
                Long owner = claimedLegacy.putIfAbsent(target.getPort(), target.getGatewayId());
                if (owner != null && !owner.equals(target.getGatewayId())) {
                    throw new IllegalArgumentException("旧 W610 入口已由其他接入网关接管");
                }
            }
            finishCleanup(target.getPort());
            ActiveListener previous = active.get(target.getGatewayId());
            W610TcpProtocol oldYaml = legacy.get(target.getPort());
            if (!target.getEnabled()) {
                applyStopped(target, oldYaml);
                report(target, "STOPPED", null);
                return;
            }
            if (previous != null && previous.releaseId.equals(target.getReleaseId()) && previous.listener.isRunning()) {
                report(target, "APPLIED", null);
                return;
            }
            verifyPortAvailable(target);
            // 只有首次迁移前已运行的旧入口可在新版本失败时继续收数。
            boolean preserveLegacy = previous == null && target.getFallback() == null
                    && !stoppedReleases.containsKey(target.getGatewayId());
            if (!preserveLegacy) {
                stopLegacy(oldYaml);
            }
            applyEnabled(target, previous, oldYaml, preserveLegacy);
            stoppedReleases.remove(target.getGatewayId());
            report(target, "APPLIED", null);
        } catch (RuntimeException | IOException | LinkageError failure) {
            log.warn("[接入运行][节点 {} 应用网关 {} 版本 {} 制品 {} 失败]", nodeCode, target.getGatewayId(),
                    target.getReleaseId(), target.getArtifactKey(), failure);
            if (Boolean.TRUE.equals(target.getEnabled())) {
                restorePublishedFallback(target);
            }
            String reason = failure instanceof IllegalArgumentException && failure.getMessage() != null
                    ? failure.getMessage() : "制品加载或 TCP 监听切换失败，请查看协议网关日志";
            report(target, "FAILED", reason);
        }
    }

    private void validateLegacyTakeover(IotAccessRuntimeConfigDTO target) {
        Set<Long> incoming = target.getBindings() == null ? Set.of() : target.getBindings().stream()
                .map(IotAccessBindingDTO::getDeviceId).collect(Collectors.toSet());
        for (Map.Entry<Integer, W610TcpProtocol> entry : legacy.entrySet()) {
            int port = entry.getKey();
            if (retiredLegacy.contains(port)) {
                continue;
            }
            List<W610Config.Binding> previous = entry.getValue().getConfiguredBindings();
            if (!Objects.equals(port, target.getPort())) {
                if (previous.stream().anyMatch(binding -> incoming.contains(binding.getDeviceId()))) {
                    throw new IllegalArgumentException("设备仍由旧 YAML 端口 " + port + " 采集，请先在原端口完成接管");
                }
                continue;
            }
            if (!target.getEnabled()) {
                throw new IllegalArgumentException("旧 YAML 入口仍负责采集，请完成设备接管后再停用");
            }
            for (W610Config.Binding binding : previous) {
                if (!incoming.contains(binding.getDeviceId()) || target.getBindings().stream().noneMatch(item ->
                        Objects.equals(item.getDeviceId(), binding.getDeviceId())
                        && Objects.equals(item.getTenantId(), binding.getTenantId())
                        && !Boolean.TRUE.equals(item.getPushMode())
                        && (item.getReadFunction() == null || (Objects.equals(item.getReadFunction(), 4)
                                && Objects.equals(item.getReadStart(), 0) && Objects.equals(item.getReadCount(), 20)))
                        && (item.getPrefixHex() == null || item.getPrefixHex().isEmpty())
                        && Objects.equals(item.getArtifact() == null ? target.getDriverKey()
                                : item.getArtifact().getDriverKey(), entry.getValue().legacyDriverKey())
                        && Objects.equals(item.getPeerHost(), binding.getPeerHost())
                        && Objects.equals(item.getSlave(), binding.getSlave()))) {
                    throw new IllegalArgumentException("待接管的旧 YAML 设备 " + binding.getDeviceName()
                            + " 缺失或来源、站号、协议及读取范围与旧配置不一致");
                }
            }
        }
    }

    private void verifyPortAvailable(IotAccessRuntimeConfigDTO target) {
        boolean occupied = active.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(target.getGatewayId())
                && entry.getValue().listener.getPort() == target.getPort());
        if (occupied) {
            throw new IllegalArgumentException("此监听端口已由另一接入网关占用");
        }
    }

    private void applyStopped(IotAccessRuntimeConfigDTO config, W610TcpProtocol oldYaml) {
        ActiveListener previous = active.get(config.getGatewayId());
        if (previous != null) {
            stopActive(config.getGatewayId(), previous);
        }
        stopLegacy(oldYaml);
        stoppedReleases.put(config.getGatewayId(), config.getReleaseId());
    }

    private static void stopLegacy(W610TcpProtocol listener) {
        if (listener != null && (listener.isRunning() || listener.hasListenerResources())) {
            listener.stop();
        }
    }

    private void restorePublishedFallback(IotAccessRuntimeConfigDTO target) {
        IotAccessRuntimeConfigDTO fallback = target.getFallback();
        ActiveListener current = active.get(target.getGatewayId());
        if ((current != null && current.listener.isRunning()) || stoppedReleases.containsKey(target.getGatewayId())
                || pendingCleanup.containsKey(target.getPort())) {
            return;
        }
        try {
            if (current != null) {
                // 上一轮若为等待候选关闭而未恢复原监听，先处理原实例留下的资源再恢复。
                current.listener.stop();
                if (restore(current.listener)) {
                    return;
                }
                if (current.listener.hasListenerResources()) {
                    return;
                }
                active.remove(target.getGatewayId());
                closeArtifact(current.artifact);
            }
            if (fallback == null) {
                return;
            }
            if (fallback.getReleaseId() == null || Objects.equals(fallback.getReleaseId(), target.getReleaseId())
                    || !Objects.equals(fallback.getGatewayId(), target.getGatewayId())
                    || !nodeCode.equals(fallback.getNodeCode()) || !Objects.equals(fallback.getPort(), target.getPort())) {
                throw new IllegalArgumentException("最近一次成功应用的快照与当前监听不匹配");
            }
            validateTarget(fallback);
            verifyPortAvailable(fallback);
            W610TcpProtocol oldYaml = legacy.get(fallback.getPort());
            if (fallback.getEnabled()) {
                stopLegacy(oldYaml);
                applyEnabled(fallback, null, oldYaml, false);
            } else {
                applyStopped(fallback, oldYaml);
            }
        } catch (RuntimeException | IOException | LinkageError failure) {
            log.error("[接入运行][节点 {} 恢复网关 {} 版本 {} 制品 {} 失败]", nodeCode, target.getGatewayId(),
                    fallback == null ? current.releaseId : fallback.getReleaseId(),
                    fallback == null ? null : fallback.getArtifactKey(), failure);
        }
    }

    private void applyEnabled(IotAccessRuntimeConfigDTO target, ActiveListener previous, W610TcpProtocol oldYaml,
                              boolean preserveLegacy) throws IOException {
        boolean hadPrevious = previous != null && previous.listener.isRunning();
        boolean hadLegacy = oldYaml != null && oldYaml.isRunning();
        Map<IotAccessArtifactDTO, LoadedProtocol> artifact = new HashMap<>();
        TcpAccessProtocol candidate = null;
        try {
            candidate = buildListener(target, artifact);
            // 先核验制品和设备绑定，避免错误的快照中断仍能处理报文的旧入口。
            candidate.prepareStart();
            if (previous != null) {
                previous.listener.stop();
            }
            stopLegacy(oldYaml);
            candidate.start();
        } catch (RuntimeException | IOException | LinkageError failure) {
            if (candidate != null && candidate.hasListenerResources()) {
                pendingCleanup.put(target.getPort(), new ActiveListener(target.getReleaseId(), candidate, artifact));
                try {
                    finishCleanup(target.getPort());
                } catch (RuntimeException | LinkageError cleanup) {
                    failure.addSuppressed(cleanup);
                    throw failure;
                }
            } else {
                closeArtifact(artifact);
            }
            if (hadPrevious && !previous.listener.isRunning() && !restore(previous.listener)
                    && !previous.listener.hasListenerResources()) {
                active.remove(target.getGatewayId());
                closeArtifact(previous.artifact);
            }
            if (preserveLegacy && hadLegacy && !oldYaml.isRunning()) {
                restore(oldYaml);
            }
            throw failure;
        }
        active.put(target.getGatewayId(), new ActiveListener(target.getReleaseId(), candidate, artifact));
        if (previous != null) {
            closeArtifact(previous.artifact);
        }
    }

    private void finishCleanupSafely(int port) {
        try {
            finishCleanup(port);
        } catch (RuntimeException | LinkageError failure) {
            log.error("[接入运行][停止端口 {} 的候选监听失败]", port, failure);
        }
    }

    private void finishCleanup(int port) {
        ActiveListener remaining = pendingCleanup.get(port);
        if (remaining != null) {
            remaining.listener.stop();
            pendingCleanup.remove(port);
            closeArtifact(remaining.artifact);
        }
    }

    private void validateTarget(IotAccessRuntimeConfigDTO target) {
        if (!"tcp".equalsIgnoreCase(target.getTransport())) {
            throw new IllegalArgumentException("当前节点只开放 TCP 协议接入");
        }
        if (target.getEnabled() == null || target.getPort() == null || target.getPort() < 1
                || target.getPort() > 65535 || target.getHost() == null || target.getHost().isBlank()) {
            throw new IllegalArgumentException("发布快照的监听状态、地址或端口无效");
        }
        if (Boolean.TRUE.equals(target.getEnabled()) && enforceDeployedPorts) {
            if (!allowedTcpPorts.contains(target.getPort())) {
                throw new IllegalArgumentException("TCP 端口尚未由当前节点的部署配置映射");
            }
            if (!"0.0.0.0".equals(target.getHost())) {
                throw new IllegalArgumentException("映射到容器的 TCP 入口必须监听 0.0.0.0");
            }
        }
    }

    private TcpAccessProtocol buildListener(IotAccessRuntimeConfigDTO target,
            Map<IotAccessArtifactDTO, LoadedProtocol> artifacts) throws IOException {
        if (target.getBindings() == null || target.getRequestTimeoutMillis() == null
                || target.getResyncOnConnect() == null) {
            throw new IllegalArgumentException("发布快照缺少轮询参数或设备绑定");
        }
        Map<String, ProtocolDriver> drivers = new HashMap<>();
        IotAccessArtifactDTO primary = BeanUtils.toBean(target, IotAccessArtifactDTO.class);
        Map<String, IotAccessBindingDTO> links = new HashMap<>();
        // 每个版本的制品只装载一次。全部链路核验完成后才能替换旧监听。
        for (IotAccessBindingDTO item : target.getBindings()) {
            IotAccessArtifactDTO key = item.getArtifact() == null ? primary : item.getArtifact();
            LoadedProtocol loaded = artifacts.get(key);
            if (loaded == null) {
                loaded = loader.load(key.getArtifactKey(), key.getSha256(), key.getDriverKey(), key.getVersion());
                artifacts.put(key, loaded);
            }
            IotAccessBindingDTO first = links.putIfAbsent(item.getConnectionKey(), item);
            if (first == null) {
                ProtocolDriver driver = loaded.getDriver();
                if (driver instanceof com.mlr.module.iot.protocol.sdk.MqttProtocolDriver) {
                    throw new IllegalArgumentException("MQTT 协议不能在 TCP 监听上运行");
                }
                if (item.getReadFunction() != null) {
                    driver = driver.withReadWindow(item.getReadFunction(), item.getReadStart(), item.getReadCount());
                }
                drivers.put(item.getConnectionKey(), driver);
            } else if (!Objects.equals(first.getArtifact() == null ? primary : first.getArtifact(), key)
                    || !Objects.equals(first.getReadFunction(), item.getReadFunction())
                    || !Objects.equals(first.getReadStart(), item.getReadStart())
                    || !Objects.equals(first.getReadCount(), item.getReadCount())) {
                throw new IllegalArgumentException("同一链路须使用相同的协议和读取范围");
            }
        }
        TcpAccessConfig config = new TcpAccessConfig();
        config.setEnabled(true);
        // 发布入口必须使用平台核验的设备绑定白名单，网关继续逐设备确认真实归属。
        config.setTrustedIngressVerified(true);
        config.setHost(target.getHost());
        config.setRequestTimeoutMillis(target.getRequestTimeoutMillis());
        config.setResyncOnConnect(target.getResyncOnConnect());
        config.setPartialReadRetry(Boolean.TRUE.equals(target.getPartialReadRetry()));
        config.setBindings(target.getBindings().stream().map(IotPublishedAccessRuntime::toBinding).toList());
        IotGatewayProperties.ProtocolProperties properties = new IotGatewayProperties.ProtocolProperties();
        properties.setId("published-access-" + target.getGatewayId());
        properties.setPort(target.getPort());
        properties.setProtocol("tcp");
        TcpAccessProtocol listener = new TcpAccessProtocol(properties, config, devices, producer, drivers::get);
        listener.requireSessionPermission(this::hasLease);
        return listener;
    }

    private static TcpAccessConfig.Binding toBinding(IotAccessBindingDTO source) {
        if (source.getSlave() == null || source.getPollIntervalMillis() == null) {
            throw new IllegalArgumentException("发布快照的设备绑定缺少从站或轮询周期");
        }
        TcpAccessConfig.Binding binding = new TcpAccessConfig.Binding();
        binding.setPushMode(Boolean.TRUE.equals(source.getPushMode()));
        binding.setStripPrefix(Boolean.TRUE.equals(source.getStripPrefix()));
        binding.setPrefixHex(source.getPrefixHex());
        binding.setConnectionKey(source.getConnectionKey());
        binding.setPeerHost(source.getPeerHost());
        binding.setTenantId(source.getTenantId());
        binding.setDeviceId(source.getDeviceId());
        binding.setProductKey(source.getProductKey());
        binding.setDeviceName(source.getDeviceName());
        binding.setSlave(source.getSlave());
        binding.setPollIntervalMillis(source.getPollIntervalMillis());
        binding.setMappings(source.getMappings() == null ? List.of() : List.copyOf(source.getMappings()));
        return binding;
    }

    private void retire(Long id) {
        ActiveListener last = active.get(id);
        if (last != null) {
            try {
                stopActive(id, last);
            } catch (RuntimeException | LinkageError failure) {
                log.error("[接入运行][停止网关 {} 失败]", id, failure);
            }
        }
    }

    private void stopActive(Long id, ActiveListener last) {
        last.listener.stop();
        active.remove(id);
        closeArtifact(last.artifact);
    }

    private static boolean restore(TcpAccessProtocol listener) {
        try {
            listener.start();
            return listener.isRunning();
        } catch (RuntimeException | LinkageError failure) {
            log.error("[接入运行][恢复原监听 {} 失败]", listener.getId(), failure);
            return false;
        }
    }

    private static void closeArtifact(Map<IotAccessArtifactDTO, LoadedProtocol> artifacts) {
        for (LoadedProtocol artifact : artifacts.values()) {
            try {
                artifact.close();
            } catch (IOException failure) {
                log.warn("[接入运行][清理协议制品副本失败]", failure);
            }
        }
    }

    private void report(IotAccessRuntimeConfigDTO target, String state, String reason) {
        if (!hasLease()) {
            return;
        }
        try {
            ActiveListener applied = active.get(target.getGatewayId());
            IotAccessRuntimeStatusDTO status = new IotAccessRuntimeStatusDTO();
            status.setGatewayId(target.getGatewayId());
            status.setReleaseId(target.getReleaseId());
            if (applied != null && applied.listener.isRunning()) {
                status.setAppliedReleaseId(applied.releaseId);
                status.setActiveConnections(applied.listener.getActiveConnections());
                status.setDevices(applied.listener.deviceStats());
            } else {
                status.setAppliedReleaseId(stoppedReleases.get(target.getGatewayId()));
                status.setActiveConnections(0);
            }
            status.setNodeCode(nodeCode);
            status.setInstanceId(instanceId);
            status.setStatus(state);
            status.setError(reason);
            pendingReports.put(target.getGatewayId(), status);
        } catch (RuntimeException failure) {
            log.warn("[接入运行][网关 {} 采集状态生成失败]", target.getGatewayId(), failure);
        }
    }

    private void renewSafely() {
        String owner = instanceId;
        if (!running || owner == null || !hasLease()) {
            return;
        }
        long deadline = System.nanoTime() + LOCAL_LEASE_NANOS;
        long wallDeadline = System.currentTimeMillis() + LOCAL_LEASE_MILLIS;
        IotAccessRuntimeSyncDTO request = new IotAccessRuntimeSyncDTO();
        request.setNodeCode(nodeCode);
        request.setInstanceId(owner);
        try {
            boolean renewed = Boolean.TRUE.equals(api.renewLease(request).getCheckedData());
            synchronized (leaseLock) {
                if (!running || !owner.equals(instanceId) || !hasLease() || deadline - leaseDeadlineNanos <= 0) {
                    return;
                }
                if (!renewed) {
                    leaseGranted = false;
                } else {
                    leaseDeadlineNanos = deadline;
                    leaseWallDeadlineMillis = wallDeadline;
                }
            }
        } catch (RuntimeException failure) {
            log.warn("[接入运行][节点 {} 续租失败，原到期时间保持不变]", nodeCode, failure);
        }
    }

    private void flushReports() {
        for (Long id : List.copyOf(pendingReports.keySet())) {
            IotAccessRuntimeStatusDTO status = pendingReports.remove(id);
            if (status == null || !running || !hasLease() || !Objects.equals(instanceId, status.getInstanceId())) {
                continue;
            }
            try {
                if (!Boolean.TRUE.equals(api.report(status).getCheckedData())) {
                    log.debug("[接入运行][网关 {} 的版本 {} 回执已失效]", id, status.getReleaseId());
                }
            } catch (RuntimeException failure) {
                log.warn("[接入运行][网关 {} 运行回执上报失败]", id, failure);
            }
        }
    }

    /** 已启动的动态监听及其独占制品。 */
    private static final class ActiveListener {
        private final Long releaseId;
        private final TcpAccessProtocol listener;
        private final Map<IotAccessArtifactDTO, LoadedProtocol> artifact;

        private ActiveListener(Long releaseId, TcpAccessProtocol listener,
                               Map<IotAccessArtifactDTO, LoadedProtocol> artifact) {
            this.releaseId = releaseId;
            this.listener = listener;
            this.artifact = artifact;
        }
    }
}

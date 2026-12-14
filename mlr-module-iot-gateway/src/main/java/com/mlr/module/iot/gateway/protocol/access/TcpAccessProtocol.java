package com.mlr.module.iot.gateway.protocol.access;

import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.module.iot.core.biz.IotAccessPointMapper;
import com.mlr.module.iot.core.biz.IotAccessRoutes;
import com.mlr.module.iot.core.biz.IotDeviceCommonApi;
import com.mlr.module.iot.core.biz.dto.IotAccessDeviceStatsDTO;
import com.mlr.module.iot.core.biz.dto.IotDeviceGetReqDTO;
import com.mlr.module.iot.core.biz.dto.IotDeviceRespDTO;
import com.mlr.module.iot.core.enums.IotDeviceMessageMethodEnum;
import com.mlr.module.iot.core.enums.IotProtocolTypeEnum;
import com.mlr.module.iot.core.mq.message.IotDeviceMessage;
import com.mlr.module.iot.core.mq.producer.IotDeviceMessageProducer;
import com.mlr.module.iot.core.util.IotDeviceMessageUtils;
import com.mlr.module.iot.gateway.config.IotGatewayProperties.ProtocolProperties;
import com.mlr.module.iot.gateway.constants.ErrorCodeConstants;
import com.mlr.module.iot.gateway.protocol.IotProtocol;
import com.mlr.module.iot.protocol.sdk.ProtocolDriver;
import com.mlr.module.iot.protocol.sdk.ProtocolFrame;
import com.mlr.module.iot.protocol.sdk.ProtocolReading;
import com.mlr.module.iot.protocol.sdk.ProtocolSession;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.net.NetServer;
import io.vertx.core.net.NetServerOptions;
import io.vertx.core.net.NetSocket;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** 共享 TCP 入口。连接只路由一次，同链路串行轮询或按驱动接收主动上报。 */
@Slf4j
public class TcpAccessProtocol implements IotProtocol {
    private final ProtocolProperties properties;
    private final TcpAccessConfig config;
    private final IotDeviceCommonApi devices;
    private final IotDeviceMessageProducer producer;
    private final String serverId;
    private final Function<String, ProtocolDriver> drivers;
    private final Map<String, List<TcpAccessConfig.Binding>> byLink = new HashMap<>();
    private final Map<String, List<TcpAccessConfig.Binding>> byHost = new HashMap<>();
    private final Map<Long, IotAccessDeviceStatsDTO> stats = new ConcurrentHashMap<>();
    // 补读入口成功后会主动断链，设备活性由监听按站点维护，独立于连接的真实状态。
    private final Map<Long, PollPresence> pollPresence = new HashMap<>();
    private final Object connectionLock = new Object();
    private final Map<String, Connection> connections = new ConcurrentHashMap<>();
    // 轮询期限属于设备，重连时保留，避免固定优先的从站超时后持续抢占链路。
    private final Map<Long, Long> nextPolls = new ConcurrentHashMap<>();
    // 记录最近一次获得机会的站点；两站都到期时，重连不能再次固定选中列表首站。
    private final Map<String, Long> lastPolled = new ConcurrentHashMap<>();
    private Vertx vertx;
    private NetServer server;
    private volatile boolean running;
    private boolean prepared;

    /** 按连接标识选择已经装载的驱动，监听不持有协议包文件。 */
    public TcpAccessProtocol(ProtocolProperties properties, TcpAccessConfig config, IotDeviceCommonApi devices,
                             IotDeviceMessageProducer producer, Function<String, ProtocolDriver> drivers) {
        this.properties = properties;
        this.config = Objects.requireNonNull(config);
        this.devices = devices;
        this.producer = producer;
        this.drivers = Objects.requireNonNull(drivers);
        this.serverId = IotDeviceMessageUtils.generateServerId(properties.getPort());
    }

    // 非托管 YAML 入口由原有协议管理器启动；托管入口必须持续持有节点租约。
    private volatile BooleanSupplier sessionAllowed = () -> true;

    /** 在启动前装配动态采集权限，轮询和状态发布都会检查。 */
    public synchronized void requireSessionPermission(BooleanSupplier permission) {
        if (running || hasListenerResources()) {
            throw new IllegalStateException("须在 TCP 监听启动前装配采集权限");
        }
        sessionAllowed = Objects.requireNonNull(permission);
    }

    /** 返回旧入口设备和站号，用于检查第一次平台接管是否完整。 */
    public List<TcpAccessConfig.Binding> getConfiguredBindings() {
        return List.copyOf(config.getBindings());
    }

    /** 返回旧配置是否启用该监听，发布节点只接管已启用的旧入口。 */
    public boolean isEnabledByConfiguration() {
        return config.isEnabled();
    }

    /** 返回本地监听端口，用于识别平台接管的存量入口。 */
    public int getPort() {
        return properties.getPort();
    }

    /** 返回监听或其 I/O 实例是否尚待关闭，供发布协调器避免重复占用端口。 */
    public synchronized boolean hasListenerResources() {
        return server != null || vertx != null;
    }

    /** 返回尚未关闭的设备 TCP 连接数。 */
    public int getActiveConnections() {
        return (int) connections.values().stream().filter(connection -> !connection.closed.get()).count();
    }

    @Override public String getId() { return properties.getId(); }
    @Override public String getServerId() { return serverId; }
    @Override public IotProtocolTypeEnum getType() { return IotProtocolTypeEnum.TCP; }
    @Override public boolean isRunning() { return running; }

    @Override public synchronized void start() {
        if (running || !config.isEnabled()) {
            return;
        }
        if (!sessionAllowed.getAsBoolean()) {
            throw new IllegalStateException("当前实例没有有效的接入节点租约");
        }
        if (server != null || vertx != null) {
            throw new IllegalStateException("前一个 TCP 监听实例尚未完成关闭");
        }
        if (!prepared) {
            validateConfiguration();
        }
        prepared = false;
        nextPolls.clear();
        lastPolled.clear();
        vertx = Vertx.vertx();
        try {
            if (config.isPartialReadRetry()) {
                for (var binding : config.getBindings()) {
                    if (!binding.isPushMode()) {
                        pollPresence.put(binding.getDeviceId(), new PollPresence(binding, vertx));
                    }
                }
            }
            server = vertx.createNetServer(new NetServerOptions().setHost(config.getHost()).setPort(properties.getPort()));
            server.connectHandler(this::connected);
            running = true;
            server.listen().toCompletionStage().toCompletableFuture().join();
            if (config.isPartialReadRetry()) {
                // YAML 管理的监听没有控制台回执。定期按站点输出累计值，避免每次补读单独打印原始报文。
                vertx.setPeriodic(60_000, ignored -> {
                    if (!running) return;
                    for (var row : deviceStats()) {
                        if (row.getPolls() > 0) {
                            log.info("[TCP采集][端口={} 设备={} 轮询={} 完整={} 成功={} 超时={} 半包超时={} CRC={} 补读={} 补读成功={}]",
                                    getPort(), row.getDeviceId(), row.getPolls(), row.getCompleteFrames(),
                                    row.getDecoded(), row.getPollTimeouts(), row.getPartialTimeouts(), row.getCrcErrors(),
                                    row.getReadRetries(), row.getRecoveredReads());
                        }
                    }
                });
            }
        } catch (RuntimeException | LinkageError failure) {
            try {
                stop();
            } catch (RuntimeException | LinkageError cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    /** 在切换前核验配置，使正在运行的入口在核验完成前继续收数。 */
    public synchronized void prepareStart() {
        validateConfiguration();
        prepared = true;
    }

    private void validateConfiguration() {
        if (!config.isTrustedIngressVerified() || config.getRequestTimeoutMillis() <= 0
                || config.getBindings().isEmpty()) {
            throw new IllegalArgumentException("TCP 入口缺少可信链路、设备绑定或有效超时");
        }
        IotAccessRoutes routes = new IotAccessRoutes();
        Set<Long> ids = new HashSet<>();
        byHost.clear();
        byLink.clear();
        stats.clear();
        for (TcpAccessConfig.Binding binding : config.getBindings()) {
            if (binding.getPeerHost() == null || binding.getPeerHost().isBlank()
                    || binding.getConnectionKey() == null || binding.getConnectionKey().isBlank()
                    || binding.getDeviceId() == null || !ids.add(binding.getDeviceId())
                    || (!binding.isPushMode() && binding.getPollIntervalMillis() <= config.getRequestTimeoutMillis())) {
                throw new IllegalArgumentException("链路、设备或轮询间隔无效");
            }
            ProtocolDriver driver = Objects.requireNonNull(drivers.apply(binding.getConnectionKey()));
            if (driver.isPush() != binding.isPushMode()) {
                throw new IllegalArgumentException("链路采集方式与驱动不一致");
            }
            routes.register(binding.getPeerHost(), binding.getPrefixHex(), binding.isStripPrefix(),
                    binding.getConnectionKey(), driver.getDriverKey() + "/" + driver.getVersion(),
                    driver.isPush(), binding.getSlave());
            if (!byLink.containsKey(binding.getConnectionKey())) {
                byHost.computeIfAbsent(binding.getPeerHost(), ignored -> new ArrayList<>()).add(binding);
            }
            byLink.computeIfAbsent(binding.getConnectionKey(), ignored -> new ArrayList<>()).add(binding);
            try (ProtocolSession ignored = open(driver, binding)) {
                // 在关闭旧监听前验证插件能否建立会话。
                resolve(binding);
            }
            IotAccessDeviceStatsDTO entry = new IotAccessDeviceStatsDTO();
            entry.setDeviceId(binding.getDeviceId());
            stats.put(binding.getDeviceId(), entry);
        }
    }

    private ProtocolSession open(ProtocolDriver driver, TcpAccessConfig.Binding binding) {
        return driver.isPush() ? driver.openPushSession()
                : driver.openSession(binding.getSlave(), config.isResyncOnConnect());
    }

    /** 按设备复制统计，防止异步回执序列化读取正在变化的计数器。 */
    public List<IotAccessDeviceStatsDTO> deviceStats() {
        return config.getBindings().stream().map(binding -> {
            IotAccessDeviceStatsDTO current = stats.get(binding.getDeviceId());
            synchronized (current) {
                IotAccessDeviceStatsDTO copy = BeanUtils.toBean(current, IotAccessDeviceStatsDTO.class);
                Connection connection = connections.get(binding.getConnectionKey());
                copy.setConnected(connection != null && connection.current());
                return copy;
            }
        }).toList();
    }

    private IotDeviceRespDTO resolve(TcpAccessConfig.Binding binding) {
        IotDeviceRespDTO device = devices.getDevice(new IotDeviceGetReqDTO().setId(binding.getDeviceId())
                .setTenantId(binding.getTenantId()).setFresh(true)).getCheckedData();
        if (device == null || !Boolean.TRUE.equals(device.getAuthoritative())
                || binding.getTenantId() == null || binding.getProductKey() == null || binding.getDeviceName() == null
                || !Objects.equals(binding.getTenantId(), device.getTenantId())
                || !Objects.equals(binding.getDeviceId(), device.getId())
                || !Objects.equals(binding.getProductKey(), device.getProductKey())
                || !Objects.equals(binding.getDeviceName(), device.getDeviceName())
                || !IotProtocolTypeEnum.TCP.getType().equals(device.getProtocolType())) {
            throw new IllegalArgumentException("设备的租户、产品或协议与 TCP 入口绑定不符");
        }
        return device;
    }

    private void connected(NetSocket socket) {
        Vertx owner = vertx;
        List<TcpAccessConfig.Binding> candidates = byHost.get(socket.remoteAddress().host());
        if (candidates == null || !running || !sessionAllowed.getAsBoolean()) {
            socket.close();
            return;
        }
        TcpAccessConfig.Binding first = candidates.getFirst();
        if (first.getPrefixHex() == null || first.getPrefixHex().isEmpty()) {
            attach(socket, owner, first, Buffer.buffer());
            return;
        }
        // 待识别连接不能触发轮询。首包可能跨多个 TCP 分段，最多保留 64 字节前缀。
        Buffer prefix = Buffer.buffer();
        long timer = owner.setTimer(config.getRequestTimeoutMillis(), ignored -> socket.close());
        socket.closeHandler(ignored -> owner.cancelTimer(timer));
        socket.exceptionHandler(ignored -> socket.close());
        socket.handler(chunk -> {
            int consumed = Math.min(64 - prefix.length(), chunk.length());
            prefix.appendBuffer(chunk, 0, consumed);
            String received = HexFormat.of().withUpperCase().formatHex(prefix.getBytes());
            boolean partial = false;
            for (TcpAccessConfig.Binding item : candidates) {
                String expected = item.getPrefixHex();
                if (received.startsWith(expected)) {
                    owner.cancelTimer(timer);
                    int skip = item.isStripPrefix() ? expected.length() / 2 : 0;
                    Buffer remaining = prefix.getBuffer(skip, prefix.length());
                    remaining.appendBuffer(chunk, consumed, chunk.length() - consumed);
                    attach(socket, owner, item, remaining);
                    return;
                }
                partial |= expected.startsWith(received);
            }
            if (!partial) {
                socket.close();
            }
        });
    }

    private void attach(NetSocket socket, Vertx owner, TcpAccessConfig.Binding binding, Buffer initial) {
        List<TcpAccessConfig.Binding> group = byLink.get(binding.getConnectionKey());
        Connection connection;
        // 停止时先封住新连接的登记，再等待所有已登记连接结束。
        synchronized (connectionLock) {
            if (!running || !sessionAllowed.getAsBoolean()
                    || owner == null || owner != vertx || connections.containsKey(binding.getConnectionKey())) {
                socket.close();
                return;
            }
            try {
                connection = new Connection(socket, group, owner);
            } catch (RuntimeException | LinkageError failure) {
                log.warn("[TCP接入][无法为连接 {} 初始化协议会话]", binding.getConnectionKey(), failure);
                socket.close();
                return;
            }
            connections.put(binding.getConnectionKey(), connection);
        }
        try {
            connection.start(initial);
        } catch (RuntimeException failure) {
            connection.close();
        }
    }

    /**
     * 按站号记录已投递的有效读数。连续两个采集周期加一次原请求超时仍无读数才离线。
     * 仅在工作线程或停止监听时进入同步区，同站离线和新读数串行，旧计时器不能覆盖新读数。
     */
    private final class PollPresence {
        private final TcpAccessConfig.Binding binding;
        private final Vertx owner;
        private final long expiryMillis;
        private long timer = -1;
        private boolean reportedOnline;
        private boolean stopped;

        private PollPresence(TcpAccessConfig.Binding binding, Vertx owner) {
            this.binding = binding;
            this.owner = owner;
            this.expiryMillis = Math.addExact(Math.multiplyExact(2L, binding.getPollIntervalMillis()),
                    config.getRequestTimeoutMillis());
        }

        private synchronized void reported(IotDeviceRespDTO device) {
            if (stopped || !running || !sessionAllowed.getAsBoolean()) return;
            long previous = timer;
            timer = schedule(expiryMillis);
            if (previous >= 0) owner.cancelTimer(previous);
            if (!reportedOnline) {
                sendState(device, IotDeviceMessage.buildStateUpdateOnline());
                reportedOnline = true;
            }
        }

        private long schedule(long delay) {
            return owner.setTimer(delay, id -> owner.executeBlocking(() -> {
                expire(id, false);
                return null;
            }, false).onFailure(error -> log.warn("[TCP接入][检查采集有效期失败 设备={}]", binding.getDeviceId(), error)));
        }

        private synchronized void expire(long expected, boolean stopping) {
            if (stopped || (!stopping && (expected != timer || !running))) return;
            stopped = stopping;
            if (stopping && timer >= 0) owner.cancelTimer(timer);
            timer = -1;
            if (!reportedOnline || !sessionAllowed.getAsBoolean()) return;
            try {
                IotDeviceRespDTO device = resolve(binding);
                if (!sessionAllowed.getAsBoolean()) return;
                sendState(device, IotDeviceMessage.buildStateOffline());
                reportedOnline = false;
            } catch (RuntimeException failure) {
                log.warn("[TCP接入][采集过期离线发布失败 设备={}]", binding.getDeviceId(), failure);
                if (!stopping && running && sessionAllowed.getAsBoolean()) {
                    timer = schedule(Math.max(5000L, binding.getPollIntervalMillis()));
                }
            }
        }

        private void sendState(IotDeviceRespDTO device, IotDeviceMessage state) {
            state.setDeviceId(device.getId());
            state.setTenantId(device.getTenantId());
            state.setServerId(getServerId());
            producer.sendDeviceMessage(state);
        }
    }

    private final class Connection {
        private final NetSocket socket;
        private final TcpAccessConfig.Binding binding;
        private final List<TcpAccessConfig.Binding> bindings;
        private final Set<Long> online = ConcurrentHashMap.newKeySet();
        private TcpAccessConfig.Binding pendingBinding;
        private Long partialFrameSince;
        // 仅当前 TCP 代次持有请求副本。补读保持原请求编号、帧缓存和截止时间。
        private byte[] pendingRequest;
        private String pollId;
        private long pollStarted;
        private long lastChunkAt;
        private boolean retried;
        private boolean checkingRetry;
        // 保存本连接所属运行实例，关闭或重启后的回调不得访问新实例。
        private final Vertx owner;
        private final ProtocolDriver driver;
        private final ProtocolSession session;
        private final String generation = UUID.randomUUID().toString();
        private final AtomicBoolean closed = new AtomicBoolean();
        private final AtomicBoolean workerBusy = new AtomicBoolean();
        private final AtomicLong pollTimer = new AtomicLong(-1);
        private final AtomicLong timeoutTimer = new AtomicLong(-1);
        private final CompletableFuture<Void> drained = new CompletableFuture<>();

        private Connection(NetSocket socket, List<TcpAccessConfig.Binding> bindings, Vertx owner) {
            this.socket = socket;
            this.bindings = bindings;
            this.binding = bindings.getFirst();
            this.owner = owner;
            this.driver = drivers.apply(binding.getConnectionKey());
            this.session = open(driver, binding);
        }

        private boolean current() {
            return running && !closed.get() && connections.get(binding.getConnectionKey()) == this
                    && sessionAllowed.getAsBoolean();
        }

        private void start(Buffer initial) {
            if (!current()) {
                close();
                return;
            }
            socket.closeHandler(ignored -> close());
            socket.endHandler(ignored -> close());
            socket.exceptionHandler(failure -> fail(ErrorCodeConstants.CONNECTION_START_MESSAGE, failure));
            for (TcpAccessConfig.Binding item : bindings) {
                IotAccessDeviceStatsDTO entry = stats.get(item.getDeviceId());
                synchronized (entry) {
                    entry.setConnectedAt(System.currentTimeMillis());
                }
            }
            socket.handler(this::receive);
            registerTimer(timeoutTimer, owner.setPeriodic(Math.min(100, config.getRequestTimeoutMillis()), ignored -> {
                if (!current()) {
                    close();
                    return;
                }
                try {
                    long now = monotonicMillis();
                    checkSessionTimeout(now);
                    retryIfPartial(now);
                } catch (RuntimeException failure) {
                    fail(ErrorCodeConstants.CONNECTION_START_MESSAGE_3, failure);
                }
            }));
            if (initial.length() > 0) {
                receive(initial);
            } else {
                poll();
            }
        }

        // 轮询只将响应关联到在途站号，心跳与其他站号的迟到报文不更新有效读数。
        private void receive(Buffer buffer) {
            if (!current()) {
                return;
            }
            long now = monotonicMillis();
            TcpAccessConfig.Binding target = driver.isPush() ? binding : pendingBinding;
            IotAccessDeviceStatsDTO entry = target == null ? null : stats.get(target.getDeviceId());
            long before = session.crcErrors();
            try {
                checkSessionTimeout(now);
                List<ProtocolReading> readings = session.accept(buffer.getBytes(), now);
                lastChunkAt = now;
                if (!session.hasBufferedData()) {
                    partialFrameSince = null;
                } else if (partialFrameSince == null || !readings.isEmpty()) {
                    partialFrameSince = now;
                }
                if (entry != null && session.crcErrors() > before) {
                    // 首帧重同步也可能在一次接收中跳过损坏帧，再解析到有效帧。
                    synchronized (entry) {
                        entry.setErrors(entry.getErrors() + session.crcErrors() - before);
                    }
                }
                if (!readings.isEmpty()) {
                    if (entry == null || (!driver.isPush() && (readings.size() != 1
                            || readings.getFirst().getFrame().getSlave() != target.getSlave()))) {
                        throw new IllegalArgumentException("应答与当前链路设备不一致");
                    }
                    synchronized (entry) {
                        entry.setReceivedAt(System.currentTimeMillis());
                        entry.setCompleteFrames(entry.getCompleteFrames() + readings.size());
                    }
                    publish(readings, target, entry);
                } else {
                    poll();
                }
            } catch (RuntimeException failure) {
                if (entry != null && failure instanceof IllegalArgumentException) {
                    synchronized (entry) {
                        entry.setErrors(entry.getErrors() + 1);
                    }
                }
                fail("解码失败", failure);
            } finally {
                if (entry != null) {
                    synchronized (entry) {
                        entry.setCrcErrors(entry.getCrcErrors() + session.crcErrors() - before);
                    }
                }
            }
        }

        private void checkSessionTimeout(long now) {
            boolean partial = session.hasBufferedData();
            try {
                session.checkTimeout(now);
                if (partialFrameSince != null && now - partialFrameSince >= config.getRequestTimeoutMillis()) {
                    throw new IllegalStateException("接收的协议帧未在超时前完成");
                }
            } catch (IllegalStateException failure) {
                TcpAccessConfig.Binding target = driver.isPush() ? binding : pendingBinding;
                if (target != null) {
                    IotAccessDeviceStatsDTO entry = stats.get(target.getDeviceId());
                    synchronized (entry) {
                        if (partial) {
                            entry.setPartialTimeouts(entry.getPartialTimeouts() + 1);
                        }
                        if (!driver.isPush()) {
                            entry.setPollTimeouts(entry.getPollTimeouts() + 1);
                        }
                    }
                }
                throw failure;
            }
        }

        // 一般分段先等自然到齐。最少静默 300 毫秒，且原超时内必须留出 250 毫秒等待尾帧。
        private boolean retryEligible(long now) {
            long timeout = config.getRequestTimeoutMillis();
            long wait = Math.max(300, Math.min(800, timeout / 3));
            return config.isPartialReadRetry() && !driver.isPush() && current() && !retried
                    && pendingBinding != null && pendingRequest != null && pendingRequest.length == 8
                    && (pendingRequest[0] & 255) == pendingBinding.getSlave()
                    && (pendingRequest[1] == 3 || pendingRequest[1] == 4) && session.hasPending()
                    && session.hasBufferedData() && now - lastChunkAt >= wait
                    && now - pollStarted < timeout - 250
                    && session.canRetryPartialRead(pendingRequest.clone());
        }

        private void retryIfPartial(long now) {
            if (checkingRetry || !retryEligible(now)) return;
            TcpAccessConfig.Binding target = pendingBinding;
            byte[] original = pendingRequest;
            checkingRetry = true;
            // 查档期间仍需接收正常尾帧，回到事件循环时按请求对象和连接代次再次核验。
            executeWork(() -> current() ? resolve(target) : null).onComplete(result -> {
                checkingRetry = false;
                if (!current() || pendingRequest != original || pendingBinding != target) return;
                if (result.failed()) {
                    fail("补读前复核设备失败", result.cause());
                    return;
                }
                try {
                    if (result.result() == null || !retryEligible(monotonicMillis())) return;
                    retried = true;
                    IotAccessDeviceStatsDTO entry = stats.get(target.getDeviceId());
                    synchronized (entry) {
                        entry.setReadRetries(entry.getReadRetries() + 1);
                    }
                    // 只能原封不动重发原只读帧，绝不新建轮询或延长截止时间。
                    socket.write(Buffer.buffer(original.clone())).onFailure(failure -> fail("补读发送失败", failure));
                } catch (RuntimeException failure) {
                    fail("补读失败", failure);
                }
            });
        }

        private void registerTimer(AtomicLong timer, long id) {
            long previous = timer.getAndSet(id);
            if (previous >= 0) owner.cancelTimer(previous);
            if (!current()) owner.cancelTimer(id);
        }

        private void scheduleNextPoll() {
            if (!current()) {
                return;
            }
            long due = bindings.stream().mapToLong(item -> nextPolls.getOrDefault(item.getDeviceId(), 0L))
                    .min().orElse(0L);
            registerTimer(pollTimer, owner.setTimer(Math.max(1, due - monotonicMillis()), ignored -> poll()));
        }

        private void poll() {
            if (driver.isPush() || !current() || session.hasPending() || session.hasBufferedData() || workerBusy.get()) {
                return;
            }
            long now = monotonicMillis();
            Long previous = lastPolled.get(binding.getConnectionKey());
            TcpAccessConfig.Binding target = bindings.stream()
                    .min(Comparator.<TcpAccessConfig.Binding>comparingInt(item ->
                            nextPolls.getOrDefault(item.getDeviceId(), 0L) <= now
                                    && !Objects.equals(item.getDeviceId(), previous) ? 0 : 1)
                            .thenComparingLong(item -> nextPolls.getOrDefault(item.getDeviceId(), 0L)))
                    .orElseThrow();
            if (now < nextPolls.getOrDefault(target.getDeviceId(), 0L)) {
                scheduleNextPoll();
                return;
            }
            if (!workerBusy.compareAndSet(false, true)) return;
            executeWork(() -> current() ? resolve(target) : null).onComplete(result -> {
                workerBusy.set(false);
                releaseReservationIfClosed();
                if (!current()) return;
                if (result.failed()) {
                    // 单站归属撤销或查档失败时也消耗本站机会，避免重连反复选中它拖住其他站。
                    rememberTurn(target, monotonicMillis());
                    fail(ErrorCodeConstants.CONNECTION_POLL_MESSAGE, result.cause());
                    return;
                }
                if (session.hasBufferedData()) return;
                try {
                    pendingBinding = target;
                    pollStarted = monotonicMillis();
                    String id = UUID.randomUUID().toString();
                    byte[] request = session.begin(target.getSlave(), id, pollStarted, config.getRequestTimeoutMillis());
                    pendingRequest = request.clone();
                    retried = false;
                    rememberTurn(target, pollStarted);
                    if (!current()) {
                        close();
                        return;
                    }
                    IotAccessDeviceStatsDTO entry = stats.get(target.getDeviceId());
                    synchronized (entry) {
                        entry.setPolls(entry.getPolls() + 1);
                    }
                    pollId = id;
                    socket.write(Buffer.buffer(request)).onFailure(failure -> fail(ErrorCodeConstants.CONNECTION_POLL_MESSAGE_2, failure));
                    scheduleNextPoll();
                } catch (RuntimeException failure) {
                    fail(ErrorCodeConstants.CONNECTION_POLL_MESSAGE_3, failure);
                }
            });
        }

        private void rememberTurn(TcpAccessConfig.Binding target, long now) {
            lastPolled.put(target.getConnectionKey(), target.getDeviceId());
            nextPolls.put(target.getDeviceId(), Math.addExact(now, target.getPollIntervalMillis()));
        }

        private void finishPoll(TcpAccessConfig.Binding target) {
            if (target == null || pollId == null) return;
            IotAccessDeviceStatsDTO entry = stats.get(target.getDeviceId());
            synchronized (entry) {
                if (pollId == null) return;
                List<String> recent = entry.getRecentPollIds();
                List<String> ids = new ArrayList<>(recent == null ? List.of() : recent);
                ids.add(pollId);
                if (ids.size() > 32) ids.removeFirst();
                entry.setRecentPollIds(List.copyOf(ids));
                pollId = null;
            }
        }

        private void publish(List<ProtocolReading> readings, TcpAccessConfig.Binding target,
                             IotAccessDeviceStatsDTO entry) {
            pendingRequest = null;
            pendingBinding = null;
            if (!current() || !workerBusy.compareAndSet(false, true)) {
                close();
                return;
            }
            // 主动上报一次可含多帧。按接收顺序在同一工作任务内投递，暂停读取以限制积压。
            if (driver.isPush()) {
                socket.pause();
            }
            // 查档期间连接可能收到 FIN。先回到该连接的事件循环处理关闭事件，再交给工作线程投递。
            executeWork(() -> current() ? resolve(target) : null).compose(device -> {
                if (device == null || !current()) {
                    return Future.<Void>succeededFuture();
                }
                return executeWork(() -> {
                    for (ProtocolReading reading : readings) {
                        if (!current()) {
                            return null;
                        }
                        send(reading, target, device, entry);
                    }
                    return (Void) null;
                });
            }).onComplete(result -> {
                finishPoll(target);
                workerBusy.set(false);
                releaseReservationIfClosed();
                if (!current()) {
                    return;
                }
                if (result.failed()) {
                    fail("投递失败", result.cause());
                } else if (driver.isPush()) {
                    socket.resume();
                } else if (retried || readings.getFirst().getFrame().getExceptionCode() != null) {
                    // RTU 没有事务号。补读可能留下第二份回复，先完成投递再结束本连接，杜绝跨轮误收。
                    close();
                } else {
                    poll();
                }
            });
        }

        private void send(ProtocolReading reading, TcpAccessConfig.Binding target, IotDeviceRespDTO device,
                          IotAccessDeviceStatsDTO entry) {
            ProtocolFrame frame = reading.getFrame();
            boolean exception = frame.getExceptionCode() != null;
            Map<String, BigDecimal> values = exception ? Map.of()
                    : IotAccessPointMapper.map(frame.getRegisters(), target.getMappings(), frame.getProperties());
            synchronized (entry) {
                String raw = frame.getRawHex();
                entry.setRawHex(raw != null && raw.length() <= 4096 ? raw : null);
                if (exception) {
                    entry.setErrors(entry.getErrors() + 1);
                } else {
                    entry.setDecodedAt(System.currentTimeMillis());
                    entry.setDecoded(entry.getDecoded() + 1);
                    if (retried) entry.setRecoveredReads(entry.getRecoveredReads() + 1);
                }
            }
            IotDeviceMessage message = IotDeviceMessage.requestOf(device.getId(), device.getTenantId(), getServerId(),
                    exception ? IotDeviceMessageMethodEnum.EVENT_POST.getMethod()
                            : IotDeviceMessageMethodEnum.PROPERTY_POST.getMethod(),
                    exception ? Map.of("identifier", driver.exceptionEvent(),
                            "value", Map.of("exceptionCode", frame.getExceptionCode())) : values);
            message.setRequestId(driver.isPush() ? UUID.randomUUID().toString() : reading.getRequestId());
            Map<String, Object> source = new LinkedHashMap<>();
            source.put("rawHex", frame.getRawHex());
            source.put("parserVersion", driver.getParserVersion());
            source.put("driverKey", driver.getDriverKey());
            source.put("connectionKey", target.getConnectionKey());
            source.put("connectionGeneration", generation);
            if (!driver.isPush()) {
                source.put("slave", target.getSlave());
                source.put("readRetried", retried);
                source.put("function", frame.getFunction());
                source.put("start", driver.registerStart());
                source.put("registerCount", driver.registerCount());
            }
            if (exception) {
                source.put("exceptionCode", frame.getExceptionCode());
            }
            message.setData(source);
            if (!current()) {
                return;
            }
            producer.sendDeviceMessage(message);
            synchronized (entry) {
                entry.setSentAt(System.currentTimeMillis());
            }
            if (exception || !current()) return;
            PollPresence presence = pollPresence.get(device.getId());
            if (presence != null) {
                presence.reported(device);
            } else if (online.add(device.getId())) {
                IotDeviceMessage state = IotDeviceMessage.buildStateUpdateOnline();
                state.setDeviceId(device.getId());
                state.setTenantId(device.getTenantId());
                state.setServerId(getServerId());
                producer.sendDeviceMessage(state);
            }
        }

        private void fail(String reason, Throwable failure) {
            if (!current()) return;
            TcpAccessConfig.Binding target = pendingBinding != null ? pendingBinding : binding;
            log.warn("[TCP接入][{} 租户={} 设备={} 站号={} 代次={}]", reason, target.getTenantId(),
                    target.getDeviceId(), target.getSlave(), generation, failure);
            close();
        }

        private void close() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            // 超时、断线和投递完成均计为一次逻辑轮询，投递中的请求由完成回调结算。
            finishPoll(pendingBinding);
            try {
                session.close();
            } catch (RuntimeException | LinkageError | AssertionError failure) {
                // 插件关闭失败也必须取消轮询和释放链路占位。
                log.warn("[TCP接入][关闭协议会话失败 链路={} 代次={}]", binding.getConnectionKey(), generation, failure);
            }
            // 同步发布已经进入消息服务时无法撤销；保留占位直到工作结束，禁止重连的新值越过旧发布。
            releaseReservationIfClosed();
            for (AtomicLong timer : List.of(pollTimer, timeoutTimer)) {
                long id = timer.get();
                if (id >= 0) owner.cancelTimer(id);
            }
            socket.close();
        }

        private void releaseReservationIfClosed() {
            if (!closed.get() || !workerBusy.compareAndSet(false, true)) return;
            if (online.isEmpty()) {
                workerBusy.set(false);
                connections.remove(binding.getConnectionKey(), this);
                drained.complete(null);
                return;
            }
            executeWork(() -> {
                for (TcpAccessConfig.Binding item : bindings) {
                    if (!online.remove(item.getDeviceId()) || !sessionAllowed.getAsBoolean()) continue;
                    try {
                        IotDeviceRespDTO device = resolve(item);
                        IotDeviceMessage state = IotDeviceMessage.buildStateOffline();
                        state.setDeviceId(device.getId()); state.setTenantId(device.getTenantId()); state.setServerId(getServerId());
                        if (sessionAllowed.getAsBoolean()) {
                            producer.sendDeviceMessage(state);
                        }
                    } catch (RuntimeException failure) {
                        log.warn("[TCP接入][离线发布失败 设备={} 代次={}]", item.getDeviceId(), generation, failure);
                    }
                }
                return null;
            }).onComplete(result -> {
                if (result.failed()) {
                    // 工作线程池已拒绝离线通知时，仍须唤醒监听关闭流程。
                    log.warn("[TCP接入][离线处理失败 链路={} 代次={}]", binding.getConnectionKey(), generation,
                            result.cause());
                    online.clear();
                }
                workerBusy.set(false);
                releaseReservationIfClosed();
            });
        }

        private <T> Future<T> executeWork(Callable<T> operation) {
            try {
                return owner.executeBlocking(operation, false);
            } catch (RuntimeException failure) {
                return Future.failedFuture(failure);
            }
        }
    }

    private static long monotonicMillis() { return System.nanoTime() / 1_000_000; }

    @Override public synchronized void stop() {
        prepared = false;
        List<Connection> draining;
        synchronized (connectionLock) {
            running = false;
            draining = List.copyOf(connections.values());
        }
        draining.forEach(Connection::close);
        // 停止实例后才允许重新启动；等待已进入消息服务的发布退出，不凭取消回调认定已停止。
        draining.forEach(connection -> connection.drained.join());
        connections.clear();
        // 先等消息投递结束再终止各站有效期，防止监听停止后有旧计时器改写状态。
        pollPresence.values().forEach(presence -> presence.expire(-1, true));
        pollPresence.clear();
        try {
            if (server != null) {
                server.close().toCompletionStage().toCompletableFuture().join();
                server = null;
            }
        } finally {
            // 即便端口关闭失败，也尝试关闭其所属的 Vert.x 实例及所有 I/O 资源。
            if (vertx != null) {
                vertx.close().toCompletionStage().toCompletableFuture().join();
                vertx = null;
                server = null;
            }
        }
    }
}

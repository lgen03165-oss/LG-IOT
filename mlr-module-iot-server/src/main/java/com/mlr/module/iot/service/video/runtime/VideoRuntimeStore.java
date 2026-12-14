package com.mlr.module.iot.service.video.runtime;

import java.util.Collection;
import java.util.function.Supplier;

/** 运行态存储和跨实例互斥，测试可替换为内存实现。 */
public interface VideoRuntimeStore {
    VideoOperation get(String id);

    void save(VideoOperation operation);

    /** 父会话和未完成清理的派生资源均占用配额。 */
    default int resourceOperations() {
        return operations().stream().mapToInt(VideoOperation::resourceUnits).sum();
    }

    /** 父操作准入与派生认领共用原子额度判断；已存操作只返回幂等结果。 */
    default boolean saveAndAdmitOperation(VideoOperation op, int maxOperations) {
        synchronized (this) {
            if (get(op.getId()) != null) return true;
            int additional = op.resourceUnits();
            if (resourceOperations() + additional > maxOperations) return false;
            save(op);
            return true;
        }
    }

    /** 在父锁内原子保存派生资源与流归属，失败不写入存储。 */
    default boolean saveAndClaimTranscode(VideoOperation op, int maxOperations) {
        synchronized (this) {
            var current = get(op.getId());
            var transcode = op.getTranscode();
            if (current == null || transcode == null || transcode.getStream() == null
                    || transcode.getGeneration() == null || op.getStream() == null
                    || !java.util.Objects.equals(current.getStream(), op.getStream())
                    || java.util.Objects.equals(op.getStream(), transcode.getStream())
                    || !java.util.Objects.equals(streamOwner(op.getStream()), op.getId())) return false;
            var previous = current.getTranscode();
            if (previous != null && (!java.util.Objects.equals(previous.getGeneration(), transcode.getGeneration())
                    || !java.util.Objects.equals(previous.getStream(), transcode.getStream()))) return false;
            String owner = streamOwner(transcode.getStream());
            if (owner != null && !java.util.Objects.equals(owner, op.getId())) return false;
            int resources = 2 + operations().stream().filter(other -> !java.util.Objects.equals(other.getId(), op.getId()))
                    .mapToInt(VideoOperation::resourceUnits).sum();
            if (owner == null && resources > maxOperations) return false;
            if (!java.util.Objects.equals(claimStream(transcode.getStream(), op.getId()), op.getId())) return false;
            save(op);
            return true;
        }
    }

    /** 清理完成后在父锁内保存父会话并释放派生流，原流始终保留。 */
    default void saveAndReleaseTranscode(VideoOperation op, String stream) {
        synchronized (this) {
            var current = get(op.getId());
            if (current == null || op.getTranscode() != null || stream == null
                    || java.util.Objects.equals(stream, op.getStream())) return;
            if (current.getTranscode() != null && !java.util.Objects.equals(current.getTranscode().getStream(), stream)) return;
            save(op);
            releaseStream(stream, op.getId());
        }
    }

    /** 先保存已结束的会话，再释放该会话持有的流名。 */
    default void saveAndReleaseStream(VideoOperation op) {
        save(op);
        releaseStream(op.getStream(), op.getId());
    }

    void remove(String id);

    Collection<VideoOperation> operations();

    /** 分批读取已到期操作；持久实现使用到期索引，内存实现保留相同语义。 */
    default Collection<VideoOperation> dueOperations(long now, int limit) {
        return operations().stream().filter(op -> op.nextSweepAt() <= now)
                .sorted(java.util.Comparator.comparingLong(VideoOperation::nextSweepAt))
                .limit(limit).toList();
    }

    /** 分批修复旧版本或异常中断遗留的索引。 */
    default void reconcileSchedule(int limit) {}

    <T> T locked(String id, Supplier<T> action);

    /**
     * 认领媒体流名。
     *
     * <p>同一通道的实时流只允许一个操作持有，后到的请求复用它而不是再向设备发一次 INVITE。
     *
     * @return 当前持有该流名的操作号；返回值等于入参表示本次认领成功
     */
    String claimStream(String streamName, String operationId);

    /** 读取当前持有该流名的操作号；无人持有返回空。 */
    String streamOwner(String streamName);

    /** 释放流名，只有持有者本人能释放。 */
    void releaseStream(String streamName, String operationId);

    void bind(Binding binding);

    Binding binding(Long deviceId);

    void unbind(Long id);

    /**
     * 记一次设备的时刻，用于心跳与注册的稳定性统计。
     *
     * <p>只保留最近若干条：这类数据是给人看趋势的，留全量既没用也占地方。
     *
     * @param kind 序列名，如 keepalive、register
     */
    /** 最近一次订阅指令和设备响应，用于区分待确认、拒绝及超时。 */
    record SubscriptionStatus(String requestId, boolean enabled, String state, Integer sipCode, long updatedAt) { }

    default SubscriptionStatus subscriptionStatus(Long deviceId, String type) { return null; }

    default void saveSubscriptionStatus(Long deviceId, String type, SubscriptionStatus status) { }

    void recordMoment(String kind, Long deviceId, long epochMilli, int keep);

    /** 某台设备某个序列的时刻，从旧到新。 */
    java.util.List<Long> moments(String kind, Long deviceId);

    Collection<Binding> bindings();

    /**
     * 设备与网关的注册绑定。
     *
     * @param deviceId 视频设备主键
     * @param tenantId 设备所属租户
     * @param gatewayId 承载该设备的网关实例
     * @param expiresAt 绑定到期的毫秒时间戳，心跳续租
     * @param registrationId 注册代次，防止旧连接覆盖新注册
     * @param transport 信令传输方式 UDP 或 TCP
     * @param remoteHost 设备实际来源地址
     * @param remotePort 设备实际来源端口
     */
    record Binding(
            Long deviceId,
            Long tenantId,
            String gatewayId,
            long expiresAt,
            String registrationId,
            String transport,
            String remoteHost,
            Integer remotePort) {

        /** 续租：保留来源信息，只顺延到期时间。 */
        public Binding renew(long newExpiresAt) {
            return new Binding(
                    deviceId,
                    tenantId,
                    gatewayId,
                    newExpiresAt,
                    registrationId,
                    transport,
                    remoteHost,
                    remotePort);
        }

        /** 更新来源地址，设备经 NAT 换端口后使用。 */
        public Binding withSource(String newTransport, String newHost, Integer newPort) {
            return new Binding(
                    deviceId,
                    tenantId,
                    gatewayId,
                    expiresAt,
                    registrationId,
                    newTransport,
                    newHost,
                    newPort);
        }
    }
}

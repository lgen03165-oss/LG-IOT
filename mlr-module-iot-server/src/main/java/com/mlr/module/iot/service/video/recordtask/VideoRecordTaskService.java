package com.mlr.module.iot.service.video.recordtask;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import com.mlr.framework.common.biz.system.permission.PermissionCommonApi;
import com.mlr.framework.security.core.LoginUser;
import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.framework.tenant.IotTenantUtils;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoRuntimeReqVO;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.dataobject.video.record.VideoRecordDO;
import com.mlr.module.iot.dal.dataobject.video.recordtask.*;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.dal.mysql.video.record.VideoRecordMapper;
import com.mlr.module.iot.dal.mysql.video.recordtask.*;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;
import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.framework.common.exception.enums.GlobalErrorCodeConstants.FORBIDDEN;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;

/** 持久受理与输入保护；媒体结束只进入待核验，不推断下载已经完整。 */
@Service
public class VideoRecordTaskService {
    public static final String DEVICE_DOWNLOAD = "DEVICE_DOWNLOAD";
    public static final String CLOUD_PACK = "CLOUD_PACK";
    private static final Set<String> TERMINAL = Set.of("SUCCEEDED", "FAILED", "CANCELLED", "PARTIAL");
    private final VideoRecordTaskMapper tasks;
    private final VideoRecordTaskFileMapper files;
    private final VideoChannelMapper channels;
    private final VideoRecordMapper records;
    private final PermissionCommonApi permissions;
    private final VideoRuntimeProperties properties;
    private final TransactionTemplate transaction;

    public VideoRecordTaskService(VideoRecordTaskMapper tasks, VideoRecordTaskFileMapper files,
            VideoChannelMapper channels, VideoRecordMapper records, PermissionCommonApi permissions,
            VideoRuntimeProperties properties, PlatformTransactionManager manager) {
        this.tasks = tasks; this.files = files; this.channels = channels; this.records = records;
        this.permissions = permissions; this.properties = properties;
        transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public VideoRecordTaskDO prepareDeviceDownload(VideoRuntimeReqVO req, String operationId, Long nodeId,
            String app, String stream, String generation) {
        LoginUser user = caller();
        permit(user.getId(), DEVICE_DOWNLOAD);
        if (req == null) throw exception(INVALID_ARGUMENT);
        channel(req.getChannelId(), user.getTenantId());
        validate(req.getRequestId(), req.getStartTime(), req.getEndTime());
        int speed = req.getDownloadSpeed() == null ? 1 : req.getDownloadSpeed();
        if (speed < 1 || speed > 16 || nodeId == null || nodeId <= 0
                || !sourceName(operationId, 128) || !sourceName(app, 64)
                || !sourceName(stream, 255) || !sourceName(generation, 64)) throw exception(INVALID_ARGUMENT);
        String hash = requestHash(DEVICE_DOWNLOAD, req.getChannelId(), req.getStartTime(), req.getEndTime(), speed);
        return idempotent(user, req.getRequestId(), hash, () -> {
            VideoRecordTaskDO task = newTask(user, req.getChannelId(), req.getRequestId(), hash,
                    DEVICE_DOWNLOAD, req.getStartTime(), req.getEndTime(), speed);
            task.setOperationId(operationId); task.setMediaServerId(nodeId); task.setApp(app);
            task.setStream(stream); task.setGeneration(generation);
            tasks.insert(task);
            return task;
        });
    }

    /** 运行层在容量与设备可用性校验前恢复原受理，不重新发送外部副作用。 */
    public VideoRecordTaskDO findDeviceDownload(VideoRuntimeReqVO req) {
        LoginUser user = caller(); permit(user.getId(), DEVICE_DOWNLOAD);
        if (req == null) throw exception(INVALID_ARGUMENT);
        channel(req.getChannelId(), user.getTenantId()); validate(req.getRequestId(), req.getStartTime(), req.getEndTime());
        int speed = req.getDownloadSpeed() == null ? 1 : req.getDownloadSpeed();
        if (speed < 1 || speed > 16) throw exception(INVALID_ARGUMENT);
        VideoRecordTaskDO task = tasks.selectByRequest(user.getTenantId(), user.getId(), req.getRequestId());
        return task == null ? null : sameRequest(task, user,
                requestHash(DEVICE_DOWNLOAD, req.getChannelId(), req.getStartTime(), req.getEndTime(), speed));
    }

    /** 内部冻结入口；未接通助手提交或浏览器结果签发。 */
    public VideoRecordTaskDO prepareCloudPack(Long channelId, LocalDateTime from, LocalDateTime to,
            String requestId, List<Long> recordIds) {
        LoginUser user = caller(); permit(user.getId(), CLOUD_PACK); channel(channelId, user.getTenantId());
        validate(requestId, from, to);
        if (recordIds == null || recordIds.isEmpty() || recordIds.size() > 1000
                || recordIds.stream().anyMatch(id -> id == null || id <= 0)
                || new HashSet<>(recordIds).size() != recordIds.size()) throw exception(INVALID_ARGUMENT);
        String hash = digest(requestHash(CLOUD_PACK, channelId, from, to, 1) + "|" + recordIds.stream().sorted().toList());
        return idempotent(user, requestId, hash, () -> {
            List<VideoRecordDO> inputs = new ArrayList<>();
            // 所有调用按主键加锁，避免输入顺序不同造成互锁；删除侧使用同一录像行锁。
            for (Long id : recordIds.stream().sorted().toList()) {
                VideoRecordDO record = records.selectForUpdate(id);
                if (record == null || Boolean.TRUE.equals(record.getDeleted()) || !Objects.equals(user.getTenantId(), record.getTenantId())
                        || !Objects.equals(channelId, record.getChannelId()) || record.getMediaServerId() == null
                        || !sourceName(record.getApp(), 64) || !sourceName(record.getStream(), 255) || !text(record.getFilePath())
                        || record.getFileSize() == null || record.getFileSize() <= 0
                        || record.getDurationMs() == null || record.getDurationMs() <= 0
                        || record.getStartTime() == null || record.getEndTime() == null
                        || !record.getEndTime().isAfter(record.getStartTime())
                        || record.getEndTime().isBefore(from) || record.getStartTime().isAfter(to))
                    throw exception(INVALID_ARGUMENT);
                canonicalMediaPath(record.getFilePath());
                inputs.add(record);
            }
            VideoRecordDO first = inputs.get(0);
            if (inputs.stream().anyMatch(r -> !Objects.equals(first.getMediaServerId(), r.getMediaServerId())
                    || !Objects.equals(first.getApp(), r.getApp()) || !Objects.equals(first.getStream(), r.getStream())))
                throw exception(INVALID_ARGUMENT);
            inputs.sort(Comparator.comparing(VideoRecordDO::getStartTime).thenComparing(VideoRecordDO::getId));
            VideoRecordTaskDO task = newTask(user, channelId, requestId, hash, CLOUD_PACK, from, to, 1);
            task.setMediaServerId(first.getMediaServerId()); task.setApp(first.getApp());
            task.setGeneration(UUID.randomUUID().toString()); task.setStream("pack_" + task.getGeneration()); tasks.insert(task);
            for (int ordinal = 0; ordinal < inputs.size(); ordinal++) {
                VideoRecordDO record = inputs.get(ordinal);
                VideoRecordTaskFileDO file = new VideoRecordTaskFileDO(); file.setTenantId(user.getTenantId());
                file.setTaskId(task.getId()); file.setRole("INPUT"); file.setMediaServerId(record.getMediaServerId());
                file.setRecordId(record.getId()); file.setDirectoryKind("MEDIA_RECORD"); file.setFilePath(canonicalMediaPath(record.getFilePath()));
                file.setPathHash(digest(file.getFilePath())); file.setOrdinal(ordinal); file.setHeld(true);
                file.setFileSize(record.getFileSize()); file.setDurationMs(record.getDurationMs());
                // 元数据快照仅用于观察索引变更，不能证明文件内容一致或已核验。
                file.setMetadataVersion(digest(Arrays.asList(record.getId(), record.getFilePath(), record.getFileSize(),
                        record.getDurationMs(), record.getStartTime(), record.getEndTime(), record.getUpdateTime()).toString()));
                files.insert(file);
            }
            return task;
        });
    }

    public VideoRecordTaskDO get(Long id) {
        LoginUser user = caller(); permitAny(user.getId());
        return transaction.execute(status -> owned(user, id));
    }

    /** 任务所有人仅可领取已经成功封口的设备录像切片。 */
    public java.util.List<Long> completedDeviceRecordIds(Long id) {
        LoginUser user = caller();
        permit(user.getId(), DEVICE_DOWNLOAD);
        return transaction.execute(status -> {
            var task = owned(user, id);
            if (!DEVICE_DOWNLOAD.equals(task.getKind()) || !"SUCCEEDED".equals(task.getState()))
                return java.util.List.of();
            return files.selectByTask(user.getTenantId(), id).stream()
                    .filter(file -> "SLICE".equals(file.getRole()) && file.getCompletedAt() != null)
                    .map(com.mlr.module.iot.dal.dataobject.video.recordtask.VideoRecordTaskFileDO::getRecordId)
                    .filter(java.util.Objects::nonNull).distinct().toList();
        });
    }

    public void cancel(Long id) {
        LoginUser user = caller(); permitAny(user.getId());
        transaction.executeWithoutResult(status -> {
            VideoRecordTaskDO task = owned(user, id);
            if (TERMINAL.contains(task.getState())) return;
            task.setCancelRequested(true); task.setCleanupRequired(true); tasks.updateById(task);
        });
    }

    public boolean hasHeldInput(Long tenantId, Long recordId) {
        if (!properties.isRecordTasksEnabled()) return false;
        if (tenantId == null || tenantId <= 0 || recordId == null || recordId <= 0) throw exception(INVALID_ARGUMENT);
        Long count = IotTenantUtils.executeAndUnwrap(tenantId, () -> files.countHeldByRecord(tenantId, recordId));
        return count != null && count > 0;
    }

    /** 外层必须先验证回调节点；精确固定来源恢复权威租户与代次。 */
    public VideoRecordTaskDO sourceForRecordHook(Long nodeId, String app, String stream) {
        if (!properties.isRecordTasksEnabled()) return null;
        if (nodeId == null || nodeId <= 0 || !sourceName(app, 64) || !sourceName(stream, 255)) throw exception(INVALID_ARGUMENT);
        VideoRecordTaskDO task = tasks.selectBySource(nodeId, app, stream);
        if (task == null) return null;
        if (!DEVICE_DOWNLOAD.equals(task.getKind()) || Boolean.TRUE.equals(task.getDeleted()) || task.getTenantId() == null
                || !Objects.equals(nodeId, task.getMediaServerId()) || !Objects.equals(app, task.getApp())
                || !Objects.equals(stream, task.getStream()) || !sourceName(task.getGeneration(), 64)) throw exception(INVALID_ARGUMENT);
        return task;
    }

    public void recordTransferEnded(Long tenantId, String operationId) {
        mutate(tenantId, operationId, task -> {
            if (TERMINAL.contains(task.getState()) || "SUBMISSION_UNKNOWN".equals(task.getState())) return;
            if (task.getTransferEndedAt() == null) task.setTransferEndedAt(LocalDateTime.now());
            task.setState("FINALIZING"); tasks.updateById(task);
        });
    }

    public void markRecordingRequested(Long tenantId, String operationId) {
        mutate(tenantId, operationId, task -> {
            if (TERMINAL.contains(task.getState()) || "SUBMISSION_UNKNOWN".equals(task.getState())) return;
            task.setRecordingRequested(true);
            if ("ACCEPTED".equals(task.getState())) task.setState("STARTING");
            tasks.updateById(task);
        });
    }

    /** 一项已受理意图只允许一次自动外部提交尝试，失联接管者只能核验。 */
    public boolean beginDeviceSubmission(Long tenantId, String operationId) {
        var accepted = new java.util.concurrent.atomic.AtomicBoolean();
        mutate(tenantId, operationId, task -> {
            if (!DEVICE_DOWNLOAD.equals(task.getKind()) || !"ACCEPTED".equals(task.getState())
                    || Boolean.TRUE.equals(task.getCancelRequested()) || task.getClaimOwner() != null) return;
            task.setState("STARTING"); task.setRecordingRequested(true); task.setCleanupRequired(true);
            tasks.updateById(task); accepted.set(true);
        });
        return accepted.get();
    }

    /** 回写认领成功后再按数据库当前终态和清理条件释放临时输入。 */
    public void releaseInputHolds(Long tenantId, Long taskId) {
        if (!properties.isRecordTasksEnabled()) return;
        com.mlr.module.iot.framework.tenant.IotTenantUtils.execute(tenantId,
                () -> transaction.executeWithoutResult(status -> files.releaseHolds(tenantId, taskId)));
    }

    public void markRecordingStopped(Long tenantId, String operationId) {
        mutate(tenantId, operationId, task -> {
            if (task.getRecordingStoppedAt() == null) { task.setRecordingStoppedAt(LocalDateTime.now()); tasks.updateById(task); }
        });
    }

    public void markSubmissionUnknown(Long tenantId, String operationId, String error) {
        mutate(tenantId, operationId, task -> {
            if (TERMINAL.contains(task.getState())) return;
            task.setState("SUBMISSION_UNKNOWN"); task.setErrorCode(error); task.setCleanupRequired(true); tasks.updateById(task);
        });
    }

    public void markFailed(Long tenantId, String operationId, String error) {
        mutate(tenantId, operationId, task -> {
            if (TERMINAL.contains(task.getState()) || "SUBMISSION_UNKNOWN".equals(task.getState())) return;
            task.setState("FAILED"); task.setErrorCode(error); task.setCleanupRequired(true);
            task.setFinishedAt(LocalDateTime.now()); tasks.updateById(task);
        });
    }

    /** 只有明确终态的外部清理确认才能释放；未知提交必须继续对账。 */
    public void recordReleased(Long tenantId, String operationId) {
        mutate(tenantId, operationId, task -> {
            if (!TERMINAL.contains(task.getState())) return;
            task.setCleanupRequired(false); tasks.updateById(task); files.releaseHolds(tenantId, task.getId());
        });
    }

    private void mutate(Long tenantId, String operationId, Consumer<VideoRecordTaskDO> action) {
        if (!properties.isRecordTasksEnabled()) return;
        if (tenantId == null || tenantId <= 0 || !sourceName(operationId, 128)) throw exception(INVALID_ARGUMENT);
        IotTenantUtils.execute(tenantId, () -> transaction.executeWithoutResult(status -> {
            VideoRecordTaskDO source = tasks.selectByOperation(tenantId, operationId);
            if (source == null) return;
            VideoRecordTaskDO locked = tasks.selectForUpdate(tenantId, source.getId());
            if (locked != null && !Boolean.TRUE.equals(locked.getDeleted()) && Objects.equals(tenantId, locked.getTenantId())
                    && Objects.equals(operationId, locked.getOperationId())) action.accept(locked);
        }));
    }

    private VideoRecordTaskDO idempotent(LoginUser user, String requestId, String hash, Supplier<VideoRecordTaskDO> create) {
        VideoRecordTaskDO existing = tasks.selectByRequest(user.getTenantId(), user.getId(), requestId);
        if (existing != null) return sameRequest(existing, user, hash);
        try {
            return transaction.execute(status -> {
                VideoRecordTaskDO raced = tasks.selectByRequest(user.getTenantId(), user.getId(), requestId);
                return raced == null ? create.get() : sameRequest(raced, user, hash);
            });
        } catch (DuplicateKeyException duplicate) {
            // 新事务已经回滚；不能在 PostgreSQL 已中止事务中继续查询原请求。
            return transaction.execute(status -> {
                VideoRecordTaskDO winner = tasks.selectByRequest(user.getTenantId(), user.getId(), requestId);
                if (winner == null) throw duplicate;
                return sameRequest(winner, user, hash);
            });
        }
    }

    private VideoRecordTaskDO sameRequest(VideoRecordTaskDO task, LoginUser user, String hash) {
        if (Boolean.TRUE.equals(task.getDeleted()) || !Objects.equals(user.getTenantId(), task.getTenantId()) || !Objects.equals(user.getId(), task.getRequesterUserId()))
            throw exception(VIDEO_OPERATION_NOT_EXISTS);
        if (!Objects.equals(hash, task.getRequestHash())) throw exception(INVALID_ARGUMENT);
        return task;
    }

    private VideoRecordTaskDO owned(LoginUser user, Long id) {
        if (id == null || id <= 0) throw exception(INVALID_ARGUMENT);
        VideoRecordTaskDO task = tasks.selectOwnedForUpdate(user.getTenantId(), user.getId(), id);
        if (task == null || Boolean.TRUE.equals(task.getDeleted()) || !Objects.equals(user.getTenantId(), task.getTenantId())
                || !Objects.equals(user.getId(), task.getRequesterUserId())) throw exception(VIDEO_OPERATION_NOT_EXISTS);
        permit(user.getId(), task.getKind()); channel(task.getChannelId(), user.getTenantId()); return task;
    }

    private LoginUser caller() {
        if (!properties.isRecordTasksEnabled() || !properties.isEnabled()) throw exception(VIDEO_RUNTIME_DISABLED);
        LoginUser user = SecurityFrameworkUtils.getLoginUser(); Long tenant = TenantContextHolder.getTenantId();
        if (user == null || user.getId() == null || user.getId() <= 0 || tenant == null || tenant <= 0
                || !Objects.equals(tenant, user.getTenantId()) || TenantContextHolder.isIgnore()) throw exception(FORBIDDEN);
        if (properties.getDisabledTenants().contains(tenant)) throw exception(VIDEO_RUNTIME_DISABLED);
        return user;
    }

    private void permit(Long userId, String kind) {
        String permission;
        if (DEVICE_DOWNLOAD.equals(kind)) permission = "iot:video-channel:download";
        else if (CLOUD_PACK.equals(kind)) permission = "iot:video-record:query";
        else throw exception(FORBIDDEN);
        if (!Boolean.TRUE.equals(permissions.hasAnyPermissions(userId, permission).getCheckedData())) throw exception(FORBIDDEN);
    }

    private void permitAny(Long userId) {
        if (!Boolean.TRUE.equals(permissions.hasAnyPermissions(userId,
                "iot:video-channel:download", "iot:video-record:query").getCheckedData())) throw exception(FORBIDDEN);
    }

    private void channel(Long id, Long tenantId) {
        if (id == null || id <= 0) throw exception(INVALID_ARGUMENT);
        VideoChannelDO channel = channels.selectById(id);
        if (channel == null || Boolean.TRUE.equals(channel.getDeleted()) || !Objects.equals(tenantId, channel.getTenantId())) throw exception(CHANNEL_NOT_EXISTS);
    }

    private static void validate(String requestId, LocalDateTime from, LocalDateTime to) {
        if (requestId == null || !requestId.matches("[A-Za-z0-9_.:-]{1,128}")
                || from == null || to == null || !to.isAfter(from)) throw exception(INVALID_ARGUMENT);
    }

    private VideoRecordTaskDO newTask(LoginUser user, Long channelId, String requestId, String hash,
            String kind, LocalDateTime from, LocalDateTime to, int speed) {
        VideoRecordTaskDO task = new VideoRecordTaskDO(); task.setTenantId(user.getTenantId());
        task.setRequesterUserId(user.getId()); task.setChannelId(channelId); task.setRequestId(requestId); task.setRequestHash(hash);
        task.setKind(kind); task.setState("ACCEPTED"); task.setRequestStartTime(from); task.setRequestEndTime(to);
        task.setDownloadSpeed(speed); task.setRecordingRequested(false); task.setCleanupRequired(false); task.setCancelRequested(false);
        task.setAttemptCount(0); task.setClaimVersion(0L);
        // 首次调度只是建议时间；认领有效性及到期仍由数据库时钟判断。
        task.setNextAttemptAt(LocalDateTime.now().plusSeconds(Math.max(1, properties.getRecordTaskClaimSeconds()))); return task;
    }

    private static String requestHash(String kind, Long channelId, LocalDateTime from, LocalDateTime to, int speed) {
        return digest(kind + "|" + channelId + "|" + from + "|" + to + "|" + speed);
    }
    private static boolean text(String value) { return value != null && !value.isBlank(); }
    private static boolean sourceName(String value, int limit) {
        return value != null && value.length() <= limit && value.matches("[A-Za-z0-9_.:-]+");
    }
    private static String canonicalMediaPath(String value) {
        if (value == null || value.isBlank() || value.length() > 2048 || !value.startsWith("/")
                || value.endsWith("/") || value.contains("//") || value.contains("\\") || value.contains("%")
                || value.contains("?") || value.contains("#") || value.contains(":")
                || value.chars().anyMatch(character -> character <= 32 || character == 127)) throw exception(INVALID_ARGUMENT);
        for (String segment : value.split("/")) if (".".equals(segment) || "..".equals(segment)) throw exception(INVALID_ARGUMENT);
        return value;
    }
    private static String digest(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(ErrorCodeConstants.VIDEO_RECORD_TASK_SERVICE_DIGEST_MESSAGE, impossible); }
    }
}

package com.mlr.module.iot.service.video.recordtask;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import com.mlr.module.iot.dal.dataobject.video.recordtask.VideoRecordTaskDO;
import com.mlr.module.iot.dal.mysql.video.recordtask.*;
import com.mlr.module.iot.dal.mysql.video.record.VideoRecordMapper;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeActor;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import com.mlr.module.iot.dal.dataobject.video.record.VideoRecordDO;
import com.mlr.module.iot.dal.dataobject.video.recordtask.VideoRecordTaskFileDO;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;

/** 持久来源映射下的真实切片索引，不根据回调或目录稳定推断任务全部完成。 */
@Service
public class VideoRecordTaskSliceService {
    private final VideoRecordTaskMapper tasks;
    private final VideoRecordTaskFileMapper files;
    private final VideoRecordMapper records;
    private final VideoMediaServerService nodes;
    private final VideoRuntimeProperties properties;
    private final TransactionTemplate transaction;
    public VideoRecordTaskSliceService(VideoRecordTaskMapper tasks, VideoRecordTaskFileMapper files,
            VideoRecordMapper records, VideoMediaServerService nodes, PlatformTransactionManager manager,
            VideoRuntimeProperties properties) {
        this.tasks = tasks; this.files = files; this.records = records; this.nodes = nodes;
        this.properties = properties; transaction = new TransactionTemplate(manager);
    }

    public Long capture(VideoRecordTaskDO source, Map<String, Object> payload) {
        if (!properties.isRecordTasksEnabled()) throw exception(VIDEO_RUNTIME_DISABLED);
        if (source == null || source.getTenantId() == null || source.getTenantId() <= 0
                || source.getId() == null || payload == null) throw exception(INVALID_ARGUMENT);
        return VideoRuntimeActor.run(source.getTenantId(), () -> transaction.execute(status -> {
            var task = tasks.selectForUpdate(source.getTenantId(), source.getId());
            if (task == null || !"DEVICE_DOWNLOAD".equals(task.getKind())
                    || Boolean.TRUE.equals(task.getDeleted())
                    || !Objects.equals(task.getTenantId(), source.getTenantId())
                    || !Objects.equals(task.getMediaServerId(), source.getMediaServerId())
                    || !Objects.equals(task.getGeneration(), source.getGeneration())
                    || !Objects.equals(task.getApp(), payload.get("app"))
                    || !Objects.equals(task.getStream(), payload.get("stream"))) throw exception(INVALID_ARGUMENT);
            var node = nodes.getMediaServer(task.getMediaServerId());
            String root = path(node.getRecordPath());
            String filePath = path(payload.get("file_path"));
            String fileName = payload.get("file_name") instanceof String value ? value : "";
            if (filePath.length() > 1024 || !filePath.startsWith(root + "/")
                    || !filePath.substring(root.length()).contains("/" + task.getApp() + "/" + task.getStream() + "/")
                    || !filePath.endsWith(".mp4") || !filePath.endsWith("/" + fileName)
                    || fileName.isBlank() || fileName.contains("/") || fileName.length() > 255)
                throw exception(INVALID_ARGUMENT);
            long size = positiveNumber(payload.get("file_size"), false);
            long duration = positiveNumber(payload.get("time_len"), true);
            long startMillis = positiveNumber(payload.get("start_time"), true);
            LocalDateTime start = LocalDateTime.ofInstant(Instant.ofEpochMilli(startMillis), ZoneId.systemDefault());
            LocalDateTime end = start.plus(duration, ChronoUnit.MILLIS);
            VideoRecordDO record = records.selectOne(new LambdaQueryWrapperX<VideoRecordDO>()
                    .eq(VideoRecordDO::getTenantId, task.getTenantId())
                    .eq(VideoRecordDO::getMediaServerId, task.getMediaServerId())
                    .eq(VideoRecordDO::getFilePath, filePath));
            if (record == null) {
                record = new VideoRecordDO(); record.setTenantId(task.getTenantId());
                record.setChannelId(task.getChannelId()); record.setMediaServerId(task.getMediaServerId());
                record.setApp(task.getApp()); record.setStream(task.getStream()); record.setCallId(task.getCallId());
                record.setStartTime(start); record.setEndTime(end); record.setDurationMs(duration);
                record.setFileName(fileName); record.setFilePath(filePath); record.setFileSize(size); record.setCollected(false);
                var extra = new LinkedHashMap<String,Object>(payload); extra.put("_record_task_id", task.getId());
                record.setExtra(extra); records.insert(record);
            } else if (!Objects.equals(record.getTenantId(), task.getTenantId())
                    || !Objects.equals(record.getChannelId(), task.getChannelId())
                    || !Objects.equals(record.getApp(), task.getApp()) || !Objects.equals(record.getStream(), task.getStream())
                    || !Objects.equals(record.getFilePath(), filePath) || !Objects.equals(record.getFileSize(), size)
                    || !Objects.equals(record.getDurationMs(), duration) || !Objects.equals(record.getStartTime(), start)
                    || record.getExtra() == null || !String.valueOf(task.getId()).equals(
                            String.valueOf(record.getExtra().get("_record_task_id")))) throw exception(INVALID_ARGUMENT);
            String hash = digest(filePath);
            String version = digest(task.getMediaServerId() + "|" + task.getApp() + "|" + task.getStream()
                    + "|" + filePath + "|" + size + "|" + duration + "|" + startMillis);
            var linked = files.selectByIdentity(task.getTenantId(), task.getId(), task.getMediaServerId(),
                    "MEDIA_RECORD", hash, version);
            if (linked == null) {
                linked = new VideoRecordTaskFileDO(); linked.setTenantId(task.getTenantId()); linked.setTaskId(task.getId());
                linked.setMediaServerId(task.getMediaServerId()); linked.setRecordId(record.getId()); linked.setRole("SLICE");
                linked.setDirectoryKind("MEDIA_RECORD"); linked.setFilePath(filePath); linked.setPathHash(hash);
                linked.setMetadataVersion(version); linked.setFileSize(size); linked.setDurationMs(duration);
                linked.setOrdinal(0); linked.setCompletedAt(LocalDateTime.now());
                linked.setHeld(!Set.of("FAILED", "CANCELLED", "PARTIAL", "SUCCEEDED").contains(task.getState())
                        || Boolean.TRUE.equals(task.getCleanupRequired()));
                // 这是完成回调观察值；没有内容摘要和最终封口，不填可信核验时间。
                files.insert(linked);
            } else if (!Objects.equals(linked.getFilePath(), filePath)
                    || !Objects.equals(linked.getRecordId(), record.getId())) throw exception(INVALID_ARGUMENT);
            return record.getId();
        }));
    }

    private static String path(Object value) {
        if (!(value instanceof String raw)) throw exception(INVALID_ARGUMENT);
        String path = raw.replace('\\', '/').replaceAll("/+$", "");
        if (!path.startsWith("/") || path.length() <= 1 || path.contains("%") || path.contains("?")
                || path.contains("#") || path.contains("//") || path.chars().anyMatch(c -> c < 32)
                || Arrays.stream(path.substring(1).split("/")).anyMatch(part -> part.equals(".") || part.equals("..")))
            throw exception(INVALID_ARGUMENT);
        return path;
    }
    private static long positiveNumber(Object value, boolean seconds) {
        if (!(value instanceof Number)) throw exception(INVALID_ARGUMENT);
        try {
            BigDecimal number = new BigDecimal(value.toString());
            long result = seconds ? number.movePointRight(3).setScale(0, RoundingMode.DOWN).longValueExact()
                    : number.longValueExact();
            if (result <= 0) throw exception(INVALID_ARGUMENT);
            return result;
        } catch (NumberFormatException | ArithmeticException ex) { throw exception(INVALID_ARGUMENT); }
    }
    private static String digest(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException ex) { throw new IllegalStateException(ErrorCodeConstants.VIDEO_RECORD_TASK_SERVICE_DIGEST_MESSAGE, ex); }
    }
}

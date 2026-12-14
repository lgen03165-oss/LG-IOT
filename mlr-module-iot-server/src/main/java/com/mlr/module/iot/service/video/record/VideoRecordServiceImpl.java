package com.mlr.module.iot.service.video.record;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.framework.tenant.IotTenantUtils;
import com.mlr.module.iot.controller.admin.video.record.vo.VideoRecordPageReqVO;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.dal.dataobject.video.record.VideoRecordDO;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.dal.mysql.video.device.VideoDeviceMapper;
import com.mlr.module.iot.dal.mysql.video.record.VideoRecordMapper;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeActor;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import com.mlr.module.iot.service.video.runtime.VideoZlmClient;

import jakarta.annotation.Resource;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 云录像服务：回调入库、查询、播放、收藏、删除与保留期清理。 */
@Service
@Slf4j
public class VideoRecordServiceImpl implements VideoRecordService {

    /** 媒体节点录像目录按天分目录，删除单个文件时需要这个日期段。 */
    private static final DateTimeFormatter PERIOD = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    /** 录像助手任务接口的时间格式。 */

    /** 云录像回放时在媒体节点上使用的应用名，与国标收流的 rtp 分开。 */
    /** 磁盘占用超过这个比例就开始淘汰最旧的未收藏录像。 */

    @Resource private VideoRecordMapper recordMapper;
    @Resource private VideoRecordAssistClient assist;
    @Resource private com.mlr.module.iot.service.video.runtime.VideoRuntimeStore store;
    // @Lazy：VideoRuntimeService 以构造器注入本服务，两边互相依赖；此处取延迟代理打破创建期循环
    @Resource @org.springframework.context.annotation.Lazy private com.mlr.module.iot.service.video.runtime.VideoRuntimeService runtime;
    @Resource private VideoChannelMapper channelMapper;
    @Resource private VideoDeviceMapper deviceMapper;
    @Resource private VideoMediaServerService mediaServers;
    @Resource private VideoZlmClient media;
    @Resource private VideoRuntimeProperties properties;
    @Resource private VideoRecordFileAccessService fileAccess;
    @Resource private com.mlr.module.iot.service.video.recordtask.VideoRecordTaskService recordTasks;
    @Resource private org.springframework.transaction.PlatformTransactionManager transactionManager;
    @Resource private com.mlr.module.iot.service.video.recordtask.VideoRecordTaskSliceService taskSlices;

    @Override
    public VideoRecordDO get(Long id) {
        requireTenant();
        VideoRecordDO row = id == null ? null : recordMapper.selectById(id);
        if (row == null
                || Boolean.TRUE.equals(row.getDeleted())
                || !Objects.equals(row.getTenantId(), TenantContextHolder.getRequiredTenantId()))
            throw exception(RECORD_NOT_EXISTS);
        return row;
    }

    /** 日时间轴独立于分页，只查询当前通道并限制单日索引数量。 */
    @Override
    public List<VideoRecordDO> dayTimeline(Long channelId, java.time.LocalDate date) {
        requireTenant();
        var channel = channelMapper.selectById(channelId);
        if (channel == null || !Objects.equals(channel.getTenantId(), TenantContextHolder.getRequiredTenantId()))
            throw exception(CHANNEL_NOT_EXISTS);
        var rows = recordMapper.selectForExactWindow(channelId, date.atStartOfDay(), date.plusDays(1).atStartOfDay(), 5001);
        if (rows.size() > 5000) throw exception(INVALID_ARGUMENT);
        return rows;
    }

    @Override
    public PageResult<VideoRecordDO> page(VideoRecordPageReqVO req) {
        requireTenant();
        return recordMapper.selectPage(req);
    }

    /**
     * 录像完成回调入库。
     *
     * <p>租户由流名对应的通道决定：回调没有登录态，也不接受回调自报租户，这样录像天然归到正确的租户，
     * 不需要事后回填。同一文件重复回调按唯一键忽略。
     */
    @Override
    public Long recordFromHook(String nodeCode, Map<String, Object> payload) {
        VideoMediaServerDO node = mediaServers.getMediaServerByNodeCode(nodeCode);
        if (node == null) throw exception(MEDIA_SERVER_NOT_EXISTS);
        String app = text(payload.get("app"));
        String stream = text(payload.get("stream"));
        if (app == null || stream == null) throw exception(INVALID_ARGUMENT);
        if (taskProtectionEnabled()) {
            var source = recordTasks.sourceForRecordHook(node.getId(), app, stream);
            if (source != null) return taskSlices.capture(source, payload);
        }
        // 下载专用代次的映射缺失或开关撤销时拒绝，不退回拆流名猜租户的旧路径。
        if (stream.contains("_task_")) throw exception(VIDEO_OPERATION_NOT_EXISTS);
        VideoChannelDO channel = locateChannel(stream);
        if (channel == null) {
            log.warn("[recordFromHook][流{}没有对应通道，录像索引未入库]", stream);
            return null;
        }
        return VideoRuntimeActor.run(
                channel.getTenantId(),
                () -> {
                    VideoRecordDO value = new VideoRecordDO();
                    value.setTenantId(channel.getTenantId());
                    value.setChannelId(channel.getId());
                    value.setMediaServerId(node.getId());
                    value.setApp(app);
                    value.setStream(stream);
                    // 开始时间为秒，时长可能带小数；先换算毫秒，避免短切片被截成零时长。
                    long startSeconds = number(payload.get("start_time"));
                    long durationMs = durationMillis(payload.get("time_len"));
                    LocalDateTime start =
                            LocalDateTime.ofInstant(
                                    Instant.ofEpochSecond(startSeconds), ZoneId.systemDefault());
                    value.setStartTime(start);
                    value.setEndTime(start.plus(durationMs, java.time.temporal.ChronoUnit.MILLIS));
                    value.setDurationMs(durationMs);
                    value.setFileName(text(payload.get("file_name")));
                    value.setFilePath(text(payload.get("file_path")));
                    value.setFileSize(number(payload.get("file_size")));
                    value.setCollected(false);
                    Map<String, Object> extra = new LinkedHashMap<>(payload);
                    value.setExtra(extra);
                    try {
                        recordMapper.insert(value);
                    } catch (org.springframework.dao.DuplicateKeyException ex) {
                        // 同一文件重复回调按已入库处理，不产生重复索引。
                        return null;
                    }
                    return value.getId();
                });
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void collect(Long id, boolean collected) {
        VideoRecordDO row = get(id);
        row.setCollected(collected);
        recordMapper.updateById(row);
    }

    /** 删除录像：文件删除失败时保留索引并抛出，避免索引与磁盘不一致。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        VideoRecordDO row = get(id);
        VideoMediaServerDO node = mediaServers.getMediaServer(row.getMediaServerId());
        if (taskProtectionEnabled()) {
            if (!deleteWithInputProtection(row, node, null, false))
                throw exception(VIDEO_RECORD_TASK_INPUT_HELD);
            return;
        }
        media.deleteRecord(
                node, row.getApp(), row.getStream(), row.getStartTime().format(PERIOD), row.getFileName());
        recordMapper.deleteById(id);
    }

    /** 签发受控 HTTPS 单文件地址；缺文件鉴权或安全入口时明确拒绝。 */
    @Override
    public String playUrl(Long id) {
        return fileAccess.issue(id);
    }

    @Override
    public String playUrl(Long id, boolean allowGateway) {
        if (allowGateway) {
            Long nodeId = get(id).getMediaServerId();
            // 入口由节点配置决定，不在鉴权失败后重试。内网签名地址仅用于服务端校验。
            if (properties.getRecordFileAppProxyNodes().contains(nodeId)
                    && !properties.getRecordFileIngressVerifiedNodes().contains(nodeId)) {
                fileAccess.appContent(id);
                return "/admin-api/iot/video/record/app-content/" + id + ".mp4";
            }
        }
        return playUrl(id);
    }

    /** 按节点录像根目录裁剪出可通过 HTTP 访问的相对路径。 */
    private String relativePath(VideoMediaServerDO node, VideoRecordDO row) {
        String root = node.getRecordPath();
        String file = row.getFilePath();
        if (root == null || file == null) return null;
        String normalizedRoot = root.replace('\\', '/').replaceAll("/+$", "");
        String normalizedFile = file.replace('\\', '/');
        if (!normalizedFile.startsWith(normalizedRoot)) return null;
        return normalizedFile.substring(normalizedRoot.length());
    }

    /**
     * 保留期清理。
     *
     * <p>按每个媒体节点的保留天数判断，收藏的录像跳过；文件删除成功才删索引，
     * 删除失败只记录告警并保留索引，下轮继续重试。
     */
    @Override
    public int cleanupExpired(int limitPerNode) {
        int removed = 0;
        for (VideoMediaServerDO node : mediaServers.getEnabledMediaServers()) {
            int days = node.getRecordDays() == null ? 0 : node.getRecordDays();
            if (days <= 0) continue;
            LocalDateTime deadline = LocalDate.now().minusDays(days).atStartOfDay();
            List<VideoRecordDO> expired =
                    IotTenantUtils.executeIgnoreAndUnwrap(
                            () ->
                                    recordMapper.selectList(
                                            new LambdaQueryWrapperX<VideoRecordDO>()
                                                    .eq(VideoRecordDO::getMediaServerId, node.getId())
                                                    .eq(VideoRecordDO::getCollected, false)
                                                    .lt(VideoRecordDO::getEndTime, deadline)
                                                    .last(
                                                            "LIMIT "
                                                                    + Math.max(
                                                                            1,
                                                                            Math.min(
                                                                                    limitPerNode,
                                                                                    1000)))));
            for (VideoRecordDO row : expired) {
                try {
                    if (taskProtectionEnabled()) {
                        if (deleteWithInputProtection(row, node, deadline, true)) removed++;
                        continue;
                    }
                    media.deleteRecord(
                            node,
                            row.getApp(),
                            row.getStream(),
                            row.getStartTime().format(PERIOD),
                            row.getFileName());
                    VideoRuntimeActor.run(
                            row.getTenantId(),
                            () -> {
                                recordMapper.deleteById(row.getId());
                                return null;
                            });
                    removed++;
                } catch (RuntimeException ex) {
                    log.warn("[cleanupExpired][录像{}文件删除失败，保留索引待下轮重试]", row.getId());
                }
            }
        }
        return removed;
    }

    /**
     * 按流名定位通道。
     *
     * <p>实时与回放流名都以「设备国标编码_通道编码」开头，据此先找设备再找通道；
     * 找不到就不入库，避免把录像挂到错误的租户上。
     */
    private VideoChannelDO locateChannel(String stream) {
        String[] parts = stream.split("_");
        if (parts.length < 2) return null;
        String gbDeviceId = parts[0];
        String channelCode = parts[1];
        return IotTenantUtils.executeIgnoreAndUnwrap(
                () -> {
                    VideoDeviceDO device =
                            deviceMapper.selectOne(
                                    new LambdaQueryWrapperX<VideoDeviceDO>()
                                            .eq(VideoDeviceDO::getGbDeviceId, gbDeviceId));
                    if (device == null) return null;
                    return channelMapper.selectOne(
                            new LambdaQueryWrapperX<VideoChannelDO>()
                                    .eq(VideoChannelDO::getDeviceId, device.getId())
                                    .eq(VideoChannelDO::getSourceChannelId, channelCode));
                });
    }

    private void requireTenant() {
        if (TenantContextHolder.getTenantId() == null) throw exception(INVALID_ARGUMENT);
    }

    private String text(Object value) {
        return value instanceof String s && !s.isBlank() ? s : null;
    }

    private long number(Object value) {
        return value instanceof Number n ? n.longValue() : 0L;
    }

    /** 完成文件时长必须是有限正数，统一截取到毫秒精度并拒绝溢出。 */
    private long durationMillis(Object seconds) {
        if (!(seconds instanceof Number)) throw exception(INVALID_ARGUMENT);
        try {
            long millis = new java.math.BigDecimal(seconds.toString())
                    .movePointRight(3).setScale(0, java.math.RoundingMode.DOWN).longValueExact();
            if (millis <= 0) throw exception(INVALID_ARGUMENT);
            return millis;
        } catch (NumberFormatException | ArithmeticException ex) {
            throw exception(INVALID_ARGUMENT);
        }
    }

    /**
     * 手动开始云端录像。
     *
     * <p>只对正在播的通道开录：录的是媒体节点上的那一路流，流不在就没有内容可录。
     * 录像文件在停止或切片时由媒体节点回调入索引，这里不预先造索引记录。
     */
    @Override
    public void startManualRecord(Long channelId) {
        var playing = playingOperation(channelId);
        runtime.manualRecording(playing.getId(), true);
    }

    @Override
    public boolean manualRecordingStatus(Long channelId) { return runtime.manualRecordingStatus(channelId); }

    /** 只释放手动录像持有权；媒体停止失败保留持有权并返回错误。 */
    @Override
    public void stopManualRecord(Long channelId) {
        var playing = playingOperation(channelId);
        runtime.manualRecording(playing.getId(), false);
    }

    /** 某月有录像的日期，用于日历打点。 */
    @Override
    public List<String> recordDates(Long channelId, int year, int month) {
        if (year < 2000 || year > 2100 || month < 1 || month > 12) throw exception(INVALID_ARGUMENT);
        LocalDateTime from = LocalDate.of(year, month, 1).atStartOfDay();
        LocalDateTime to = from.plusMonths(1);
        return recordMapper.selectByMonth(channelId, from, to).stream()
                .map(row -> row.getStartTime().toLocalDate().toString())
                .distinct()
                .toList();
    }

    /** 兼容旧云录像地址接口，但只返回逐请求授权的 HTTPS 单文件，不创建裸媒体流。 */
    @Override
    public Map<String, String> loadRecord(Long id) {
        return Map.of("mp4", fileAccess.issue(id));
    }

    /** 旧云文件拖动接口保留提示；设备历史回放控制由其原运行接口处理。 */
    @Override
    public void seekRecord(Long id, long stamp) {
        get(id);
        throw exception(VIDEO_RECORD_PLAYER_UPGRADE_REQUIRED);
    }

    /** 云文件倍速由新版浏览器播放器本地处理。 */
    @Override
    public void speedRecord(Long id, double speed) {
        get(id);
        throw exception(VIDEO_RECORD_PLAYER_UPGRADE_REQUIRED);
    }

    /** 持久任务归属与最终文件授权完成前，禁止创建无法受控交付的云打包任务。 */
    @Override
    public String createDownloadTask(Long channelId, LocalDateTime from, LocalDateTime to) {
        requireTenant();
        throw exception(VIDEO_RECORD_PACKAGE_UNAVAILABLE);
    }

    /** 助手返回的是节点全域任务，不能当作当前用户的可信任务列表透传。 */
    @Override
    public java.util.List<Map<String, Object>> downloadTasks(Long mediaServerId, String taskId, Boolean ended) {
        requireTenant();
        throw exception(VIDEO_RECORD_PACKAGE_UNAVAILABLE);
    }

    /**
     * 按容量预算淘汰最旧的未收藏录像。
     *
     * <p>不去读节点磁盘：平台在节点外面，拿到的 df 读数既可能含别的业务占用、也可能因为挂载点不同失真。
     * 改用平台自己记的已录制字节做约束，口径完全可控；删文件仍然走媒体节点的录像删除接口。
     *
     * <p>预算配成 0 表示关闭，此时只按保留天数清理。
     */
    @Override
    public int cleanupByBudget() {
        long budget = properties.getRecordBudgetGb() * 1024L * 1024L * 1024L;
        if (budget <= 0) return 0;
        int removed = 0;
        for (VideoMediaServerDO node : mediaServers.getEnabledMediaServers()) {
            long used = IotTenantUtils.executeIgnoreAndUnwrap(
                    () -> recordMapper.sumFileSizeByNode(node.getId()));
            if (used < budget) continue;
            List<VideoRecordDO> oldest =
                    IotTenantUtils.executeIgnoreAndUnwrap(
                            () -> recordMapper.selectOldestByNode(
                                    node.getId(), properties.getRecordCleanupBatch()));
            for (VideoRecordDO row : oldest) {
                try {
                    if (taskProtectionEnabled()) {
                        if (deleteWithInputProtection(row, node, null, true)) removed++;
                        continue;
                    }
                    media.deleteRecord(node, row.getApp(), row.getStream(),
                            row.getStartTime().format(PERIOD), row.getFileName());
                    VideoRuntimeActor.run(row.getTenantId(), () -> recordMapper.deleteById(row.getId()));
                    removed++;
                } catch (RuntimeException ex) {
                    log.warn("[cleanupByBudget][录像{}文件删除失败，保留索引待下轮重试]", row.getId());
                }
            }
        }
        return removed;
    }

    private boolean taskProtectionEnabled() {
        return properties != null && properties.isRecordTasksEnabled();
    }

    /** 输入冻结与删除共用录像行锁，持有权检查不能与文件删除分成两个无锁阶段。 */
    private boolean deleteWithInputProtection(VideoRecordDO candidate, VideoMediaServerDO node,
            LocalDateTime deadline, boolean automatic) {
        java.util.function.Supplier<Boolean> deletion = () ->
                new org.springframework.transaction.support.TransactionTemplate(transactionManager).execute(status -> {
                    VideoRecordDO current = recordMapper.selectForUpdate(candidate.getId());
                    if (current == null || Boolean.TRUE.equals(current.getDeleted())
                            || !Objects.equals(candidate.getTenantId(), current.getTenantId())
                            || !Objects.equals(node.getId(), current.getMediaServerId())) {
                        if (!automatic) throw exception(RECORD_NOT_EXISTS);
                        return false;
                    }
                    // 定时清理候选可能已经收藏或改期，必须在行锁内重查。
                    if (automatic && (Boolean.TRUE.equals(current.getCollected())
                            || deadline != null && (current.getEndTime() == null
                                    || !current.getEndTime().isBefore(deadline)))) return false;
                    if (recordTasks.hasHeldInput(current.getTenantId(), current.getId())) return false;
                    media.deleteRecord(node, current.getApp(), current.getStream(),
                            current.getStartTime().format(PERIOD), current.getFileName());
                    recordMapper.deleteById(current.getId());
                    return true;
                });
        return Boolean.TRUE.equals(automatic ? VideoRuntimeActor.run(candidate.getTenantId(), deletion)
                : IotTenantUtils.executeAndUnwrap(candidate.getTenantId(), deletion::get));
    }

    /** 时间段内的录像文件；跨节点时按第一条所在节点处理，助手只管自己那台机器上的文件。 */
    private Map.Entry<VideoMediaServerDO, List<String>> rangedFiles(
            Long channelId, LocalDateTime from, LocalDateTime to) {
        if (from == null || to == null || !to.isAfter(from)) throw exception(INVALID_ARGUMENT);
        List<VideoRecordDO> rows = recordMapper.selectByRange(channelId, from, to);
        if (rows.isEmpty()) throw exception(RECORD_NOT_EXISTS);
        Long nodeId = rows.get(0).getMediaServerId();
        List<String> files = rows.stream()
                .filter(row -> java.util.Objects.equals(row.getMediaServerId(), nodeId))
                .map(VideoRecordDO::getFilePath)
                .filter(path -> path != null && !path.isBlank())
                .toList();
        if (files.isEmpty()) throw exception(RECORD_NOT_EXISTS);
        return Map.entry(mediaServers.getMediaServer(nodeId), files);
    }

    /** 该通道当前就绪的媒体会话；没有就说明没在播，录不了。 */
    private com.mlr.module.iot.service.video.runtime.VideoOperation playingOperation(Long channelId) {
        var candidates = store.operations().stream()
                .filter(item -> item.getState()
                        == com.mlr.module.iot.service.video.runtime.VideoOperation.State.READY)
                .filter(com.mlr.module.iot.service.video.runtime.VideoOperation::media)
                .filter(item -> item.getKind() == com.mlr.module.iot.service.video.runtime.VideoOperation.Kind.PREVIEW
                        || item.getKind() == com.mlr.module.iot.service.video.runtime.VideoOperation.Kind.THIRD_PARTY)
                .filter(item -> java.util.Objects.equals(item.getChannelId(), channelId))
                .filter(item -> java.util.Objects.equals(item.getTenantId(),
                        com.mlr.framework.tenant.core.context.TenantContextHolder.getRequiredTenantId()))
                .toList();
        var playing = candidates.stream()
                .filter(item -> item.isManualRecording() || java.util.Objects.equals(
                        item.getStreamIdentification(), item.getDefaultStreamIdentification()))
                .sorted(java.util.Comparator.comparing(
                        com.mlr.module.iot.service.video.runtime.VideoOperation::isManualRecording).reversed())
                .findFirst().orElse(null);
        if (playing == null && !candidates.isEmpty()) throw exception(VIDEO_RECORD_PROFILE_UNSUPPORTED);
        if (playing == null || playing.getStream() == null || playing.getMediaServerId() == null)
            throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        return playing;
    }

    /**
     * 录像索引自查：只报不删。
     *
     * <p>**做不到双向对账**。录像助手对外只有"提交下载任务"和"查任务"两个接口，不提供文件清单，
     * 平台又读不到节点磁盘——所以"磁盘上有、索引里没有"这一类查不出来，只能靠节点侧自己的运维手段。
     * 这里查的是索引这一侧能查出来的三类问题。
     */
    @Override
    public java.util.Map<String, java.util.List<String>> reconcileFiles(Long mediaServerId) {
        mediaServers.getMediaServer(mediaServerId);
        java.util.List<VideoRecordDO> indexed =
                IotTenantUtils.executeIgnoreAndUnwrap(
                        () -> recordMapper.selectList(
                                new LambdaQueryWrapperX<VideoRecordDO>()
                                        .eq(VideoRecordDO::getMediaServerId, mediaServerId)));
        java.util.List<String> missingPath = new java.util.ArrayList<>();
        java.util.List<String> duplicated = new java.util.ArrayList<>();
        java.util.Map<String, Long> seen = new java.util.HashMap<>();
        for (VideoRecordDO row : indexed) {
            if (row.getFilePath() == null || row.getFilePath().isBlank()) {
                missingPath.add(String.valueOf(row.getId()));
                continue;
            }
            Long previous = seen.putIfAbsent(row.getFilePath(), row.getId());
            if (previous != null)
                duplicated.add(previous + "," + row.getId() + " " + row.getFilePath());
        }
        return Map.of("missingPath", missingPath, "duplicated", duplicated);
    }
}

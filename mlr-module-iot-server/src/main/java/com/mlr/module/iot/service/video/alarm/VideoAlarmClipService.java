package com.mlr.module.iot.service.video.alarm;

import com.mlr.module.iot.service.video.record.VideoRecordFileAccessService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception0;

/** 只剪取本条告警与已授权云录像的交集。短片仅供本次回放和下载，不另存业务附件。 */
@Service
public class VideoAlarmClipService {
    @Resource private VideoAlarmService alarms;
    @Resource private VideoRecordFileAccessService files;
    private static final int LIMIT = 64 * 1024 * 1024;
    private final Semaphore capacity = new Semaphore(1);

    /** 客户端不能指定媒体地址和时间。跨文件的窗口按原录像分别提供，避免拼接缺帧或空白。 */
    public byte[] clip(Long id, Long recordId) {
        var window = alarms.playback(id);
        var record = window.getRecords().stream().filter(r -> r.getId().equals(recordId)).findFirst()
                .orElseThrow(() -> exception0(404, "告警时间内没有这条录像"));
        var from = record.getStartTime().isAfter(window.getStartTime()) ? record.getStartTime() : window.getStartTime();
        var to = record.getEndTime().isBefore(window.getEndTime()) ? record.getEndTime() : window.getEndTime();
        if (!from.isBefore(to)) throw exception0(404, "没有可播放的时段");
        if (!capacity.tryAcquire()) throw exception0(429, "正在生成其他告警短片，请稍后再试");
        try {
            // 沿用录像封面使用的短期内部票据，文件 Hook 再次核对租户、用户和文件版本。
            return extract(files.appContent(recordId).toASCIIString(), seconds(record.getStartTime(), from), seconds(from, to));
        } finally {
            capacity.release();
        }
    }

    static String seconds(LocalDateTime start, LocalDateTime end) {
        return BigDecimal.valueOf(Duration.between(start, end).toMillis(), 3).toPlainString();
    }

    /** 限制输入协议、解复用器、并发、耗时和输出大小。精确解码到起点，不带出前一个关键帧的画面。 */
    private byte[] extract(String source, String offset, String length) {
        Path file = null;
        Process process = null;
        try {
            file = Files.createTempFile("mlr-alarm-", ".mp4");
            process = new ProcessBuilder("ffmpeg", "-nostdin", "-v", "error", "-xerror",
                    "-protocol_whitelist", "http,tcp", "-rw_timeout", "5000000", "-f", "mov",
                    "-threads", "2", "-ss", offset, "-i", source, "-t", length,
                    "-map", "0:v:0", "-map", "0:a:0?", "-map_metadata", "-1",
                    "-vf", "scale=w='min(1280,iw)':h='min(720,ih)':force_original_aspect_ratio=decrease:force_divisible_by=2",
                    "-c:v", "libx264", "-threads", "2", "-preset", "veryfast", "-pix_fmt", "yuv420p",
                    "-crf", "24", "-c:a", "aac", "-movflags", "+faststart",
                    "-fs", Integer.toString(LIMIT), "-abort_on", "empty_output_stream", "-y", file.toString())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            if (!process.waitFor(45, TimeUnit.SECONDS) || process.exitValue() != 0 || Files.size(file) < 64)
                throw exception0(502, "云录像剪辑失败，请检查原录像或切换设备录像");
            if (Files.size(file) >= LIMIT) throw exception0(413, "短片超过 64 MB，请缩短回放时间");
            return Files.readAllBytes(file);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw exception0(503, "告警短片生成已中断");
        } catch (IOException ex) {
            throw exception0(503, "告警剪辑服务不可用");
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
            if (file != null) {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException ignored) {
                    // 临时目录由运行环境定期回收，不覆盖本次剪辑结果。
                }
            }
        }
    }
}

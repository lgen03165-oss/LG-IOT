package com.mlr.module.iot.controller.admin.video.record.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import com.mlr.module.iot.service.video.record.VideoRecordExactClipService;
import com.mlr.module.iot.service.video.record.VideoRecordExactClipService.Status;
import com.mlr.module.iot.service.video.record.VideoRecordWindowService;
import com.mlr.module.iot.service.video.record.VideoRecordWindowService.Window;
import java.util.List;

/** 录像回看窗口和准备状态。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class VideoRecordWindowRespVO {

    private String channelId;

    private long startTimeMs;

    private long endTimeMs;

    private VideoRecordWindowService.Coverage coverage;

    private List<VideoRecordWindowService.Clip> clips;

    private boolean preparationAvailable;

    private VideoRecordExactClipService.PreparationState preparationState;

    private VideoRecordExactClipService.DerivedClip derivedClip;

    /** 将录像窗口和当前精剪准备状态合并为客户端响应。 */
    public static VideoRecordWindowRespVO of(Window window, Status status) {
        return new VideoRecordWindowRespVO(window.channelId(), window.startTimeMs(), window.endTimeMs(),
                window.coverage(), window.clips(), status.preparationAvailable(), status.state(), status.derivedClip());
    }
}

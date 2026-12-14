package com.mlr.module.iot.controller.admin.video.record;

import com.mlr.module.iot.controller.admin.video.record.vo.VideoRecordWindowRespVO;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.service.video.record.VideoRecordExactClipService;
import com.mlr.module.iot.service.video.record.VideoRecordWindowService;
import com.mlr.module.iot.service.video.record.VideoRecordWindowService.Window;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import static com.mlr.framework.common.exception.enums.GlobalErrorCodeConstants.FORBIDDEN;
import static com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_EXACT_CLIP_UNAVAILABLE_MESSAGE;
import static com.mlr.module.iot.constants.ErrorCodeConstants.VIDEO_RECORD_WINDOW_INVALID_MESSAGE;
import static com.mlr.module.iot.service.video.record.VideoRecordWindowService.Coverage.CLIP_REQUIRED;
import static com.mlr.module.iot.service.video.record.VideoRecordWindowService.Coverage.PARTIAL;

@RestController
@RequiredArgsConstructor
@RequestMapping("/iot/video/record")
public class VideoRecordWindowController {
    private static final String NO_STORE = "private, no-store";
    private final VideoRecordWindowService windows;
    private final VideoRecordExactClipService clips;

    @GetMapping("/exact-window")
    @PreAuthorize("@ss.hasPermission('iot:video-record:query')")
    public ResponseEntity<CommonResult<?>> exactWindow(
            @RequestParam("channelId") long channelId,
            @RequestParam("startTimeMs") long startTimeMs,
            @RequestParam("endTimeMs") long endTimeMs,
            @RequestParam(name = "includePrepared", defaultValue = "false") boolean includePrepared) {
        try {
            var window = windows.find(channelId, startTimeMs, endTimeMs);
            Object data = includePrepared
                    ? VideoRecordWindowRespVO.of(window, clips.status(channelId, startTimeMs, endTimeMs, canPrepare(window)))
                    : window;
            return ResponseEntity.ok().header("Cache-Control", NO_STORE).body(CommonResult.success(data));
        } catch (ResponseStatusException ex) {
            return failure(ex.getStatusCode().value(), ex.getReason());
        }
    }

    @PostMapping("/exact-window/prepare")
    @PreAuthorize("@ss.hasPermission('iot:video-record:query')")
    public ResponseEntity<CommonResult<?>> prepare(
            @RequestParam("channelId") long channelId,
            @RequestParam("startTimeMs") long startTimeMs,
            @RequestParam("endTimeMs") long endTimeMs) {
        try {
            var window = windows.find(channelId, startTimeMs, endTimeMs);
            if (!canPrepare(window)) return failure(HttpStatus.CONFLICT.value(), VIDEO_EXACT_CLIP_UNAVAILABLE_MESSAGE);
            var status = clips.prepare(channelId, startTimeMs, endTimeMs);
            return ResponseEntity.ok().header("Cache-Control", NO_STORE)
                    .body(CommonResult.success(VideoRecordWindowRespVO.of(window, status)));
        } catch (ResponseStatusException ex) {
            return failure(ex.getStatusCode().value(), ex.getReason());
        }
    }

    @RequestMapping(value = "/exact-content/{clipId}.mp4", method = {RequestMethod.GET, RequestMethod.HEAD})
    @PreAuthorize("@ss.hasPermission('iot:video-record:query')")
    public void content(@PathVariable("clipId") String clipId, HttpServletRequest request,
                        HttpServletResponse response) throws IOException {
        response.setHeader("Cache-Control", NO_STORE);
        response.setHeader("X-Content-Type-Options", "nosniff");
        byte[] data;
        try {
            data = clips.content(clipId, request.getHeader("X-Video-Record-Version"));
        } catch (ResponseStatusException ex) {
            response.setStatus(ex.getStatusCode().value());
            return;
        }
        response.setHeader("Accept-Ranges", "bytes");
        boolean head = "HEAD".equals(request.getMethod());
        int from = 0;
        int to = data.length - 1;
        String range = request.getHeader("Range");
        if (!head && range != null) {
            try {
                if (!range.matches("bytes=(?:[0-9]{1,19}-[0-9]{0,19}|-[0-9]{1,19})")) {
                    throw new IllegalArgumentException();
                }
                HttpRange requested = HttpRange.parseRanges(range).getFirst();
                long rangeStart = requested.getRangeStart(data.length);
                long rangeEnd = requested.getRangeEnd(data.length);
                if (rangeStart < 0 || rangeStart > rangeEnd || rangeEnd >= data.length) {
                    throw new IllegalArgumentException();
                }
                from = (int) rangeStart;
                to = (int) rangeEnd;
                response.setStatus(HttpStatus.PARTIAL_CONTENT.value());
                response.setHeader("Content-Range", "bytes " + from + "-" + to + "/" + data.length);
            } catch (IllegalArgumentException invalid) {
                response.setStatus(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE.value());
                response.setHeader("Content-Range", "bytes */" + data.length);
                return;
            }
        }
        int length = to - from + 1;
        response.setContentType("video/mp4");
        response.setContentLength(length);
        if (!head) response.getOutputStream().write(data, from, length);
    }

    @ExceptionHandler({MissingServletRequestParameterException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<CommonResult<?>> invalidParameter() {
        return failure(HttpStatus.BAD_REQUEST.value(), VIDEO_RECORD_WINDOW_INVALID_MESSAGE);
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<CommonResult<?>> forbidden() {
        return failure(HttpStatus.FORBIDDEN.value(), FORBIDDEN.getMsg());
    }

    private static boolean canPrepare(Window window) {
        return window.coverage() == CLIP_REQUIRED || window.coverage() == PARTIAL;
    }

    private ResponseEntity<CommonResult<?>> failure(int status, String message) {
        return ResponseEntity.status(status).header("Cache-Control", NO_STORE)
                .body(CommonResult.error(status, message));
    }

}

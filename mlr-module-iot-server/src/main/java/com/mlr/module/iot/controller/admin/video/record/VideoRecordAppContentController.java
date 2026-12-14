package com.mlr.module.iot.controller.admin.video.record;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.framework.common.pojo.CommonResult.success;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.service.video.record.VideoRecordFileAccessService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.constraints.Positive;
import java.net.HttpURLConnection;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/** APP云录像走现有登录网关；私网地址、节点令牌不交给客户端。 */
@RestController
@Validated
@RequiredArgsConstructor
@RequestMapping("/iot/video/record")
@PreAuthorize("@ss.hasPermission('iot:video-record:query')")
public class VideoRecordAppContentController {
    private final VideoRecordFileAccessService files;
    @GetMapping(value = "/app-cover/{id}.jpg", produces = "image/jpeg")
    public org.springframework.http.ResponseEntity<byte[]> cover(@PathVariable @Positive Long id) {
        return org.springframework.http.ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                .contentType(org.springframework.http.MediaType.IMAGE_JPEG).body(files.cover(id));
    }

    @GetMapping("/app-play-url")
    public CommonResult<String> url(@RequestParam @Positive Long id) {
        files.appContent(id);
        return success("/admin-api/iot/video/record/app-content/" + id + ".mp4");
    }

    @RequestMapping(value = "/app-content/{id}.mp4", method = {RequestMethod.GET, RequestMethod.HEAD})
    public void content(@PathVariable @Positive Long id, HttpServletRequest request, HttpServletResponse response) {
        // 鉴权、租户、当前索引和可信节点逐次重查；不接受客户端远端地址或内部文件路径。
        String expectedVersion = request.getHeader("X-Video-Record-Version");
        java.net.URI uri;
        try {
            uri = expectedVersion == null ? files.appContent(id) : files.appContent(id, expectedVersion);
        } catch (org.springframework.web.server.ResponseStatusException ex) {
            response.setStatus(ex.getStatusCode().value());
            response.setHeader("Cache-Control", "private, no-store");
            return;
        }
        String range = request.getHeader("Range");
        if (range != null && !range.matches("bytes=(?:[0-9]{1,19}-[0-9]{0,19}|-[0-9]{1,19})")) throw exception(INVALID_ARGUMENT);
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) uri.toURL().openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(15000);
            connection.setRequestMethod(request.getMethod());
            if (range != null) connection.setRequestProperty("Range", range);
            int status = connection.getResponseCode();
            if (status != 200 && status != 206 && status != 416) throw exception(VIDEO_RECORD_FILE_ACCESS_UNAVAILABLE);
            response.setStatus(status);
            response.setContentType("video/mp4");
            response.setHeader("Cache-Control", "private, no-store");
            response.setHeader("X-Content-Type-Options", "nosniff");
            for (String header : java.util.List.of("Content-Length", "Content-Range", "Accept-Ranges")) {
                String value = connection.getHeaderField(header);
                if (value != null) response.setHeader(header, value);
            }
            if (!"HEAD".equals(request.getMethod()) && status != 416) {
                try (var input = connection.getInputStream()) { input.transferTo(response.getOutputStream()); }
            }
        } catch (java.io.IOException ex) {
            if (!response.isCommitted()) throw exception(VIDEO_RECORD_FILE_ACCESS_UNAVAILABLE);
        } finally { if (connection != null) connection.disconnect(); }
    }
}

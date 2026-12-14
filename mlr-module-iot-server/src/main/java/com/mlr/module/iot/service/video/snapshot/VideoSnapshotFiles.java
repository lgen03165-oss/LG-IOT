package com.mlr.module.iot.service.video.snapshot;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.VIDEO_SNAPSHOT_STORAGE_UNAVAILABLE;

import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.infra.api.file.FileApi;
import cn.nqkj.mlr.runtime.web.BoundedBusinessHttp;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import java.net.URI;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 复用infra内部文件协议，保存其返回的完整永久图片地址；保留历史文件编号读取。 */
@Component
public class VideoSnapshotFiles implements AutoCloseable {
    static final String PREFIX = "mlr-infra:";
    static final int MAX_BYTES = 10 * 1024 * 1024;
    private final String base;
    private final String credential;
    private final BoundedBusinessHttp http = new BoundedBusinessHttp("video-snapshot", 4, Duration.ofSeconds(15));
    @Resource private FileApi fileApi;

    public VideoSnapshotFiles(@Value("${spring.cloud.openfeign.client.config.infra-server.url}") String base,
                              @Value("${mlr.iot.video.snapshot-infra-token:}") String credential) {
        URI uri = URI.create(base);
        if (!java.util.Set.of("http", "https").contains(uri.getScheme()) || uri.getHost() == null
                || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null)
            throw new IllegalArgumentException("视频截图文件服务地址无效");
        this.base = base.replaceAll("/+$", "") + "/internal/v1/infra/files";
        this.credential = credential;
    }

    private HttpRequest.Builder request(long tenant, String suffix) {
        if (tenant <= 0 || credential.isBlank()) throw exception(VIDEO_SNAPSHOT_STORAGE_UNAVAILABLE);
        return HttpRequest.newBuilder(URI.create(base + suffix)).timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + credential).header("X-Tenant-Id", Long.toString(tenant));
    }

    /** 在抓图任务的租户上下文中写入原件，供列表或历史告警直接读取。 */
    public String createFile(byte[] bytes, String name) {
        try {
            if (!jpeg(bytes) || !name.matches("video-(snapshot|alarm)-[A-Za-z0-9-]+\\.jpg")) {
                throw exception(VIDEO_SNAPSHOT_STORAGE_UNAVAILABLE);
            }
            long tenant = TenantContextHolder.getRequiredTenantId();
            // 后台任务与手动截图走同一个文件 RPC，历史专用凭据只用于读取旧编号。
            String address = fileApi.createFile(bytes, name, "iot-video/" + tenant, "image/jpeg");
            URI image = URI.create(address);
            if (!java.util.Set.of("http", "https").contains(image.getScheme()) || image.getHost() == null
                    || image.getUserInfo() != null || image.getQuery() != null || image.getFragment() != null) {
                throw exception(VIDEO_SNAPSHOT_STORAGE_UNAVAILABLE);
            }
            return address;
        } catch (RuntimeException ex) {
            // 不把文件凭据、原件或含内部地址的客户端异常返回页面。
            throw exception(VIDEO_SNAPSHOT_STORAGE_UNAVAILABLE);
        }
    }

    /** 在旧编号的访问权限校验通过后，从历史文件接口读回对应 JPEG。 */
    public byte[] content(long tenant, UUID id) {
        try {
            var response = http.send(request(tenant, "/" + id + "/content").GET().build(), MAX_BYTES);
            if (response.statusCode() != 200 || !jpeg(response.body())) throw exception(VIDEO_SNAPSHOT_STORAGE_UNAVAILABLE);
            return response.body();
        } catch (RuntimeException ex) { throw exception(VIDEO_SNAPSHOT_STORAGE_UNAVAILABLE); }
    }

    static boolean jpeg(byte[] bytes) {
        return bytes != null && bytes.length >= 4 && bytes.length <= MAX_BYTES
                && (bytes[0] & 255) == 255 && (bytes[1] & 255) == 216
                && (bytes[bytes.length - 2] & 255) == 255 && (bytes[bytes.length - 1] & 255) == 217;
    }

    @PreDestroy public void close() { http.close(); }
}

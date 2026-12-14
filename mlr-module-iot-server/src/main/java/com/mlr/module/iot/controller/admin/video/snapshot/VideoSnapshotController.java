package com.mlr.module.iot.controller.admin.video.snapshot;

import com.mlr.framework.tenant.core.aop.TenantIgnore;
import com.mlr.module.iot.service.video.snapshot.VideoSnapshotAccess;
import jakarta.annotation.Resource;
import jakarta.annotation.security.PermitAll;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** 仅此二进制入口自行核验短凭据；签发仍需视频原接口权限。 */
@RestController
@RequestMapping("/iot/video/snapshot")
public class VideoSnapshotController {
    @Resource private VideoSnapshotAccess access;

    @GetMapping("/image")
    @PermitAll
    @TenantIgnore
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(enable = false)
    public ResponseEntity<byte[]> image(@RequestParam(required = false) String token) {
        try {
            return ResponseEntity.ok().header("Content-Type", "image/jpeg")
                    .header("Cache-Control", "no-store").header("X-Content-Type-Options", "nosniff")
                    .body(access.read(token));
        } catch (SecurityException ex) { return ResponseEntity.status(403).build(); }
        catch (RuntimeException ex) { return ResponseEntity.status(503).build(); }
    }
}

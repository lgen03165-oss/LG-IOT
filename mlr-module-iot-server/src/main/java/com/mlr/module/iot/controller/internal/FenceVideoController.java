package com.mlr.module.iot.controller.internal;

import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.framework.tenant.core.aop.TenantIgnore;
import com.mlr.framework.tenant.core.util.TenantUtils;
import com.mlr.module.iot.controller.admin.video.channel.vo.VideoChannelPageReqVO;
import com.mlr.module.iot.service.video.channel.VideoChannelService;
import com.mlr.module.iot.service.video.runtime.FenceVideoSourceService;
import cn.nqkj.mlr.runtime.security.InternalScope;
import jakarta.annotation.security.PermitAll;
import jakarta.servlet.http.*;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.*;

/** 平台核围栏企业范围，本入口沿原视频权限和租户隔离提供候选、参考帧与独立分析视频源。 */
@RestController @TenantIgnore
@ConditionalOnProperty(name="mlr.fence.video-enabled",havingValue="true")
public class FenceVideoController {
    private final VideoChannelService channels;private final FenceVideoSourceService sources;private final String base;
    public FenceVideoController(VideoChannelService channels,FenceVideoSourceService sources,@Value("${mlr.fence.video-base-url:}") String base){this.channels=channels;this.sources=sources;this.base=base.replaceAll("/$","");}
    private InternalScope scope(HttpServletRequest request) {
        try {var scope=InternalScope.require(request,"electronic-fence-video");if(!scope.caller().equals("workmanagement"))throw new AccessDeniedException("无监控访问权限");return scope;}
        catch(cn.nqkj.mlr.runtime.security.Forbidden e){throw new AccessDeniedException("无监控访问权限");}
    }
    @GetMapping("/internal/fence/video/cameras") @PermitAll
    public CommonResult<?> cameras(HttpServletRequest request,@RequestParam long userId,@RequestParam(defaultValue="1") int page) {
        var scope=scope(request);if(page<1)throw new IllegalArgumentException();
        return TenantUtils.execute(scope.tenantId(),()->{
            sources.requireUser(userId,false);var req=new VideoChannelPageReqVO();req.setPageNo(page);req.setPageSize(100);
            var rows=channels.getChannelPage(req);
            return CommonResult.success(new com.mlr.framework.common.pojo.PageResult<>(rows.getList().stream().map(c->Map.of("cameraId",Long.toString(c.getId()),"name",sources.name(c),"viewRevision",sources.revision(c))).toList(),rows.getTotal()));
        });
    }
    @GetMapping("/internal/fence/video/source") @PermitAll
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(enable=false)
    public CommonResult<?> source(HttpServletRequest request,@RequestParam long userId,@RequestParam long cameraId) {
        var scope=scope(request);
        return TenantUtils.execute(scope.tenantId(),()->{
            var token=sources.sourceToken(userId,cameraId);var channel=channels.getChannel(cameraId);
            if(base.isBlank())throw new IllegalStateException("围栏视频地址尚未配置");
            return CommonResult.success(Map.of("cameraId",Long.toString(cameraId),"name",sources.name(channel),"viewRevision",sources.revision(channel),"sourceUrl",base+"/internal/fence-stream/"+token));
        });
    }
    @GetMapping("/internal/fence/video/camera") @PermitAll
    public CommonResult<?> camera(HttpServletRequest request,@RequestParam long userId,@RequestParam long cameraId) {
        var scope=scope(request);return TenantUtils.execute(scope.tenantId(),()->{
            sources.requireUser(userId,false);var channel=channels.getChannel(cameraId);
            return CommonResult.success(Map.of("cameraId",Long.toString(cameraId),"name",sources.name(channel),"viewRevision",sources.revision(channel)));
        });
    }
    @GetMapping("/internal/fence/video/snapshot") @PermitAll
    public ResponseEntity<byte[]> snapshot(HttpServletRequest request,@RequestParam long userId,@RequestParam long cameraId) {
        var scope=scope(request);var bytes=TenantUtils.execute(scope.tenantId(),()->sources.snapshot(cameraId,userId));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_JPEG).body(bytes);
    }
    @GetMapping("/internal/fence-stream/{token}") @PermitAll
    @com.mlr.framework.apilog.core.annotation.ApiAccessLog(enable=false)
    public void stream(@PathVariable String token,HttpServletResponse response) throws java.io.IOException {
        response.setHeader("Cache-Control","private, no-store");response.setContentType("video/mp4");sources.stream(token,response.getOutputStream());
    }
}

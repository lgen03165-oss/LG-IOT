package com.mlr.module.iot.controller.internal;

import com.mlr.module.iot.controller.internal.vo.SupervisionVideoViewerReqVO;
import com.mlr.framework.common.pojo.*;
import com.mlr.framework.tenant.core.aop.TenantIgnore;
import com.mlr.framework.tenant.core.util.TenantUtils;
import com.mlr.module.iot.service.video.channel.VideoChannelService;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeService;
import cn.nqkj.mlr.runtime.security.InternalScope;
import jakarta.annotation.security.PermitAll;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.*;

/** 监管服务持机器凭据并核项目授权后访问；仅观看，不开放设备控制、广播或录像采集。 */
@RestController @TenantIgnore
@ConditionalOnProperty(name="mlr.supervision.video-read-enabled",havingValue="true")
@RequestMapping("/internal/supervision/video")
public class SupervisionVideoController {
    private final VideoChannelService channels;private final VideoRuntimeService runtime;
    public SupervisionVideoController(VideoChannelService channels,VideoRuntimeService runtime){this.channels=channels;this.runtime=runtime;}
    private InternalScope scope(HttpServletRequest request,HttpServletResponse response) {
        response.setHeader("Cache-Control","private, no-store");
        try {var scope=InternalScope.require(request,"supervision-read");if(!scope.caller().equals("workmanagement"))throw new AccessDeniedException("无资料读取权限");return scope;}
        catch(cn.nqkj.mlr.runtime.security.Forbidden e){throw new AccessDeniedException("无资料读取权限");}
    }
    @GetMapping("/channel") @PermitAll public CommonResult<?> channel(HttpServletRequest request,HttpServletResponse response,@RequestParam Long channelId) {
        var scope=scope(request,response);if(channelId==null||channelId<1)throw new IllegalArgumentException();
        return TenantUtils.execute(scope.tenantId(),()->{
            var c=channels.getChannel(channelId);var row=new LinkedHashMap<String,Object>();
            row.put("id",Long.toString(c.getId()));row.put("name",c.getCustomName()==null||c.getCustomName().isBlank()?c.getName():c.getCustomName());
            row.put("deviceId",c.getDeviceId()==null?null:Long.toString(c.getDeviceId()));row.put("sourceId",c.getSourceId()==null?null:Long.toString(c.getSourceId()));
            row.put("online",c.getOnline());row.put("location",c.getAddress());
            return CommonResult.success(new PageResult<>(List.of(row),1L));
        });
    }
    @PostMapping("/viewer/{action}") @PermitAll public CommonResult<?> viewer(HttpServletRequest request,HttpServletResponse response,@PathVariable String action,@RequestBody SupervisionVideoViewerReqVO body) {
        var scope=scope(request,response);
        if(body==null||body.getChannelId()==null||!body.getChannelId().matches("[1-9][0-9]{0,18}")||body.getUserId()==null||!body.getUserId().matches("[1-9][0-9]{0,18}"))throw new IllegalArgumentException();
        long channel=Long.parseLong(body.getChannelId()),user=Long.parseLong(body.getUserId());
        return TenantUtils.execute(scope.tenantId(),()->{
            channels.getChannel(channel);
            return CommonResult.success(runtime.supervisionViewer(action,channel,user,body.getLeaseId(),body.getClientId(),body.getRequestId(),body.getAuthority()));
        });
    }
}

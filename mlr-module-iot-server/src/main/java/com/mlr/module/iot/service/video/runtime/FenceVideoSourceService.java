package com.mlr.module.iot.service.video.runtime;

import com.mlr.framework.common.biz.system.permission.PermissionCommonApi;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.framework.tenant.core.util.TenantUtils;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoViewerRespVO;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.service.video.channel.VideoChannelService;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

/** 围栏分析独立持有自己的观看租约，重连时重新核权并取得当前媒体凭据。 */
@Service
public class FenceVideoSourceService {
    private final VideoChannelService channels;
    private final VideoRuntimeService runtime;
    private final VideoRuntimeStore store;
    private final VideoMediaServerService nodes;
    private final VideoZlmClient media;
    private final VideoRuntimeProperties properties;
    private final PermissionCommonApi permissions;
    public FenceVideoSourceService(VideoChannelService channels,VideoRuntimeService runtime,VideoRuntimeStore store,
            VideoMediaServerService nodes,VideoZlmClient media,VideoRuntimeProperties properties,PermissionCommonApi permissions) {
        this.channels=channels;this.runtime=runtime;this.store=store;this.nodes=nodes;this.media=media;this.properties=properties;this.permissions=permissions;
    }
    public void requireUser(long user,boolean configure) {
        if(user<=0)throw denied();
        for(var permission:configure?List.of("iot:video-channel:query","iot:video-channel:preview","safety:fence:configure")
                :List.of("iot:video-channel:query","iot:video-channel:preview","safety:fence:query")) {
            if(!Boolean.TRUE.equals(permissions.hasAnyPermissions(user,permission).getCheckedData()))throw denied();
        }
    }
    public String name(VideoChannelDO channel) {
        String name=channel.getCustomName()==null||channel.getCustomName().isBlank()?channel.getName():channel.getCustomName();
        return name==null||name.isBlank()?"未命名通道":name;
    }
    public String revision(VideoChannelDO channel) {
        var raw=channel.getId()+":"+channel.getDeviceId()+":"+channel.getSourceId()+":"+channel.getGbChannelId();
        try {return "channel-"+HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.GeneralSecurityException e){throw new IllegalStateException(e);}
    }
    /** 仅机器入口返回，持久视频地址不交给APP；每次连接和续租仍检查当前权限。 */
    public String sourceToken(long user,long camera) {
        requireUser(user,true);var channel=channels.getChannel(camera);
        String payload=TenantContextHolder.getRequiredTenantId()+":"+user+":"+camera+":"+revision(channel);
        return encode(payload);
    }

    /** 签发仓储围栏的机器视频源，调用方必须先核验当前用户对该通道的配置权限。 */
    public String warehouseSourceToken(VideoChannelDO channel) {
        long tenant = TenantContextHolder.getRequiredTenantId();
        long camera = channel.getId();
        Long dept = channel.getDeptId();
        if (!Objects.equals(channel.getTenantId(), tenant) || camera <= 0 || dept == null || dept <= 0) {
            throw denied();
        }
        // 分析租约是企业配置的一部分，使用独立的负数租约所有人，避免占用创建者的观看额度。
        return encode(tenant + ":" + -camera + ":" + camera + ":" + revision(channel) + ":" + dept);
    }

    private String encode(String payload) {
        String encoded=Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        return encoded+"."+Base64.getUrlEncoder().withoutPadding().encodeToString(sign(encoded));
    }
    private byte[] sign(String payload) {
        try {
            if(properties.getHookSecret()==null||properties.getHookSecret().length()<32)throw denied();
            var mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(properties.getHookSecret().getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
            return mac.doFinal(("electronic-fence-source:"+payload).getBytes(StandardCharsets.UTF_8));
        } catch(java.security.GeneralSecurityException e){throw new IllegalStateException(e);}
    }
    record Source(long tenant, long user, long camera, String revision, Long dept) {}
    Source verify(String token) {
        try {
            var parts=token.split("\\.",-1);
            if(parts.length!=2||token.length()>1024||!MessageDigest.isEqual(sign(parts[0]),Base64.getUrlDecoder().decode(parts[1])))throw denied();
            var fields=new String(Base64.getUrlDecoder().decode(parts[0]),StandardCharsets.UTF_8).split(":",-1);
            if (fields.length != 4 && fields.length != 5) {
                throw denied();
            }
            var source = new Source(Long.parseLong(fields[0]), Long.parseLong(fields[1]),
                    Long.parseLong(fields[2]), fields[3], fields.length == 5 ? Long.parseLong(fields[4]) : null);
            if (source.tenant() <= 0 || source.camera() <= 0
                    || (source.dept() == null && source.user() <= 0)
                    || (source.dept() != null && (source.dept() <= 0 || source.user() != -source.camera()))) {
                throw denied();
            }
            return source;
        }catch(IllegalArgumentException e){throw denied();}
    }
    private VideoViewerRespVO ready(long camera, long user, Long dept) {
        var id="fence-"+UUID.randomUUID();
        // 区分浏览器代用户预览与仓储自有分析租约，媒体回调据此核验正确的权限。
        var viewer = dept == null ? runtime.acquireViewer(camera, id, id, user)
                : runtime.acquireWarehouseFenceViewer(camera, id, id, dept);
        long until=System.nanoTime()+Duration.ofSeconds(Math.min(20,properties.getOperationTimeoutSeconds())).toNanos();
        try {
            while(viewer.getSession()==null||!"READY".equals(viewer.getSession().getState())) {
                if(System.nanoTime()>=until||viewer.getSession()!=null&&Set.of("FAILED","STOPPED").contains(viewer.getSession().getState()))throw unavailable();
                Thread.sleep(200);viewer=runtime.viewerSession(viewer.getLeaseId(),user);
            }
            return viewer;
        }catch(InterruptedException e){Thread.currentThread().interrupt();release(viewer.getLeaseId(),user);throw unavailable();}
        catch(RuntimeException e){release(viewer.getLeaseId(),user);throw e;}
    }
    private void release(String lease,long user) {try {runtime.releaseViewer(lease,user);}catch(RuntimeException ignored){/* 租约仍按原到期机制收敛。 */}}
    public byte[] snapshot(long camera,long user) {
        requireUser(user,false);channels.getChannel(camera);
        var viewer = ready(camera, user, null);
        try {
            var op=store.get(viewer.getSession().getId());
            if(op==null||!Objects.equals(op.getChannelId(),camera))throw denied();
            return media.snapshot(nodes.getMediaServer(op.getMediaServerId()),op.getSourceApp()==null?"rtp":op.getSourceApp(),op.getStream(),5,op.getSourceApp()==null?VideoRuntimeService.snapshotPlayToken(op,properties):null);
        }finally {release(viewer.getLeaseId(),user);}
    }
    /** HTTP持续转读不缓存画面；任意续租失败即关闭原流，只释放本分析进程的租约。 */
    public void stream(String token,OutputStream output) throws IOException {
        var source=verify(token);
        TenantUtils.execute(source.tenant(), () -> validateSource(source));
        var viewer=TenantUtils.execute(source.tenant(),()->ready(source.camera(),source.user(),source.dept()));
        try {
            var uri=TenantUtils.execute(source.tenant(),()->{
                var op=store.get(viewer.getSession().getId());if(op==null||!Objects.equals(op.getChannelId(),source.camera()))throw denied();
                var node=nodes.getMediaServer(op.getMediaServerId());
                var urls=viewer.getSession().getPlayUrls();
                // 沿节点已有分片MP4保留原H.264/HEVC码流，兼容检测服务的FFmpeg解码器。
                String playback=urls.get("fmp4");
                if(playback==null||playback.isBlank())playback=urls.get("https_fmp4");
                if(playback==null||playback.isBlank())throw unavailable();
                var original=URI.create(playback);
                try {return new URI("http",null,node.getApiHost(),node.getApiPort(),original.getPath(),original.getQuery(),null);}
                catch(java.net.URISyntaxException e){throw unavailable();}
            });
            try(var client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build()) {
                var response=client.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30)).GET().build(),HttpResponse.BodyHandlers.ofInputStream());
                try(var input=response.body()) {
                    if(response.statusCode()!=200)throw unavailable();
                    var receivedAt=new java.util.concurrent.atomic.AtomicLong(System.nanoTime());
                    var renewer=Thread.ofVirtual().name("fence-video-lease").start(()->{
                        try {
                            while(!Thread.currentThread().isInterrupted()) {
                                Thread.sleep(10_000);
                                TenantUtils.execute(source.tenant(),()->{
                                    validateSource(source);
                                    if(System.nanoTime()-receivedAt.get()>Duration.ofSeconds(properties.getOperationTimeoutSeconds()).toNanos())throw unavailable();
                                    var renewed=runtime.renewViewers(List.of(viewer.getLeaseId()),source.user());
                                    if(renewed.size()!=1||!"ACTIVE".equals(renewed.getFirst().getState()))throw denied();
                                });
                            }
                        }catch(InterruptedException e){Thread.currentThread().interrupt();}
                        catch(RuntimeException e){try {input.close();}catch(IOException ignored){}}
                    });
                    try {var buffer=new byte[64*1024];for(int count;(count=input.read(buffer))>=0;){receivedAt.set(System.nanoTime());output.write(buffer,0,count);output.flush();}}finally {renewer.interrupt();}
                }
            }catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException("视频读取中断");}
        }finally {TenantUtils.execute(source.tenant(),()->release(viewer.getLeaseId(),source.user()));}
    }

    private void validateSource(Source source) {
        if (source.dept() == null) {
            requireUser(source.user(), true);
        }
        var channel = channels.getChannel(source.camera());
        // 仓储源只沿用签发时确认的租户、部门及视频来源，信息变更后停止续租。
        if (!revision(channel).equals(source.revision()) || (source.dept() != null
                && (!Objects.equals(channel.getTenantId(), source.tenant())
                || !Objects.equals(channel.getDeptId(), source.dept()) || channel.isAudioOutput()))) {
            throw denied();
        }
    }

    private static AccessDeniedException denied(){return new AccessDeniedException("无监控围栏访问权限");}
    private static org.springframework.web.server.ResponseStatusException unavailable(){return new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"当前监控画面暂不可用");}
}

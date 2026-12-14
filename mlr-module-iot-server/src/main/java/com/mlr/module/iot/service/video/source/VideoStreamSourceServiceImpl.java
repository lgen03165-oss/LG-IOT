package com.mlr.module.iot.service.video.source;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.framework.common.biz.system.permission.PermissionCommonApi;
import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.framework.tenant.IotTenantUtils;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoSessionRespVO;
import com.mlr.module.iot.controller.admin.video.source.vo.*;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.dal.dataobject.video.source.VideoStreamProxyDO;
import com.mlr.module.iot.dal.dataobject.video.source.VideoStreamPushDO;
import com.mlr.module.iot.dal.mysql.video.source.VideoStreamProxyMapper;
import com.mlr.module.iot.dal.mysql.video.source.VideoStreamPushMapper;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;
import com.mlr.module.iot.service.video.runtime.VideoOperation;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeActor;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeService;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeStore;
import com.mlr.module.iot.service.video.runtime.VideoZlmClient;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 推流与拉流代理来源实现。
 *
 * <p>媒体回调不带登录态也不带租户：一律先校验回调密钥与节点身份，再按流标识查出归属租户，
 * 用查到的租户恢复可信上下文后才做写入；回调里自报的租户一概不采信。
 */
@Service
@Validated
@Slf4j
@RequiredArgsConstructor
public class VideoStreamSourceServiceImpl implements VideoStreamSourceService {

    /** 来源流的播放令牌用途，与国标会话的播放令牌区分，互相不能换用。 */
    private static final String PLAY_AUDIENCE = "iot-video-source-play";

    private final VideoStreamPushMapper pushMapper;
    private final VideoStreamProxyMapper proxyMapper;
    private final VideoMediaServerService nodes;
    private final VideoZlmClient media;
    private final VideoRuntimeService runtime;
    private final VideoRuntimeProperties properties;
    private final PermissionCommonApi permissions;
    private final VideoRuntimeStore store;

    // ------------------------------ 推流来源 ------------------------------

    @Override
    public Long createStreamPush(VideoStreamPushSaveReqVO req) {
        VideoStreamPushDO entity = BeanUtils.toBean(req, VideoStreamPushDO.class);
        entity.setId(null);
        validateStreamKey(req.getApp(), req.getStream(), null, null);
        entity.setEnableAudio(req.getEnableAudio() == null || req.getEnableAudio());
        entity.setEnableMp4(Boolean.TRUE.equals(req.getEnableMp4()));
        entity.setPushing(false);
        entity.setMediaServerId(null);
        entity.setPushStartTime(null);
        insert(() -> pushMapper.insert(entity));
        return entity.getId();
    }

    @Override
    public void updateStreamPush(VideoStreamPushSaveReqVO req) {
        sourceLocked("PUSH", req.getId(), () -> {
            updateStreamPushLocked(req);
            return null;
        });
    }

    private void updateStreamPushLocked(VideoStreamPushSaveReqVO req) {
        VideoStreamPushDO current = getStreamPush(req.getId());
        validateStreamKey(req.getApp(), req.getStream(), req.getId(), null);
        VideoStreamPushDO entity = BeanUtils.toBean(req, VideoStreamPushDO.class);
        entity.setEnableAudio(req.getEnableAudio() == null || req.getEnableAudio());
        entity.setEnableMp4(Boolean.TRUE.equals(req.getEnableMp4()));
        // 运行态字段只由媒体回调维护，页面提交的内容一律不采信。
        entity.setPushing(current.getPushing());
        entity.setMediaServerId(current.getMediaServerId());
        entity.setPushStartTime(current.getPushStartTime());
        insert(() -> pushMapper.updateById(entity));
    }

    @Override
    public void deleteStreamPush(Long id) {
        sourceLocked("PUSH", id, () -> {
            deleteStreamPushLocked(id);
            return null;
        });
    }

    private void deleteStreamPushLocked(Long id) {
        VideoStreamPushDO entity = getStreamPush(id);
        // 先断流再删登记：否则推流端还在推，而平台已经认不出这路流。
        if (Boolean.TRUE.equals(entity.getPushing())) stopStreamPush(id);
        pushMapper.deleteById(id);
    }

    @Override
    public VideoStreamPushDO getStreamPush(Long id) {
        VideoStreamPushDO entity = id == null ? null : pushMapper.selectById(id);
        if (entity == null) throw exception(STREAM_PUSH_NOT_EXISTS);
        return entity;
    }

    @Override
    public PageResult<VideoStreamPushDO> getStreamPushPage(VideoStreamPushPageReqVO req) {
        return pushMapper.selectPage(req);
    }

    @Override
    public void stopStreamPush(Long id) {
        sourceLocked("PUSH", id, () -> {
            stopStreamPushLocked(id);
            return null;
        });
    }

    private void stopStreamPushLocked(Long id) {
        VideoStreamPushDO entity = getStreamPush(id);
        if (entity.getMediaServerId() == null) return;
        media.closeStream(nodes.getMediaServer(entity.getMediaServerId()), entity.getApp(), entity.getStream());
        // 状态以离流回调为准，这里只记录已经发出断流请求。
        log.info("[stopStreamPush][已请求断开推流{}/{}]", entity.getApp(), entity.getStream());
    }

    // ------------------------------ 拉流代理 ------------------------------

    @Override
    public Long createStreamProxy(VideoStreamProxySaveReqVO req) {
        validateStreamKey(req.getApp(), req.getStream(), null, null);
        VideoStreamProxyDO entity = proxy(req, new VideoStreamProxyDO());
        entity.setId(null);
        entity.setPulling(false);
        entity.setRunningMediaServerId(null);
        insert(() -> proxyMapper.insert(entity));
        if (Boolean.TRUE.equals(entity.getEnabled()) && !Boolean.TRUE.equals(entity.getPullOnDemand()))
            startStreamProxy(entity.getId());
        return entity.getId();
    }

    @Override
    public void updateStreamProxy(VideoStreamProxySaveReqVO req) {
        sourceLocked("PROXY", req.getId(), () -> {
            updateStreamProxyLocked(req);
            return null;
        });
    }

    private void updateStreamProxyLocked(VideoStreamProxySaveReqVO req) {
        VideoStreamProxyDO current = getStreamProxy(req.getId());
        validateStreamKey(req.getApp(), req.getStream(), null, req.getId());
        // 改了流标识或源地址就先把老流停掉，否则媒体节点上会留着一路认不回来的流。
        boolean moved =
                !Objects.equals(current.getApp(), req.getApp())
                        || !Objects.equals(current.getStream(), req.getStream())
                        || !Objects.equals(current.getSrcUrl(), req.getSrcUrl());
        if (moved && Boolean.TRUE.equals(current.getPulling())) stopStreamProxy(current.getId());
        VideoStreamProxyDO entity = proxy(req, new VideoStreamProxyDO());
        entity.setId(req.getId());
        entity.setPulling(!moved && Boolean.TRUE.equals(current.getPulling()));
        entity.setRunningMediaServerId(moved ? null : current.getRunningMediaServerId());
        insert(() -> proxyMapper.updateById(entity));
        if (!Boolean.TRUE.equals(entity.getEnabled())) {
            if (Boolean.TRUE.equals(current.getPulling())) stopStreamProxy(entity.getId());
            return;
        }
        if (!Boolean.TRUE.equals(entity.getPullOnDemand())
                && !Boolean.TRUE.equals(entity.getPulling())) startStreamProxy(entity.getId());
    }

    @Override
    public void deleteStreamProxy(Long id) {
        sourceLocked("PROXY", id, () -> {
            deleteStreamProxyLocked(id);
            return null;
        });
    }

    private void deleteStreamProxyLocked(Long id) {
        VideoStreamProxyDO entity = getStreamProxy(id);
        if (Boolean.TRUE.equals(entity.getPulling())) stopStreamProxy(id);
        proxyMapper.deleteById(id);
    }

    @Override
    public VideoStreamProxyDO getStreamProxy(Long id) {
        VideoStreamProxyDO entity = id == null ? null : proxyMapper.selectById(id);
        if (entity == null) throw exception(STREAM_PROXY_NOT_EXISTS);
        return entity;
    }

    @Override
    public PageResult<VideoStreamProxyDO> getStreamProxyPage(VideoStreamProxyPageReqVO req) {
        return proxyMapper.selectPage(req);
    }

    @Override
    public void startStreamProxy(Long id) {
        sourceLocked("PROXY", id, () -> {
            startStreamProxyLocked(id);
            return null;
        });
    }

    private void startStreamProxyLocked(Long id) {
        VideoStreamProxyDO entity = getStreamProxy(id);
        if (!Boolean.TRUE.equals(entity.getEnabled())) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
        pull(entity, nodes.chooseMediaServer(entity.getMediaServerId()));
    }

    @Override
    public void stopStreamProxy(Long id) {
        sourceLocked("PROXY", id, () -> {
            stopStreamProxyLocked(id);
            return null;
        });
    }

    private void stopStreamProxyLocked(Long id) {
        VideoStreamProxyDO entity = getStreamProxy(id);
        Long nodeId =
                entity.getRunningMediaServerId() == null
                        ? entity.getMediaServerId()
                        : entity.getRunningMediaServerId();
        if (nodeId != null)
            media.closeStream(nodes.getMediaServer(nodeId), entity.getApp(), entity.getStream());
        markProxy(entity.getId(), false, null);
    }

    // ------------------------------ 播放 ------------------------------

    @Override
    public VideoSessionRespVO play(String sourceType, Long id) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        requirePermission(userId, sourceType);
        ReadySource ready = readySource(sourceType, id);
        return session(sourceType, id, userId, ready.node(), ready.app(), ready.stream());
    }

    @Override
    public void prepareForCascade(String sourceType, Long id) {
        // 仅供已核验平台共享关系的级联内部调用，不签发任何浏览器播放凭据。
        readySource(sourceType, id);
    }

    private record ReadySource(VideoMediaServerDO node, String app, String stream) {}

    private ReadySource readySource(String sourceType, Long id) {
        return sourceLocked(sourceType, id, () -> readySourceLocked(sourceType, id));
    }

    /** 来源状态修复与显式停止、删除、修改在同一跨实例边界内完成。 */
    private <T> T sourceLocked(String sourceType, Long id, java.util.function.Supplier<T> action) {
        Long tenant = TenantContextHolder.getRequiredTenantId();
        if (id == null || id <= 0 || !("PUSH".equals(sourceType) || "PROXY".equals(sourceType)))
            throw exception(INVALID_ARGUMENT);
        return store.locked("source:" + tenant + ":" + sourceType + ":" + id, action);
    }

    private ReadySource readySourceLocked(String sourceType, Long id) {
        runtime.enabled();
        Long tenant = TenantContextHolder.getRequiredTenantId();
        if ("PUSH".equals(sourceType)) {
            VideoStreamPushDO entity = getStreamPush(id);
            requireSource(entity.getTenantId(), entity.getDeleted(), tenant);
            if (!Boolean.TRUE.equals(entity.getPushing()) || entity.getMediaServerId() == null)
                throw exception(VIDEO_RUNTIME_UNAVAILABLE);
            VideoMediaServerDO node = nodes.getMediaServer(entity.getMediaServerId());
            if (!media.streamExists(node, entity.getApp(), entity.getStream())) {
                markPush(entity.getId(), false, null);
                throw exception(VIDEO_RUNTIME_UNAVAILABLE);
            }
            return new ReadySource(node, entity.getApp(), entity.getStream());
        }
        if ("PROXY".equals(sourceType)) {
            VideoStreamProxyDO entity = getStreamProxy(id);
            requireSource(entity.getTenantId(), entity.getDeleted(), tenant);
            if (!Boolean.TRUE.equals(entity.getEnabled())) throw exception(VIDEO_RUNTIME_UNAVAILABLE);
            VideoMediaServerDO node = nodes.chooseMediaServer(
                    entity.getRunningMediaServerId() == null ? entity.getMediaServerId() : entity.getRunningMediaServerId());
            if (!media.streamExists(node, entity.getApp(), entity.getStream())) node = pull(entity, node);
            else {
                // 实际流存在时同步迟到回调留下的运行标记，鉴权仍复查最新启用与运行状态。
                markProxy(entity.getId(), true, node.getId());
            }
            return new ReadySource(node, entity.getApp(), entity.getStream());
        }
        throw exception(INVALID_ARGUMENT);
    }

    // ------------------------------ 媒体回调 ------------------------------

    @Override
    public Map<String, Object> publishAuth(
            String secret, Long nodeId, String nodeCode, String app, String stream, String params) {
        VideoMediaServerDO node = runtime.verifyHookNode(secret, nodeId, nodeCode);
        if (com.mlr.module.iot.service.video.runtime.VideoMobileTalkService.MICROPHONE_APP.equals(app)) {
            runtime.authorizeMobileTalkPublish(node.getId(), stream, param(params, "token"));
            return Map.of("code", 0, "msg", "success", "enable_audio", true, "enable_mp4", false,
                    "enable_hls", false, "enable_rtmp", false, "enable_rtsp", true);
        }
        // 国标流由平台为点播会话打开的收流端口产生，不在推流登记表里；只放行本节点上仍在进行的会话自己的那一路
        if (GB_APP.equals(app)) {
            boolean transcode = runtime.isTranscodeStream(node.getId(), app, stream);
            VideoOperation.Kind kind = null;
            if (transcode) {
                runtime.authorizeTranscodePublish(secret, node.getId(), app, stream, param(params, "token"));
            } else {
                kind = runtime.gbPublishKind(node.getId(), stream);
                if (kind == null) {
                    throw exception(STREAM_PUSH_NOT_EXISTS);
                }
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("code", 0);
            result.put("msg", "success");
            result.put("enable_audio", true);
            result.put("enable_mp4", !transcode
                    && (runtime.recordDownloadOnPublish(node.getId(), stream)
                        || runtime.recordSipOnPublish(node.getId(), stream)));
            if (kind == VideoOperation.Kind.PREVIEW) {
                // 实时预览从收到媒体时即封装 FLV，避免首个观看者接入时丢失起播关键帧。
                result.put("rtmp_demand", false);
            }
            return result;
        }
        VideoStreamPushDO entity = findPush(app, stream);
        // 未登记的推流一律拒绝：否则任何人都能往平台推一路流并被当作正常来源展示。
        if (entity == null) throw exception(STREAM_PUSH_NOT_EXISTS);
        return VideoRuntimeActor.run(
                entity.getTenantId(),
                () -> sourceLocked("PUSH", entity.getId(), () -> {
                    VideoStreamPushDO current = callbackPush(entity, app, stream);
                    if (current == null) throw exception(STREAM_PUSH_NOT_EXISTS);
                    if (current.getMediaServerId() != null
                            && !Objects.equals(node.getId(), current.getMediaServerId()))
                        throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
                    if (current.getPushKey() != null && !current.getPushKey().isEmpty()) {
                        String sign = param(params, "sign");
                        if (sign == null || !MessageDigest.isEqual(
                                current.getPushKey().getBytes(StandardCharsets.UTF_8),
                                sign.getBytes(StandardCharsets.UTF_8)))
                            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
                    }
                    markPush(current.getId(), true, node.getId());
                    Map<String, Object> result = new LinkedHashMap<>();
                    result.put("code", 0);
                    result.put("msg", "success");
                    result.put("enable_audio", !Boolean.FALSE.equals(current.getEnableAudio()));
                    // WVP 配置有全局录制开关时按全局值执行，其他部署沿用推流档案。
                    Boolean recordPush = properties.getRecordPushLive();
                    result.put("enable_mp4", recordPush == null ? Boolean.TRUE.equals(current.getEnableMp4()) : recordPush);
                    return result;
                }));
    }

    @Override
    public boolean pullOnDemand(String secret, Long nodeId, String nodeCode, String app, String stream) {
        VideoMediaServerDO node = runtime.verifyHookNode(secret, nodeId, nodeCode);
        // 国标流不在这里管：它的流名是「设备国标号_通道国标号」，按需取流由运行服务判断。
        if (GB_APP.equals(app)) return runtime.autoApplyPlay(stream);
        VideoStreamProxyDO entity = findProxy(app, stream);
        if (entity == null) return false;
        return Boolean.TRUE.equals(
                VideoRuntimeActor.run(
                        entity.getTenantId(),
                        () -> sourceLocked("PROXY", entity.getId(), () -> {
                            VideoStreamProxyDO current = currentProxy(entity, app, stream);
                            if (current == null || !Boolean.TRUE.equals(current.getEnabled())
                                    || !Boolean.TRUE.equals(current.getPullOnDemand())) return false;
                            Long expectedNode = current.getRunningMediaServerId() == null
                                    ? current.getMediaServerId() : current.getRunningMediaServerId();
                            if (expectedNode != null && !Objects.equals(node.getId(), expectedNode)) return false;
                            try {
                                pull(current, node);
                                return true;
                            } catch (RuntimeException ex) {
                                log.warn("[pullOnDemand][拉流代理{}按需拉流失败]", entity.getId(), ex);
                                return false;
                            }
                        })));
    }

    @Override
    public void streamChanged(
            String secret,
            Long nodeId,
            String nodeCode,
            String app,
            String stream,
            boolean registered) {
        VideoMediaServerDO node = runtime.verifyHookNode(secret, nodeId, nodeCode);
        VideoStreamPushDO push = findPush(app, stream);
        if (push != null) {
            VideoRuntimeActor.run(
                    push.getTenantId(),
                    () -> sourceLocked("PUSH", push.getId(), () -> {
                        VideoStreamPushDO current = callbackPush(push, app, stream);
                        if (current == null
                                || !Objects.equals(node.getId(), current.getMediaServerId())) return null;
                        markPush(current.getId(), registered, registered ? node.getId() : null);
                        return null;
                    }));
            return;
        }
        VideoStreamProxyDO proxy = findProxy(app, stream);
        if (proxy == null) return;
        VideoRuntimeActor.run(
                proxy.getTenantId(),
                () -> sourceLocked("PROXY", proxy.getId(), () -> {
                    VideoStreamProxyDO current = callbackProxy(proxy, node.getId(), app, stream);
                    if (current == null) return null;
                    markProxy(current.getId(), registered, registered ? node.getId() : null);
                    return null;
                }));
    }

    @Override
    public boolean noneReader(String secret, Long nodeId, String app, String stream) {
        VideoMediaServerDO node = runtime.verifyHookNode(secret, nodeId, null);
        // 推流来源不因无人观看而切断：推流端还在推，切了它也不会自己回来。
        if (findPush(app, stream) != null) return false;
        VideoStreamProxyDO proxy = findProxy(app, stream);
        if (proxy == null || !Boolean.TRUE.equals(proxy.getPullOnDemand())) return false;
        return Boolean.TRUE.equals(VideoRuntimeActor.run(
                proxy.getTenantId(),
                () -> sourceLocked("PROXY", proxy.getId(), () -> {
                    VideoStreamProxyDO current = callbackProxy(proxy, node.getId(), app, stream);
                    if (current == null || !Boolean.TRUE.equals(current.getPullOnDemand())) return false;
                    markProxy(current.getId(), false, null);
                    return true;
                })));
    }

    /** 回调预查只用于定位锁；锁内必须核对当前登记和实际承载节点。 */
    private VideoStreamProxyDO callbackProxy(VideoStreamProxyDO found, Long nodeId, String app, String stream) {
        VideoStreamProxyDO current = currentProxy(found, app, stream);
        if (current == null
                || !Boolean.TRUE.equals(current.getEnabled())
                || !Objects.equals(nodeId, current.getRunningMediaServerId())) return null;
        return current;
    }

    private VideoStreamPushDO callbackPush(VideoStreamPushDO found, String app, String stream) {
        VideoStreamPushDO current = pushMapper.selectById(found.getId());
        if (current == null || Boolean.TRUE.equals(current.getDeleted())
                || !Objects.equals(found.getTenantId(), current.getTenantId())
                || !Objects.equals(app, current.getApp()) || !Objects.equals(stream, current.getStream())) return null;
        return current;
    }

    private VideoStreamProxyDO currentProxy(VideoStreamProxyDO found, String app, String stream) {
        VideoStreamProxyDO current = proxyMapper.selectById(found.getId());
        if (current == null || Boolean.TRUE.equals(current.getDeleted())
                || !Objects.equals(found.getTenantId(), current.getTenantId())
                || !Objects.equals(app, current.getApp()) || !Objects.equals(stream, current.getStream())) return null;
        return current;
    }

    @Override
    public void authorizePlay(String secret, Long nodeId, String app, String stream, String token) {
        runtime.verifyHookNode(secret, nodeId, null);
        try {
            var jwt = cn.hutool.jwt.JWTUtil.parseToken(token);
            Long tenantId = jwt.getPayloads().getLong("tenant");
            Long userId = jwt.getPayloads().getLong("user");
            Long resourceId = jwt.getPayloads().getLong("resourceId");
            String sourceType = jwt.getPayloads().getStr("sourceType");
            Long expires = jwt.getPayloads().getLong("exp");
            long now = Instant.now().getEpochSecond();
            if (!"HS256".equals(jwt.getHeader("alg"))
                    || !cn.hutool.jwt.JWTUtil.verify(token, properties.getHookSecret().getBytes(StandardCharsets.UTF_8))
                    || !PLAY_AUDIENCE.equals(jwt.getPayload("aud"))
                    || !(app + "/" + stream).equals(jwt.getPayload("sub"))
                    || tenantId == null || userId == null || userId <= 0
                    || resourceId == null || resourceId <= 0
                    || !Objects.equals(nodeId, jwt.getPayloads().getLong("node"))
                    || expires == null || expires <= now || expires > now + properties.getPlayTokenSeconds())
                throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
            IotTenantUtils.executeAndUnwrap(tenantId, () -> {
                requirePermission(userId, sourceType);
                if ("PUSH".equals(sourceType)) {
                    VideoStreamPushDO entity = getStreamPush(resourceId);
                    requireSource(entity.getTenantId(), entity.getDeleted(), tenantId);
                    if (!Boolean.TRUE.equals(entity.getPushing())
                            || !Objects.equals(nodeId, entity.getMediaServerId())
                            || !Objects.equals(app, entity.getApp()) || !Objects.equals(stream, entity.getStream()))
                        throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
                } else if ("PROXY".equals(sourceType)) {
                    VideoStreamProxyDO entity = getStreamProxy(resourceId);
                    requireSource(entity.getTenantId(), entity.getDeleted(), tenantId);
                    Long actualNode = entity.getRunningMediaServerId() == null
                            ? entity.getMediaServerId() : entity.getRunningMediaServerId();
                    if (!Boolean.TRUE.equals(entity.getEnabled()) || !Boolean.TRUE.equals(entity.getPulling())
                            || !Objects.equals(nodeId, actualNode)
                            || !Objects.equals(app, entity.getApp()) || !Objects.equals(stream, entity.getStream()))
                        throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
                } else throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
                return null;
            });
        } catch (RuntimeException ex) {
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        }
    }

    // ------------------------------ 内部方法 ------------------------------

    /** 让媒体节点把流拉起来，并登记实际承载节点。 */
    private VideoMediaServerDO pull(VideoStreamProxyDO entity, VideoMediaServerDO node) {
        // 回调没配齐就拉流，会出现「拉起来了但平台不知道它在跑、也收不到无人观看」的半可用状态。
        media.verifyHooks(node);
        if ("ffmpeg".equals(entity.getProxyType()))
            media.addFfmpegSource(
                    node,
                    entity.getApp(),
                    entity.getStream(),
                    entity.getSrcUrl(),
                    entity.getFfmpegCmdKey(),
                    entity.getTimeoutMs() == null ? 5000 : entity.getTimeoutMs(),
                    Boolean.TRUE.equals(entity.getEnableMp4()));
        else
            media.addStreamProxy(
                    node,
                    entity.getApp(),
                    entity.getStream(),
                    entity.getSrcUrl(),
                    "udp".equals(entity.getRtspType()) ? 1 : 0,
                    entity.getTimeoutMs() == null ? 5000 : entity.getTimeoutMs(),
                    !Boolean.FALSE.equals(entity.getEnableAudio()),
                    Boolean.TRUE.equals(entity.getEnableMp4()));
        markProxy(entity.getId(), true, node.getId());
        return node;
    }

    /** 组装播放地址与播放令牌。 */
    private VideoSessionRespVO session(String sourceType, Long id, Long userId, VideoMediaServerDO node, String app, String stream) {
        String token =
                cn.hutool.jwt.JWTUtil.createToken(
                        Map.of(
                                "sub",
                                app + "/" + stream,
                                "aud",
                                PLAY_AUDIENCE,
                                "tenant",
                                TenantContextHolder.getRequiredTenantId(),
                                "user", userId,
                                "resourceId", id,
                                "sourceType", sourceType,
                                "node", node.getId(),
                                "exp",
                                Instant.now().getEpochSecond() + properties.getPlayTokenSeconds()),
                        properties.getHookSecret().getBytes(StandardCharsets.UTF_8));
        Map<String, String> urls = new LinkedHashMap<>();
        runtime.playUrls(node, app, stream)
                .forEach((key, value) -> urls.put(key, VideoRuntimeService.withToken(value, token)));
        return new VideoSessionRespVO().setId(sourceType + ":" + id).setState("READY").setPlayUrls(urls);
    }

    private void requirePermission(Long userId, String sourceType) {
        String permission = switch (sourceType == null ? "" : sourceType) {
            case "PUSH" -> "iot:video-stream-push:play";
            case "PROXY" -> "iot:video-stream-proxy:play";
            default -> throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
        };
        if (userId == null || userId <= 0
                || !Boolean.TRUE.equals(permissions.hasAnyPermissions(userId, permission).getCheckedData()))
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
    }

    private void requireSource(Long owner, Boolean deleted, Long tenant) {
        if (!Objects.equals(owner, tenant) || Boolean.TRUE.equals(deleted))
            throw exception(VIDEO_GATEWAY_UNAUTHORIZED);
    }

    /** 从媒体服务转发的推流查询串里取参数值。 */
    private String param(String params, String name) {
        if (params == null) return null;
        for (String pair : params.split("&")) {
            String prefix = name + "=";
            if (pair.startsWith(prefix))
                return java.net.URLDecoder.decode(
                        pair.substring(prefix.length()), StandardCharsets.UTF_8);
        }
        return null;
    }

    private VideoStreamPushDO findPush(String app, String stream) {
        if (!valid(app, stream)) return null;
        return IotTenantUtils.executeIgnoreAndUnwrap(() -> pushMapper.selectByStream(app, stream));
    }

    private VideoStreamProxyDO findProxy(String app, String stream) {
        if (!valid(app, stream)) return null;
        return IotTenantUtils.executeIgnoreAndUnwrap(() -> proxyMapper.selectByStream(app, stream));
    }

    private boolean valid(String app, String stream) {
        return app != null
                && stream != null
                && !GB_APP.equals(app)
                && app.matches("[A-Za-z0-9_-]{1,64}")
                && stream.matches("[A-Za-z0-9_.-]{1,255}");
    }

    /** 运行态写入按主键更新，避免把页面提交的其他字段一并覆盖。 */
    private void markPush(Long id, boolean pushing, Long nodeId) {
        VideoStreamPushDO update = new VideoStreamPushDO();
        update.setId(id);
        update.setPushing(pushing);
        update.setMediaServerId(nodeId);
        update.setPushStartTime(pushing ? LocalDateTime.now() : null);
        pushMapper.updateById(update);
    }

    private void markProxy(Long id, boolean pulling, Long nodeId) {
        VideoStreamProxyDO update = new VideoStreamProxyDO();
        update.setId(id);
        update.setPulling(pulling);
        update.setRunningMediaServerId(nodeId);
        proxyMapper.updateById(update);
    }

    private VideoStreamProxyDO proxy(VideoStreamProxySaveReqVO req, VideoStreamProxyDO entity) {
        BeanUtils.copyProperties(req, entity);
        entity.setProxyType(req.getProxyType() == null ? "default" : req.getProxyType());
        entity.setTimeoutMs(Objects.requireNonNullElse(req.getTimeoutMs(), 5000));
        entity.setEnableAudio(req.getEnableAudio() == null || req.getEnableAudio());
        entity.setEnableMp4(Boolean.TRUE.equals(req.getEnableMp4()));
        entity.setPullOnDemand(req.getPullOnDemand() == null || req.getPullOnDemand());
        entity.setEnabled(req.getEnabled() == null || req.getEnabled());
        validateSourceUrl(entity.getSrcUrl());
        return entity;
    }

    /**
     * 校验流标识。
     *
     * <p>媒体节点是平台共享的，一个 app/stream 在节点上只有一路流，因此要跨租户查重；
     * 同时 rtp 应用留给国标收流，来源流不得占用，否则两类流会互相顶掉。
     */
    private void validateStreamKey(String app, String stream, Long pushId, Long proxyId) {
        if (GB_APP.equals(app)) throw exception(INVALID_ARGUMENT);
        VideoStreamPushDO push = findPush(app, stream);
        if (push != null && !Objects.equals(push.getId(), pushId)) throw exception(CODE_EXISTS);
        VideoStreamProxyDO proxy = findProxy(app, stream);
        if (proxy != null && !Objects.equals(proxy.getId(), proxyId)) throw exception(CODE_EXISTS);
    }

    /** 拉流源地址只允许常见媒体协议，禁止本地文件与带凭据的地址混进配置。 */
    private void validateSourceUrl(String value) {
        try {
            URI uri = URI.create(value);
            if (uri.getScheme() == null
                    || !java.util.Set.of("rtsp", "rtmp", "http", "https", "rtp", "srt")
                            .contains(uri.getScheme().toLowerCase())
                    || uri.getHost() == null) throw exception(INVALID_ARGUMENT);
        } catch (IllegalArgumentException ex) {
            throw exception(INVALID_ARGUMENT);
        }
    }

    /** 唯一索引兜底：并发下两条同名流可能同时通过查重，这里把数据库的冲突翻译成业务错误。 */
    private void insert(Runnable action) {
        try {
            action.run();
        } catch (DuplicateKeyException ex) {
            throw exception(CODE_EXISTS);
        }
    }
}

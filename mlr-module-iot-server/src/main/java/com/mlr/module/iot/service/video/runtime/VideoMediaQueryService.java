package com.mlr.module.iot.service.video.runtime;

import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.*;

import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.service.video.mediaserver.VideoMediaServerService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 媒体运行查询。
 *
 * <p>回答运维的三个问题：现在有哪些会话、节点上实际有哪些流、哪台节点忙。
 * 会话来自平台自己的运行登记，活动流来自媒体节点实测——两边对不上本身就是要查的信号。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class VideoMediaQueryService {

    private final VideoRuntimeStore store;
    private final VideoMediaServerService nodes;
    private final VideoZlmClient media;

    /** 当前租户的媒体会话：含 SSRC、流名、所在节点与状态。 */
    public List<Map<String, Object>> sessions() {
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        List<Map<String, Object>> result = new ArrayList<>();
        for (VideoOperation op : store.operations()) {
            if (!Objects.equals(op.getTenantId(), tenantId) || !op.media()) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", op.getId());
            row.put("kind", op.getKind().name());
            row.put("state", op.getState().name());
            row.put("channelId", op.getChannelId());
            row.put("deviceId", op.getDeviceId());
            row.put("mediaServerId", op.getMediaServerId());
            row.put("app", op.getSourceApp() == null ? "rtp" : op.getSourceApp());
            row.put("stream", op.getStream());
            row.put("ssrc", op.getSsrc());
            row.put("streamMode", op.getStreamMode());
            row.put("readyAt", op.getReadyAt());
            row.put("message", op.getMessage());
            result.add(row);
        }
        return result;
    }

    /** 媒体节点上实际存在的流；不传节点就查全部启用节点。 */
    public List<Map<String, Object>> activeStreams(Long mediaServerId) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (VideoMediaServerDO node : targets(mediaServerId)) {
            try {
                for (Map<String, Object> item : media.mediaList(node)) {
                    Map<String, Object> row = new LinkedHashMap<>(item);
                    row.put("mediaServerId", node.getId());
                    row.put("nodeCode", node.getNodeCode());
                    result.add(row);
                }
            } catch (RuntimeException ex) {
                log.warn("[activeStreams][节点{}读取活动流失败]", node.getId());
            }
        }
        return result;
    }

    /**
     * 节点负载。
     *
     * <p>平台侧的会话数按运行登记算，节点侧的流数实测；两个数字都给出来，
     * 差得多就说明有流没被平台认领，或者平台认为还在但节点上已经没了。
     */
    /**
     * 节点收流端口与平台登记的对账。
     *
     * <p>两边各自都可能是对的，合起来才看得出问题：节点上开着、平台登记里没有的那些端口，
     * 就是会话收敛时没释放干净的——它们不报错，只是一直占着端口，直到节点重启。
     *
     * @return 每个端口一条，{@code orphan} 为真表示平台已经不认识它了
     */
    public List<Map<String, Object>> rtpServers(Long mediaServerId) {
        VideoMediaServerDO node = nodes.getMediaServer(mediaServerId);
        java.util.Set<String> known = new java.util.HashSet<>();
        for (VideoOperation op : store.operations())
            if (op.getStream() != null
                    && !op.terminal()
                    && Objects.equals(op.getMediaServerId(), mediaServerId)) known.add(op.getStream());
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> item : media.rtpServers(node)) {
            Map<String, Object> row = new LinkedHashMap<>(item);
            row.put("orphan", !known.contains(String.valueOf(item.get("stream_id"))));
            result.add(row);
        }
        return result;
    }

    /**
     * 暂停或恢复某一路收流的 SSRC 校验。
     *
     * <p>只能操作当前租户自己的会话；会话还没拿到流名时说明端口还没开，直接拒绝。
     */
    public void rtpCheck(String sessionId, boolean paused) {
        VideoOperation op = sessionId == null ? null : store.get(sessionId);
        if (op == null
                || op.getStream() == null
                || op.getMediaServerId() == null
                || !Objects.equals(op.getTenantId(), TenantContextHolder.getRequiredTenantId()))
            throw exception(VIDEO_OPERATION_NOT_EXISTS);
        VideoMediaServerDO node = nodes.getMediaServer(op.getMediaServerId());
        if (paused) media.pauseRtpCheck(node, op.getStream());
        else media.resumeRtpCheck(node, op.getStream());
    }

    public List<Map<String, Object>> load() {
        Map<Long, Integer> byNode = new LinkedHashMap<>();
        for (VideoOperation op : store.operations()) {
            if (!op.media() || op.getMediaServerId() == null || op.terminal()) continue;
            byNode.merge(op.getMediaServerId(), 1, Integer::sum);
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (VideoMediaServerDO node : nodes.getEnabledMediaServers()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("mediaServerId", node.getId());
            row.put("nodeCode", node.getNodeCode());
            row.put("name", node.getName());
            row.put("online", node.getOnline());
            row.put("sessions", byNode.getOrDefault(node.getId(), 0));
            try {
                row.put("streams", media.mediaList(node).size());
            } catch (RuntimeException ex) {
                row.put("streams", null);
                row.put("message", "节点读取失败");
            }
            result.add(row);
        }
        return result;
    }

    /** 节点上可用的 ffmpeg 命令模板，供拉流代理选择。 */
    public Map<String, String> ffmpegTemplates(Long mediaServerId) {
        VideoMediaServerDO node = nodes.getMediaServer(mediaServerId);
        Map<String, String> result = new LinkedHashMap<>();
        media.serverConfig(node).forEach((key, value) -> {
            String name = String.valueOf(key);
            if (name.startsWith("ffmpeg.cmd")) result.put(name, String.valueOf(value));
        });
        return result;
    }

    private List<VideoMediaServerDO> targets(Long mediaServerId) {
        if (mediaServerId == null) return nodes.getEnabledMediaServers();
        VideoMediaServerDO node = nodes.getMediaServer(mediaServerId);
        return node == null ? List.of() : List.of(node);
    }
}

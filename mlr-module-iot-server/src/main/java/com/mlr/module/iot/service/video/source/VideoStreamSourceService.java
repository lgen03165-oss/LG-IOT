package com.mlr.module.iot.service.video.source;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.controller.admin.video.runtime.vo.VideoSessionRespVO;
import com.mlr.module.iot.controller.admin.video.source.vo.*;
import com.mlr.module.iot.dal.dataobject.video.source.VideoStreamProxyDO;
import com.mlr.module.iot.dal.dataobject.video.source.VideoStreamPushDO;

import jakarta.validation.Valid;

import java.util.Map;

/**
 * 国标以外的媒体来源：外部推流与拉流代理。
 *
 * <p>这两类流不经过 SIP，流的建立方是推流端或媒体节点自己，平台负责登记、鉴权、状态跟踪与播放授权。
 * 应用名 {@code rtp} 留给国标收流，来源流不得占用，两套流的标识空间因此不会互相覆盖。
 */
public interface VideoStreamSourceService {

    /** 国标收流专用的媒体应用名。 */
    String GB_APP = "rtp";

    Long createStreamPush(@Valid VideoStreamPushSaveReqVO req);

    void updateStreamPush(@Valid VideoStreamPushSaveReqVO req);

    void deleteStreamPush(Long id);

    VideoStreamPushDO getStreamPush(Long id);

    PageResult<VideoStreamPushDO> getStreamPushPage(VideoStreamPushPageReqVO req);

    /** 断开正在推流的来源；推流端可能重连，状态以媒体回调为准。 */
    void stopStreamPush(Long id);

    Long createStreamProxy(@Valid VideoStreamProxySaveReqVO req);

    void updateStreamProxy(@Valid VideoStreamProxySaveReqVO req);

    void deleteStreamProxy(Long id);

    VideoStreamProxyDO getStreamProxy(Long id);

    PageResult<VideoStreamProxyDO> getStreamProxyPage(VideoStreamProxyPageReqVO req);

    /** 让媒体节点开始拉流。 */
    void startStreamProxy(Long id);

    /** 让媒体节点停止拉流。 */
    void stopStreamProxy(Long id);

    /**
     * 播放来源流。
     *
     * <p>推流来源必须正在推流才有地址；拉流代理按需拉流时会先把流拉起来。
     */
    VideoSessionRespVO play(String sourceType, Long id);

    /** 已核验共享关系的级联内部准备来源流，不生成用户播放令牌。 */
    void prepareForCascade(String sourceType, Long id);

    /** 推流鉴权回调：未登记的流一律拒绝，登记了密钥的必须签名匹配。 */
    Map<String, Object> publishAuth(
            String secret, Long nodeId, String nodeCode, String app, String stream, String params);

    /** 流不存在回调：按需拉流的代理在这里被拉起。 */
    boolean pullOnDemand(String secret, Long nodeId, String nodeCode, String app, String stream);

    /** 到流与离流回调：维护推流、拉流的运行态。 */
    void streamChanged(
            String secret, Long nodeId, String nodeCode, String app, String stream, boolean registered);

    /**
     * 无人观看回调。
     *
     * @return true 表示媒体节点可以关闭该流
     */
    boolean noneReader(String secret, Long nodeId, String app, String stream);

    /** 播放鉴权回调：校验来源流的播放令牌。 */
    void authorizePlay(String secret, Long nodeId, String app, String stream, String token);
}

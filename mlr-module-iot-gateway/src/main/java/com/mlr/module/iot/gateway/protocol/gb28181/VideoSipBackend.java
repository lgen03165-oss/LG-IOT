package com.mlr.module.iot.gateway.protocol.gb28181;

import com.mlr.module.iot.core.video.*;

/** 信令层的可信业务端口，设备密码始终留在服务端。 */
public interface VideoSipBackend {
    /** 服务端验证 Digest，失败必须抛异常或返回空。 */
    VideoDeviceCredentials authenticate(VideoSipAuthenticate request);
    /** 同步确认业务端已接收事件，失败不得给设备虚假成功。 */
    void event(VideoGatewayEvent event);

    /**
     * 读取本网关仍在有效期内的注册登记，用于网关重启后恢复。
     *
     * <p>恢复的登记来自业务服务端的可信存储（含来源地址与注册代次），不是设备自报；
     * 恢复后设备的心跳可以继续被接受，不必等到下一次注册。
     */
    java.util.List<VideoDeviceCredentials> restoreRegistrations();

    /**
     * 计算向上级平台注册所需的摘要。
     *
     * <p>级联注册密码只存在于服务端；网关把上级的挑战参数交过来，拿回可直接填入报文的摘要结果。
     */
    com.mlr.module.iot.core.video.VideoPlatformDigest platformDigest(
            com.mlr.module.iot.core.video.VideoPlatformDigest request);

    /** 上报级联事件，失败不得让上级平台以为请求已被受理。 */
    void platformEvent(com.mlr.module.iot.core.video.VideoPlatformEvent event);
}

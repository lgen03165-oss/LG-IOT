package com.mlr.module.iot.gateway.protocol.tcp.codec;

import com.mlr.module.iot.gateway.constants.ErrorCodeConstants;

import cn.hutool.core.lang.Assert;
import cn.hutool.core.util.ReflectUtil;
import com.mlr.module.iot.gateway.protocol.tcp.IotTcpConfig;

/**
 * IoT TCP 帧编解码器工厂
 *
 * @author 芋道源码
 */
public class IotTcpFrameCodecFactory {

    /**
     * 根据配置创建编解码器
     *
     * @param config 拆包配置
     * @return 编解码器实例，如果配置为空则返回 null
     */
    public static IotTcpFrameCodec create(IotTcpConfig.CodecConfig config) {
        Assert.notNull(config, ErrorCodeConstants.IOT_TCP_FRAME_CODEC_FACTORY_CREATE_MESSAGE);
        IotTcpCodecTypeEnum type = IotTcpCodecTypeEnum.of(config.getType());
        Assert.notNull(type, ErrorCodeConstants.formatIotTcpFrameCodecFactoryCreateMessage2(String.valueOf((Object) (config.getType()))));
        return ReflectUtil.newInstance(type.getCodecClass(), config);
    }

}

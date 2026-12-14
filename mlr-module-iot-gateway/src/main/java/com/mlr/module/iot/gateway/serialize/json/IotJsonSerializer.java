package com.mlr.module.iot.gateway.serialize.json;

import com.mlr.module.iot.gateway.constants.ErrorCodeConstants;

import cn.hutool.core.lang.Assert;
import com.mlr.framework.common.util.json.JsonUtils;
import com.mlr.module.iot.core.enums.IotSerializeTypeEnum;
import com.mlr.module.iot.core.mq.message.IotDeviceMessage;
import com.mlr.module.iot.gateway.serialize.IotMessageSerializer;

/**
 * JSON 格式的消息序列化器
 *
 * 直接使用 JsonUtils 序列化/反序列化 {@link IotDeviceMessage}，不包装额外字段
 *
 * @author 芋道源码
 */
public class IotJsonSerializer implements IotMessageSerializer {

    @Override
    public IotSerializeTypeEnum getType() {
        return IotSerializeTypeEnum.JSON;
    }

    @Override
    public byte[] serialize(IotDeviceMessage message) {
        Assert.notNull(message, ErrorCodeConstants.IOT_BINARY_SERIALIZER_SERIALIZE_MESSAGE);
        return JsonUtils.toJsonByte(message);
    }

    @Override
    public IotDeviceMessage deserialize(byte[] bytes) {
        Assert.notNull(bytes, ErrorCodeConstants.IOT_BINARY_SERIALIZER_DESERIALIZE_MESSAGE);
        IotDeviceMessage message = JsonUtils.parseObject(bytes, IotDeviceMessage.class);
        Assert.notNull(message, ErrorCodeConstants.IOT_JSON_SERIALIZER_DESERIALIZE_MESSAGE);
        return message;
    }

}

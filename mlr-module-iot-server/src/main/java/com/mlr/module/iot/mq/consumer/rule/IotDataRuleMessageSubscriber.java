package com.mlr.module.iot.mq.consumer.rule;

import com.mlr.module.iot.framework.tenant.IotTenantUtils;
import com.mlr.module.iot.core.messagebus.core.IotMessageBus;
import com.mlr.module.iot.core.messagebus.core.IotMessageSubscriber;
import com.mlr.module.iot.core.mq.message.IotDeviceMessage;
import com.mlr.module.iot.service.rule.data.IotDataRuleService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 针对 {@link IotDeviceMessage} 的消费者，处理数据流转
 *
 * @author 芋道源码
 */
@Component
@Slf4j
public class IotDataRuleMessageSubscriber implements IotMessageSubscriber<IotDeviceMessage> {

    @Resource
    private IotDataRuleService dataRuleService;

    @Resource
    private IotMessageBus messageBus;

    @PostConstruct
    public void init() {
        messageBus.register(this);
    }

    @Override
    public String getTopic() {
        return IotDeviceMessage.MESSAGE_BUS_DEVICE_MESSAGE_TOPIC;
    }

    @Override
    public String getGroup() {
        return "iot_data_rule_consumer";
    }

    @Override
    public void onMessage(IotDeviceMessage message) {
        IotTenantUtils.execute(message.getTenantId(), () -> dataRuleService.executeDataRule(message));
    }

}

package com.mlr.module.iot.service.monitor;

import com.mlr.module.iot.dal.mysql.monitor.IotMonitorNoticeDeliveryMapper;
import com.mlr.module.iot.dal.mysql.monitor.IotMonitorNoticeDeliveryMapper.Delivery;
import com.mlr.module.iot.framework.tenant.IotTenantUtils;
import com.mlr.module.system.api.notify.IotMonitorNoticeApi;
import com.mlr.module.system.api.notify.dto.IotMonitorNoticeReqDTO;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.math.NumberUtils;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

/** 按通知记录所属租户投递给 System，外部重试始终携带原事件编号。 */
@Service
@Validated
@Slf4j
public class IotMonitorNoticeDeliveryServiceImpl implements IotMonitorNoticeDeliveryService {

    @Resource
    private IotMonitorNoticeDeliveryMapper deliveries;
    @Resource
    private IotMonitorNoticeApi notices;

    @Override
    public void deliverPending() {
        // 先提交数据库领取，再逐条发起远程调用，供应商延迟不会持有数据库行锁。
        deliveries.claim().forEach(this::dispatch);
    }

    private void dispatch(Delivery delivery) {
        try {
            // 每次实际发送前读取对象当前归属，避免用批量领取时的过期数据核对接收资格。
            var target = deliveries.selectTarget(delivery.getTenantId(), delivery.getTargetType(),
                    delivery.getTargetId());
            boolean accepted = false;
            if (target != null) {
                // 历史系统账号可能登记非数字标识，只有真实后台编号用于本人范围判断。
                var request = new IotMonitorNoticeReqDTO(delivery.getEventId(), delivery.getTargetType(),
                        delivery.getTargetId(), target.getDeptId(), NumberUtils.toLong(target.getCreator(), 0L),
                        delivery.getRecipientId(), delivery.getChannel(), shortContent(delivery.getContent()));
                accepted = Boolean.TRUE.equals(IotTenantUtils.executeAndUnwrap(
                        delivery.getTenantId(), () -> notices.send(request).getCheckedData()));
            }
            deliveries.finish(delivery, accepted ? "ACCEPTED" : "SKIPPED");
        } catch (RuntimeException ex) {
            // 超时也可能已被 System 接受，重试沿用原编号，过期租约不能写回。
            deliveries.postpone(delivery);
            log.warn("监管通知事件 {} 渠道 {} 暂未确认，第 {} 次投递，异常 {}",
                    delivery.getEventId(), delivery.getChannel(), delivery.getAttempts(),
                    ex.getClass().getSimpleName());
        }
    }

    // 先保留发生时间和设备名，过长的属性变化只截取外发摘要，完整正文留在原事件中。
    private static String shortContent(String content) {
        if (content.length() <= 1000) {
            return content;
        }
        int end = Character.isHighSurrogate(content.charAt(998)) ? 998 : 999;
        return content.substring(0, end) + "…";
    }

}

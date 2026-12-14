package com.mlr.module.iot.service.notice;

import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.controller.admin.monitornotice.vo.MonitorNoticePropertyRespVO;
import com.mlr.module.iot.controller.admin.monitornotice.vo.MonitorNoticeRespVO;
import com.mlr.module.iot.controller.admin.monitornotice.vo.MonitorNoticeSaveReqVO;
import com.mlr.module.iot.dal.mysql.notice.MonitorNoticeConfigMapper;
import com.mlr.module.iot.enums.notice.MonitorNoticeTarget;
import com.mlr.module.iot.enums.thingmodel.IotThingModelTypeEnum;
import com.mlr.module.iot.service.device.IotDeviceService;
import com.mlr.module.iot.service.thingmodel.IotThingModelService;
import com.mlr.module.iot.service.video.channel.VideoChannelService;
import com.mlr.module.iot.service.video.device.VideoDeviceService;
import com.mlr.module.system.api.notify.IotMonitorNoticeApi;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.mlr.framework.common.exception.enums.GlobalErrorCodeConstants.FORBIDDEN;
import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.invalidParamException;

/** 统一处理三类档案的监管设置，复用对象详情的数据范围及 System 的实际接收资格。 */
@Service
public class MonitorNoticeConfigServiceImpl implements MonitorNoticeConfigService {
    private static final Set<String> CHANNELS = Set.of("INBOX", "SMS", "APP");

    @Resource private MonitorNoticeConfigMapper configs;
    @Resource private IotDeviceService devices;
    @Resource private VideoDeviceService videoDevices;
    @Resource private VideoChannelService videoChannels;
    @Resource private IotThingModelService models;
    @Resource private IotMonitorNoticeApi recipients;

    @Override
    public MonitorNoticeRespVO get(MonitorNoticeTarget type, Long id) {
        Long product = visibleProduct(type, id);
        requireAccess(type, id, List.of());
        MonitorNoticeRespVO result = configs.get(TenantContextHolder.getRequiredTenantId(), type, id);
        result.setAvailableProperties(properties(product));
        return result;
    }

    @Override
    public void save(MonitorNoticeSaveReqVO config) {
        MonitorNoticeTarget type = config.getTargetType();
        Long product = visibleProduct(type, config.getTargetId());
        config.setOnlineChannels(channels(config.getOnlineChannels()));
        config.setOfflineChannels(channels(config.getOfflineChannels()));
        config.setDataChannels(channels(config.getDataChannels()));
        config.setRecipientIds(config.getRecipientIds().stream().distinct().toList());
        config.setPropertyKeys(config.getPropertyKeys().stream().distinct().toList());
        boolean enabled = !config.getOnlineChannels().isEmpty() || !config.getOfflineChannels().isEmpty()
                || !config.getDataChannels().isEmpty();
        if (enabled && config.getRecipientIds().isEmpty()) {
            throw invalidParamException("启用监管通知时请选择接收人");
        }
        if (config.getDataChannels().isEmpty()) {
            config.setPropertyKeys(List.of());
        } else {
            List<String> available = properties(product).stream().map(MonitorNoticePropertyRespVO::getKey).toList();
            if (config.getPropertyKeys().isEmpty() || !available.containsAll(config.getPropertyKeys())) {
                throw invalidParamException("请选择当前设备支持的上报属性");
            }
        }
        // 保存时复核接收资格，派发前再次核验，组织或权限调整后立即生效。
        requireAccess(type, config.getTargetId(), enabled ? config.getRecipientIds() : List.of());
        configs.save(TenantContextHolder.getRequiredTenantId(), config);
    }

    private List<String> channels(List<String> values) {
        if (!CHANNELS.containsAll(values)) {
            throw invalidParamException("通知渠道无效");
        }
        return values.stream().distinct().toList();
    }

    private Long visibleProduct(MonitorNoticeTarget type, Long id) {
        return switch (type) {
            case DEVICE -> devices.validateDeviceExists(id).getProductId();
            case VIDEO_DEVICE -> {
                videoDevices.getDevice(id);
                yield null;
            }
            case VIDEO_CHANNEL -> {
                videoChannels.getChannel(id);
                yield null;
            }
        };
    }

    private List<MonitorNoticePropertyRespVO> properties(Long product) {
        if (product == null) {
            return List.of();
        }
        return models.getThingModelListByProductIdAndType(product, IotThingModelTypeEnum.PROPERTY.getType())
                .stream().map(model -> new MonitorNoticePropertyRespVO(model.getIdentifier(), model.getName())).toList();
    }

    private void requireAccess(MonitorNoticeTarget type, Long id, List<Long> selected) {
        Map<String, Object> owner = configs.getOwnership(TenantContextHolder.getRequiredTenantId(), type, id);
        Long dept = (Long) owner.get("dept_id");
        // 历史设备创建人可能是系统标识，只把有效的数字账号用于“仅本人”范围校验。
        Long creator = org.apache.commons.lang3.math.NumberUtils.toLong(String.valueOf(owner.get("creator")), 0);
        Long operator = SecurityFrameworkUtils.getLoginUserId();
        if (operator == null || !Boolean.TRUE.equals(recipients.canReceive(type.name(), dept, creator, operator).getCheckedData())) {
            throw exception(FORBIDDEN);
        }
        for (Long user : selected) {
            if (!user.equals(operator) && !Boolean.TRUE.equals(recipients.canReceive(type.name(), dept, creator, user).getCheckedData())) {
                throw invalidParamException("所选接收人无权查看此设备或账号未启用");
            }
        }
    }

    @Override
    public Map<Long, List<String>> getTypes(MonitorNoticeTarget type, Collection<Long> ids) {
        return configs.getTypes(TenantContextHolder.getRequiredTenantId(), type, ids);
    }
}

package com.mlr.module.iot.dal.mysql.video.device;

import com.mlr.module.iot.enums.notice.MonitorNoticeTarget;

import com.mlr.module.iot.dal.mysql.notice.MonitorNoticeFilter;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO;
import com.mlr.module.iot.controller.admin.video.device.vo.VideoDevicePageReqVO;
import org.apache.ibatis.annotations.Mapper;

import java.time.LocalDateTime;
/** 视频设备访问，使用框架逻辑删除并明确限定当前租户。 */
@Mapper
public interface VideoDeviceMapper extends BaseMapperX<VideoDeviceDO> {
    /** 在当前事务中锁定活动对象；关联创建和父删除共用此锁。 */
    default VideoDeviceDO selectForUpdate(Long id) {
        return selectOne(new LambdaQueryWrapperX<VideoDeviceDO>()
            .eq(VideoDeviceDO::getId, id).eq(VideoDeviceDO::getTenantId, TenantContextHolder.getRequiredTenantId()).last("FOR UPDATE"));
    }
    /** 锁定档案后更新归属列，目录同步和普通档案保存各自只写自身字段。 */
    default void updateDepartment(Long id, Long deptId) {
        update(null, new LambdaUpdateWrapper<VideoDeviceDO>()
                .eq(VideoDeviceDO::getId, id)
                .eq(VideoDeviceDO::getTenantId, TenantContextHolder.getRequiredTenantId())
                .set(VideoDeviceDO::getDeptId, deptId)
                .set(VideoDeviceDO::getUpdater, String.valueOf(SecurityFrameworkUtils.getLoginUserId()))
                .set(VideoDeviceDO::getUpdateTime, LocalDateTime.now()));
    }

    /** 分页读取当前租户活动记录。 */
    default PageResult<VideoDeviceDO> selectPage(VideoDevicePageReqVO req) {
        return selectPage(req, MonitorNoticeFilter.<VideoDeviceDO>query(
                MonitorNoticeTarget.VIDEO_DEVICE, req.getNoticeFilter())
            .eq(VideoDeviceDO::getTenantId, TenantContextHolder.getRequiredTenantId())
            .likeIfPresent(VideoDeviceDO::getName, req.getName())
            .and(org.springframework.util.StringUtils.hasText(req.getKeyword()), q -> q
                    .like(VideoDeviceDO::getName, req.getKeyword()).or()
                    .like(VideoDeviceDO::getGbDeviceId, req.getKeyword()))
            .eqIfPresent(VideoDeviceDO::getOnline, req.getOnline())
            .eqIfPresent(VideoDeviceDO::getAsMessageChannel, req.getAsMessageChannel())
            .likeIfPresent(VideoDeviceDO::getGbDeviceId, req.getGbDeviceId())
            .eqIfPresent(VideoDeviceDO::getMediaServerId, req.getMediaServerId())
            .orderByDesc(VideoDeviceDO::getId));
    }
    /** 统计当前租户活动引用。 */
    /**
     * 统计引用该媒体节点的活动设备数。
     *
     * <p>媒体节点是平台共享资源，删除前必须跨租户统计引用，因此这里不加显式租户条件；
     * 调用方在 {@code IotTenantUtils.executeIgnore} 中调用即可统计全平台，普通调用仍受租户拦截器约束。
     */
    default Long countByMediaServerId(Long id) {
        return selectCount(new LambdaQueryWrapperX<VideoDeviceDO>().eq(VideoDeviceDO::getMediaServerId, id));
    }

    /** 当前租户设备数；在线参数为空时统计全部。 */
    default Long countByOnline(Boolean online) {
        LambdaQueryWrapperX<VideoDeviceDO> query = new LambdaQueryWrapperX<VideoDeviceDO>()
            .eq(VideoDeviceDO::getTenantId, TenantContextHolder.getRequiredTenantId());
        if (online != null) query.eq(VideoDeviceDO::getOnline, online);
        return selectCount(query);
    }
}

package com.mlr.module.iot.dal.mysql.video.channel;

import com.mlr.module.iot.enums.notice.MonitorNoticeTarget;

import com.mlr.module.iot.dal.mysql.notice.MonitorNoticeFilter;
import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO;
import com.mlr.module.iot.controller.admin.video.channel.vo.VideoChannelPageReqVO;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.apache.ibatis.annotations.Mapper;

import java.time.LocalDateTime;
/** 视频通道访问，使用框架逻辑删除并明确限定当前租户。 */
@Mapper
public interface VideoChannelMapper extends BaseMapperX<VideoChannelDO> {

    /** 按设备档案主键统计当前租户的有效通道，沿用通道列表的数据权限与逻辑删除规则。 */
    default java.util.Map<Long, Long> countByDeviceIds(java.util.List<Long> deviceIds) {
        if (deviceIds.isEmpty()) return java.util.Map.of();
        var query = new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<VideoChannelDO>()
                .select("device_id", "COUNT(*) AS channel_count")
                .eq("tenant_id", TenantContextHolder.getRequiredTenantId())
                .in("device_id", deviceIds)
                .groupBy("device_id");
        java.util.Map<Long, Long> counts = new java.util.HashMap<>();
        selectMaps(query).forEach(row -> counts.put(
                ((Number) row.get("device_id")).longValue(), ((Number) row.get("channel_count")).longValue()));
        return counts;
    }

    /** 只更新封面；通道可清空字段采用ALWAYS策略，不能用稀疏实体updateById误清设备关联。 */
    @org.apache.ibatis.annotations.Update("""
        UPDATE iot_video_channel SET snapshot_url = #{url}, snapshot_time = #{time},
            update_time = #{time}, updater = #{updater}
        WHERE id = #{id} AND tenant_id = #{tenantId} AND deleted = 0
        """)
    int updateSnapshot(@org.apache.ibatis.annotations.Param("id") Long id,
                       @org.apache.ibatis.annotations.Param("tenantId") Long tenantId,
                       @org.apache.ibatis.annotations.Param("url") String url,
                       @org.apache.ibatis.annotations.Param("time") java.time.LocalDateTime time,
                       @org.apache.ibatis.annotations.Param("updater") String updater);

    /** 锁定档案后更新归属列，目录同步和普通档案保存各自只写自身字段。 */
    default void updateDepartment(Long id, Long deptId) {
        update(null, new LambdaUpdateWrapper<VideoChannelDO>()
                .eq(VideoChannelDO::getId, id)
                .eq(VideoChannelDO::getTenantId, TenantContextHolder.getRequiredTenantId())
                .set(VideoChannelDO::getDeptId, deptId)
                .set(VideoChannelDO::getUpdater, String.valueOf(SecurityFrameworkUtils.getLoginUserId()))
                .set(VideoChannelDO::getUpdateTime, LocalDateTime.now()));
    }

    /** 将已确认的设备部门补给当前租户下归属为空的活动通道，保留已有通道归属。 */
    default void inheritUnassignedDeviceDepartment(Long deviceId, Long deptId) {
        update(null, new LambdaUpdateWrapper<VideoChannelDO>()
                .eq(VideoChannelDO::getTenantId, TenantContextHolder.getRequiredTenantId())
                .eq(VideoChannelDO::getDeviceId, deviceId)
                .isNull(VideoChannelDO::getDeptId)
                .set(VideoChannelDO::getDeptId, deptId)
                .set(VideoChannelDO::getUpdater, String.valueOf(SecurityFrameworkUtils.getLoginUserId()))
                .set(VideoChannelDO::getUpdateTime, LocalDateTime.now()));
    }

    /** 在当前事务中锁定活动对象；关联创建和父删除共用此锁。 */
    default VideoChannelDO selectForUpdate(Long id) {
        return selectOne(new LambdaQueryWrapperX<VideoChannelDO>()
            .eq(VideoChannelDO::getId, id).eq(VideoChannelDO::getTenantId, TenantContextHolder.getRequiredTenantId()).last("FOR UPDATE"));
    }

    default int updateOrganization(Long channelId, boolean group, Long organizationId) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        return update(null, new LambdaUpdateWrapper<VideoChannelDO>()
            .eq(VideoChannelDO::getTenantId, TenantContextHolder.getRequiredTenantId())
            .eq(VideoChannelDO::getId, channelId)
            .set(group ? VideoChannelDO::getGroupId : VideoChannelDO::getRegionId, organizationId)
            .set(VideoChannelDO::getUpdateTime, LocalDateTime.now())
            .set(userId != null, VideoChannelDO::getUpdater, String.valueOf(userId)));
    }
    /** 与运行时预览条件一致，国标编码第 11 至 13 位为 137 的通道只能输出声音。 */
    String RECORDABLE_CHANNEL = "source_type = 'GB28181' AND device_id IS NOT NULL "
            + "AND (channel_type IS NULL OR channel_type = 'CHANNEL') "
            + "AND (parental IS NULL OR parental = false) AND (sub_count IS NULL OR sub_count <= 0) "
            + "AND source_channel_id NOT LIKE '__________137_______'";

    /** 父设备编码告警只能归到唯一视频通道，读取两行即可判断是否存在歧义。 */
    default VideoChannelDO selectOnlyVideoChannel(Long deviceId) {
        var candidates = selectList(new LambdaQueryWrapperX<VideoChannelDO>()
                .eq(VideoChannelDO::getTenantId, TenantContextHolder.getRequiredTenantId())
                .eq(VideoChannelDO::getDeviceId, deviceId)
                .apply(RECORDABLE_CHANNEL)
                .last("LIMIT 2"));
        return candidates.size() == 1 ? candidates.get(0) : null;
    }

    /** 分页读取当前租户活动记录。 */
    default PageResult<VideoChannelDO> selectPage(VideoChannelPageReqVO req) {
        return selectPage(req, MonitorNoticeFilter.<VideoChannelDO>query(
                MonitorNoticeTarget.VIDEO_CHANNEL, req.getNoticeFilter())
            .eq(VideoChannelDO::getTenantId, TenantContextHolder.getRequiredTenantId())
            .likeIfPresent(VideoChannelDO::getName, req.getName())
            .and(org.springframework.util.StringUtils.hasText(req.getKeyword()), q -> q
                    .like(VideoChannelDO::getName, req.getKeyword()).or()
                    .like(VideoChannelDO::getGbChannelId, req.getKeyword()).or()
                    .like(VideoChannelDO::getSourceChannelId, req.getKeyword()))
            .and(org.springframework.util.StringUtils.hasText(req.getParentCode()), q -> q
                    .eq(VideoChannelDO::getParentChannelCode, req.getParentCode()).or()
                    .eq(VideoChannelDO::getGbParentId, req.getParentCode()))
            .eqIfPresent(VideoChannelDO::getOnline, req.getOnline())
            .likeIfPresent(VideoChannelDO::getGbChannelId, req.getGbChannelId())
            .eqIfPresent(VideoChannelDO::getDeviceId, req.getDeviceId())
            .eqIfPresent(VideoChannelDO::getGroupId, req.getGroupId())
            .eqIfPresent(VideoChannelDO::getRegionId, req.getRegionId())
            .eqIfPresent(VideoChannelDO::getRecordPlanId, req.getRecordPlanId())
            .eqIfPresent(VideoChannelDO::getSourceType, req.getSourceType())
            // 老版本目录记录可能没有 parental，用分类字段一并识别。
            .and(Boolean.TRUE.equals(req.getDirectory()), q -> q
                    .eq(VideoChannelDO::getParental, true).or()
                    .gt(VideoChannelDO::getSubCount, 0).or()
                    .in(VideoChannelDO::getChannelType, "CIVIL_CODE", "BUSINESS_GROUP", "VIRTUAL_GROUP"))
            .and(Boolean.FALSE.equals(req.getDirectory()), q -> q
                    .and(a -> a.eq(VideoChannelDO::getParental, false).or().isNull(VideoChannelDO::getParental))
                    .and(a -> a.le(VideoChannelDO::getSubCount, 0).or().isNull(VideoChannelDO::getSubCount))
                    .and(a -> a.eq(VideoChannelDO::getChannelType, "CHANNEL").or().isNull(VideoChannelDO::getChannelType)))
            // 「未分配」是运维要单独捞出来处理的一类，不能只靠「等于某个组织」表达。
            .isNull(Boolean.TRUE.equals(req.getGroupUnassigned()), VideoChannelDO::getGroupId)
            .isNull(Boolean.TRUE.equals(req.getRegionUnassigned()), VideoChannelDO::getRegionId)
            .isNull(Boolean.TRUE.equals(req.getRecordPlanUnassigned()), VideoChannelDO::getRecordPlanId)
            .apply(Boolean.TRUE.equals(req.getRecordPlanUnassigned()), RECORDABLE_CHANNEL)
            .orderByDesc(VideoChannelDO::getId));
    }
    /** 统计当前租户活动引用。 */
    default Long countByDeviceId(Long id) {
        return selectCount(new LambdaQueryWrapperX<VideoChannelDO>().eq(VideoChannelDO::getDeviceId, id)
            .eq(VideoChannelDO::getTenantId, TenantContextHolder.getRequiredTenantId()));
    }
    /**
     * 批量设置通道的录像计划；计划为空表示解除关联。
     *
     * <p>限定当前租户，别的租户的通道即使编号传进来也不动。
     *
     * @return 实际改动的通道数
     */
    default int updateRecordPlan(java.util.Collection<Long> channelIds, Long recordPlanId) {
        if (channelIds == null || channelIds.isEmpty()) return 0;
        return update(null, planUpdate(recordPlanId).in(VideoChannelDO::getId, channelIds));
    }

    /** 设备级批量添加跨分页生效，更新时仍须未分配，避免覆盖并发设置。 */
    default int assignDevicePlan(java.util.Collection<Long> devices, Long planId) {
        if (devices == null || devices.isEmpty()) return 0;
        return update(null, planUpdate(java.util.Objects.requireNonNull(planId))
                .in(VideoChannelDO::getDeviceId, devices).isNull(VideoChannelDO::getRecordPlanId));
    }

    /** 整场设置沿用当前用户的数据范围，排除目录和纯音频输出。 */
    default int updateRecordPlanForAll(Long recordPlanId) {
        return update(null, planUpdate(java.util.Objects.requireNonNull(recordPlanId)));
    }

    /** 解除关联也允许清理历史上误绑的非视频通道。 */
    default int clearRecordPlan(Long recordPlanId) {
        return update(null, planUpdate(null).eq(VideoChannelDO::getRecordPlanId, recordPlanId));
    }

    /** 通道多个字段采用 ALWAYS 策略，稀疏实体会清空设备、分组等档案，只能显式更新关联和审计列。 */
    private static LambdaUpdateWrapper<VideoChannelDO> planUpdate(Long planId) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        var update = new LambdaUpdateWrapper<VideoChannelDO>()
                .eq(VideoChannelDO::getTenantId, TenantContextHolder.getRequiredTenantId())
                .set(VideoChannelDO::getRecordPlanId, planId)
                .set(VideoChannelDO::getUpdateTime, LocalDateTime.now())
                .set(userId != null, VideoChannelDO::getUpdater, String.valueOf(userId));
        if (planId != null) {
            update.apply(RECORDABLE_CHANNEL);
        }
        return update;
    }

    /** 某台设备下全部通道的编号；按设备整体配录像计划时用。 */
    default java.util.List<Long> selectIdsByDeviceIds(java.util.Collection<Long> deviceIds) {
        if (deviceIds == null || deviceIds.isEmpty()) return java.util.List.of();
        return selectList(new LambdaQueryWrapperX<VideoChannelDO>()
            .eq(VideoChannelDO::getTenantId, TenantContextHolder.getRequiredTenantId())
            .in(VideoChannelDO::getDeviceId, deviceIds))
            .stream().map(VideoChannelDO::getId).toList();
    }

    /** 统计当前租户活动引用。 */
    default Long countByRecordPlanId(Long id) {
        return selectCount(new LambdaQueryWrapperX<VideoChannelDO>().eq(VideoChannelDO::getRecordPlanId, id)
            .eq(VideoChannelDO::getTenantId, TenantContextHolder.getRequiredTenantId()));
    }
    /** 子目录：按上级目录编码查同租户通道，目录树按编码而不是主键组织。 */
    default java.util.List<VideoChannelDO> selectByParentCode(String parentCode) {
        return selectList(new LambdaQueryWrapperX<VideoChannelDO>()
            .eq(VideoChannelDO::getTenantId, TenantContextHolder.getRequiredTenantId())
            .and(q -> q.eq(VideoChannelDO::getParentChannelCode, parentCode)
                    .or().eq(VideoChannelDO::getGbParentId, parentCode))
            .orderByAsc(VideoChannelDO::getSourceChannelId));
    }

    /** 挂在某个组织下的通道；组织主键为空表示查未挂接的。 */
    default java.util.List<VideoChannelDO> selectByMount(String kind, Long organizationId) {
        return selectList(new LambdaQueryWrapperX<VideoChannelDO>()
            .eq(VideoChannelDO::getTenantId, TenantContextHolder.getRequiredTenantId())
            .eq("GROUP".equals(kind) ? VideoChannelDO::getGroupId : VideoChannelDO::getRegionId, organizationId)
            .orderByAsc(VideoChannelDO::getId));
    }

    /** 挂接了组织的全部通道，用于核对挂接指向的组织是否还在。 */
    default java.util.List<VideoChannelDO> selectMounted(String kind) {
        return selectList(new LambdaQueryWrapperX<VideoChannelDO>()
            .eq(VideoChannelDO::getTenantId, TenantContextHolder.getRequiredTenantId())
            .isNotNull("GROUP".equals(kind) ? VideoChannelDO::getGroupId : VideoChannelDO::getRegionId)
            .orderByAsc(VideoChannelDO::getId));
    }

    /** 当前租户的通道总数与在线数。 */
    default Long countByOnline(Boolean online) {
        LambdaQueryWrapperX<VideoChannelDO> query = new LambdaQueryWrapperX<VideoChannelDO>()
            .eq(VideoChannelDO::getTenantId, TenantContextHolder.getRequiredTenantId());
        if (online != null) query.eq(VideoChannelDO::getOnline, online);
        return selectCount(query);
    }

    /** 已占用的国标编码后缀，用于生成下一个可用编码。 */
    default java.util.List<VideoChannelDO> selectByCodePrefix(String prefix) {
        return selectList(new LambdaQueryWrapperX<VideoChannelDO>()
            .eq(VideoChannelDO::getTenantId, TenantContextHolder.getRequiredTenantId())
            .likeRight(VideoChannelDO::getSourceChannelId, prefix));
    }

    /** 统计分组或区域关联。 */
    default Long countByOrganizationId(Long id) {
        return selectCount(new LambdaQueryWrapperX<VideoChannelDO>()
            .eq(VideoChannelDO::getTenantId, TenantContextHolder.getRequiredTenantId())
            .and(q -> q.eq(VideoChannelDO::getGroupId, id).or().eq(VideoChannelDO::getRegionId, id)));
    }
}

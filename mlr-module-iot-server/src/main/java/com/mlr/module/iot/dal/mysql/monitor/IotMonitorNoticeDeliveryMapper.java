package com.mlr.module.iot.dal.mysql.monitor;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/** 监管通知投递账本的原子领取和写回，仅供后台任务使用。 */
@Mapper
@InterceptorIgnore(tenantLine = "true", dataPermission = "true")
public interface IotMonitorNoticeDeliveryMapper {

    /** 跨租户领取已到期记录，并在同一语句中登记有时限的租约，避免多实例同时发送。 */
    @Select(value = """
            WITH pending AS (
                SELECT event_id, recipient_id, channel FROM iot_monitor_notice_delivery
                WHERE status='PENDING' AND next_attempt_at<=now()
                ORDER BY next_attempt_at,event_id LIMIT 32 FOR UPDATE SKIP LOCKED
            ), claimed AS (
                UPDATE iot_monitor_notice_delivery d SET attempts=d.attempts+1,
                    next_attempt_at=now()+interval '3 minutes'
                FROM pending p WHERE (d.event_id,d.recipient_id,d.channel)=(p.event_id,p.recipient_id,p.channel)
                RETURNING d.*
            ) SELECT e.tenant_id,e.id AS event_id,e.target_type,e.target_id,c.recipient_id,c.channel,e.content,
                 c.attempts
            FROM claimed c JOIN iot_monitor_notice_event e ON c.event_id=e.id
            ORDER BY e.id,c.recipient_id,c.channel
            """, affectData = true)
    List<Delivery> claim();

    /** 根据投递记录的已知租户和对象标识查最新归属，供 System 重新核验收件资格。 */
    @Select("""
            SELECT dept_id,creator FROM iot_monitor_notice_target
            WHERE tenant_id=#{tenantId} AND target_type=#{targetType} AND target_id=#{targetId}
            """)
    Target selectTarget(@Param("tenantId") long tenantId, @Param("targetType") String targetType,
                        @Param("targetId") long targetId);

    /** 事件编号为全表主键，写回仅更新指定用户、渠道和仍有效的领取轮次。 */
    @Update("""
            UPDATE iot_monitor_notice_delivery SET status=#{status}
            WHERE event_id=#{row.eventId} AND recipient_id=#{row.recipientId}
              AND channel=#{row.channel} AND attempts=#{row.attempts}
            """)
    int finish(@Param("row") Delivery row, @Param("status") String status);

    /** 结果不确定时保留原投递编号，只推迟仍在本轮租约内的待投递记录。 */
    @Update("""
            UPDATE iot_monitor_notice_delivery
            SET next_attempt_at=now()+interval '10 seconds'*least(attempts,30)
            WHERE event_id=#{row.eventId} AND recipient_id=#{row.recipientId}
              AND channel=#{row.channel} AND attempts=#{row.attempts} AND status='PENDING'
            """)
    int postpone(@Param("row") Delivery row);

    /** 一次批量领取返回的投递键、所属对象、正文和租约轮次。 */
    @Data
    class Delivery {
        private long tenantId;
        private long eventId;
        private String targetType;
        private long targetId;
        private long recipientId;
        private String channel;
        private String content;
        private int attempts;
    }

    /** 投递时设备或平台当前登记的归属部门和创建人。 */
    @Data
    class Target {
        private Long deptId;
        private String creator;
    }

}

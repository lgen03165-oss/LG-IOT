package com.mlr.module.iot.dal.mysql.access;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 在同一数据库中协调节点租约和发布回执，所有服务副本使用同一时钟。 */
@Mapper
public interface IotAccessNodeLeaseMapper {

    /** 只有当前持有者或在旧周期过期后到达的新实例可以占用节点。 */
    @Insert("""
            INSERT INTO iot_access_node_lease (node_code, instance_id, expires_at)
            VALUES (#{node}, #{instance}, clock_timestamp() + #{leaseMillis} * interval '1 millisecond')
            ON CONFLICT (node_code) DO UPDATE
               SET instance_id = EXCLUDED.instance_id,
                   expires_at = clock_timestamp() + #{leaseMillis} * interval '1 millisecond'
             WHERE iot_access_node_lease.instance_id = EXCLUDED.instance_id
                OR iot_access_node_lease.expires_at <= clock_timestamp()
            """)
    int acquire(@Param("node") String node, @Param("instance") String instance,
                @Param("leaseMillis") long leaseMillis);

    /** 释放调用实例持有的节点，过期或已换主时忽略旧请求。 */
    @Update("""
            UPDATE iot_access_node_lease SET expires_at = clock_timestamp()
             WHERE node_code = #{node} AND instance_id = #{instance} AND expires_at > clock_timestamp()
            """)
    int release(@Param("node") String node, @Param("instance") String instance);

    /** 判断最近一次运行状态是否仍属于有效的实例，查询不持有租约锁。 */
    @Select("""
            SELECT EXISTS (SELECT 1 FROM iot_access_node_lease
                            WHERE node_code = #{node} AND instance_id = #{instance}
                              AND expires_at > clock_timestamp())
            """)
    boolean isCurrent(@Param("node") String node, @Param("instance") String instance);

    /** 回执事务先锁租约，再变更设备占用，防止交接期间旧回执释放设备。 */
    @Select("""
            SELECT instance_id FROM iot_access_node_lease
             WHERE node_code = #{node} AND instance_id = #{instance} AND expires_at > clock_timestamp()
             FOR UPDATE
            """)
    String lockCurrent(@Param("node") String node, @Param("instance") String instance);

    /** 独立心跳只更新尚未过期的当前实例，不能接管或复活租约。 */
    @Update("""
            UPDATE iot_access_node_lease
               SET expires_at = clock_timestamp() + #{leaseMillis} * interval '1 millisecond'
             WHERE node_code = #{node} AND instance_id = #{instance} AND expires_at > clock_timestamp()
            """)
    int renew(@Param("node") String node, @Param("instance") String instance,
              @Param("leaseMillis") long leaseMillis);

    /** 按本页可见网关的节点批量核验租约，实例换代后旧回执立即过期。 */
    @Select("""
            <script>
            SELECT instance_id FROM iot_access_node_lease WHERE expires_at > clock_timestamp()
            AND node_code IN
            <foreach collection="nodes" item="node" open="(" separator="," close=")">#{node}</foreach>
            </script>
            """)
    java.util.List<String> activeInstances(@Param("nodes") java.util.Set<String> nodes);
}

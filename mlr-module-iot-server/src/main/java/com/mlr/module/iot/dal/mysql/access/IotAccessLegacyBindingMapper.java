package com.mlr.module.iot.dal.mysql.access;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 维护托管节点的旧 YAML 设备占用，在平台发布前识别重复采集。 */
@Mapper
public interface IotAccessLegacyBindingMapper {

    /** 旧配置登记和平台设备占用共用事务锁，调用方按设备编号升序取锁。 */
    @Select("SELECT 1 FROM pg_advisory_xact_lock(hashtext('iot_access_device'), hashtext(CAST(#{id} AS text)))")
    Integer lockDevice(@Param("id") long id);

    /** 返回此节点登记的旧设备，用于清理已退役的配置。 */
    @Select("SELECT device_id FROM iot_access_legacy_binding WHERE node_code = #{node}")
    List<Long> listNodeDevices(@Param("node") String node);

    /** 返回原端口的全部设备，首次发布必须覆盖整个旧入口。 */
    @Select("SELECT device_id FROM iot_access_legacy_binding WHERE node_code = #{node} AND port = #{port}")
    List<Long> listPortDevices(@Param("node") String node, @Param("port") int port);

    /** 判断设备是否仍由其他节点或端口的旧 YAML 接入。 */
    @Select("""
            SELECT EXISTS (SELECT 1 FROM iot_access_legacy_binding
                            WHERE device_id = #{id} AND (node_code <> #{node} OR port <> #{port}))
            """)
    boolean hasLegacyConflict(@Param("id") long id, @Param("node") String node, @Param("port") int port);

    /** 允许同节点尚未应用的发布等待旧入口接管，其他已归属入口仍互斥。 */
    @Select("""
            SELECT EXISTS (
                SELECT 1 FROM iot_access_device_claim c WHERE c.device_id = #{id}
                   AND NOT EXISTS (
                       SELECT 1 FROM iot_access_gateway g JOIN iot_network_component n
                         ON n.id = g.network_id AND n.tenant_id = g.tenant_id AND n.deleted = 0
                        WHERE g.id = c.gateway_id AND g.tenant_id = c.tenant_id AND g.deleted = 0
                          AND n.node_code = #{node}
                          AND (n.port = #{port} OR g.last_applied_release_id IS NULL)
                   )
            )
            """)
    boolean hasPublishedConflict(@Param("id") long id, @Param("node") String node, @Param("port") int port);

    /** 取得节点租约后，可根据现行 YAML 登记本节点的设备。 */
    @Insert("""
            INSERT INTO iot_access_legacy_binding (device_id, node_code, port)
            VALUES (#{id}, #{node}, #{port})
            ON CONFLICT (device_id) DO UPDATE SET port = EXCLUDED.port
            WHERE iot_access_legacy_binding.node_code = EXCLUDED.node_code
            """)
    int register(@Param("id") long id, @Param("node") String node, @Param("port") int port);

    /** 只有持有节点租约的调用方才能清除该节点的旧绑定。 */
    @Delete("DELETE FROM iot_access_legacy_binding WHERE device_id = #{id} AND node_code = #{node}")
    int remove(@Param("id") long id, @Param("node") String node);
}

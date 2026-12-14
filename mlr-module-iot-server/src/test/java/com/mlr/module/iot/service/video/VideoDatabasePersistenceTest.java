package com.mlr.module.iot.service.video;

import cn.hutool.extra.spring.SpringUtil;
import com.mlr.framework.common.exception.ServiceException;
import com.mlr.framework.mybatis.core.handler.DefaultDBFieldHandler;
import com.mlr.framework.security.core.LoginUser;
import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.framework.tenant.config.TenantProperties;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.framework.tenant.core.db.TenantDatabaseInterceptor;
import com.mlr.module.iot.service.video.device.*;
import com.mlr.module.iot.service.video.channel.*;
import com.mlr.module.iot.service.video.mediaserver.*;
import com.mlr.module.iot.service.video.organization.*;
import com.mlr.module.iot.service.video.recordplan.*;
import com.mlr.module.iot.controller.admin.video.device.vo.*;
import com.mlr.module.iot.controller.admin.video.channel.vo.*;
import com.mlr.module.iot.controller.admin.video.mediaserver.vo.*;
import com.mlr.module.iot.controller.admin.video.organization.vo.*;
import com.mlr.module.iot.controller.admin.video.recordplan.vo.*;
import com.mlr.module.iot.dal.dataobject.video.device.VideoDeviceDO;
import com.mlr.module.iot.dal.mysql.video.device.VideoDeviceMapper;
import com.mlr.module.iot.dal.mysql.video.organization.VideoOrganizationMapper;
import com.mlr.module.iot.dal.mysql.video.recordplan.VideoRecordPlanSlotMapper;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.incrementer.PostgreKeyGenerator;
import com.baomidou.mybatisplus.spring.MybatisSqlSessionFactoryBean;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.annotation.Transactional;
import javax.sql.DataSource;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 独立测试库集成测试（MySQL 或 PostgreSQL）：真实 Mapper、租户拦截器、加密处理器和事务服务。
 * 仅允许指定临时库；每例事务回滚，不启动网关、RPC、Redis 或媒体服务。
 */
@SpringJUnitConfig(VideoDatabasePersistenceTest.Config.class)
@TestPropertySource(properties = "mybatis-plus.encryptor.password=video-test-key16")
@EnabledIfEnvironmentVariable(named = "IOT_VIDEO_TEST_JDBC_URL",
    matches = "jdbc:(?:mysql://127\\.0\\.0\\.1:19386/iot_video_test_20260918|postgresql://[0-9.]+:[0-9]+/iot_app_test)(?:\\?.*)?")
@Transactional
class VideoDatabasePersistenceTest {
    @Configuration
    @EnableTransactionManagement
    @MapperScan({"com.mlr.module.iot.dal.mysql.video", "com.mlr.module.iot.dal.mysql.device"})
    @Import({SpringUtil.class, VideoDeviceServiceImpl.class, VideoChannelServiceImpl.class,
        VideoMediaServerServiceImpl.class, VideoOrganizationServiceImpl.class, VideoRecordPlanServiceImpl.class,
        com.mlr.module.iot.service.video.organization.VideoCivilCodeRegistry.class,
        com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties.class, VideoInsertGuardProbe.class})
    static class Config {
        static boolean isPostgres() {
            String url = System.getenv("IOT_VIDEO_TEST_JDBC_URL");
            return url != null && url.startsWith("jdbc:postgresql:");
        }
        @Bean DataSource dataSource() {
            String url = System.getenv("IOT_VIDEO_TEST_JDBC_URL");
            if (url == null || !url.matches("jdbc:(?:mysql://127\\.0\\.0\\.1:19386/iot_video_test_20260918|postgresql://[0-9.]+:[0-9]+/iot_app_test)(?:\\?.*)?")) {
                throw new IllegalArgumentException("只允许本轮独立本机测试库");
            }
            DriverManagerDataSource ds = new DriverManagerDataSource();
            ds.setDriverClassName(isPostgres() ? "org.postgresql.Driver" : "com.mysql.cj.jdbc.Driver");
            ds.setUrl(url); ds.setUsername(System.getenv("IOT_VIDEO_TEST_DB_USER"));
            ds.setPassword(System.getenv("IOT_VIDEO_TEST_DB_PASSWORD")); return ds;
        }
        @Bean SqlSessionFactory sqlSessionFactory(DataSource ds) throws Exception {
            MybatisSqlSessionFactoryBean bean = new MybatisSqlSessionFactoryBean();
            bean.setDataSource(ds);
            MybatisConfiguration configuration = new MybatisConfiguration();
            configuration.setMapUnderscoreToCamelCase(true);
            bean.setConfiguration(configuration);
            GlobalConfig global = new GlobalConfig();
            // 与框架 MlrMybatisAutoConfiguration 一致：PostgreSQL 按 @KeySequence 取序列，MySQL 用自增。
            GlobalConfig.DbConfig dbConfig = new GlobalConfig.DbConfig().setIdType(isPostgres() ? IdType.INPUT : IdType.AUTO);
            if (isPostgres()) dbConfig.setKeyGenerators(List.of(new PostgreKeyGenerator()));
            global.setDbConfig(dbConfig);
            global.setMetaObjectHandler(new DefaultDBFieldHandler());
            bean.setGlobalConfig(global);
            MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
            interceptor.addInnerInterceptor(new TenantLineInnerInterceptor(new TenantDatabaseInterceptor(new TenantProperties())));
            interceptor.addInnerInterceptor(new PaginationInnerInterceptor());
            bean.setPlugins(interceptor);
            return bean.getObject();
        }
        @Bean PlatformTransactionManager transactionManager(DataSource ds) { return new DataSourceTransactionManager(ds); }
        @Bean JdbcTemplate jdbc(DataSource ds) { return new JdbcTemplate(ds); }
    }
    @Autowired VideoDeviceService deviceService;
    @Autowired VideoChannelService channelService;
    @Autowired VideoMediaServerService mediaServerService;
    @Autowired VideoOrganizationService organizationService;
    @Autowired VideoRecordPlanService recordPlanService;
    @Autowired VideoDeviceMapper deviceMapper;
    @Autowired VideoOrganizationMapper organizationMapper;
    @Autowired VideoRecordPlanSlotMapper slotMapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired com.mlr.module.iot.dal.mysql.device.IotDeviceMapper iotDeviceMapper;
    @BeforeEach void context() {
        assertEquals(16, "video-test-key16".getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
        TenantContextHolder.setTenantId(92001L);
        SecurityFrameworkUtils.setLoginUser(new LoginUser().setId(1L).setUserType(2), new org.springframework.mock.web.MockHttpServletRequest());
    }
    @AfterEach void clear() { TenantContextHolder.clear(); SecurityContextHolder.clearContext(); }
    private VideoDeviceSaveReqVO device(String code) {
        return new VideoDeviceSaveReqVO().setName("MySQL设备").setGbDeviceId(code);
    }
    private Long node() {
        return mediaServerService.createMediaServer(new VideoMediaServerSaveReqVO()
            .setNodeCode("mysql-node").setName("测试节点").setApiHost("127.0.0.1").setStreamHost("127.0.0.1").setHttpPort(8080).setSecret("媒体口令"));
    }
    @Test void tenantPluginHidesForeignRowsAndDeletedRows() {
        Long id = deviceService.createDevice(device("92001000000000000001"));
        TenantContextHolder.setTenantId(92002L);
        assertNull(deviceMapper.selectById(id));
        assertNull(deviceMapper.selectForUpdate(id));
        assertEquals(0L, deviceService.getDevicePage(new VideoDevicePageReqVO()).getTotal());
        assertThrows(ServiceException.class, () -> deviceService.getDevice(id));
        assertThrows(ServiceException.class, () -> deviceService.updateDevice(device("92001000000000000001").setId(id)));
        assertThrows(ServiceException.class, () -> deviceService.deleteDevice(id));
        TenantContextHolder.setTenantId(92001L);
        deviceService.deleteDevice(id);
        assertNull(deviceMapper.selectById(id));
        assertEquals(1, jdbc.queryForObject("SELECT deleted FROM iot_video_device WHERE id=?", Integer.class, id));
    }
    @Test void encryptionAndBlankUpdatePreserveCiphertextAndDetachNode() {
        Long nodeId = node();
        Long id = deviceService.createDevice(device("92001000000000000002").setMediaServerId(nodeId).setSipPassword("设备口令"));
        String ciphertext = jdbc.queryForObject("SELECT sip_password FROM iot_video_device WHERE id=?", String.class, id);
        assertNotEquals("设备口令", ciphertext);
        assertEquals("设备口令", deviceService.getDevice(id).getSipPassword());
        deviceService.updateDevice(device("92001000000000000002").setId(id).setSipPassword(""));
        assertNull(deviceService.getDevice(id).getMediaServerId());
        assertEquals(ciphertext, jdbc.queryForObject("SELECT sip_password FROM iot_video_device WHERE id=?", String.class, id));
        assertNotEquals("媒体口令", jdbc.queryForObject("SELECT secret FROM iot_video_media_server WHERE id=?", String.class, nodeId));
        mediaServerService.updateMediaServer(new VideoMediaServerSaveReqVO().setId(nodeId).setNodeCode("mysql-node")
            .setName("测试节点").setApiHost("127.0.0.1").setStreamHost("127.0.0.1").setSecret(""));
        assertEquals("媒体口令", mediaServerService.getMediaServer(nodeId).getSecret());
        assertNull(mediaServerService.getMediaServer(nodeId).getHttpPort());
    }
    @Test void activeUniqueAllowsThreeDeleteAndRecreateCycles() {
        for (int i = 0; i < 3; i++) {
            Long id = deviceService.createDevice(device("92001000000000000003"));
            deviceService.deleteDevice(id);
        }
        assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM iot_video_device WHERE gb_device_id=?", Integer.class, "92001000000000000003"));
    }
    @Test void channelReferencesCanBeClearedAndParentsAreProtected() {
        Long id = deviceService.createDevice(device("92001000000000000004"));
        Long group = organizationService.create(new VideoOrganizationSaveReqVO().setKind("GROUP").setCode("mysql-group").setName("分组").setSort(0));
        Long plan = recordPlanService.create(new VideoRecordPlanSaveReqVO().setName("计划").setEnabled(true).setSnapshotEnabled(false).setSlots(List.of()));
        VideoChannelSaveReqVO req = new VideoChannelSaveReqVO().setDeviceId(id).setName("测试通道")
            .setSourceChannelId("92001000000000000005").setGbChannelId("92001000000000000005").setGroupId(group).setRecordPlanId(plan);
        Long channel = channelService.createChannel(req);
        assertThrows(ServiceException.class, () -> deviceService.deleteDevice(id));
        channelService.updateChannel(req.setId(channel).setGroupId(null).setRecordPlanId(null));
        assertNull(channelService.getChannel(channel).getGroupId());
        assertNull(channelService.getChannel(channel).getRecordPlanId());
        organizationService.delete(group);
        recordPlanService.delete(plan);
    }
    @Test void rejectsDuplicateGbBindingWithoutChangingEitherChannel() {
        Long source = deviceService.createDevice(device("92001000000000000081"));
        Long target = deviceService.createDevice(device("92001000000000000082"));
        String originalCode = "92001000000000000083";
        String occupiedCode = "92001000000000000084";
        Long original = channelService.createChannel(new VideoChannelSaveReqVO().setDeviceId(source)
                .setName("原通道").setSourceChannelId(originalCode).setGbChannelId(originalCode));
        Long occupied = channelService.createChannel(new VideoChannelSaveReqVO().setDeviceId(target)
                .setName("目标通道").setSourceChannelId(occupiedCode).setGbChannelId(occupiedCode));
        var binding = new com.mlr.module.iot.controller.admin.video.channel.vo.VideoChannelGbBindingReqVO();
        binding.setId(original);
        binding.setDeviceCode("92001000000000000082");
        binding.setChannelCode(occupiedCode);

        assertThrows(ServiceException.class, () -> channelService.bindGb(binding));
        assertEquals(originalCode, channelService.getChannel(original).getSourceChannelId());
        assertEquals(source, channelService.getChannel(original).getDeviceId());
        assertEquals(occupiedCode, channelService.getChannel(occupied).getSourceChannelId());
        assertEquals(target, channelService.getChannel(occupied).getDeviceId());
    }

    @Test void changingMonitorLocationPreservesOtherChannelConfiguration() {
        Long deviceId = deviceService.createDevice(device("92001000000000000004"));
        Long location = organizationService.create(new VideoOrganizationSaveReqVO()
            .setKind("GROUP").setCode("gate").setName("大门").setSort(0));
        Long region = organizationService.create(new VideoOrganizationSaveReqVO()
            .setKind("REGION").setCode("region").setName("区域").setSort(0));
        Long plan = recordPlanService.create(new VideoRecordPlanSaveReqVO()
            .setName("计划").setEnabled(true).setSnapshotEnabled(false).setSlots(List.of()));
        Long channel = channelService.createChannel(new VideoChannelSaveReqVO()
            .setDeviceId(deviceId).setName("入口").setAddress("192.0.2.1")
            .setSourceChannelId("92001000000000000005").setGbChannelId("92001000000000000005")
            .setRegionId(region).setRecordPlanId(plan));
        assertEquals(1, organizationService.mountChannels("GROUP", location, List.of(channel)));
        assertEquals(location, channelService.getChannel(channel).getGroupId());
        assertEquals(region, channelService.getChannel(channel).getRegionId());
        assertEquals(plan, channelService.getChannel(channel).getRecordPlanId());
        assertEquals("192.0.2.1", channelService.getChannel(channel).getAddress());

        assertEquals(1, organizationService.mountChannels("GROUP", null, List.of(channel)));
        assertNull(channelService.getChannel(channel).getGroupId());
        assertEquals(region, channelService.getChannel(channel).getRegionId());
        assertEquals(plan, channelService.getChannel(channel).getRecordPlanId());

        TenantContextHolder.setTenantId(92002L);
        assertThrows(ServiceException.class, () -> organizationService.mountChannels("GROUP", null, List.of(channel)));
    }
    /** 媒体节点是平台共享资源（迁移对照 MED-01）：其他租户可以挂接，不存在的节点不能挂接。 */
    @Test void sharedMediaIsLinkableAcrossTenantsButMissingNodeIsRejected() {
        Long nodeId = node();
        TenantContextHolder.setTenantId(92002L);
        Long id = deviceService.createDevice(device("92002000000000000006").setMediaServerId(nodeId));
        assertEquals(nodeId, deviceService.getDevice(id).getMediaServerId());
        assertThrows(ServiceException.class, () -> deviceService.createDevice(device("92002000000000000008").setMediaServerId(nodeId + 1_000_000L)));
    }
    @Test void organizationParentCanBeClearedAndSourceJsonPersists() {
        Long parent = organizationService.create(new VideoOrganizationSaveReqVO().setKind("REGION").setCode("root").setName("根区域").setSort(0));
        VideoOrganizationSaveReqVO req = new VideoOrganizationSaveReqVO().setKind("REGION").setCode("child").setName("子区域").setSort(0).setParentId(parent);
        Long child = organizationService.create(req);
        organizationService.update(req.setId(child).setParentId(null));
        assertNull(organizationMapper.selectById(child).getParentId());
        Long id = deviceService.createDevice(device("92001000000000000007"));
        VideoDeviceDO value = deviceMapper.selectById(id);
        value.setExtra(Map.of("原字段", "原值")); deviceMapper.updateById(value);
        assertEquals("原值", deviceMapper.selectById(id).getExtra().get("原字段"));
    }

    /** 设备数量统计（首页汇总用）：别名大小写在 PostgreSQL 下会被折成小写，键名必须与之一致。 */
    @Test void deviceCountMapsWorkOnBothDatabases() {
        for (int i = 1; i <= 2; i++) {
            com.mlr.module.iot.dal.dataobject.device.IotDeviceDO d = new com.mlr.module.iot.dal.dataobject.device.IotDeviceDO();
            d.setDeviceName("count_dev_" + i); d.setProductId(92001L); d.setProductKey("countPk"); d.setState(i == 1 ? 1 : 0);
            d.setDeviceSecret("s" + i); d.setTenantId(92001L);
            iotDeviceMapper.insert(d);
        }
        assertEquals(2, iotDeviceMapper.selectDeviceCountMapByProductId().get(92001L));
        assertEquals(1L, iotDeviceMapper.selectDeviceCountGroupByState().get(1));
        if (Config.isPostgres()) {
            // 对照：未加引号的驼峰别名在 PG 下返回小写键——这正是修正前统计汇总空指针的原因
            var row = jdbc.queryForMap("SELECT COUNT(1) AS deviceCount FROM iot_device WHERE tenant_id = ?", 92001L);
            // queryForMap 返回不区分大小写的 Map，要看原始键名
            assertEquals(java.util.Set.of("devicecount"), row.keySet(), row::toString);
        }
    }
}

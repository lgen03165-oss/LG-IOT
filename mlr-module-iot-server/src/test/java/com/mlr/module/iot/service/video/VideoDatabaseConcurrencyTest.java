package com.mlr.module.iot.service.video;

import com.mlr.framework.common.exception.ServiceException;
import com.mlr.framework.security.core.LoginUser;
import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.controller.admin.video.device.vo.VideoDeviceSaveReqVO;
import com.mlr.module.iot.controller.admin.video.channel.vo.VideoChannelSaveReqVO;
import com.mlr.module.iot.controller.admin.video.organization.vo.VideoOrganizationSaveReqVO;
import com.mlr.module.iot.service.video.device.VideoDeviceService;
import com.mlr.module.iot.service.video.channel.VideoChannelService;
import com.mlr.module.iot.service.video.organization.VideoOrganizationService;
import com.mlr.module.iot.dal.mysql.video.device.VideoDeviceMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.dao.ConcurrencyFailureException;
import java.util.UUID;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/** 独立本机数据库并发回归；事务真实提交，测试后只清理本例专属租户的数据。 */
@SpringJUnitConfig(VideoDatabasePersistenceTest.Config.class)
@TestPropertySource(properties = "mybatis-plus.encryptor.password=video-test-key16")
@EnabledIfEnvironmentVariable(named = "IOT_VIDEO_TEST_JDBC_URL",
    matches = "jdbc:(?:mysql://127\\.0\\.0\\.1:19386/iot_video_test_20260918|postgresql://[0-9.]+:[0-9]+/iot_app_test)(?:\\?.*)?")
class VideoDatabaseConcurrencyTest {
    private static final long TENANT = 92991L;
    @Autowired VideoDeviceService devices;
    @Autowired VideoChannelService channels;
    @Autowired VideoOrganizationService organizations;
    @Autowired VideoDeviceMapper deviceMapper;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;
    private ExecutorService pool;

    @BeforeEach void initialize() {
        TenantContextHolder.setTenantId(TENANT);
        SecurityFrameworkUtils.setLoginUser(new LoginUser().setId(1L).setUserType(2), new org.springframework.mock.web.MockHttpServletRequest());
        pool = Executors.newFixedThreadPool(2);
    }
    @AfterEach void cleanup() throws InterruptedException {
        try {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(15, TimeUnit.SECONDS), "并发测试线程必须退出");
            // 仅操作显式白名单本机测试库及本例租户，按外键方向删除测试数据。
            jdbc.update("DELETE FROM iot_video_channel WHERE tenant_id=?", TENANT);
            jdbc.update("UPDATE iot_video_organization SET parent_id=NULL WHERE tenant_id=?", TENANT);
            jdbc.update("DELETE FROM iot_video_organization WHERE tenant_id=?", TENANT);
            jdbc.update("DELETE FROM iot_video_device WHERE tenant_id=?", TENANT);
        } finally { TenantContextHolder.clear(); SecurityContextHolder.clearContext(); }
    }
    private <T> Future<T> submit(Callable<T> action) {
        return pool.submit(() -> {
            TenantContextHolder.setTenantId(TENANT);
            SecurityFrameworkUtils.setLoginUser(new LoginUser().setId(1L).setUserType(2), new org.springframework.mock.web.MockHttpServletRequest());
            try { return action.call(); } finally { TenantContextHolder.clear(); SecurityContextHolder.clearContext(); }
        });
    }
    private static void await(CountDownLatch latch) {
        try { assertTrue(latch.await(10, TimeUnit.SECONDS), "并发协调超时"); }
        catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new AssertionError(ex); }
    }
    @Test @Timeout(30)
    void committedParentDeletionRejectsWaitingChannelCreation() throws Exception {
        Long id = devices.createDevice(new VideoDeviceSaveReqVO().setName("并发设备")
            .setGbDeviceId("92991000000000000001"));
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch creating = new CountDownLatch(1);
        Future<Void> deletion = submit(() -> {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                assertNotNull(deviceMapper.selectForUpdate(id));
                devices.deleteDevice(id);
                locked.countDown();
                await(release);
            });
            return null;
        });
        try {
            await(locked);
            Future<Long> creation = submit(() -> {
                creating.countDown();
                return channels.createChannel(new VideoChannelSaveReqVO().setDeviceId(id).setName("并发通道")
                    .setSourceChannelId("92991000000000000002").setGbChannelId("92991000000000000002"));
            });
            await(creating);
            // 父事务未提交期间，创建不得提前成功或提前失败；不使用固定线程休眠。
            assertThrows(TimeoutException.class, () -> creation.get(250, TimeUnit.MILLISECONDS));
            release.countDown();
            deletion.get(10, TimeUnit.SECONDS);
            ExecutionException failure = assertThrows(ExecutionException.class, () -> creation.get(10, TimeUnit.SECONDS));
            assertInstanceOf(ServiceException.class, failure.getCause());
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM iot_video_channel WHERE tenant_id=? AND device_id=? AND deleted=0", Integer.class, TENANT, id));
            assertEquals(1, jdbc.queryForObject("SELECT deleted FROM iot_video_device WHERE id=?", Integer.class, id));
        } finally { release.countDown(); }
    }
    private VideoOrganizationSaveReqVO organization(String code) {
        return new VideoOrganizationSaveReqVO().setKind("GROUP").setCode(code).setName(code).setSort(0);
    }
    @Test @Timeout(30)
    void reciprocalConcurrentMovesCannotCreateCycle() throws Exception {
        String suffix = UUID.randomUUID().toString();
        VideoOrganizationSaveReqVO first = organization("a-" + suffix);
        VideoOrganizationSaveReqVO second = organization("b-" + suffix);
        Long a = organizations.create(first);
        Long b = organizations.create(second);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<Boolean> moveA = () -> move(first.setId(a).setParentId(b), ready, start);
        Callable<Boolean> moveB = () -> move(second.setId(b).setParentId(a), ready, start);
        Future<Boolean> resultA = submit(moveA);
        Future<Boolean> resultB = submit(moveB);
        await(ready); start.countDown();
        boolean successA = resultA.get(10, TimeUnit.SECONDS);
        boolean successB = resultB.get(10, TimeUnit.SECONDS);
        assertTrue(successA || successB, "至少一个合法移动应提交");
        assertFalse(successA && successB, "相反移动不得同时提交");
        Long parentA = organizations.get(a).getParentId();
        Long parentB = organizations.get(b).getParentId();
        assertFalse(b.equals(parentA) && a.equals(parentB), "组织树不得形成环");
    }
    private boolean move(VideoOrganizationSaveReqVO request, CountDownLatch ready, CountDownLatch start) {
        ready.countDown(); await(start);
        try { organizations.update(request); return true; }
        catch (ServiceException | ConcurrencyFailureException expected) { return false; }
    }
    @Autowired VideoInsertGuardProbe insertGuardProbe;

    /** 撞唯一约束后回滚到保存点：两种数据库下事务都继续可用，提交后只留一条。 */
    @Test void duplicateInsertThroughGuardKeepsTransactionUsable() {
        String code = "guard-" + UUID.randomUUID();
        assertEquals(1L, insertGuardProbe.insertDuplicateThenQuery(true, code));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM iot_video_organization WHERE tenant_id=? AND code=?", Integer.class, TENANT, code));
    }

    /** 对照组：只吞异常不回滚到保存点。PostgreSQL 下事务随即作废、后续语句失败；MySQL 下照常。 */
    @Test void duplicateInsertWithoutGuardAbortsTransactionOnPostgres() {
        String code = "noguard-" + UUID.randomUUID();
        if (VideoDatabasePersistenceTest.Config.isPostgres()) {
            assertThrows(org.springframework.dao.DataAccessException.class, () -> insertGuardProbe.insertDuplicateThenQuery(false, code));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM iot_video_organization WHERE tenant_id=? AND code=?", Integer.class, TENANT, code));
        } else {
            assertEquals(1L, insertGuardProbe.insertDuplicateThenQuery(false, code));
        }
    }
}

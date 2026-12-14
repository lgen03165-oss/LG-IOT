package com.mlr.module.iot.service.video.runtime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.mlr.framework.common.exception.ServiceException;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.dal.dataobject.video.mediaserver.VideoMediaServerDO;
import com.mlr.module.iot.dal.mysql.video.device.VideoDeviceMapper;
import com.mlr.module.iot.dal.mysql.video.mediaserver.VideoMediaServerMapper;
import com.mlr.module.iot.dal.mysql.video.record.VideoRecordMapper;
import com.mlr.module.iot.service.video.mediaserver.*;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.*;

import java.util.*;
import java.util.function.Supplier;

/** 真实Spring切面与事务代理验证，锁必须直到数据库提交后才释放。 */
@SpringJUnitConfig(VideoRuntimeResourceGuardTest.Config.class)
class VideoRuntimeResourceGuardTest {
    @Configuration
    @EnableAspectJAutoProxy(proxyTargetClass = true)
    @EnableTransactionManagement
    @Import({VideoRuntimeResourceGuard.class, VideoMediaServerServiceImpl.class})
    static class Config {
        @Bean
        List<String> events() {
            return new ArrayList<>();
        }

        @Bean
        VideoRuntimeProperties properties() {
            var p = new VideoRuntimeProperties();
            p.setEnabled(true);
            return p;
        }

        @Bean
        VideoRuntimeStore store(List<String> events) {
            var store = mock(VideoRuntimeStore.class);
            when(store.locked(anyString(), any()))
                    .thenAnswer(
                            call -> {
                                events.add("lock");
                                try {
                                    return ((Supplier<?>) call.getArgument(1)).get();
                                } finally {
                                    events.add("unlock");
                                }
                            });
            return store;
        }

        @Bean
        VideoMediaServerMapper mediaMapper() {
            return mock(VideoMediaServerMapper.class);
        }

        @Bean
        VideoDeviceMapper devices() {
            return mock(VideoDeviceMapper.class);
        }

        @Bean
        VideoRecordMapper records() {
            return mock(VideoRecordMapper.class);
        }

        @Bean
        org.springframework.transaction.PlatformTransactionManager transactionManager(
                List<String> events) {
            return new AbstractPlatformTransactionManager() {
                protected Object doGetTransaction() {
                    return new Object();
                }

                protected void doBegin(Object tx, TransactionDefinition definition) {
                    events.add("begin");
                }

                protected void doCommit(DefaultTransactionStatus status) {
                    events.add("commit");
                }

                protected void doRollback(DefaultTransactionStatus status) {
                    events.add("rollback");
                }
            };
        }
    }

    @Autowired VideoMediaServerService service;
    @Autowired VideoRuntimeStore store;
    @Autowired VideoMediaServerMapper mapper;
    @Autowired List<String> events;

    @BeforeEach
    void setup() {
        events.clear();
        TenantContextHolder.setTenantId(1L);
        var node = new VideoMediaServerDO().setId(4L);
        when(mapper.selectForUpdate(4L)).thenReturn(node);
        when(store.operations()).thenReturn(List.of());
    }

    @AfterEach
    void clear() {
        TenantContextHolder.clear();
    }

    @Test
    void lockWrapsRealTransactionCommit() {
        service.deleteMediaServer(4L);
        assertEquals(List.of("lock", "begin", "commit", "unlock"), events);
    }

    @Test
    void pendingCleanupBlocksNodeDeletionBeforeTransaction() {
        var op =
                new VideoOperation()
                        .setTenantId(1L)
                        .setMediaServerId(4L)
                        .setState(VideoOperation.State.FAILED)
                        .setCleanupRequired(true);
        when(store.operations()).thenReturn(List.of(op));
        assertThrows(ServiceException.class, () -> service.deleteMediaServer(4L));
        assertEquals(List.of("lock", "unlock"), events);
    }
}

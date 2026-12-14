package com.mlr.module.iot.service.video.alarm;

import com.mlr.module.iot.dal.dataobject.video.alarm.VideoAlarmDO;
import com.mlr.module.iot.dal.mysql.video.alarm.VideoAlarmMapper;
import com.mlr.module.iot.service.video.platform.VideoPlatformRuntimeService;
import com.mlr.module.iot.service.video.position.VideoMobilePositionService;
import com.mlr.module.iot.service.video.runtime.VideoEventPublisher;
import com.mlr.module.iot.service.video.snapshot.VideoSnapshotService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Map;
import java.util.concurrent.Executor;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** 告警入库与抓图解耦。 */
class VideoAlarmServiceImplTest {

    private VideoAlarmServiceImpl service;
    private VideoSnapshotService snapshots;
    private VideoAlarmMapper mapper;
    private final com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmSettingsRespVO policy =
            new com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmSettingsRespVO();
    private VideoPlatformRuntimeService platform;
    private VideoEventPublisher events;

    @BeforeEach
    void setup() {
        com.mlr.framework.tenant.core.context.TenantContextHolder.setTenantId(1L);
        service = new VideoAlarmServiceImpl();
        var configs = mock(VideoAlarmConfigService.class);
        policy.setPlatform(new com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmConfigRespVO());
        policy.setTenant(new com.mlr.module.iot.controller.admin.video.alarm.vo.VideoAlarmConfigRespVO());
        for (var scope : java.util.List.of(policy.getPlatform(), policy.getTenant())) {
            scope.setEnabled(true);
            scope.setSnapshotEnabled(true);
        }
        org.mockito.Mockito.when(configs.currentPolicy()).thenReturn(policy);
        ReflectionTestUtils.setField(service, "configs", configs);
        mapper = mock(VideoAlarmMapper.class);
        doAnswer(call -> {
            VideoAlarmDO value = call.getArgument(0);
            org.junit.jupiter.api.Assertions.assertEquals(11L, value.getDeptId(), "告警继承通道部门");
            value.setId(7L);
            org.junit.jupiter.api.Assertions.assertEquals(1L, value.getTenantId(), "异步任务必须在入库前取得可信租户，不能依赖 SQL 插件回填实体");
            return 1;
        }).when(mapper).insert(any(VideoAlarmDO.class));
        snapshots = mock(VideoSnapshotService.class);
        var channels = mock(com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper.class);
        var channel = new com.mlr.module.iot.dal.dataobject.video.channel.VideoChannelDO()
                .setId(3L).setDeviceId(2L).setSourceChannelId("34020000001320000008").setDeptId(11L);
        channel.setTenantId(1L);
        org.mockito.Mockito.when(channels.selectById(3L)).thenReturn(channel);
        ReflectionTestUtils.setField(service, "channelMapper", channels);
        ReflectionTestUtils.setField(service, "alarmMapper", mapper);
        ReflectionTestUtils.setField(service, "snapshots", snapshots);
        platform = mock(VideoPlatformRuntimeService.class);
        events = mock(VideoEventPublisher.class);
        ReflectionTestUtils.setField(service, "platformRuntime", platform);
        ReflectionTestUtils.setField(service, "positions", mock(VideoMobilePositionService.class));
        ReflectionTestUtils.setField(service, "events", events);
        // 测试里同步执行，便于断言；生产是单线程有界队列
        ReflectionTestUtils.setField(service, "snapshotExecutor", (Executor) Runnable::run);
        ReflectionTestUtils.setField(service, "notificationExecutor", (Executor) Runnable::run);
    }

    /** 任一层关闭时不入库，不发起抓图。 */
    @Test
    void eitherSwitchStopsIngestion() {
        for (var scope : java.util.List.of(policy.getPlatform(), policy.getTenant())) {
            scope.setEnabled(false);
            org.junit.jupiter.api.Assertions.assertNull(service.recordDeviceAlarm(2L, 3L, "34020000001320000008", Map.of()));
            scope.setEnabled(true);
        }
        org.mockito.Mockito.verifyNoInteractions(mapper, snapshots, platform);
    }

    /** 抓图关闭仍正常入库，状态不会进入待抓图补偿队列。 */
    @Test
    void disabledCaptureKeepsAlarm() {
        policy.getTenant().setSnapshotEnabled(false);
        service.recordDeviceAlarm(2L, 3L, "34020000001320000008", Map.of());
        var captor = org.mockito.ArgumentCaptor.forClass(VideoAlarmDO.class);
        verify(mapper).insert(captor.capture());
        org.junit.jupiter.api.Assertions.assertEquals("DISABLED",
                com.mlr.module.iot.service.video.snapshot.VideoAlarmSnapshotMetadata.snapshot(captor.getValue()).get("status"));
        verify(snapshots, never()).captureAlarm(any());
    }

    /** 关闭抓图不会阻止租户显式开启的事后补录。 */
    @Test
    void postRecordingWithoutImage() {
        policy.getTenant().setSnapshotEnabled(false);
        policy.getTenant().setAlarmRecording(true);
        policy.getTenant().setAfterSeconds(30);
        service.recordDeviceAlarm(2L, 3L, "34020000001320000008", Map.of());
        verify(snapshots).captureAlarmMedia(any(), org.mockito.ArgumentMatchers.eq(false),
                org.mockito.ArgumentMatchers.eq(false), org.mockito.ArgumentMatchers.eq(30));
    }

    /** 跨午夜的非对称窗口保留日期，设备回放权限不泄露云录像索引。 */
    @Test
    void playbackWindowAndSource() {
        policy.getTenant().setBeforeSeconds(20);
        policy.getTenant().setAfterSeconds(30);
        policy.getTenant().setSourcePriority("DEVICE_FIRST");
        var row = new VideoAlarmDO();
        row.setTenantId(1L);
        row.setDeviceId(2L);
        row.setChannelId(3L);
        row.setSourceChannelCode("34020000001320000008");
        row.setAlarmTime(java.time.LocalDateTime.parse("2026-12-13T00:00:05"));
        org.mockito.Mockito.when(mapper.selectById(7L)).thenReturn(row);
        ReflectionTestUtils.setField(service, "security",
                mock(com.mlr.framework.security.core.service.SecurityFrameworkService.class));
        var window = service.playback(7L);
        org.junit.jupiter.api.Assertions.assertEquals("2026-12-12T23:59:45", window.getStartTime().toString());
        org.junit.jupiter.api.Assertions.assertEquals("2026-12-13T00:00:35", window.getEndTime().toString());
        org.junit.jupiter.api.Assertions.assertTrue(window.getRecords().isEmpty());
        row.setDeviceId(55L);
        org.junit.jupiter.api.Assertions.assertThrows(com.mlr.framework.common.exception.ServiceException.class,
                () -> service.playback(7L));
    }

    /** 设备重送返回原告警，不再写库或发起抓图。 */
    @Test
    void repeatedAlarmUsesPreviousResult() {
        org.mockito.Mockito.when(mapper.selectReportedAlarm(any(), org.mockito.ArgumentMatchers.eq("15")))
                .thenReturn(8L);
        Long id = service.recordDeviceAlarm(2L, 3L, "34020000001320000008",
                Map.of("AlarmTime", "2026-12-13T00:01:02", "SN", "15", "DeviceID", "34020000001320000008"));
        org.junit.jupiter.api.Assertions.assertEquals(8L, id);
        verify(mapper, never()).insert(any(VideoAlarmDO.class));
        verify(snapshots, never()).captureAlarm(any());
    }

    /** 设备不能将上报挂到其他设备的通道。 */
    @Test
    void rejectsMismatchedAlarmDevice() {
        org.junit.jupiter.api.Assertions.assertThrows(com.mlr.framework.common.exception.ServiceException.class,
                () -> service.recordDeviceAlarm(4L, 3L, "34020000001320000008", Map.of()));
        verify(mapper, never()).insert(any(VideoAlarmDO.class));
    }

    @AfterEach
    void clear() {
        com.mlr.framework.tenant.core.context.TenantContextHolder.clear();
        if (TransactionSynchronizationManager.isSynchronizationActive())
            TransactionSynchronizationManager.clearSynchronization();
    }

    /**
     * 抓图最长要等 5 秒以上，此前在告警事务（外层还持有设备锁）里同步执行，告警一多就长时间占住锁与连接。
     * 现在只在事务提交之后才抓图。
     */
    @Test
    void alarmSnapshotRunsOnlyAfterCommit() {
        TransactionSynchronizationManager.initSynchronization();
        service.recordDeviceAlarm(2L, 3L, "34020000001320000008", Map.of("AlarmMethod", "5"));
        verify(snapshots, never()).captureAlarm(any());

        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        verify(snapshots).captureAlarm(any(VideoAlarmDO.class));
    }

    /** 事务回滚时不抓图：告警都没落库，抓了也没处挂。 */
    @Test
    void rolledBackAlarmIsNotCaptured() {
        TransactionSynchronizationManager.initSynchronization();
        service.recordDeviceAlarm(2L, 3L, "34020000001320000008", Map.of("AlarmMethod", "5"));
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        verify(snapshots, never()).captureAlarm(any());
        verify(platform, never()).notifyAlarm(any(), any());
        verify(events, never()).alarm(any(), any(), any(), any());
    }

    /** 没有事务上下文（如直接调用）时照常抓图。 */
    @Test
    void capturesDirectlyWithoutTransaction() {
        service.recordDeviceAlarm(2L, 3L, "34020000001320000008", Map.of("AlarmMethod", "5"));
        verify(snapshots).captureAlarm(any(VideoAlarmDO.class));
    }
    /** 外发只能在告警提交后发生，并携带服务端稳定记录编号。 */
    @Test
    void notificationsWaitForCommitAndCarryAlarmId() {
        TransactionSynchronizationManager.initSynchronization();
        service.recordDeviceAlarm(2L, 3L, "34020000001320000008", Map.of("AlarmMethod", "5"));
        verify(platform, never()).notifyAlarm(any(), any());
        verify(events, never()).alarm(any(), any(), any(), any());
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        verify(platform).notifyAlarm(org.mockito.ArgumentMatchers.eq(3L), any());
        verify(events).alarm(org.mockito.ArgumentMatchers.eq(1L), org.mockito.ArgumentMatchers.eq(2L),
                org.mockito.ArgumentMatchers.eq(3L), org.mockito.ArgumentMatchers.argThat(fields -> "7".equals(fields.get("alarmId"))));
    }

    /** 满队列不能让已提交告警报错，拒绝原因须能回查。 */
    @Test
    void rejectedSnapshotPersistsResultWithoutFailingAlarm() {
        ReflectionTestUtils.setField(service, "snapshotExecutor", (Executor) command -> {
            throw new java.util.concurrent.RejectedExecutionException("测试队列已满");
        });
        org.junit.jupiter.api.Assertions.assertDoesNotThrow(() -> service.recordDeviceAlarm(
                2L, 3L, "34020000001320000008", Map.of("AlarmMethod", "5")));
        verify(snapshots).rejectAlarmCapture(org.mockito.ArgumentMatchers.<VideoAlarmDO>argThat(value -> value.getId().equals(7L)));
        verify(mapper, never()).updateById(any(VideoAlarmDO.class));
    }

    /** 拒绝结果暂时写库失败也不能让已落库告警返回失败。 */
    @Test
    void rejectedResultPersistenceFailureDoesNotFailCommittedAlarm() {
        ReflectionTestUtils.setField(service, "snapshotExecutor", (Executor) command -> {
            throw new java.util.concurrent.RejectedExecutionException("测试队列已满");
        });
        org.mockito.Mockito.doThrow(new IllegalStateException("测试数据库暂时不可用"))
                .when(snapshots).rejectAlarmCapture(any(VideoAlarmDO.class));
        org.junit.jupiter.api.Assertions.assertDoesNotThrow(() -> service.recordDeviceAlarm(
                2L, 3L, "34020000001320000008", Map.of("AlarmMethod", "5")));
    }

    /** 处置不应回写读取时的旧抓图元数据，避免覆盖并发认领或终态。 */
    @Test
    void handlingDoesNotOverwriteSnapshotState() {
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(new com.baomidou.mybatisplus.core.MybatisConfiguration(), "测试处置字段"), VideoAlarmDO.class);
        VideoAlarmDO existing = new VideoAlarmDO();
        existing.setId(7L);
        existing.setExtra(Map.of("snapshot", Map.of("status", "PENDING")));
        org.mockito.Mockito.when(mapper.selectById(7L)).thenReturn(existing);
        org.mockito.Mockito.when(mapper.update(org.mockito.ArgumentMatchers.isNull(), any())).thenReturn(1);
        service.handle(7L, "已确认");
        // 初始化真实映射元数据，使断言覆盖生成的更新列，避免 mock 掩盖 ALWAYS 字段。
        verify(mapper).update(org.mockito.ArgumentMatchers.isNull(), org.mockito.ArgumentMatchers.argThat(wrapper -> {
            String columns = wrapper.getSqlSet();
            return wrapper.getSqlSegment().contains("handled =") && columns.contains("handled") && columns.contains("handle_time")
                    && columns.contains("handler") && columns.contains("handle_remark")
                    && !columns.contains("extra") && !columns.contains("snapshot_url");
        }));
    }

    @Test
    void staleHandlingReturnsConflictAndMissingAlarmReturnsNotFound() {
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(new com.baomidou.mybatisplus.core.MybatisConfiguration(), "测试处置冲突"), VideoAlarmDO.class);
        VideoAlarmDO handled = new VideoAlarmDO();
        handled.setHandled(true);
        org.mockito.Mockito.when(mapper.selectById(7L)).thenReturn(handled);
        org.junit.jupiter.api.Assertions.assertEquals(409,
                org.junit.jupiter.api.Assertions.assertThrows(
                        com.mlr.framework.common.exception.ServiceException.class,
                        () -> service.handle(7L, "覆盖原说明")).getCode());
        org.junit.jupiter.api.Assertions.assertEquals(
                com.mlr.module.iot.enums.video.VideoErrorCodeConstants.VIDEO_ALARM_NOT_EXISTS.getCode(),
                org.junit.jupiter.api.Assertions.assertThrows(
                        com.mlr.framework.common.exception.ServiceException.class,
                        () -> service.handle(8L, "记录已删除")).getCode());
    }

}

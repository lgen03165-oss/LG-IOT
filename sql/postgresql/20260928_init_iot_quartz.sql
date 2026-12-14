-- iot 场景规则定时触发所用 Quartz 集群存储表（PostgreSQL）
-- 来源：芋道 yudao-cloud sql/postgresql/quartz.sql（MIT，见 docs/specs/iot-foundation/licenses/）。
-- 改动：去掉开头的 DROP TABLE，建表与索引改为 IF NOT EXISTS，可重复执行，不删除已有调度数据。
-- 目标库：mlr_iot（与 20260928_init_iot.sql 同库，用业务账号执行）。
-- 背景：IotSchedulerManager 使用 LocalDataSourceJobStore + isClustered=true，启动即读写这些表；
--       PG 下方言类为 PostgreSQLDelegate，由框架按主数据源类型写入环境后传入。

-- https://github.com/quartz-scheduler/quartz/blob/main/quartz/src/main/resources/org/quartz/impl/jdbcjobstore/tables_postgres.sql
-- Thanks to Patrick Lightbody for submitting this...
--
-- In your Quartz properties file, you'll need to set
-- org.quartz.jobStore.driverDelegateClass = org.quartz.impl.jdbcjobstore.PostgreSQLDelegate
CREATE TABLE IF NOT EXISTS QRTZ_JOB_DETAILS
(
    SCHED_NAME        VARCHAR(120) NOT NULL,
    JOB_NAME          VARCHAR(200) NOT NULL,
    JOB_GROUP         VARCHAR(200) NOT NULL,
    DESCRIPTION       VARCHAR(250) NULL,
    JOB_CLASS_NAME    VARCHAR(250) NOT NULL,
    IS_DURABLE        BOOL         NOT NULL,
    IS_NONCONCURRENT  BOOL         NOT NULL,
    IS_UPDATE_DATA    BOOL         NOT NULL,
    REQUESTS_RECOVERY BOOL         NOT NULL,
    JOB_DATA          BYTEA        NULL,
    PRIMARY KEY (SCHED_NAME, JOB_NAME, JOB_GROUP)
);

CREATE TABLE IF NOT EXISTS QRTZ_TRIGGERS
(
    SCHED_NAME     VARCHAR(120) NOT NULL,
    TRIGGER_NAME   VARCHAR(200) NOT NULL,
    TRIGGER_GROUP  VARCHAR(200) NOT NULL,
    JOB_NAME       VARCHAR(200) NOT NULL,
    JOB_GROUP      VARCHAR(200) NOT NULL,
    DESCRIPTION    VARCHAR(250) NULL,
    NEXT_FIRE_TIME BIGINT       NULL,
    PREV_FIRE_TIME BIGINT       NULL,
    PRIORITY       INTEGER      NULL,
    TRIGGER_STATE  VARCHAR(16)  NOT NULL,
    TRIGGER_TYPE   VARCHAR(8)   NOT NULL,
    START_TIME     BIGINT       NOT NULL,
    END_TIME       BIGINT       NULL,
    CALENDAR_NAME  VARCHAR(200) NULL,
    MISFIRE_INSTR  SMALLINT     NULL,
    JOB_DATA       BYTEA        NULL,
    PRIMARY KEY (SCHED_NAME, TRIGGER_NAME, TRIGGER_GROUP),
    FOREIGN KEY (SCHED_NAME, JOB_NAME, JOB_GROUP)
        REFERENCES QRTZ_JOB_DETAILS (SCHED_NAME, JOB_NAME, JOB_GROUP)
);

CREATE TABLE IF NOT EXISTS QRTZ_SIMPLE_TRIGGERS
(
    SCHED_NAME      VARCHAR(120) NOT NULL,
    TRIGGER_NAME    VARCHAR(200) NOT NULL,
    TRIGGER_GROUP   VARCHAR(200) NOT NULL,
    REPEAT_COUNT    BIGINT       NOT NULL,
    REPEAT_INTERVAL BIGINT       NOT NULL,
    TIMES_TRIGGERED BIGINT       NOT NULL,
    PRIMARY KEY (SCHED_NAME, TRIGGER_NAME, TRIGGER_GROUP),
    FOREIGN KEY (SCHED_NAME, TRIGGER_NAME, TRIGGER_GROUP)
        REFERENCES QRTZ_TRIGGERS (SCHED_NAME, TRIGGER_NAME, TRIGGER_GROUP)
);

CREATE TABLE IF NOT EXISTS QRTZ_CRON_TRIGGERS
(
    SCHED_NAME      VARCHAR(120) NOT NULL,
    TRIGGER_NAME    VARCHAR(200) NOT NULL,
    TRIGGER_GROUP   VARCHAR(200) NOT NULL,
    CRON_EXPRESSION VARCHAR(120) NOT NULL,
    TIME_ZONE_ID    VARCHAR(80),
    PRIMARY KEY (SCHED_NAME, TRIGGER_NAME, TRIGGER_GROUP),
    FOREIGN KEY (SCHED_NAME, TRIGGER_NAME, TRIGGER_GROUP)
        REFERENCES QRTZ_TRIGGERS (SCHED_NAME, TRIGGER_NAME, TRIGGER_GROUP)
);

CREATE TABLE IF NOT EXISTS QRTZ_SIMPROP_TRIGGERS
(
    SCHED_NAME    VARCHAR(120)   NOT NULL,
    TRIGGER_NAME  VARCHAR(200)   NOT NULL,
    TRIGGER_GROUP VARCHAR(200)   NOT NULL,
    STR_PROP_1    VARCHAR(512)   NULL,
    STR_PROP_2    VARCHAR(512)   NULL,
    STR_PROP_3    VARCHAR(512)   NULL,
    INT_PROP_1    INT            NULL,
    INT_PROP_2    INT            NULL,
    LONG_PROP_1   BIGINT         NULL,
    LONG_PROP_2   BIGINT         NULL,
    DEC_PROP_1    NUMERIC(13, 4) NULL,
    DEC_PROP_2    NUMERIC(13, 4) NULL,
    BOOL_PROP_1   BOOL           NULL,
    BOOL_PROP_2   BOOL           NULL,
    PRIMARY KEY (SCHED_NAME, TRIGGER_NAME, TRIGGER_GROUP),
    FOREIGN KEY (SCHED_NAME, TRIGGER_NAME, TRIGGER_GROUP)
        REFERENCES QRTZ_TRIGGERS (SCHED_NAME, TRIGGER_NAME, TRIGGER_GROUP)
);

CREATE TABLE IF NOT EXISTS QRTZ_BLOB_TRIGGERS
(
    SCHED_NAME    VARCHAR(120) NOT NULL,
    TRIGGER_NAME  VARCHAR(200) NOT NULL,
    TRIGGER_GROUP VARCHAR(200) NOT NULL,
    BLOB_DATA     BYTEA        NULL,
    PRIMARY KEY (SCHED_NAME, TRIGGER_NAME, TRIGGER_GROUP),
    FOREIGN KEY (SCHED_NAME, TRIGGER_NAME, TRIGGER_GROUP)
        REFERENCES QRTZ_TRIGGERS (SCHED_NAME, TRIGGER_NAME, TRIGGER_GROUP)
);

CREATE TABLE IF NOT EXISTS QRTZ_CALENDARS
(
    SCHED_NAME    VARCHAR(120) NOT NULL,
    CALENDAR_NAME VARCHAR(200) NOT NULL,
    CALENDAR      BYTEA        NOT NULL,
    PRIMARY KEY (SCHED_NAME, CALENDAR_NAME)
);

CREATE TABLE IF NOT EXISTS QRTZ_PAUSED_TRIGGER_GRPS
(
    SCHED_NAME    VARCHAR(120) NOT NULL,
    TRIGGER_GROUP VARCHAR(200) NOT NULL,
    PRIMARY KEY (SCHED_NAME, TRIGGER_GROUP)
);

CREATE TABLE IF NOT EXISTS QRTZ_FIRED_TRIGGERS
(
    SCHED_NAME        VARCHAR(120) NOT NULL,
    ENTRY_ID          VARCHAR(95)  NOT NULL,
    TRIGGER_NAME      VARCHAR(200) NOT NULL,
    TRIGGER_GROUP     VARCHAR(200) NOT NULL,
    INSTANCE_NAME     VARCHAR(200) NOT NULL,
    FIRED_TIME        BIGINT       NOT NULL,
    SCHED_TIME        BIGINT       NOT NULL,
    PRIORITY          INTEGER      NOT NULL,
    STATE             VARCHAR(16)  NOT NULL,
    JOB_NAME          VARCHAR(200) NULL,
    JOB_GROUP         VARCHAR(200) NULL,
    IS_NONCONCURRENT  BOOL         NULL,
    REQUESTS_RECOVERY BOOL         NULL,
    PRIMARY KEY (SCHED_NAME, ENTRY_ID)
);

CREATE TABLE IF NOT EXISTS QRTZ_SCHEDULER_STATE
(
    SCHED_NAME        VARCHAR(120) NOT NULL,
    INSTANCE_NAME     VARCHAR(200) NOT NULL,
    LAST_CHECKIN_TIME BIGINT       NOT NULL,
    CHECKIN_INTERVAL  BIGINT       NOT NULL,
    PRIMARY KEY (SCHED_NAME, INSTANCE_NAME)
);

CREATE TABLE IF NOT EXISTS QRTZ_LOCKS
(
    SCHED_NAME VARCHAR(120) NOT NULL,
    LOCK_NAME  VARCHAR(40)  NOT NULL,
    PRIMARY KEY (SCHED_NAME, LOCK_NAME)
);

CREATE INDEX IF NOT EXISTS IDX_QRTZ_J_REQ_RECOVERY
    ON QRTZ_JOB_DETAILS (SCHED_NAME, REQUESTS_RECOVERY);
CREATE INDEX IF NOT EXISTS IDX_QRTZ_J_GRP
    ON QRTZ_JOB_DETAILS (SCHED_NAME, JOB_GROUP);

CREATE INDEX IF NOT EXISTS IDX_QRTZ_T_J
    ON QRTZ_TRIGGERS (SCHED_NAME, JOB_NAME, JOB_GROUP);
CREATE INDEX IF NOT EXISTS IDX_QRTZ_T_JG
    ON QRTZ_TRIGGERS (SCHED_NAME, JOB_GROUP);
CREATE INDEX IF NOT EXISTS IDX_QRTZ_T_C
    ON QRTZ_TRIGGERS (SCHED_NAME, CALENDAR_NAME);
CREATE INDEX IF NOT EXISTS IDX_QRTZ_T_G
    ON QRTZ_TRIGGERS (SCHED_NAME, TRIGGER_GROUP);
CREATE INDEX IF NOT EXISTS IDX_QRTZ_T_STATE
    ON QRTZ_TRIGGERS (SCHED_NAME, TRIGGER_STATE);
CREATE INDEX IF NOT EXISTS IDX_QRTZ_T_N_STATE
    ON QRTZ_TRIGGERS (SCHED_NAME, TRIGGER_NAME, TRIGGER_GROUP, TRIGGER_STATE);
CREATE INDEX IF NOT EXISTS IDX_QRTZ_T_N_G_STATE
    ON QRTZ_TRIGGERS (SCHED_NAME, TRIGGER_GROUP, TRIGGER_STATE);
CREATE INDEX IF NOT EXISTS IDX_QRTZ_T_NEXT_FIRE_TIME
    ON QRTZ_TRIGGERS (SCHED_NAME, NEXT_FIRE_TIME);
CREATE INDEX IF NOT EXISTS IDX_QRTZ_T_NFT_ST
    ON QRTZ_TRIGGERS (SCHED_NAME, TRIGGER_STATE, NEXT_FIRE_TIME);
CREATE INDEX IF NOT EXISTS IDX_QRTZ_T_NFT_MISFIRE
    ON QRTZ_TRIGGERS (SCHED_NAME, MISFIRE_INSTR, NEXT_FIRE_TIME);
CREATE INDEX IF NOT EXISTS IDX_QRTZ_T_NFT_ST_MISFIRE
    ON QRTZ_TRIGGERS (SCHED_NAME, MISFIRE_INSTR, NEXT_FIRE_TIME, TRIGGER_STATE);
CREATE INDEX IF NOT EXISTS IDX_QRTZ_T_NFT_ST_MISFIRE_GRP
    ON QRTZ_TRIGGERS (SCHED_NAME, MISFIRE_INSTR, NEXT_FIRE_TIME, TRIGGER_GROUP, TRIGGER_STATE);

CREATE INDEX IF NOT EXISTS IDX_QRTZ_FT_TRIG_INST_NAME
    ON QRTZ_FIRED_TRIGGERS (SCHED_NAME, INSTANCE_NAME);
CREATE INDEX IF NOT EXISTS IDX_QRTZ_FT_INST_JOB_REQ_RCVRY
    ON QRTZ_FIRED_TRIGGERS (SCHED_NAME, INSTANCE_NAME, REQUESTS_RECOVERY);
CREATE INDEX IF NOT EXISTS IDX_QRTZ_FT_J_G
    ON QRTZ_FIRED_TRIGGERS (SCHED_NAME, JOB_NAME, JOB_GROUP);
CREATE INDEX IF NOT EXISTS IDX_QRTZ_FT_JG
    ON QRTZ_FIRED_TRIGGERS (SCHED_NAME, JOB_GROUP);
CREATE INDEX IF NOT EXISTS IDX_QRTZ_FT_T_G
    ON QRTZ_FIRED_TRIGGERS (SCHED_NAME, TRIGGER_NAME, TRIGGER_GROUP);
CREATE INDEX IF NOT EXISTS IDX_QRTZ_FT_TG
    ON QRTZ_FIRED_TRIGGERS (SCHED_NAME, TRIGGER_GROUP);

COMMIT;

-- Quartz 集群表为平台技术数据，不是租户业务表；补齐运维与结构核验所需说明。
COMMENT ON TABLE qrtz_job_details IS 'Quartz 任务定义';
COMMENT ON COLUMN qrtz_job_details.sched_name IS '调度器名称';
COMMENT ON COLUMN qrtz_job_details.job_name IS '任务名称';
COMMENT ON COLUMN qrtz_job_details.job_group IS '任务分组';
COMMENT ON COLUMN qrtz_job_details.description IS '说明';
COMMENT ON COLUMN qrtz_job_details.job_class_name IS '任务实现类全限定名';
COMMENT ON COLUMN qrtz_job_details.is_durable IS '是否持久保留任务定义';
COMMENT ON COLUMN qrtz_job_details.is_nonconcurrent IS '是否禁止同一任务并发执行';
COMMENT ON COLUMN qrtz_job_details.is_update_data IS '执行后是否更新任务数据';
COMMENT ON COLUMN qrtz_job_details.requests_recovery IS '节点故障后是否请求恢复任务';
COMMENT ON COLUMN qrtz_job_details.job_data IS '序列化任务数据';
COMMENT ON TABLE qrtz_triggers IS 'Quartz 触发器公共信息';
COMMENT ON COLUMN qrtz_triggers.sched_name IS '调度器名称';
COMMENT ON COLUMN qrtz_triggers.trigger_name IS '触发器名称';
COMMENT ON COLUMN qrtz_triggers.trigger_group IS '触发器分组';
COMMENT ON COLUMN qrtz_triggers.job_name IS '任务名称';
COMMENT ON COLUMN qrtz_triggers.job_group IS '任务分组';
COMMENT ON COLUMN qrtz_triggers.description IS '说明';
COMMENT ON COLUMN qrtz_triggers.next_fire_time IS '下次触发时间';
COMMENT ON COLUMN qrtz_triggers.prev_fire_time IS '上次触发时间';
COMMENT ON COLUMN qrtz_triggers.priority IS '触发优先级';
COMMENT ON COLUMN qrtz_triggers.trigger_state IS '触发器状态';
COMMENT ON COLUMN qrtz_triggers.trigger_type IS '触发器类型';
COMMENT ON COLUMN qrtz_triggers.start_time IS '开始触发时间';
COMMENT ON COLUMN qrtz_triggers.end_time IS '结束触发时间';
COMMENT ON COLUMN qrtz_triggers.calendar_name IS '调度日历名称';
COMMENT ON COLUMN qrtz_triggers.misfire_instr IS '错过触发时的处理指令';
COMMENT ON COLUMN qrtz_triggers.job_data IS '序列化任务数据';
COMMENT ON TABLE qrtz_simple_triggers IS 'Quartz 简单触发器配置';
COMMENT ON COLUMN qrtz_simple_triggers.sched_name IS '调度器名称';
COMMENT ON COLUMN qrtz_simple_triggers.trigger_name IS '触发器名称';
COMMENT ON COLUMN qrtz_simple_triggers.trigger_group IS '触发器分组';
COMMENT ON COLUMN qrtz_simple_triggers.repeat_count IS '重复次数配置';
COMMENT ON COLUMN qrtz_simple_triggers.repeat_interval IS '重复触发间隔';
COMMENT ON COLUMN qrtz_simple_triggers.times_triggered IS '已触发次数';
COMMENT ON TABLE qrtz_cron_triggers IS 'Quartz Cron 触发器配置';
COMMENT ON COLUMN qrtz_cron_triggers.sched_name IS '调度器名称';
COMMENT ON COLUMN qrtz_cron_triggers.trigger_name IS '触发器名称';
COMMENT ON COLUMN qrtz_cron_triggers.trigger_group IS '触发器分组';
COMMENT ON COLUMN qrtz_cron_triggers.cron_expression IS 'Cron 表达式';
COMMENT ON COLUMN qrtz_cron_triggers.time_zone_id IS 'Cron 时区标识';
COMMENT ON TABLE qrtz_simprop_triggers IS 'Quartz 属性型触发器配置';
COMMENT ON COLUMN qrtz_simprop_triggers.sched_name IS '调度器名称';
COMMENT ON COLUMN qrtz_simprop_triggers.trigger_name IS '触发器名称';
COMMENT ON COLUMN qrtz_simprop_triggers.trigger_group IS '触发器分组';
COMMENT ON COLUMN qrtz_simprop_triggers.str_prop_1 IS '触发器字符串属性1';
COMMENT ON COLUMN qrtz_simprop_triggers.str_prop_2 IS '触发器字符串属性2';
COMMENT ON COLUMN qrtz_simprop_triggers.str_prop_3 IS '触发器字符串属性3';
COMMENT ON COLUMN qrtz_simprop_triggers.int_prop_1 IS '触发器整数属性1';
COMMENT ON COLUMN qrtz_simprop_triggers.int_prop_2 IS '触发器整数属性2';
COMMENT ON COLUMN qrtz_simprop_triggers.long_prop_1 IS '触发器长整数属性1';
COMMENT ON COLUMN qrtz_simprop_triggers.long_prop_2 IS '触发器长整数属性2';
COMMENT ON COLUMN qrtz_simprop_triggers.dec_prop_1 IS '触发器小数属性1';
COMMENT ON COLUMN qrtz_simprop_triggers.dec_prop_2 IS '触发器小数属性2';
COMMENT ON COLUMN qrtz_simprop_triggers.bool_prop_1 IS '触发器布尔属性1';
COMMENT ON COLUMN qrtz_simprop_triggers.bool_prop_2 IS '触发器布尔属性2';
COMMENT ON TABLE qrtz_blob_triggers IS 'Quartz 二进制触发器配置';
COMMENT ON COLUMN qrtz_blob_triggers.sched_name IS '调度器名称';
COMMENT ON COLUMN qrtz_blob_triggers.trigger_name IS '触发器名称';
COMMENT ON COLUMN qrtz_blob_triggers.trigger_group IS '触发器分组';
COMMENT ON COLUMN qrtz_blob_triggers.blob_data IS '序列化触发器数据';
COMMENT ON TABLE qrtz_calendars IS 'Quartz 调度日历';
COMMENT ON COLUMN qrtz_calendars.sched_name IS '调度器名称';
COMMENT ON COLUMN qrtz_calendars.calendar_name IS '调度日历名称';
COMMENT ON COLUMN qrtz_calendars.calendar IS '序列化调度日历';
COMMENT ON TABLE qrtz_paused_trigger_grps IS 'Quartz 已暂停触发器分组';
COMMENT ON COLUMN qrtz_paused_trigger_grps.sched_name IS '调度器名称';
COMMENT ON COLUMN qrtz_paused_trigger_grps.trigger_group IS '触发器分组';
COMMENT ON TABLE qrtz_fired_triggers IS 'Quartz 触发执行记录';
COMMENT ON COLUMN qrtz_fired_triggers.sched_name IS '调度器名称';
COMMENT ON COLUMN qrtz_fired_triggers.entry_id IS '触发执行记录标识';
COMMENT ON COLUMN qrtz_fired_triggers.trigger_name IS '触发器名称';
COMMENT ON COLUMN qrtz_fired_triggers.trigger_group IS '触发器分组';
COMMENT ON COLUMN qrtz_fired_triggers.instance_name IS '调度器实例名称';
COMMENT ON COLUMN qrtz_fired_triggers.fired_time IS '实际触发时间';
COMMENT ON COLUMN qrtz_fired_triggers.sched_time IS '计划触发时间';
COMMENT ON COLUMN qrtz_fired_triggers.priority IS '触发优先级';
COMMENT ON COLUMN qrtz_fired_triggers.state IS '执行状态';
COMMENT ON COLUMN qrtz_fired_triggers.job_name IS '任务名称';
COMMENT ON COLUMN qrtz_fired_triggers.job_group IS '任务分组';
COMMENT ON COLUMN qrtz_fired_triggers.is_nonconcurrent IS '是否禁止同一任务并发执行';
COMMENT ON COLUMN qrtz_fired_triggers.requests_recovery IS '节点故障后是否请求恢复任务';
COMMENT ON TABLE qrtz_scheduler_state IS 'Quartz 调度器集群节点状态';
COMMENT ON COLUMN qrtz_scheduler_state.sched_name IS '调度器名称';
COMMENT ON COLUMN qrtz_scheduler_state.instance_name IS '调度器实例名称';
COMMENT ON COLUMN qrtz_scheduler_state.last_checkin_time IS '上次节点心跳时间';
COMMENT ON COLUMN qrtz_scheduler_state.checkin_interval IS '节点心跳间隔';
COMMENT ON TABLE qrtz_locks IS 'Quartz 调度器锁记录';
COMMENT ON COLUMN qrtz_locks.sched_name IS '调度器名称';
COMMENT ON COLUMN qrtz_locks.lock_name IS '调度锁名称';

-- =============================================================================
-- 数据库：iot 独立 PostgreSQL 业务库；模块：视频录像持久任务。
-- 创建时间：2026-10-08；状态：仅准备，当前任务未执行，Hub 暂缓部署。
-- 前置条件：已执行 20260928_init_iot.sql，已有审计更新时间触发函数。
-- 执行计划：获准后在事务中执行，回查两表结构、唯一约束、外键、索引及触发器；
-- 再完成真实数据库幂等、认领、过期接管与持有权回归，最后安排依赖应用部署。
-- 重复执行不会修复已有错误结构，结构回查不得省略；本脚本不含历史数据迁移。
-- 请求唯一键及来源映射不按软删除复用；流名必须编码代次且永久不复用。
-- 文件摘要命中后须比对完整路径和元数据版本；元数据观察版本不是内容证明。
-- =============================================================================

BEGIN;

CREATE SEQUENCE IF NOT EXISTS iot_video_record_task_seq START 1;
COMMENT ON SEQUENCE iot_video_record_task_seq IS 'iot_video_record_task 主键序列，对应实体主键序列声明';

CREATE TABLE IF NOT EXISTS iot_video_record_task (
    id bigint NOT NULL DEFAULT nextval('iot_video_record_task_seq'),
    requester_user_id bigint NOT NULL,
    channel_id bigint NOT NULL,
    media_server_id bigint NOT NULL,
    claim_version bigint NOT NULL DEFAULT 0,
    request_id varchar(128) NOT NULL,
    request_hash varchar(64) NOT NULL,
    kind varchar(16) NOT NULL,
    state varchar(32) NOT NULL DEFAULT 'ACCEPTED',
    app varchar(64) NOT NULL,
    stream varchar(255) NOT NULL,
    generation varchar(64) NOT NULL,
    operation_id varchar(128) NULL,
    call_id varchar(255) NULL,
    assistant_task_id varchar(255) NULL,
    claim_owner varchar(128) NULL,
    error_code varchar(128) NULL,
    request_start_time timestamp(3) NOT NULL,
    request_end_time timestamp(3) NOT NULL,
    next_attempt_at timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    claim_until timestamp(3) NULL,
    transfer_ended_at timestamp(3) NULL,
    recording_stopped_at timestamp(3) NULL,
    manifest_verified_at timestamp(3) NULL,
    finished_at timestamp(3) NULL,
    download_speed integer NOT NULL DEFAULT 1,
    attempt_count integer NOT NULL DEFAULT 0,
    recording_requested boolean NOT NULL DEFAULT false,
    cleanup_required boolean NOT NULL DEFAULT false,
    cancel_requested boolean NOT NULL DEFAULT false,
    tenant_id bigint NOT NULL,
    creator varchar(64) NULL DEFAULT '',
    create_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NULL DEFAULT '',
    update_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted smallint NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_video_record_task PRIMARY KEY (id),
    CONSTRAINT ck_iot_video_record_task_deleted CHECK (deleted IN (0,1)),
    CONSTRAINT uq_video_task_tenant_id UNIQUE (tenant_id,id),
    CONSTRAINT uq_video_task_request UNIQUE (tenant_id,requester_user_id,request_id),
    CONSTRAINT uq_video_task_source UNIQUE (media_server_id,app,stream),
    CONSTRAINT uq_video_task_generation UNIQUE (media_server_id,app,stream,generation),
    CONSTRAINT uq_video_task_operation UNIQUE (tenant_id,operation_id),
    CONSTRAINT fk_video_task_channel FOREIGN KEY (tenant_id,channel_id)
        REFERENCES iot_video_channel (tenant_id,id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_video_task_node FOREIGN KEY (media_server_id)
        REFERENCES iot_video_media_server (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_video_task_kind CHECK (kind IN ('DEVICE_DOWNLOAD','CLOUD_PACK')),
    CONSTRAINT ck_video_task_state CHECK (state IN ('ACCEPTED','STARTING','SUBMITTING','RECEIVING',
        'PROCESSING','FINALIZING','VERIFYING','SUBMISSION_UNKNOWN','SUCCEEDED','FAILED','CANCELLED','PARTIAL')),
    CONSTRAINT ck_video_task_range CHECK (request_end_time>request_start_time),
    CONSTRAINT ck_video_task_speed CHECK (download_speed BETWEEN 1 AND 16),
    CONSTRAINT ck_video_task_attempt CHECK (attempt_count>=0 AND claim_version>=0),
    CONSTRAINT ck_video_task_claim CHECK ((claim_owner IS NULL)=(claim_until IS NULL)),
    CONSTRAINT ck_video_task_request CHECK (length(trim(request_id))>0 AND request_hash ~ '^[0-9a-fA-F]{64}$'),
    CONSTRAINT ck_video_task_source CHECK (length(trim(app))>0 AND length(trim(stream))>0 AND length(trim(generation))>0),
    CONSTRAINT ck_video_task_finished CHECK ((state IN ('SUCCEEDED','FAILED','CANCELLED','PARTIAL'))=(finished_at IS NOT NULL)),
    CONSTRAINT ck_video_task_success CHECK (state<>'SUCCEEDED' OR manifest_verified_at IS NOT NULL)
);

COMMENT ON TABLE iot_video_record_task IS '录像持久任务与固定来源映射台账';
COMMENT ON COLUMN iot_video_record_task.id IS '任务编号';
COMMENT ON COLUMN iot_video_record_task.requester_user_id IS '申请人编号';
COMMENT ON COLUMN iot_video_record_task.channel_id IS '通道编号';
COMMENT ON COLUMN iot_video_record_task.media_server_id IS '固定媒体节点编号';
COMMENT ON COLUMN iot_video_record_task.claim_version IS '认领版本';
COMMENT ON COLUMN iot_video_record_task.request_id IS '幂等请求号';
COMMENT ON COLUMN iot_video_record_task.request_hash IS '请求内容摘要';
COMMENT ON COLUMN iot_video_record_task.kind IS '任务种类';
COMMENT ON COLUMN iot_video_record_task.state IS '任务状态';
COMMENT ON COLUMN iot_video_record_task.app IS '固定应用';
COMMENT ON COLUMN iot_video_record_task.stream IS '固定完整流名';
COMMENT ON COLUMN iot_video_record_task.generation IS '固定代次';
COMMENT ON COLUMN iot_video_record_task.operation_id IS '实际媒体会话编号';
COMMENT ON COLUMN iot_video_record_task.call_id IS 'SIP 会话编号';
COMMENT ON COLUMN iot_video_record_task.assistant_task_id IS '助手任务编号';
COMMENT ON COLUMN iot_video_record_task.claim_owner IS '认领工作者';
COMMENT ON COLUMN iot_video_record_task.error_code IS '错误码';
COMMENT ON COLUMN iot_video_record_task.request_start_time IS '请求开始时间';
COMMENT ON COLUMN iot_video_record_task.request_end_time IS '请求结束时间';
COMMENT ON COLUMN iot_video_record_task.next_attempt_at IS '下次处理时间';
COMMENT ON COLUMN iot_video_record_task.claim_until IS '数据库时钟认领到期时间';
COMMENT ON COLUMN iot_video_record_task.transfer_ended_at IS '传输结束时间';
COMMENT ON COLUMN iot_video_record_task.recording_stopped_at IS '录制停止时间';
COMMENT ON COLUMN iot_video_record_task.manifest_verified_at IS '可信封口或结果清单核验时间';
COMMENT ON COLUMN iot_video_record_task.finished_at IS '明确终结时间';
COMMENT ON COLUMN iot_video_record_task.download_speed IS '下载倍速';
COMMENT ON COLUMN iot_video_record_task.attempt_count IS '处理尝试次数';
COMMENT ON COLUMN iot_video_record_task.recording_requested IS '是否已保存录制意图';
COMMENT ON COLUMN iot_video_record_task.cleanup_required IS '是否仍需清理副作用';
COMMENT ON COLUMN iot_video_record_task.cancel_requested IS '是否保存明确取消意图';
COMMENT ON COLUMN iot_video_record_task.tenant_id IS '租户编号，不设默认值';
COMMENT ON COLUMN iot_video_record_task.creator IS '创建者';
COMMENT ON COLUMN iot_video_record_task.create_time IS '创建时间，毫秒精度';
COMMENT ON COLUMN iot_video_record_task.updater IS '更新者';
COMMENT ON COLUMN iot_video_record_task.update_time IS '更新时间，毫秒精度';
COMMENT ON COLUMN iot_video_record_task.deleted IS '软删除标记，零有效一删除；唯一身份与持有权不随软删除复用';

CREATE SEQUENCE IF NOT EXISTS iot_video_record_task_file_seq START 1;
COMMENT ON SEQUENCE iot_video_record_task_file_seq IS 'iot_video_record_task_file 主键序列，对应实体主键序列声明';

CREATE TABLE IF NOT EXISTS iot_video_record_task_file (
    id bigint NOT NULL DEFAULT nextval('iot_video_record_task_file_seq'),
    task_id bigint NOT NULL,
    media_server_id bigint NOT NULL,
    record_id bigint NULL,
    file_size bigint NULL,
    duration_ms bigint NULL,
    role varchar(16) NOT NULL,
    directory_kind varchar(32) NOT NULL,
    file_path varchar(2048) NOT NULL,
    path_hash varchar(64) NOT NULL,
    metadata_version varchar(128) NOT NULL,
    content_digest varchar(255) NULL,
    ordinal integer NOT NULL DEFAULT 0,
    held boolean NOT NULL DEFAULT false,
    completed_at timestamp(3) NULL,
    verified_at timestamp(3) NULL,
    tenant_id bigint NOT NULL,
    creator varchar(64) NULL DEFAULT '',
    create_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NULL DEFAULT '',
    update_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted smallint NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_video_record_task_file PRIMARY KEY (id),
    CONSTRAINT ck_iot_video_record_task_file_deleted CHECK (deleted IN (0,1)),
    CONSTRAINT fk_video_task_file_task FOREIGN KEY (tenant_id,task_id)
        REFERENCES iot_video_record_task (tenant_id,id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_video_task_file_record FOREIGN KEY (tenant_id,record_id)
        REFERENCES iot_video_record (tenant_id,id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_video_task_file_node FOREIGN KEY (media_server_id)
        REFERENCES iot_video_media_server (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT uq_video_task_file_identity UNIQUE (tenant_id,task_id,media_server_id,directory_kind,path_hash,metadata_version),
    CONSTRAINT ck_video_task_file_role CHECK (role IN ('INPUT','SLICE','RESULT')),
    CONSTRAINT ck_video_task_file_directory CHECK (directory_kind IN ('MEDIA_RECORD','ASSISTANT_RESULT')),
    CONSTRAINT ck_video_task_file_size CHECK (file_size IS NULL OR file_size>=0),
    CONSTRAINT ck_video_task_file_duration CHECK (duration_ms IS NULL OR duration_ms>=0),
    CONSTRAINT ck_video_task_file_ordinal CHECK (ordinal>=0),
    CONSTRAINT ck_video_task_file_path CHECK (length(trim(file_path))>0 AND length(trim(metadata_version))>0),
    CONSTRAINT ck_video_task_file_hash CHECK (path_hash ~ '^[0-9a-fA-F]{64}$'),
    CONSTRAINT ck_video_task_file_verified CHECK (verified_at IS NULL OR
        (content_digest IS NOT NULL AND length(trim(content_digest))>0 AND file_size IS NOT NULL AND file_size>0))
);

COMMENT ON TABLE iot_video_record_task_file IS '录像任务文件关联与临时保护台账';
COMMENT ON COLUMN iot_video_record_task_file.id IS '关联编号';
COMMENT ON COLUMN iot_video_record_task_file.task_id IS '同租户任务编号';
COMMENT ON COLUMN iot_video_record_task_file.media_server_id IS '固定媒体节点编号';
COMMENT ON COLUMN iot_video_record_task_file.record_id IS '实际媒体录像索引编号，助手结果不得伪装索引';
COMMENT ON COLUMN iot_video_record_task_file.file_size IS '文件字节数';
COMMENT ON COLUMN iot_video_record_task_file.duration_ms IS '媒体时长，毫秒';
COMMENT ON COLUMN iot_video_record_task_file.role IS '文件角色';
COMMENT ON COLUMN iot_video_record_task_file.directory_kind IS '受控目录种类';
COMMENT ON COLUMN iot_video_record_task_file.file_path IS '真实规范化节点路径';
COMMENT ON COLUMN iot_video_record_task_file.path_hash IS '规范化路径摘要，命中后仍须比较完整路径';
COMMENT ON COLUMN iot_video_record_task_file.metadata_version IS '元数据观察版本，不能作为可信内容证明';
COMMENT ON COLUMN iot_video_record_task_file.content_digest IS '可信内容摘要或不可变版本，缺少可信能力时为空';
COMMENT ON COLUMN iot_video_record_task_file.ordinal IS '冻结输入顺序';
COMMENT ON COLUMN iot_video_record_task_file.held IS '是否仍持有文件保护权';
COMMENT ON COLUMN iot_video_record_task_file.completed_at IS '完成回调时间';
COMMENT ON COLUMN iot_video_record_task_file.verified_at IS '可信内容与真实非空文件核验时间';
COMMENT ON COLUMN iot_video_record_task_file.tenant_id IS '租户编号，不设默认值';
COMMENT ON COLUMN iot_video_record_task_file.creator IS '创建者';
COMMENT ON COLUMN iot_video_record_task_file.create_time IS '创建时间，毫秒精度';
COMMENT ON COLUMN iot_video_record_task_file.updater IS '更新者';
COMMENT ON COLUMN iot_video_record_task_file.update_time IS '更新时间，毫秒精度';
COMMENT ON COLUMN iot_video_record_task_file.deleted IS '软删除标记，零有效一删除；唯一身份与持有权不随软删除复用';

CREATE INDEX IF NOT EXISTS idx_video_task_due ON iot_video_record_task (state,next_attempt_at,claim_until) WHERE deleted=0;
CREATE INDEX IF NOT EXISTS idx_video_task_requester ON iot_video_record_task (tenant_id,requester_user_id,create_time DESC) WHERE deleted=0;
CREATE INDEX IF NOT EXISTS idx_video_task_file_order ON iot_video_record_task_file (tenant_id,task_id,ordinal,id);
CREATE INDEX IF NOT EXISTS idx_video_task_file_held ON iot_video_record_task_file (tenant_id,record_id) WHERE held=true;

-- 沿用独立库已有审计更新时间触发函数，不改动历史表或共享函数。
DO $do$
DECLARE t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['iot_video_record_task','iot_video_record_task_file'] LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_trigger WHERE tgrelid=t::regclass AND tgname='trg_' || t || '_update_time') THEN
            EXECUTE format('CREATE TRIGGER %I BEFORE UPDATE ON %I FOR EACH ROW EXECUTE FUNCTION iot_touch_update_time()',
                'trg_' || t || '_update_time',t);
        END IF;
    END LOOP;
END
$do$;

COMMIT;

-- =============================================================================
-- 物联网中心 iot PostgreSQL 建表脚本（产品、设备、物模型、Modbus、OTA、规则、告警、视频）
--
-- 目标库：iot 独立业务库（示例库名 mlr_iot），在该库的默认模式（public）下执行。
-- 版本要求：PostgreSQL 12 及以上（使用部分唯一索引、EXECUTE FUNCTION 触发器语法）。
-- 执行方式：psql -v ON_ERROR_STOP=1 -d mlr_iot -f 20260928_init_iot.sql
--           本文件已合并 MySQL 版 20260918_init_iot_video.sql、20260920_init_iot_video_alarm_cascade_source.sql、
--           20260920_alter_iot_video_snapshot.sql 三个文件，PG 下只执行本文件一个即可，无先后依赖。
-- 可重复执行：表、序列、索引用 IF NOT EXISTS；约束、触发器先查系统表再加；不含任何 DROP。
--           注意：已存在的表不会被修正结构，发布前请用 scripts/test-iot-pg-schema.py 核对。
--
-- 不包含：
--   1. 系统菜单、字典、权限：仍在系统库（MySQL）里，见 sql/mysql/iot/*menu*.sql。
--   2. 时序表 iot_device_message（设备消息）与 iot_device_property（属性历史）：由时序存储方案单独提供。
--   3. 旧 WVP 数据迁移脚本：MySQL 版 20260920_migrate_wvp_to_iot_video.sql 只适用于 MySQL。
--
-- 与 MySQL 版的写法差异（原意不变）：
--   1. 主键：id int8 + 每表一个序列（名字与实体 @KeySequence 一致），框架取序列值后显式写入 id；
--      列上另设 DEFAULT nextval，方便手工补数。数据迁移显式写入 id 后，须用 setval 把序列推到 max(id)。
--   2. 活动唯一：MySQL 用 active_* 生成列 + 唯一键；PG 改为部分唯一索引 WHERE deleted = 0，
--      逻辑删除后同值可再次新建。active_* 生成列在 PG 版不存在（实体类本就不映射它们）。
--   3. JSON 列：typeHandler 按字符串写入，PG 用 text 存（不用 jsonb，否则驱动按 varchar 绑定会报类型错误）；
--      视频表原为 MySQL JSON 类型的列，加 CHECK 校验内容必须是合法 JSON，与 MySQL JSON 类型行为一致。
--   4. 布尔：deleted 用 int2（框架逻辑删除按 0/1 字面量拼 SQL）；其余业务布尔字段用 bool。
--   5. update_time：PG 没有 ON UPDATE CURRENT_TIMESTAMP，用触发器 iot_touch_update_time 模拟：
--      UPDATE 语句没有改 update_time 时自动刷新为当前时间（按会话时区，JDBC 连接会设为应用时区）。
--   6. 字符比较：PG 默认区分大小写。MySQL 版国标编码列本就是 ascii_bin（区分大小写），行为一致；
--      node_code、组织 code、app/stream 等列在 MySQL utf8mb4_unicode_ci 下不区分大小写，PG 下区分。
--
-- 租户规则（与框架 TenantDatabaseInterceptor 一致）：
--   实体继承 TenantBaseDO，或继承 BaseDO 但没有 @TenantIgnore 的表，框架都会自动拼 tenant_id 条件，
--   所以这些表都有 tenant_id 列。唯一例外是平台共享的媒体节点 iot_video_media_server（@TenantIgnore）
--   与迁移映射表 iot_video_legacy_map（无实体，平台级）。
--   视频租户表 tenant_id 与 MySQL 版一致：NOT NULL 且故意不设默认值，漏填租户直接报错；
--   基础表沿用芋道写法 DEFAULT 0。
--   复合外键 (tenant_id, x_id) 只允许同租户关联；ON DELETE/UPDATE RESTRICT 禁止物理删除被引用的父记录。
--   逻辑删除不经过外键检查：服务仍须锁父记录并校验未删除、同租户与组织类型。
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 公共函数：模拟 MySQL 的 ON UPDATE CURRENT_TIMESTAMP
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION iot_touch_update_time() RETURNS trigger
    LANGUAGE plpgsql AS $fn$
BEGIN
    IF NEW.update_time IS NOT DISTINCT FROM OLD.update_time THEN
        NEW.update_time := CURRENT_TIMESTAMP;
    END IF;
    RETURN NEW;
END
$fn$;
COMMENT ON FUNCTION iot_touch_update_time() IS 'iot：UPDATE 未显式修改 update_time 时自动刷新为当前时间，模拟 MySQL ON UPDATE CURRENT_TIMESTAMP';

-- -----------------------------------------------------------------------------
-- iot_product_category：IoT 产品分类（芋道基础表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_product_category_seq START 1;

CREATE TABLE IF NOT EXISTS iot_product_category (
    id int8 NOT NULL DEFAULT nextval('iot_product_category_seq'),
    name varchar(255) NOT NULL DEFAULT '',
    sort int4 NOT NULL DEFAULT 0,
    status int4 NOT NULL DEFAULT 0,
    description varchar(500) NULL,
    creator varchar(64) NULL DEFAULT '',
    create_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NULL DEFAULT '',
    update_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    tenant_id int8 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_product_category PRIMARY KEY (id)
);

COMMENT ON TABLE iot_product_category IS 'IoT 产品分类';
COMMENT ON COLUMN iot_product_category.id IS '分类编号';
COMMENT ON COLUMN iot_product_category.name IS '分类名字';
COMMENT ON COLUMN iot_product_category.sort IS '分类排序';
COMMENT ON COLUMN iot_product_category.status IS '分类状态，枚举 CommonStatusEnum：0开启 1关闭';
COMMENT ON COLUMN iot_product_category.description IS '分类描述';
COMMENT ON COLUMN iot_product_category.creator IS '创建者';
COMMENT ON COLUMN iot_product_category.create_time IS '创建时间';
COMMENT ON COLUMN iot_product_category.updater IS '更新者';
COMMENT ON COLUMN iot_product_category.update_time IS '更新时间';
COMMENT ON COLUMN iot_product_category.deleted IS '是否删除，0有效 1删除';
COMMENT ON COLUMN iot_product_category.tenant_id IS '租户编号';
COMMENT ON SEQUENCE iot_product_category_seq IS 'iot_product_category 主键序列，对应实体 @KeySequence';

-- -----------------------------------------------------------------------------
-- iot_product：IoT 产品（芋道基础表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_product_seq START 1;

CREATE TABLE IF NOT EXISTS iot_product (
    id int8 NOT NULL DEFAULT nextval('iot_product_seq'),
    name varchar(255) NOT NULL DEFAULT '',
    product_key varchar(100) NOT NULL DEFAULT '',
    product_secret varchar(255) NULL,
    register_enabled bool NULL DEFAULT false,
    category_id int8 NULL,
    icon varchar(255) NULL,
    pic_url varchar(1024) NULL,
    description varchar(500) NULL,
    status int4 NOT NULL DEFAULT 0,
    device_type int4 NOT NULL DEFAULT 0,
    net_type int4 NULL,
    protocol_type varchar(32) NULL,
    serialize_type varchar(32) NULL,
    creator varchar(64) NULL DEFAULT '',
    create_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NULL DEFAULT '',
    update_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    tenant_id int8 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_product PRIMARY KEY (id)
);

COMMENT ON TABLE iot_product IS 'IoT 产品';
COMMENT ON COLUMN iot_product.id IS '产品编号';
COMMENT ON COLUMN iot_product.name IS '产品名称';
COMMENT ON COLUMN iot_product.product_key IS '产品标识';
COMMENT ON COLUMN iot_product.product_secret IS '产品密钥，用于一型一密动态注册';
COMMENT ON COLUMN iot_product.register_enabled IS '是否开启动态注册';
COMMENT ON COLUMN iot_product.category_id IS '产品分类编号，关联 iot_product_category.id';
COMMENT ON COLUMN iot_product.icon IS '产品图标';
COMMENT ON COLUMN iot_product.pic_url IS '产品图片地址';
COMMENT ON COLUMN iot_product.description IS '产品描述';
COMMENT ON COLUMN iot_product.status IS '产品状态，枚举 IotProductStatusEnum：0开发中 1已发布';
COMMENT ON COLUMN iot_product.device_type IS '设备类型，枚举 IotProductDeviceTypeEnum：0直连设备 1网关子设备 2网关设备';
COMMENT ON COLUMN iot_product.net_type IS '联网方式，枚举 IotNetTypeEnum';
COMMENT ON COLUMN iot_product.protocol_type IS '协议类型，枚举 IotProtocolTypeEnum';
COMMENT ON COLUMN iot_product.serialize_type IS '序列化类型，枚举 IotSerializeTypeEnum';
COMMENT ON COLUMN iot_product.creator IS '创建者';
COMMENT ON COLUMN iot_product.create_time IS '创建时间';
COMMENT ON COLUMN iot_product.updater IS '更新者';
COMMENT ON COLUMN iot_product.update_time IS '更新时间';
COMMENT ON COLUMN iot_product.deleted IS '是否删除，0有效 1删除';
COMMENT ON COLUMN iot_product.tenant_id IS '租户编号';
COMMENT ON SEQUENCE iot_product_seq IS 'iot_product 主键序列，对应实体 @KeySequence';

CREATE INDEX IF NOT EXISTS idx_iot_product_key ON iot_product (product_key);

-- -----------------------------------------------------------------------------
-- iot_thing_model：IoT 产品物模型功能（芋道基础表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_thing_model_seq START 1;

CREATE TABLE IF NOT EXISTS iot_thing_model (
    id int8 NOT NULL DEFAULT nextval('iot_thing_model_seq'),
    identifier varchar(100) NOT NULL DEFAULT '',
    name varchar(255) NOT NULL DEFAULT '',
    description varchar(500) NULL,
    product_id int8 NOT NULL,
    product_key varchar(100) NULL,
    type int4 NOT NULL DEFAULT 1,
    property text NULL,
    event text NULL,
    service text NULL,
    creator varchar(64) NULL DEFAULT '',
    create_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NULL DEFAULT '',
    update_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    tenant_id int8 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_thing_model PRIMARY KEY (id)
);

COMMENT ON TABLE iot_thing_model IS 'IoT 产品物模型功能';
COMMENT ON COLUMN iot_thing_model.id IS '物模型功能编号';
COMMENT ON COLUMN iot_thing_model.identifier IS '功能标识';
COMMENT ON COLUMN iot_thing_model.name IS '功能名称';
COMMENT ON COLUMN iot_thing_model.description IS '功能描述';
COMMENT ON COLUMN iot_thing_model.product_id IS '产品编号，关联 iot_product.id';
COMMENT ON COLUMN iot_thing_model.product_key IS '产品标识，冗余 iot_product.product_key';
COMMENT ON COLUMN iot_thing_model.type IS '功能类型，枚举 IotThingModelTypeEnum：1属性 2服务 3事件';
COMMENT ON COLUMN iot_thing_model.property IS '属性定义，JSON 字符串，由 JacksonTypeHandler 读写';
COMMENT ON COLUMN iot_thing_model.event IS '事件定义，JSON 字符串，由 JacksonTypeHandler 读写';
COMMENT ON COLUMN iot_thing_model.service IS '服务定义，JSON 字符串，由 JacksonTypeHandler 读写';
COMMENT ON COLUMN iot_thing_model.creator IS '创建者';
COMMENT ON COLUMN iot_thing_model.create_time IS '创建时间';
COMMENT ON COLUMN iot_thing_model.updater IS '更新者';
COMMENT ON COLUMN iot_thing_model.update_time IS '更新时间';
COMMENT ON COLUMN iot_thing_model.deleted IS '是否删除，0有效 1删除';
COMMENT ON COLUMN iot_thing_model.tenant_id IS '租户编号';
COMMENT ON SEQUENCE iot_thing_model_seq IS 'iot_thing_model 主键序列，对应实体 @KeySequence';

CREATE INDEX IF NOT EXISTS idx_iot_thing_model_product ON iot_thing_model (product_id);
CREATE INDEX IF NOT EXISTS idx_iot_thing_model_product_key ON iot_thing_model (product_key);

-- -----------------------------------------------------------------------------
-- iot_device_group：IoT 设备分组（芋道基础表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_device_group_seq START 1;

CREATE TABLE IF NOT EXISTS iot_device_group (
    id int8 NOT NULL DEFAULT nextval('iot_device_group_seq'),
    name varchar(255) NOT NULL DEFAULT '',
    status int4 NOT NULL DEFAULT 0,
    description varchar(500) NULL,
    creator varchar(64) NULL DEFAULT '',
    create_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NULL DEFAULT '',
    update_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    tenant_id int8 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_device_group PRIMARY KEY (id)
);

COMMENT ON TABLE iot_device_group IS 'IoT 设备分组';
COMMENT ON COLUMN iot_device_group.id IS '分组编号';
COMMENT ON COLUMN iot_device_group.name IS '分组名字';
COMMENT ON COLUMN iot_device_group.status IS '分组状态，枚举 CommonStatusEnum：0开启 1关闭';
COMMENT ON COLUMN iot_device_group.description IS '分组描述';
COMMENT ON COLUMN iot_device_group.creator IS '创建者';
COMMENT ON COLUMN iot_device_group.create_time IS '创建时间';
COMMENT ON COLUMN iot_device_group.updater IS '更新者';
COMMENT ON COLUMN iot_device_group.update_time IS '更新时间';
COMMENT ON COLUMN iot_device_group.deleted IS '是否删除，0有效 1删除';
COMMENT ON COLUMN iot_device_group.tenant_id IS '租户编号';
COMMENT ON SEQUENCE iot_device_group_seq IS 'iot_device_group 主键序列，对应实体 @KeySequence';

-- -----------------------------------------------------------------------------
-- iot_device：IoT 设备（芋道基础表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_device_seq START 1;

CREATE TABLE IF NOT EXISTS iot_device (
    id int8 NOT NULL DEFAULT nextval('iot_device_seq'),
    device_name varchar(255) NOT NULL DEFAULT '',
    nickname varchar(255) NULL,
    serial_number varchar(255) NULL,
    pic_url varchar(1024) NULL,
    group_ids varchar(1024) NULL,
    product_id int8 NOT NULL,
    product_key varchar(100) NULL,
    device_type int4 NULL,
    gateway_id int8 NULL,
    state int4 NOT NULL DEFAULT 0,
    online_time timestamp NULL,
    offline_time timestamp NULL,
    active_time timestamp NULL,
    firmware_id int8 NULL,
    device_secret varchar(255) NULL,
    latitude numeric(11,8) NULL,
    longitude numeric(12,8) NULL,
    config text NULL,
    creator varchar(64) NULL DEFAULT '',
    create_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NULL DEFAULT '',
    update_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    tenant_id int8 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_device PRIMARY KEY (id)
);

COMMENT ON TABLE iot_device IS 'IoT 设备';
COMMENT ON COLUMN iot_device.id IS '设备编号';
COMMENT ON COLUMN iot_device.device_name IS '设备名称，在产品内唯一（由服务校验）';
COMMENT ON COLUMN iot_device.nickname IS '设备备注名称';
COMMENT ON COLUMN iot_device.serial_number IS '设备序列号';
COMMENT ON COLUMN iot_device.pic_url IS '设备图片地址';
COMMENT ON COLUMN iot_device.group_ids IS '设备分组编号集合，逗号分隔，由 LongSetTypeHandler 读写';
COMMENT ON COLUMN iot_device.product_id IS '产品编号，关联 iot_product.id';
COMMENT ON COLUMN iot_device.product_key IS '产品标识，冗余 iot_product.product_key';
COMMENT ON COLUMN iot_device.device_type IS '设备类型，冗余 iot_product.device_type';
COMMENT ON COLUMN iot_device.gateway_id IS '网关设备编号，子设备关联的网关 iot_device.id';
COMMENT ON COLUMN iot_device.state IS '设备状态，枚举 IotDeviceStateEnum：0未激活 1在线 2离线';
COMMENT ON COLUMN iot_device.online_time IS '最后上线时间';
COMMENT ON COLUMN iot_device.offline_time IS '最后离线时间';
COMMENT ON COLUMN iot_device.active_time IS '设备激活时间';
COMMENT ON COLUMN iot_device.firmware_id IS '当前固件编号，关联 iot_ota_firmware.id';
COMMENT ON COLUMN iot_device.device_secret IS '设备密钥，用于设备认证';
COMMENT ON COLUMN iot_device.latitude IS '设备位置纬度，度';
COMMENT ON COLUMN iot_device.longitude IS '设备位置经度，度';
COMMENT ON COLUMN iot_device.config IS '设备配置，JSON 字符串，可下发给设备';
COMMENT ON COLUMN iot_device.creator IS '创建者';
COMMENT ON COLUMN iot_device.create_time IS '创建时间';
COMMENT ON COLUMN iot_device.updater IS '更新者';
COMMENT ON COLUMN iot_device.update_time IS '更新时间';
COMMENT ON COLUMN iot_device.deleted IS '是否删除，0有效 1删除';
COMMENT ON COLUMN iot_device.tenant_id IS '租户编号';
COMMENT ON SEQUENCE iot_device_seq IS 'iot_device 主键序列，对应实体 @KeySequence';

CREATE INDEX IF NOT EXISTS idx_iot_device_product ON iot_device (product_id);
CREATE INDEX IF NOT EXISTS idx_iot_device_product_key_name ON iot_device (product_key, device_name);
CREATE INDEX IF NOT EXISTS idx_iot_device_gateway ON iot_device (gateway_id);
CREATE INDEX IF NOT EXISTS idx_iot_device_serial_number ON iot_device (serial_number);

-- -----------------------------------------------------------------------------
-- iot_device_modbus_config：IoT 设备 Modbus 连接配置（芋道基础表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_device_modbus_config_seq START 1;

CREATE TABLE IF NOT EXISTS iot_device_modbus_config (
    id int8 NOT NULL DEFAULT nextval('iot_device_modbus_config_seq'),
    product_id int8 NULL,
    device_id int8 NOT NULL,
    ip varchar(64) NULL,
    port int4 NULL,
    slave_id int4 NULL,
    timeout int4 NULL,
    retry_interval int4 NULL,
    mode int4 NULL,
    frame_format int4 NULL,
    status int4 NOT NULL DEFAULT 0,
    creator varchar(64) NULL DEFAULT '',
    create_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NULL DEFAULT '',
    update_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    tenant_id int8 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_device_modbus_config PRIMARY KEY (id)
);

COMMENT ON TABLE iot_device_modbus_config IS 'IoT 设备 Modbus 连接配置';
COMMENT ON COLUMN iot_device_modbus_config.id IS '主键';
COMMENT ON COLUMN iot_device_modbus_config.product_id IS '产品编号，关联 iot_product.id';
COMMENT ON COLUMN iot_device_modbus_config.device_id IS '设备编号，关联 iot_device.id';
COMMENT ON COLUMN iot_device_modbus_config.ip IS 'Modbus 服务器 IP 地址';
COMMENT ON COLUMN iot_device_modbus_config.port IS 'Modbus 服务器端口';
COMMENT ON COLUMN iot_device_modbus_config.slave_id IS '从站地址';
COMMENT ON COLUMN iot_device_modbus_config.timeout IS '连接超时时间，毫秒';
COMMENT ON COLUMN iot_device_modbus_config.retry_interval IS '重试间隔，毫秒';
COMMENT ON COLUMN iot_device_modbus_config.mode IS '模式，枚举 IotModbusModeEnum';
COMMENT ON COLUMN iot_device_modbus_config.frame_format IS '数据帧格式，枚举 IotModbusFrameFormatEnum';
COMMENT ON COLUMN iot_device_modbus_config.status IS '状态，枚举 CommonStatusEnum：0开启 1关闭';
COMMENT ON COLUMN iot_device_modbus_config.creator IS '创建者';
COMMENT ON COLUMN iot_device_modbus_config.create_time IS '创建时间';
COMMENT ON COLUMN iot_device_modbus_config.updater IS '更新者';
COMMENT ON COLUMN iot_device_modbus_config.update_time IS '更新时间';
COMMENT ON COLUMN iot_device_modbus_config.deleted IS '是否删除，0有效 1删除';
COMMENT ON COLUMN iot_device_modbus_config.tenant_id IS '租户编号';
COMMENT ON SEQUENCE iot_device_modbus_config_seq IS 'iot_device_modbus_config 主键序列，对应实体 @KeySequence';

CREATE INDEX IF NOT EXISTS idx_iot_device_modbus_config_device ON iot_device_modbus_config (device_id);

-- -----------------------------------------------------------------------------
-- iot_device_modbus_point：IoT 设备 Modbus 点位配置（芋道基础表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_device_modbus_point_seq START 1;

CREATE TABLE IF NOT EXISTS iot_device_modbus_point (
    id int8 NOT NULL DEFAULT nextval('iot_device_modbus_point_seq'),
    device_id int8 NOT NULL,
    thing_model_id int8 NULL,
    identifier varchar(100) NULL,
    name varchar(255) NULL,
    function_code int4 NULL,
    register_address int4 NULL,
    register_count int4 NULL,
    byte_order varchar(16) NULL,
    raw_data_type varchar(32) NULL,
    scale numeric(20,10) NULL,
    poll_interval int4 NULL,
    status int4 NOT NULL DEFAULT 0,
    creator varchar(64) NULL DEFAULT '',
    create_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NULL DEFAULT '',
    update_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    tenant_id int8 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_device_modbus_point PRIMARY KEY (id)
);

COMMENT ON TABLE iot_device_modbus_point IS 'IoT 设备 Modbus 点位配置';
COMMENT ON COLUMN iot_device_modbus_point.id IS '主键';
COMMENT ON COLUMN iot_device_modbus_point.device_id IS '设备编号，关联 iot_device.id';
COMMENT ON COLUMN iot_device_modbus_point.thing_model_id IS '物模型属性编号，关联 iot_thing_model.id';
COMMENT ON COLUMN iot_device_modbus_point.identifier IS '属性标识符，冗余 iot_thing_model.identifier';
COMMENT ON COLUMN iot_device_modbus_point.name IS '属性名称，冗余 iot_thing_model.name';
COMMENT ON COLUMN iot_device_modbus_point.function_code IS 'Modbus 功能码，FC01 至 FC04';
COMMENT ON COLUMN iot_device_modbus_point.register_address IS '寄存器起始地址';
COMMENT ON COLUMN iot_device_modbus_point.register_count IS '寄存器数量';
COMMENT ON COLUMN iot_device_modbus_point.byte_order IS '字节序，枚举 IotModbusByteOrderEnum';
COMMENT ON COLUMN iot_device_modbus_point.raw_data_type IS '原始数据类型，枚举 IotModbusRawDataTypeEnum';
COMMENT ON COLUMN iot_device_modbus_point.scale IS '缩放因子';
COMMENT ON COLUMN iot_device_modbus_point.poll_interval IS '轮询间隔，毫秒';
COMMENT ON COLUMN iot_device_modbus_point.status IS '状态，枚举 CommonStatusEnum：0开启 1关闭';
COMMENT ON COLUMN iot_device_modbus_point.creator IS '创建者';
COMMENT ON COLUMN iot_device_modbus_point.create_time IS '创建时间';
COMMENT ON COLUMN iot_device_modbus_point.updater IS '更新者';
COMMENT ON COLUMN iot_device_modbus_point.update_time IS '更新时间';
COMMENT ON COLUMN iot_device_modbus_point.deleted IS '是否删除，0有效 1删除';
COMMENT ON COLUMN iot_device_modbus_point.tenant_id IS '租户编号';
COMMENT ON SEQUENCE iot_device_modbus_point_seq IS 'iot_device_modbus_point 主键序列，对应实体 @KeySequence';

CREATE INDEX IF NOT EXISTS idx_iot_device_modbus_point_device ON iot_device_modbus_point (device_id);

-- -----------------------------------------------------------------------------
-- iot_ota_firmware：IoT OTA 固件（芋道基础表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_ota_firmware_seq START 1;

CREATE TABLE IF NOT EXISTS iot_ota_firmware (
    id int8 NOT NULL DEFAULT nextval('iot_ota_firmware_seq'),
    name varchar(255) NOT NULL DEFAULT '',
    description varchar(500) NULL,
    version varchar(64) NOT NULL DEFAULT '',
    product_id int8 NOT NULL,
    file_url varchar(1024) NULL,
    file_size int8 NULL,
    file_digest_algorithm varchar(32) NULL,
    file_digest_value varchar(128) NULL,
    creator varchar(64) NULL DEFAULT '',
    create_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NULL DEFAULT '',
    update_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    tenant_id int8 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_ota_firmware PRIMARY KEY (id)
);

COMMENT ON TABLE iot_ota_firmware IS 'IoT OTA 固件';
COMMENT ON COLUMN iot_ota_firmware.id IS '固件编号';
COMMENT ON COLUMN iot_ota_firmware.name IS '固件名称';
COMMENT ON COLUMN iot_ota_firmware.description IS '固件描述';
COMMENT ON COLUMN iot_ota_firmware.version IS '版本号';
COMMENT ON COLUMN iot_ota_firmware.product_id IS '产品编号，关联 iot_product.id';
COMMENT ON COLUMN iot_ota_firmware.file_url IS '固件文件地址';
COMMENT ON COLUMN iot_ota_firmware.file_size IS '固件文件大小，字节';
COMMENT ON COLUMN iot_ota_firmware.file_digest_algorithm IS '固件文件签名算法，目前只用 MD5';
COMMENT ON COLUMN iot_ota_firmware.file_digest_value IS '固件文件签名结果';
COMMENT ON COLUMN iot_ota_firmware.creator IS '创建者';
COMMENT ON COLUMN iot_ota_firmware.create_time IS '创建时间';
COMMENT ON COLUMN iot_ota_firmware.updater IS '更新者';
COMMENT ON COLUMN iot_ota_firmware.update_time IS '更新时间';
COMMENT ON COLUMN iot_ota_firmware.deleted IS '是否删除，0有效 1删除';
COMMENT ON COLUMN iot_ota_firmware.tenant_id IS '租户编号';
COMMENT ON SEQUENCE iot_ota_firmware_seq IS 'iot_ota_firmware 主键序列，对应实体 @KeySequence';

CREATE INDEX IF NOT EXISTS idx_iot_ota_firmware_product ON iot_ota_firmware (product_id);

-- -----------------------------------------------------------------------------
-- iot_ota_task：IoT OTA 升级任务（芋道基础表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_ota_task_seq START 1;

CREATE TABLE IF NOT EXISTS iot_ota_task (
    id int8 NOT NULL DEFAULT nextval('iot_ota_task_seq'),
    name varchar(255) NOT NULL DEFAULT '',
    description varchar(500) NULL,
    firmware_id int8 NOT NULL,
    status int4 NOT NULL DEFAULT 0,
    device_scope int4 NULL,
    device_total_count int4 NOT NULL DEFAULT 0,
    device_success_count int4 NOT NULL DEFAULT 0,
    creator varchar(64) NULL DEFAULT '',
    create_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NULL DEFAULT '',
    update_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    tenant_id int8 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_ota_task PRIMARY KEY (id)
);

COMMENT ON TABLE iot_ota_task IS 'IoT OTA 升级任务';
COMMENT ON COLUMN iot_ota_task.id IS '任务编号';
COMMENT ON COLUMN iot_ota_task.name IS '任务名称';
COMMENT ON COLUMN iot_ota_task.description IS '任务描述';
COMMENT ON COLUMN iot_ota_task.firmware_id IS '固件编号，关联 iot_ota_firmware.id';
COMMENT ON COLUMN iot_ota_task.status IS '任务状态，枚举 IotOtaTaskStatusEnum';
COMMENT ON COLUMN iot_ota_task.device_scope IS '设备升级范围，枚举 IotOtaTaskDeviceScopeEnum';
COMMENT ON COLUMN iot_ota_task.device_total_count IS '设备总数';
COMMENT ON COLUMN iot_ota_task.device_success_count IS '升级成功设备数';
COMMENT ON COLUMN iot_ota_task.creator IS '创建者';
COMMENT ON COLUMN iot_ota_task.create_time IS '创建时间';
COMMENT ON COLUMN iot_ota_task.updater IS '更新者';
COMMENT ON COLUMN iot_ota_task.update_time IS '更新时间';
COMMENT ON COLUMN iot_ota_task.deleted IS '是否删除，0有效 1删除';
COMMENT ON COLUMN iot_ota_task.tenant_id IS '租户编号';
COMMENT ON SEQUENCE iot_ota_task_seq IS 'iot_ota_task 主键序列，对应实体 @KeySequence';

CREATE INDEX IF NOT EXISTS idx_iot_ota_task_firmware ON iot_ota_task (firmware_id);

-- -----------------------------------------------------------------------------
-- iot_ota_task_record：IoT OTA 升级任务记录（芋道基础表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_ota_task_record_seq START 1;

CREATE TABLE IF NOT EXISTS iot_ota_task_record (
    id int8 NOT NULL DEFAULT nextval('iot_ota_task_record_seq'),
    firmware_id int8 NULL,
    task_id int8 NOT NULL,
    device_id int8 NOT NULL,
    from_firmware_id int8 NULL,
    status int4 NOT NULL DEFAULT 0,
    progress int4 NOT NULL DEFAULT 0,
    description varchar(500) NULL,
    creator varchar(64) NULL DEFAULT '',
    create_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NULL DEFAULT '',
    update_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    tenant_id int8 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_ota_task_record PRIMARY KEY (id)
);

COMMENT ON TABLE iot_ota_task_record IS 'IoT OTA 升级任务记录';
COMMENT ON COLUMN iot_ota_task_record.id IS '升级记录编号';
COMMENT ON COLUMN iot_ota_task_record.firmware_id IS '固件编号，关联 iot_ota_firmware.id';
COMMENT ON COLUMN iot_ota_task_record.task_id IS '任务编号，关联 iot_ota_task.id';
COMMENT ON COLUMN iot_ota_task_record.device_id IS '设备编号，关联 iot_device.id';
COMMENT ON COLUMN iot_ota_task_record.from_firmware_id IS '升级前的固件编号';
COMMENT ON COLUMN iot_ota_task_record.status IS '升级状态，枚举 IotOtaTaskRecordStatusEnum';
COMMENT ON COLUMN iot_ota_task_record.progress IS '升级进度，百分比';
COMMENT ON COLUMN iot_ota_task_record.description IS '最后一次升级进度描述';
COMMENT ON COLUMN iot_ota_task_record.creator IS '创建者';
COMMENT ON COLUMN iot_ota_task_record.create_time IS '创建时间';
COMMENT ON COLUMN iot_ota_task_record.updater IS '更新者';
COMMENT ON COLUMN iot_ota_task_record.update_time IS '更新时间';
COMMENT ON COLUMN iot_ota_task_record.deleted IS '是否删除，0有效 1删除';
COMMENT ON COLUMN iot_ota_task_record.tenant_id IS '租户编号';
COMMENT ON SEQUENCE iot_ota_task_record_seq IS 'iot_ota_task_record 主键序列，对应实体 @KeySequence';

CREATE INDEX IF NOT EXISTS idx_iot_ota_task_record_task ON iot_ota_task_record (task_id);
CREATE INDEX IF NOT EXISTS idx_iot_ota_task_record_device ON iot_ota_task_record (device_id);

-- -----------------------------------------------------------------------------
-- iot_data_sink：IoT 数据流转目的（芋道基础表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_data_bridge_seq START 1;

CREATE TABLE IF NOT EXISTS iot_data_sink (
    id int8 NOT NULL DEFAULT nextval('iot_data_bridge_seq'),
    name varchar(255) NOT NULL DEFAULT '',
    description varchar(500) NULL,
    status int4 NOT NULL DEFAULT 0,
    type int4 NOT NULL,
    config text NULL,
    creator varchar(64) NULL DEFAULT '',
    create_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NULL DEFAULT '',
    update_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    tenant_id int8 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_data_sink PRIMARY KEY (id)
);

COMMENT ON TABLE iot_data_sink IS 'IoT 数据流转目的';
COMMENT ON COLUMN iot_data_sink.id IS '数据流转目的编号';
COMMENT ON COLUMN iot_data_sink.name IS '数据流转目的名称';
COMMENT ON COLUMN iot_data_sink.description IS '数据流转目的描述';
COMMENT ON COLUMN iot_data_sink.status IS '状态，枚举 CommonStatusEnum：0开启 1关闭';
COMMENT ON COLUMN iot_data_sink.type IS '目的类型，枚举 IotDataSinkTypeEnum';
COMMENT ON COLUMN iot_data_sink.config IS '目的配置，JSON 字符串，由 JacksonTypeHandler 读写';
COMMENT ON COLUMN iot_data_sink.creator IS '创建者';
COMMENT ON COLUMN iot_data_sink.create_time IS '创建时间';
COMMENT ON COLUMN iot_data_sink.updater IS '更新者';
COMMENT ON COLUMN iot_data_sink.update_time IS '更新时间';
COMMENT ON COLUMN iot_data_sink.deleted IS '是否删除，0有效 1删除';
COMMENT ON COLUMN iot_data_sink.tenant_id IS '租户编号';
COMMENT ON SEQUENCE iot_data_bridge_seq IS 'iot_data_sink 主键序列，对应实体 @KeySequence';

-- -----------------------------------------------------------------------------
-- iot_data_rule：IoT 数据流转规则（芋道基础表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_data_rule_seq START 1;

CREATE TABLE IF NOT EXISTS iot_data_rule (
    id int8 NOT NULL DEFAULT nextval('iot_data_rule_seq'),
    name varchar(128) NOT NULL DEFAULT '',
    description varchar(256) NULL DEFAULT '',
    status int4 NOT NULL DEFAULT 0,
    source_configs text NULL,
    sink_ids varchar(512) NULL,
    creator varchar(64) NULL DEFAULT '',
    create_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NULL DEFAULT '',
    update_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    tenant_id int8 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_data_rule PRIMARY KEY (id)
);

COMMENT ON TABLE iot_data_rule IS 'IoT 数据流转规则';
COMMENT ON COLUMN iot_data_rule.id IS '数据流转规则编号';
COMMENT ON COLUMN iot_data_rule.name IS '数据流转规则名称';
COMMENT ON COLUMN iot_data_rule.description IS '数据流转规则描述';
COMMENT ON COLUMN iot_data_rule.status IS '状态，枚举 CommonStatusEnum：0开启 1关闭';
COMMENT ON COLUMN iot_data_rule.source_configs IS '数据源配置数组，JSON 字符串，由 JacksonTypeHandler 读写';
COMMENT ON COLUMN iot_data_rule.sink_ids IS '数据目的编号数组，逗号分隔，由 LongListTypeHandler 读写';
COMMENT ON COLUMN iot_data_rule.creator IS '创建者';
COMMENT ON COLUMN iot_data_rule.create_time IS '创建时间';
COMMENT ON COLUMN iot_data_rule.updater IS '更新者';
COMMENT ON COLUMN iot_data_rule.update_time IS '更新时间';
COMMENT ON COLUMN iot_data_rule.deleted IS '是否删除，0有效 1删除';
COMMENT ON COLUMN iot_data_rule.tenant_id IS '租户编号';
COMMENT ON SEQUENCE iot_data_rule_seq IS 'iot_data_rule 主键序列，对应实体 @KeySequence';

-- -----------------------------------------------------------------------------
-- iot_scene_rule：IoT 场景联动规则（芋道基础表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_scene_rule_seq START 1;

CREATE TABLE IF NOT EXISTS iot_scene_rule (
    id int8 NOT NULL DEFAULT nextval('iot_scene_rule_seq'),
    name varchar(255) NOT NULL DEFAULT '',
    description varchar(500) NULL,
    status int4 NOT NULL DEFAULT 0,
    last_trigger_time timestamp NULL,
    triggers text NULL,
    actions text NULL,
    creator varchar(64) NULL DEFAULT '',
    create_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NULL DEFAULT '',
    update_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    tenant_id int8 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_scene_rule PRIMARY KEY (id)
);

COMMENT ON TABLE iot_scene_rule IS 'IoT 场景联动规则';
COMMENT ON COLUMN iot_scene_rule.id IS '场景联动编号';
COMMENT ON COLUMN iot_scene_rule.name IS '场景联动名称';
COMMENT ON COLUMN iot_scene_rule.description IS '场景联动描述';
COMMENT ON COLUMN iot_scene_rule.status IS '状态，枚举 CommonStatusEnum：0开启 1关闭';
COMMENT ON COLUMN iot_scene_rule.last_trigger_time IS '最后触发时间';
COMMENT ON COLUMN iot_scene_rule.triggers IS '触发器配置数组，JSON 字符串，由 JacksonTypeHandler 读写';
COMMENT ON COLUMN iot_scene_rule.actions IS '执行动作配置数组，JSON 字符串，由 JacksonTypeHandler 读写';
COMMENT ON COLUMN iot_scene_rule.creator IS '创建者';
COMMENT ON COLUMN iot_scene_rule.create_time IS '创建时间';
COMMENT ON COLUMN iot_scene_rule.updater IS '更新者';
COMMENT ON COLUMN iot_scene_rule.update_time IS '更新时间';
COMMENT ON COLUMN iot_scene_rule.deleted IS '是否删除，0有效 1删除';
COMMENT ON COLUMN iot_scene_rule.tenant_id IS '租户编号';
COMMENT ON SEQUENCE iot_scene_rule_seq IS 'iot_scene_rule 主键序列，对应实体 @KeySequence';

-- -----------------------------------------------------------------------------
-- iot_alert_config：IoT 告警配置（芋道基础表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_alert_config_seq START 1;

CREATE TABLE IF NOT EXISTS iot_alert_config (
    id int8 NOT NULL DEFAULT nextval('iot_alert_config_seq'),
    name varchar(255) NOT NULL DEFAULT '',
    description varchar(500) NULL,
    level int4 NULL,
    status int4 NOT NULL DEFAULT 0,
    scene_rule_ids varchar(1024) NULL,
    receive_user_ids varchar(1024) NULL,
    receive_types varchar(256) NULL,
    sms_template_code varchar(64) NULL,
    mail_template_code varchar(64) NULL,
    notify_template_code varchar(64) NULL,
    creator varchar(64) NULL DEFAULT '',
    create_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NULL DEFAULT '',
    update_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    tenant_id int8 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_alert_config PRIMARY KEY (id)
);

COMMENT ON TABLE iot_alert_config IS 'IoT 告警配置';
COMMENT ON COLUMN iot_alert_config.id IS '配置编号';
COMMENT ON COLUMN iot_alert_config.name IS '配置名称';
COMMENT ON COLUMN iot_alert_config.description IS '配置描述';
COMMENT ON COLUMN iot_alert_config.level IS '告警级别，字典 iot_alert_level';
COMMENT ON COLUMN iot_alert_config.status IS '配置状态，枚举 CommonStatusEnum：0开启 1关闭';
COMMENT ON COLUMN iot_alert_config.scene_rule_ids IS '关联的场景联动规则编号数组，逗号分隔，由 LongListTypeHandler 读写';
COMMENT ON COLUMN iot_alert_config.receive_user_ids IS '接收的用户编号数组，逗号分隔，由 LongListTypeHandler 读写';
COMMENT ON COLUMN iot_alert_config.receive_types IS '接收方式数组，逗号分隔，由 IntegerListTypeHandler 读写';
COMMENT ON COLUMN iot_alert_config.sms_template_code IS '短信模板编码';
COMMENT ON COLUMN iot_alert_config.mail_template_code IS '邮件模板编码';
COMMENT ON COLUMN iot_alert_config.notify_template_code IS '站内信模板编码';
COMMENT ON COLUMN iot_alert_config.creator IS '创建者';
COMMENT ON COLUMN iot_alert_config.create_time IS '创建时间';
COMMENT ON COLUMN iot_alert_config.updater IS '更新者';
COMMENT ON COLUMN iot_alert_config.update_time IS '更新时间';
COMMENT ON COLUMN iot_alert_config.deleted IS '是否删除，0有效 1删除';
COMMENT ON COLUMN iot_alert_config.tenant_id IS '租户编号';
COMMENT ON SEQUENCE iot_alert_config_seq IS 'iot_alert_config 主键序列，对应实体 @KeySequence';

-- -----------------------------------------------------------------------------
-- iot_alert_record：IoT 告警记录（芋道基础表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_alert_record_seq START 1;

CREATE TABLE IF NOT EXISTS iot_alert_record (
    id int8 NOT NULL DEFAULT nextval('iot_alert_record_seq'),
    config_id int8 NULL,
    config_name varchar(255) NULL,
    config_level int4 NULL,
    scene_rule_id int8 NULL,
    product_id int8 NULL,
    device_id int8 NULL,
    device_message text NULL,
    process_status bool NOT NULL DEFAULT false,
    process_remark varchar(500) NULL,
    creator varchar(64) NULL DEFAULT '',
    create_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NULL DEFAULT '',
    update_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    tenant_id int8 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_alert_record PRIMARY KEY (id)
);

COMMENT ON TABLE iot_alert_record IS 'IoT 告警记录';
COMMENT ON COLUMN iot_alert_record.id IS '记录编号';
COMMENT ON COLUMN iot_alert_record.config_id IS '告警配置编号，关联 iot_alert_config.id';
COMMENT ON COLUMN iot_alert_record.config_name IS '告警名称，冗余 iot_alert_config.name';
COMMENT ON COLUMN iot_alert_record.config_level IS '告警级别，冗余 iot_alert_config.level';
COMMENT ON COLUMN iot_alert_record.scene_rule_id IS '场景联动规则编号，关联 iot_scene_rule.id';
COMMENT ON COLUMN iot_alert_record.product_id IS '产品编号，关联 iot_product.id';
COMMENT ON COLUMN iot_alert_record.device_id IS '设备编号，关联 iot_device.id';
COMMENT ON COLUMN iot_alert_record.device_message IS '触发告警的设备消息，JSON 字符串，由 JacksonTypeHandler 读写';
COMMENT ON COLUMN iot_alert_record.process_status IS '是否已处理';
COMMENT ON COLUMN iot_alert_record.process_remark IS '处理结果备注';
COMMENT ON COLUMN iot_alert_record.creator IS '创建者';
COMMENT ON COLUMN iot_alert_record.create_time IS '创建时间';
COMMENT ON COLUMN iot_alert_record.updater IS '更新者';
COMMENT ON COLUMN iot_alert_record.update_time IS '更新时间';
COMMENT ON COLUMN iot_alert_record.deleted IS '是否删除，0有效 1删除';
COMMENT ON COLUMN iot_alert_record.tenant_id IS '租户编号';
COMMENT ON SEQUENCE iot_alert_record_seq IS 'iot_alert_record 主键序列，对应实体 @KeySequence';

CREATE INDEX IF NOT EXISTS idx_iot_alert_record_config ON iot_alert_record (config_id);
CREATE INDEX IF NOT EXISTS idx_iot_alert_record_device ON iot_alert_record (device_id);

-- -----------------------------------------------------------------------------
-- iot_video_organization：视频组织（视频租户表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_video_organization_seq START 1;

CREATE TABLE IF NOT EXISTS iot_video_organization (
    id int8 NOT NULL DEFAULT nextval('iot_video_organization_seq'),
    parent_id int8 NULL,
    kind varchar(16) NOT NULL,
    code varchar(64) NOT NULL,
    name varchar(255) NOT NULL,
    sort int4 NOT NULL DEFAULT 0,
    extra text NULL,
    tenant_id int8 NOT NULL,
    creator varchar(64) NOT NULL DEFAULT '',
    create_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NOT NULL DEFAULT '',
    update_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_video_organization PRIMARY KEY (id)
);

COMMENT ON TABLE iot_video_organization IS '视频组织';
COMMENT ON COLUMN iot_video_organization.id IS '组织主键';
COMMENT ON COLUMN iot_video_organization.parent_id IS '父组织主键，NULL表示根';
COMMENT ON COLUMN iot_video_organization.kind IS '组织类型GROUP分组或REGION区域';
COMMENT ON COLUMN iot_video_organization.code IS '租户内同类型组织编码';
COMMENT ON COLUMN iot_video_organization.name IS '组织名称';
COMMENT ON COLUMN iot_video_organization.sort IS '显示顺序';
COMMENT ON COLUMN iot_video_organization.extra IS '逐字段保留的来源元数据，JSON 字符串，由 JacksonTypeHandler 读写';
COMMENT ON COLUMN iot_video_organization.tenant_id IS '租户编号，必须由登录或可信设备归属上下文填充，故意不设默认值';
COMMENT ON COLUMN iot_video_organization.creator IS '创建者';
COMMENT ON COLUMN iot_video_organization.create_time IS '创建时间';
COMMENT ON COLUMN iot_video_organization.updater IS '更新者';
COMMENT ON COLUMN iot_video_organization.update_time IS '更新时间，更新行时由触发器自动刷新';
COMMENT ON COLUMN iot_video_organization.deleted IS '逻辑删除标志，0有效 1删除';
COMMENT ON SEQUENCE iot_video_organization_seq IS 'iot_video_organization 主键序列，对应实体 @KeySequence';

DO $do$
DECLARE c text[];
BEGIN
    FOREACH c SLICE 1 IN ARRAY ARRAY[
        [$c$uk_video_organization_tenant_id$c$, $c$UNIQUE (tenant_id, id)$c$],
        [$c$ck_video_organization_1$c$, $c$CHECK (kind IN ('GROUP','REGION'))$c$],
        [$c$ck_video_organization_extra_json$c$, $c$CHECK (extra IS NULL OR extra::jsonb IS NOT NULL)$c$]
    ] LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'iot_video_organization'::regclass AND conname = c[1]) THEN
            EXECUTE format('ALTER TABLE iot_video_organization ADD CONSTRAINT %I %s', c[1], c[2]);
        END IF;
    END LOOP;
END
$do$;

CREATE UNIQUE INDEX IF NOT EXISTS uk_video_org_active ON iot_video_organization (tenant_id, kind, code) WHERE deleted = 0;
CREATE INDEX IF NOT EXISTS idx_video_org_parent ON iot_video_organization (tenant_id, parent_id, deleted);

-- -----------------------------------------------------------------------------
-- iot_video_media_server：视频媒体节点（平台共享，不按租户划分，由平台管理员维护）（视频平台共享表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_video_media_server_seq START 1;

CREATE TABLE IF NOT EXISTS iot_video_media_server (
    id int8 NOT NULL DEFAULT nextval('iot_video_media_server_seq'),
    node_code varchar(64) NOT NULL,
    name varchar(255) NOT NULL,
    type varchar(16) NOT NULL DEFAULT 'zlm',
    api_host varchar(255) NOT NULL,
    api_port int4 NOT NULL DEFAULT 80,
    stream_host varchar(255) NOT NULL,
    hook_host varchar(255) NULL,
    sdp_host varchar(255) NULL,
    http_port int4 NULL,
    https_port int4 NULL,
    rtsp_port int4 NULL,
    rtsps_port int4 NULL,
    rtmp_port int4 NULL,
    rtmps_port int4 NULL,
    rtp_port int4 NULL,
    flv_port int4 NULL,
    flvs_port int4 NULL,
    mp4_port int4 NULL,
    mp4s_port int4 NULL,
    ws_flv_port int4 NULL,
    wss_flv_port int4 NULL,
    rtc_port int4 NULL,
    rtcs_port int4 NULL,
    rtp_enabled bool NOT NULL DEFAULT true,
    rtp_port_range varchar(32) NULL,
    send_rtp_port_range varchar(32) NULL,
    secret varchar(1024) NULL,
    record_path varchar(1024) NULL,
    record_days int4 NOT NULL DEFAULT 7,
    record_assist_port int4 NULL,
    transcode_suffix varchar(32) NULL,
    auto_config bool NOT NULL DEFAULT false,
    default_node bool NOT NULL DEFAULT false,
    hook_alive_interval int4 NULL,
    online bool NOT NULL DEFAULT false,
    last_heartbeat_time timestamp(3) NULL,
    enabled bool NOT NULL DEFAULT true,
    extra text NULL,
    creator varchar(64) NOT NULL DEFAULT '',
    create_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NOT NULL DEFAULT '',
    update_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_video_media_server PRIMARY KEY (id)
);

COMMENT ON TABLE iot_video_media_server IS '视频媒体节点（平台共享，不按租户划分，由平台管理员维护）';
COMMENT ON COLUMN iot_video_media_server.id IS '媒体节点数据库主键';
COMMENT ON COLUMN iot_video_media_server.node_code IS 'ZLMediaKit节点标识，对应原媒体服务器字符串ID';
COMMENT ON COLUMN iot_video_media_server.name IS '节点名称';
COMMENT ON COLUMN iot_video_media_server.type IS '媒体实现类型，首期zlm';
COMMENT ON COLUMN iot_video_media_server.api_host IS '媒体REST API主机';
COMMENT ON COLUMN iot_video_media_server.api_port IS '媒体REST API端口';
COMMENT ON COLUMN iot_video_media_server.stream_host IS '客户端播放主机';
COMMENT ON COLUMN iot_video_media_server.hook_host IS '媒体回调Hub主机';
COMMENT ON COLUMN iot_video_media_server.sdp_host IS 'SIP媒体协商地址';
COMMENT ON COLUMN iot_video_media_server.http_port IS 'HTTP播放端口';
COMMENT ON COLUMN iot_video_media_server.https_port IS 'HTTPS播放端口';
COMMENT ON COLUMN iot_video_media_server.rtsp_port IS 'RTSP端口';
COMMENT ON COLUMN iot_video_media_server.rtsps_port IS 'RTSPS端口';
COMMENT ON COLUMN iot_video_media_server.rtmp_port IS 'RTMP端口';
COMMENT ON COLUMN iot_video_media_server.rtmps_port IS 'RTMPS端口';
COMMENT ON COLUMN iot_video_media_server.rtp_port IS 'RTP代理端口';
COMMENT ON COLUMN iot_video_media_server.flv_port IS 'FLV播放端口';
COMMENT ON COLUMN iot_video_media_server.flvs_port IS 'HTTPS FLV端口';
COMMENT ON COLUMN iot_video_media_server.mp4_port IS 'MP4点播端口';
COMMENT ON COLUMN iot_video_media_server.mp4s_port IS 'HTTPS MP4端口';
COMMENT ON COLUMN iot_video_media_server.ws_flv_port IS 'WebSocket FLV端口';
COMMENT ON COLUMN iot_video_media_server.wss_flv_port IS '加密WebSocket FLV端口';
COMMENT ON COLUMN iot_video_media_server.rtc_port IS 'WebRTC信令端口，一般与HTTP端口相同';
COMMENT ON COLUMN iot_video_media_server.rtcs_port IS 'WebRTC加密信令端口';
COMMENT ON COLUMN iot_video_media_server.rtp_enabled IS '是否启用RTP';
COMMENT ON COLUMN iot_video_media_server.rtp_port_range IS '接收RTP端口范围，起始端口-结束端口';
COMMENT ON COLUMN iot_video_media_server.send_rtp_port_range IS '发送RTP端口范围';
COMMENT ON COLUMN iot_video_media_server.secret IS '媒体API密钥密文，使用EncryptTypeHandler';
COMMENT ON COLUMN iot_video_media_server.record_path IS '媒体节点侧录像目录';
COMMENT ON COLUMN iot_video_media_server.record_days IS '录像保留天数';
COMMENT ON COLUMN iot_video_media_server.record_assist_port IS '录像助手服务端口，0或空表示未部署';
COMMENT ON COLUMN iot_video_media_server.transcode_suffix IS '转码流名后缀，空表示该节点不提供转码流';
COMMENT ON COLUMN iot_video_media_server.auto_config IS '是否允许Hub自动写入该节点的回调与RTP配置';
COMMENT ON COLUMN iot_video_media_server.default_node IS '是否默认节点，设备未指定节点时优先选它';
COMMENT ON COLUMN iot_video_media_server.hook_alive_interval IS '媒体回调心跳间隔，秒';
COMMENT ON COLUMN iot_video_media_server.online IS '运行态节点在线状态，只读';
COMMENT ON COLUMN iot_video_media_server.last_heartbeat_time IS '运行态最后心跳时间，只读';
COMMENT ON COLUMN iot_video_media_server.enabled IS '管理配置是否启用';
COMMENT ON COLUMN iot_video_media_server.extra IS '逐字段保留的来源元数据，JSON 字符串，由 JacksonTypeHandler 读写';
COMMENT ON COLUMN iot_video_media_server.creator IS '创建者';
COMMENT ON COLUMN iot_video_media_server.create_time IS '创建时间';
COMMENT ON COLUMN iot_video_media_server.updater IS '更新者';
COMMENT ON COLUMN iot_video_media_server.update_time IS '更新时间，更新行时由触发器自动刷新';
COMMENT ON COLUMN iot_video_media_server.deleted IS '逻辑删除标志，0有效 1删除';
COMMENT ON SEQUENCE iot_video_media_server_seq IS 'iot_video_media_server 主键序列，对应实体 @KeySequence';

DO $do$
DECLARE c text[];
BEGIN
    FOREACH c SLICE 1 IN ARRAY ARRAY[
        [$c$ck_video_media_server_1$c$, $c$CHECK (type = 'zlm')$c$],
        [$c$ck_video_media_server_2$c$, $c$CHECK (api_port BETWEEN 1 AND 65535)$c$],
        [$c$ck_video_media_server_3$c$, $c$CHECK (record_days >= 0)$c$],
        [$c$ck_video_media_server_extra_json$c$, $c$CHECK (extra IS NULL OR extra::jsonb IS NOT NULL)$c$]
    ] LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'iot_video_media_server'::regclass AND conname = c[1]) THEN
            EXECUTE format('ALTER TABLE iot_video_media_server ADD CONSTRAINT %I %s', c[1], c[2]);
        END IF;
    END LOOP;
END
$do$;

CREATE UNIQUE INDEX IF NOT EXISTS uk_video_media_active ON iot_video_media_server (node_code) WHERE deleted = 0;

-- -----------------------------------------------------------------------------
-- iot_video_record_plan：视频录像计划（视频租户表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_video_record_plan_seq START 1;

CREATE TABLE IF NOT EXISTS iot_video_record_plan (
    id int8 NOT NULL DEFAULT nextval('iot_video_record_plan_seq'),
    name varchar(255) NOT NULL,
    enabled bool NOT NULL DEFAULT true,
    snapshot_enabled bool NOT NULL DEFAULT false,
    extra text NULL,
    tenant_id int8 NOT NULL,
    creator varchar(64) NOT NULL DEFAULT '',
    create_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NOT NULL DEFAULT '',
    update_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_video_record_plan PRIMARY KEY (id)
);

COMMENT ON TABLE iot_video_record_plan IS '视频录像计划';
COMMENT ON COLUMN iot_video_record_plan.id IS '录像计划主键';
COMMENT ON COLUMN iot_video_record_plan.name IS '计划名称';
COMMENT ON COLUMN iot_video_record_plan.enabled IS '管理配置是否启用';
COMMENT ON COLUMN iot_video_record_plan.snapshot_enabled IS '是否同时抓图';
COMMENT ON COLUMN iot_video_record_plan.extra IS '逐字段保留的来源元数据，JSON 字符串，由 JacksonTypeHandler 读写';
COMMENT ON COLUMN iot_video_record_plan.tenant_id IS '租户编号，必须由登录或可信设备归属上下文填充，故意不设默认值';
COMMENT ON COLUMN iot_video_record_plan.creator IS '创建者';
COMMENT ON COLUMN iot_video_record_plan.create_time IS '创建时间';
COMMENT ON COLUMN iot_video_record_plan.updater IS '更新者';
COMMENT ON COLUMN iot_video_record_plan.update_time IS '更新时间，更新行时由触发器自动刷新';
COMMENT ON COLUMN iot_video_record_plan.deleted IS '逻辑删除标志，0有效 1删除';
COMMENT ON SEQUENCE iot_video_record_plan_seq IS 'iot_video_record_plan 主键序列，对应实体 @KeySequence';

DO $do$
DECLARE c text[];
BEGIN
    FOREACH c SLICE 1 IN ARRAY ARRAY[
        [$c$uk_video_record_plan_tenant_id$c$, $c$UNIQUE (tenant_id, id)$c$],
        [$c$ck_video_record_plan_extra_json$c$, $c$CHECK (extra IS NULL OR extra::jsonb IS NOT NULL)$c$]
    ] LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'iot_video_record_plan'::regclass AND conname = c[1]) THEN
            EXECUTE format('ALTER TABLE iot_video_record_plan ADD CONSTRAINT %I %s', c[1], c[2]);
        END IF;
    END LOOP;
END
$do$;

-- -----------------------------------------------------------------------------
-- iot_video_device：国标视频设备（视频租户表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_video_device_seq START 1;

CREATE TABLE IF NOT EXISTS iot_video_device (
    id int8 NOT NULL DEFAULT nextval('iot_video_device_seq'),
    iot_device_id int8 NULL,
    gb_device_id varchar(20) NOT NULL,
    name varchar(255) NOT NULL,
    manufacturer varchar(255) NULL,
    model varchar(255) NULL,
    firmware varchar(255) NULL,
    transport varchar(16) NOT NULL DEFAULT 'UDP',
    stream_mode varchar(16) NOT NULL DEFAULT 'UDP',
    ip varchar(255) NULL,
    port int4 NULL,
    expires int4 NOT NULL DEFAULT 3600,
    charset varchar(32) NOT NULL DEFAULT 'GB2312',
    ssrc_check bool NOT NULL DEFAULT false,
    media_server_id int8 NULL,
    sip_password varchar(1024) NULL,
    sdp_host varchar(255) NULL,
    local_ip varchar(255) NULL,
    custom_name varchar(255) NULL,
    heartbeat_interval int4 NOT NULL DEFAULT 60,
    heartbeat_count int4 NOT NULL DEFAULT 3,
    catalog_subscribe_interval int4 NOT NULL DEFAULT 0,
    alarm_subscribe_interval int4 NOT NULL DEFAULT 0,
    mobile_position_subscribe_interval int4 NOT NULL DEFAULT 0,
    mobile_position_interval int4 NOT NULL DEFAULT 5,
    position_capability bool NOT NULL DEFAULT false,
    as_message_channel bool NOT NULL DEFAULT false,
    broadcast_push_after_ack bool NOT NULL DEFAULT false,
    sync_channel_on_online bool NOT NULL DEFAULT true,
    registered_source varchar(16) NOT NULL DEFAULT 'MANUAL',
    geo_coord_sys varchar(32) NULL,
    online bool NOT NULL DEFAULT false,
    last_register_time timestamp(3) NULL,
    last_keepalive_time timestamp(3) NULL,
    last_offline_time timestamp(3) NULL,
    catalog_subscribe_expire_time timestamp(3) NULL,
    alarm_subscribe_expire_time timestamp(3) NULL,
    mobile_position_subscribe_expire_time timestamp(3) NULL,
    extra text NULL,
    tenant_id int8 NOT NULL,
    creator varchar(64) NOT NULL DEFAULT '',
    create_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NOT NULL DEFAULT '',
    update_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_video_device PRIMARY KEY (id)
);

COMMENT ON TABLE iot_video_device IS '国标视频设备';
COMMENT ON COLUMN iot_video_device.id IS '视频设备数据库主键，与国标号不同';
COMMENT ON COLUMN iot_video_device.iot_device_id IS '可选Hub物联网设备主键，暂不声明外键';
COMMENT ON COLUMN iot_video_device.gb_device_id IS '20位数字国标父设备编码，全局活动唯一';
COMMENT ON COLUMN iot_video_device.name IS '设备显示名称';
COMMENT ON COLUMN iot_video_device.manufacturer IS '设备厂商';
COMMENT ON COLUMN iot_video_device.model IS '设备型号';
COMMENT ON COLUMN iot_video_device.firmware IS '固件版本';
COMMENT ON COLUMN iot_video_device.transport IS 'SIP信令传输UDP或TCP';
COMMENT ON COLUMN iot_video_device.stream_mode IS '媒体传输UDP、TCP-PASSIVE或TCP-ACTIVE';
COMMENT ON COLUMN iot_video_device.ip IS '运行态设备注册地址，只读';
COMMENT ON COLUMN iot_video_device.port IS '运行态设备注册端口，只读';
COMMENT ON COLUMN iot_video_device.expires IS 'SIP注册有效期，秒';
COMMENT ON COLUMN iot_video_device.charset IS 'SIP XML字符集';
COMMENT ON COLUMN iot_video_device.ssrc_check IS '是否校验SSRC';
COMMENT ON COLUMN iot_video_device.media_server_id IS '平台共享媒体节点主键，空表示按策略自动选择';
COMMENT ON COLUMN iot_video_device.sip_password IS 'SIP鉴权密码密文，使用EncryptTypeHandler；为空时用平台公共接入密码校验';
COMMENT ON COLUMN iot_video_device.sdp_host IS '设备SDP媒体地址覆盖值';
COMMENT ON COLUMN iot_video_device.local_ip IS '设备本地地址';
COMMENT ON COLUMN iot_video_device.custom_name IS '管理员自定义名称，非空时页面优先展示，不被目录同步覆盖';
COMMENT ON COLUMN iot_video_device.heartbeat_interval IS '心跳周期，秒';
COMMENT ON COLUMN iot_video_device.heartbeat_count IS '允许连续心跳失败次数';
COMMENT ON COLUMN iot_video_device.catalog_subscribe_interval IS '目录订阅周期，秒，0关闭';
COMMENT ON COLUMN iot_video_device.alarm_subscribe_interval IS '告警订阅周期，秒，0关闭';
COMMENT ON COLUMN iot_video_device.mobile_position_subscribe_interval IS '移动位置订阅周期，秒，0关闭';
COMMENT ON COLUMN iot_video_device.mobile_position_interval IS '移动位置上报间隔，秒';
COMMENT ON COLUMN iot_video_device.position_capability IS '设备是否具备移动位置上报能力';
COMMENT ON COLUMN iot_video_device.as_message_channel IS '是否作为消息通道，仅转发消息不参与点播';
COMMENT ON COLUMN iot_video_device.broadcast_push_after_ack IS '语音广播是否等设备ACK后再推流';
COMMENT ON COLUMN iot_video_device.sync_channel_on_online IS '设备上线后是否自动同步目录';
COMMENT ON COLUMN iot_video_device.registered_source IS '建档来源MANUAL人工、AUTO设备自动注册、MIGRATED旧库迁入';
COMMENT ON COLUMN iot_video_device.geo_coord_sys IS '坐标系，如WGS84或GCJ02';
COMMENT ON COLUMN iot_video_device.online IS '运行态在线状态，只读';
COMMENT ON COLUMN iot_video_device.last_register_time IS '运行态最后注册时间，只读';
COMMENT ON COLUMN iot_video_device.last_keepalive_time IS '运行态最后心跳时间，只读';
COMMENT ON COLUMN iot_video_device.last_offline_time IS '运行态最后离线时间，只读';
COMMENT ON COLUMN iot_video_device.catalog_subscribe_expire_time IS '运行态目录订阅到期时间，只读，重启后据此续订';
COMMENT ON COLUMN iot_video_device.alarm_subscribe_expire_time IS '运行态告警订阅到期时间，只读';
COMMENT ON COLUMN iot_video_device.mobile_position_subscribe_expire_time IS '运行态移动位置订阅到期时间，只读';
COMMENT ON COLUMN iot_video_device.extra IS '逐字段保留的来源元数据，JSON 字符串，由 JacksonTypeHandler 读写';
COMMENT ON COLUMN iot_video_device.tenant_id IS '租户编号，必须由登录或可信设备归属上下文填充，故意不设默认值';
COMMENT ON COLUMN iot_video_device.creator IS '创建者';
COMMENT ON COLUMN iot_video_device.create_time IS '创建时间';
COMMENT ON COLUMN iot_video_device.updater IS '更新者';
COMMENT ON COLUMN iot_video_device.update_time IS '更新时间，更新行时由触发器自动刷新';
COMMENT ON COLUMN iot_video_device.deleted IS '逻辑删除标志，0有效 1删除';
COMMENT ON SEQUENCE iot_video_device_seq IS 'iot_video_device 主键序列，对应实体 @KeySequence';

DO $do$
DECLARE c text[];
BEGIN
    FOREACH c SLICE 1 IN ARRAY ARRAY[
        [$c$uk_video_device_tenant_id$c$, $c$UNIQUE (tenant_id, id)$c$],
        [$c$ck_video_device_1$c$, $c$CHECK (gb_device_id ~ '^[0-9]{20}$')$c$],
        [$c$ck_video_device_2$c$, $c$CHECK (transport IN ('UDP','TCP'))$c$],
        [$c$ck_video_device_3$c$, $c$CHECK (stream_mode IN ('UDP','TCP-PASSIVE','TCP-ACTIVE'))$c$],
        [$c$ck_video_device_4$c$, $c$CHECK (expires > 0)$c$],
        [$c$ck_video_device_5$c$, $c$CHECK (heartbeat_interval > 0)$c$],
        [$c$ck_video_device_6$c$, $c$CHECK (heartbeat_count > 0)$c$],
        [$c$ck_video_device_7$c$, $c$CHECK (catalog_subscribe_interval >= 0)$c$],
        [$c$ck_video_device_8$c$, $c$CHECK (alarm_subscribe_interval >= 0)$c$],
        [$c$ck_video_device_9$c$, $c$CHECK (mobile_position_subscribe_interval >= 0)$c$],
        [$c$ck_video_device_10$c$, $c$CHECK (mobile_position_interval > 0)$c$],
        [$c$ck_video_device_11$c$, $c$CHECK (registered_source IN ('MANUAL','AUTO','MIGRATED'))$c$],
        [$c$ck_video_device_extra_json$c$, $c$CHECK (extra IS NULL OR extra::jsonb IS NOT NULL)$c$]
    ] LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'iot_video_device'::regclass AND conname = c[1]) THEN
            EXECUTE format('ALTER TABLE iot_video_device ADD CONSTRAINT %I %s', c[1], c[2]);
        END IF;
    END LOOP;
END
$do$;

CREATE UNIQUE INDEX IF NOT EXISTS uk_video_device_gb_active ON iot_video_device (gb_device_id) WHERE deleted = 0;
CREATE INDEX IF NOT EXISTS idx_video_device_media ON iot_video_device (media_server_id);
CREATE INDEX IF NOT EXISTS idx_video_device_iot ON iot_video_device (tenant_id, iot_device_id, deleted);

-- -----------------------------------------------------------------------------
-- iot_video_channel：国标视频通道（视频租户表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_video_channel_seq START 1;

CREATE TABLE IF NOT EXISTS iot_video_channel (
    id int8 NOT NULL DEFAULT nextval('iot_video_channel_seq'),
    device_id int8 NULL,
    source_type varchar(16) NOT NULL DEFAULT 'GB28181',
    source_id int8 NULL,
    source_channel_id varchar(20) NOT NULL,
    gb_channel_id varchar(20) NULL,
    channel_type varchar(16) NOT NULL DEFAULT 'CHANNEL',
    parental bool NOT NULL DEFAULT false,
    name varchar(255) NOT NULL,
    custom_name varchar(255) NULL,
    manufacturer varchar(255) NULL,
    model varchar(255) NULL,
    owner varchar(255) NULL,
    civil_code varchar(32) NULL,
    block varchar(32) NULL,
    address varchar(512) NULL,
    parent_channel_code varchar(20) NULL,
    business_group_id varchar(20) NULL,
    has_audio bool NOT NULL DEFAULT false,
    ptz_type int4 NOT NULL DEFAULT 0,
    stream_identification varchar(16) NULL,
    sub_count int4 NOT NULL DEFAULT 0,
    map_level int4 NOT NULL DEFAULT 0,
    longitude numeric(12,8) NULL,
    latitude numeric(11,8) NULL,
    geo_coord_sys varchar(32) NULL,
    gb_name varchar(255) NULL,
    gb_manufacturer varchar(255) NULL,
    gb_model varchar(255) NULL,
    gb_owner varchar(255) NULL,
    gb_civil_code varchar(32) NULL,
    gb_block varchar(32) NULL,
    gb_address varchar(512) NULL,
    gb_parent_id varchar(20) NULL,
    gb_business_group_id varchar(20) NULL,
    gb_ptz_type int4 NULL,
    gb_longitude numeric(12,8) NULL,
    gb_latitude numeric(11,8) NULL,
    gb_register_way int4 NULL,
    gb_secrecy int4 NULL,
    group_id int8 NULL,
    region_id int8 NULL,
    record_plan_id int8 NULL,
    enable_broadcast bool NOT NULL DEFAULT false,
    online bool NOT NULL DEFAULT false,
    last_catalog_time timestamp(3) NULL,
    snapshot_url varchar(1024) NULL,
    snapshot_time timestamp(3) NULL,
    source_metadata text NULL,
    tenant_id int8 NOT NULL,
    creator varchar(64) NOT NULL DEFAULT '',
    create_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NOT NULL DEFAULT '',
    update_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_video_channel PRIMARY KEY (id)
);

COMMENT ON TABLE iot_video_channel IS '国标视频通道';
COMMENT ON COLUMN iot_video_channel.id IS '视频通道数据库主键';
COMMENT ON COLUMN iot_video_channel.device_id IS '所属视频父设备数据库主键，非国标来源为空';
COMMENT ON COLUMN iot_video_channel.source_type IS '通道来源GB28181国标设备、PUSH外部推流、PROXY拉流代理';
COMMENT ON COLUMN iot_video_channel.source_id IS '非国标来源的来源记录主键，按source_type解释';
COMMENT ON COLUMN iot_video_channel.source_channel_id IS '设备目录上报的原始通道编码，可能是通道号、业务分组或行政区划编码';
COMMENT ON COLUMN iot_video_channel.gb_channel_id IS '对外统一国标编码覆盖值，为空时对外使用原始通道编码';
COMMENT ON COLUMN iot_video_channel.channel_type IS '目录节点类型CHANNEL可播放通道、BUSINESS_GROUP业务分组215、VIRTUAL_GROUP虚拟组织216、CIVIL_CODE行政区划';
COMMENT ON COLUMN iot_video_channel.parental IS '是否目录子节点容器，true表示其下还有通道';
COMMENT ON COLUMN iot_video_channel.name IS '通道显示名称';
COMMENT ON COLUMN iot_video_channel.custom_name IS '管理员自定义名称，非空时页面优先展示，不被目录同步覆盖';
COMMENT ON COLUMN iot_video_channel.manufacturer IS '通道厂商';
COMMENT ON COLUMN iot_video_channel.model IS '通道型号';
COMMENT ON COLUMN iot_video_channel.owner IS '归属单位';
COMMENT ON COLUMN iot_video_channel.civil_code IS '行政区划编码';
COMMENT ON COLUMN iot_video_channel.block IS '警区';
COMMENT ON COLUMN iot_video_channel.address IS '安装位置描述';
COMMENT ON COLUMN iot_video_channel.parent_channel_code IS '目录上报父通道编码，不是数据库主键';
COMMENT ON COLUMN iot_video_channel.business_group_id IS '目录上报业务分组编码';
COMMENT ON COLUMN iot_video_channel.has_audio IS '是否包含音频';
COMMENT ON COLUMN iot_video_channel.ptz_type IS '国标云台类型，0未知1球机2半球3固定枪机4遥控枪机';
COMMENT ON COLUMN iot_video_channel.stream_identification IS '码流标识，如main主码流、sub子码流';
COMMENT ON COLUMN iot_video_channel.sub_count IS '目录上报的子节点数量';
COMMENT ON COLUMN iot_video_channel.map_level IS '地图显示层级，0表示未设置';
COMMENT ON COLUMN iot_video_channel.longitude IS '经度，度';
COMMENT ON COLUMN iot_video_channel.latitude IS '纬度，度';
COMMENT ON COLUMN iot_video_channel.geo_coord_sys IS '经纬度坐标系';
COMMENT ON COLUMN iot_video_channel.gb_name IS '对外共享名称覆盖值，为空取name';
COMMENT ON COLUMN iot_video_channel.gb_manufacturer IS '对外共享厂商覆盖值';
COMMENT ON COLUMN iot_video_channel.gb_model IS '对外共享型号覆盖值';
COMMENT ON COLUMN iot_video_channel.gb_owner IS '对外共享归属单位覆盖值';
COMMENT ON COLUMN iot_video_channel.gb_civil_code IS '对外共享行政区划覆盖值';
COMMENT ON COLUMN iot_video_channel.gb_block IS '对外共享警区覆盖值';
COMMENT ON COLUMN iot_video_channel.gb_address IS '对外共享安装位置覆盖值';
COMMENT ON COLUMN iot_video_channel.gb_parent_id IS '对外共享父节点编码覆盖值';
COMMENT ON COLUMN iot_video_channel.gb_business_group_id IS '对外共享业务分组覆盖值';
COMMENT ON COLUMN iot_video_channel.gb_ptz_type IS '对外共享云台类型覆盖值';
COMMENT ON COLUMN iot_video_channel.gb_longitude IS '对外共享经度覆盖值';
COMMENT ON COLUMN iot_video_channel.gb_latitude IS '对外共享纬度覆盖值';
COMMENT ON COLUMN iot_video_channel.gb_register_way IS '对外共享注册方式覆盖值';
COMMENT ON COLUMN iot_video_channel.gb_secrecy IS '对外共享保密属性覆盖值';
COMMENT ON COLUMN iot_video_channel.group_id IS '同租户GROUP组织主键';
COMMENT ON COLUMN iot_video_channel.region_id IS '同租户REGION组织主键';
COMMENT ON COLUMN iot_video_channel.record_plan_id IS '同租户录像计划主键';
COMMENT ON COLUMN iot_video_channel.enable_broadcast IS '是否支持语音广播';
COMMENT ON COLUMN iot_video_channel.online IS '运行态通道在线状态，只读';
COMMENT ON COLUMN iot_video_channel.last_catalog_time IS '运行态最后目录同步时间，只读';
COMMENT ON COLUMN iot_video_channel.snapshot_url IS '通道封面访问地址，由平台文件服务返回';
COMMENT ON COLUMN iot_video_channel.snapshot_time IS '通道封面截取时间';
COMMENT ON COLUMN iot_video_channel.source_metadata IS '按原字段名保留目录与国标覆盖元数据，不放明文凭据；JSON 字符串，由 JacksonTypeHandler 读写';
COMMENT ON COLUMN iot_video_channel.tenant_id IS '租户编号，必须由登录或可信设备归属上下文填充，故意不设默认值';
COMMENT ON COLUMN iot_video_channel.creator IS '创建者';
COMMENT ON COLUMN iot_video_channel.create_time IS '创建时间';
COMMENT ON COLUMN iot_video_channel.updater IS '更新者';
COMMENT ON COLUMN iot_video_channel.update_time IS '更新时间，更新行时由触发器自动刷新';
COMMENT ON COLUMN iot_video_channel.deleted IS '逻辑删除标志，0有效 1删除';
COMMENT ON SEQUENCE iot_video_channel_seq IS 'iot_video_channel 主键序列，对应实体 @KeySequence';

DO $do$
DECLARE c text[];
BEGIN
    FOREACH c SLICE 1 IN ARRAY ARRAY[
        [$c$uk_video_channel_tenant_id$c$, $c$UNIQUE (tenant_id, id)$c$],
        [$c$ck_video_channel_1$c$, $c$CHECK (source_channel_id ~ '^[0-9]{2,20}$')$c$],
        [$c$ck_video_channel_2$c$, $c$CHECK (gb_channel_id IS NULL OR gb_channel_id ~ '^[0-9]{20}$')$c$],
        [$c$ck_video_channel_3$c$, $c$CHECK (longitude IS NULL OR longitude BETWEEN -180 AND 180)$c$],
        [$c$ck_video_channel_4$c$, $c$CHECK (latitude IS NULL OR latitude BETWEEN -90 AND 90)$c$],
        [$c$ck_video_channel_5$c$, $c$CHECK (source_type IN ('GB28181','PUSH','PROXY'))$c$],
        [$c$ck_video_channel_6$c$, $c$CHECK (channel_type IN ('CHANNEL','BUSINESS_GROUP','VIRTUAL_GROUP','CIVIL_CODE'))$c$],
        [$c$ck_video_channel_7$c$, $c$CHECK ((source_type = 'GB28181' AND device_id IS NOT NULL) OR (source_type <> 'GB28181' AND device_id IS NULL))$c$],
        [$c$ck_video_channel_source_metadata_json$c$, $c$CHECK (source_metadata IS NULL OR source_metadata::jsonb IS NOT NULL)$c$]
    ] LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'iot_video_channel'::regclass AND conname = c[1]) THEN
            EXECUTE format('ALTER TABLE iot_video_channel ADD CONSTRAINT %I %s', c[1], c[2]);
        END IF;
    END LOOP;
END
$do$;

CREATE UNIQUE INDEX IF NOT EXISTS uk_video_channel_source ON iot_video_channel (tenant_id, device_id, source_channel_id) WHERE deleted = 0;
CREATE UNIQUE INDEX IF NOT EXISTS uk_video_channel_gb ON iot_video_channel (gb_channel_id) WHERE deleted = 0;
CREATE INDEX IF NOT EXISTS idx_video_channel_group ON iot_video_channel (tenant_id, group_id, deleted);
CREATE INDEX IF NOT EXISTS idx_video_channel_region ON iot_video_channel (tenant_id, region_id, deleted);
CREATE INDEX IF NOT EXISTS idx_video_channel_plan ON iot_video_channel (tenant_id, record_plan_id, deleted);
CREATE INDEX IF NOT EXISTS idx_video_channel_source_ref ON iot_video_channel (tenant_id, source_type, source_id);
CREATE INDEX IF NOT EXISTS idx_video_channel_code ON iot_video_channel (source_channel_id) WHERE deleted = 0;

-- -----------------------------------------------------------------------------
-- iot_video_record_plan_slot：视频录像计划时段（视频租户表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_video_record_plan_slot_seq START 1;

CREATE TABLE IF NOT EXISTS iot_video_record_plan_slot (
    id int8 NOT NULL DEFAULT nextval('iot_video_record_plan_slot_seq'),
    plan_id int8 NOT NULL,
    week_day int4 NOT NULL,
    start_minute int4 NOT NULL,
    end_minute int4 NOT NULL,
    extra text NULL,
    tenant_id int8 NOT NULL,
    creator varchar(64) NOT NULL DEFAULT '',
    create_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NOT NULL DEFAULT '',
    update_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_video_record_plan_slot PRIMARY KEY (id)
);

COMMENT ON TABLE iot_video_record_plan_slot IS '视频录像计划时段';
COMMENT ON COLUMN iot_video_record_plan_slot.id IS '计划时段主键';
COMMENT ON COLUMN iot_video_record_plan_slot.plan_id IS '同租户录像计划主键';
COMMENT ON COLUMN iot_video_record_plan_slot.week_day IS '周一1至周日7';
COMMENT ON COLUMN iot_video_record_plan_slot.start_minute IS '当天开始分钟，0至1439，包含';
COMMENT ON COLUMN iot_video_record_plan_slot.end_minute IS '当天结束分钟，1至1440，不包含';
COMMENT ON COLUMN iot_video_record_plan_slot.extra IS '迁移来源与旧时段边界记录，JSON 字符串，由 JacksonTypeHandler 读写';
COMMENT ON COLUMN iot_video_record_plan_slot.tenant_id IS '租户编号，必须由登录或可信设备归属上下文填充，故意不设默认值';
COMMENT ON COLUMN iot_video_record_plan_slot.creator IS '创建者';
COMMENT ON COLUMN iot_video_record_plan_slot.create_time IS '创建时间';
COMMENT ON COLUMN iot_video_record_plan_slot.updater IS '更新者';
COMMENT ON COLUMN iot_video_record_plan_slot.update_time IS '更新时间，更新行时由触发器自动刷新';
COMMENT ON COLUMN iot_video_record_plan_slot.deleted IS '逻辑删除标志，0有效 1删除';
COMMENT ON SEQUENCE iot_video_record_plan_slot_seq IS 'iot_video_record_plan_slot 主键序列，对应实体 @KeySequence';

DO $do$
DECLARE c text[];
BEGIN
    FOREACH c SLICE 1 IN ARRAY ARRAY[
        [$c$uk_video_record_plan_slot_tenant_id$c$, $c$UNIQUE (tenant_id, id)$c$],
        [$c$ck_video_record_plan_slot_1$c$, $c$CHECK (week_day BETWEEN 1 AND 7)$c$],
        [$c$ck_video_record_plan_slot_2$c$, $c$CHECK (start_minute BETWEEN 0 AND 1439)$c$],
        [$c$ck_video_record_plan_slot_3$c$, $c$CHECK (end_minute BETWEEN 1 AND 1440)$c$],
        [$c$ck_video_record_plan_slot_4$c$, $c$CHECK (start_minute < end_minute)$c$],
        [$c$ck_video_record_plan_slot_extra_json$c$, $c$CHECK (extra IS NULL OR extra::jsonb IS NOT NULL)$c$]
    ] LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'iot_video_record_plan_slot'::regclass AND conname = c[1]) THEN
            EXECUTE format('ALTER TABLE iot_video_record_plan_slot ADD CONSTRAINT %I %s', c[1], c[2]);
        END IF;
    END LOOP;
END
$do$;

CREATE UNIQUE INDEX IF NOT EXISTS uk_video_plan_slot_active ON iot_video_record_plan_slot (tenant_id, plan_id, week_day, start_minute, end_minute) WHERE deleted = 0;

-- -----------------------------------------------------------------------------
-- iot_video_record：视频云录像索引（视频租户表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_video_record_seq START 1;

CREATE TABLE IF NOT EXISTS iot_video_record (
    id int8 NOT NULL DEFAULT nextval('iot_video_record_seq'),
    channel_id int8 NOT NULL,
    media_server_id int8 NOT NULL,
    app varchar(64) NOT NULL,
    stream varchar(255) NOT NULL,
    call_id varchar(255) NULL,
    start_time timestamp(3) NOT NULL,
    end_time timestamp(3) NOT NULL,
    duration_ms int8 NOT NULL,
    file_name varchar(255) NOT NULL,
    file_path varchar(1024) NOT NULL,
    file_size int8 NOT NULL DEFAULT 0,
    collected bool NOT NULL DEFAULT false,
    extra text NULL,
    tenant_id int8 NOT NULL,
    creator varchar(64) NOT NULL DEFAULT '',
    create_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NOT NULL DEFAULT '',
    update_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_video_record PRIMARY KEY (id)
);

COMMENT ON TABLE iot_video_record IS '视频云录像索引';
COMMENT ON COLUMN iot_video_record.id IS '录像索引主键';
COMMENT ON COLUMN iot_video_record.channel_id IS '同租户视频通道主键';
COMMENT ON COLUMN iot_video_record.media_server_id IS '平台共享媒体节点主键';
COMMENT ON COLUMN iot_video_record.app IS '媒体应用名';
COMMENT ON COLUMN iot_video_record.stream IS '媒体流标识';
COMMENT ON COLUMN iot_video_record.call_id IS 'SIP会话标识';
COMMENT ON COLUMN iot_video_record.start_time IS '录像开始时间，毫秒精度，按平台配置时区转换';
COMMENT ON COLUMN iot_video_record.end_time IS '录像结束时间，毫秒精度';
COMMENT ON COLUMN iot_video_record.duration_ms IS '录像持续时长，毫秒';
COMMENT ON COLUMN iot_video_record.file_name IS '录像文件名';
COMMENT ON COLUMN iot_video_record.file_path IS '媒体节点侧文件路径，非客户端播放URL';
COMMENT ON COLUMN iot_video_record.file_size IS '文件大小，字节';
COMMENT ON COLUMN iot_video_record.collected IS '是否收藏保护';
COMMENT ON COLUMN iot_video_record.extra IS '逐字段保留的来源元数据，JSON 字符串，由 JacksonTypeHandler 读写';
COMMENT ON COLUMN iot_video_record.tenant_id IS '租户编号，必须由登录或可信设备归属上下文填充，故意不设默认值';
COMMENT ON COLUMN iot_video_record.creator IS '创建者';
COMMENT ON COLUMN iot_video_record.create_time IS '创建时间';
COMMENT ON COLUMN iot_video_record.updater IS '更新者';
COMMENT ON COLUMN iot_video_record.update_time IS '更新时间，更新行时由触发器自动刷新';
COMMENT ON COLUMN iot_video_record.deleted IS '逻辑删除标志，0有效 1删除';
COMMENT ON SEQUENCE iot_video_record_seq IS 'iot_video_record 主键序列，对应实体 @KeySequence';

DO $do$
DECLARE c text[];
BEGIN
    FOREACH c SLICE 1 IN ARRAY ARRAY[
        [$c$uk_video_record_tenant_id$c$, $c$UNIQUE (tenant_id, id)$c$],
        [$c$ck_video_record_1$c$, $c$CHECK (end_time >= start_time)$c$],
        [$c$ck_video_record_2$c$, $c$CHECK (duration_ms >= 0)$c$],
        [$c$ck_video_record_3$c$, $c$CHECK (file_size >= 0)$c$],
        [$c$ck_video_record_extra_json$c$, $c$CHECK (extra IS NULL OR extra::jsonb IS NOT NULL)$c$]
    ] LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'iot_video_record'::regclass AND conname = c[1]) THEN
            EXECUTE format('ALTER TABLE iot_video_record ADD CONSTRAINT %I %s', c[1], c[2]);
        END IF;
    END LOOP;
END
$do$;

CREATE UNIQUE INDEX IF NOT EXISTS uk_video_record_file ON iot_video_record (tenant_id, media_server_id, md5(file_path)) WHERE deleted = 0;
CREATE INDEX IF NOT EXISTS idx_video_record_channel_time ON iot_video_record (tenant_id, channel_id, start_time, deleted);
CREATE INDEX IF NOT EXISTS idx_video_record_stream ON iot_video_record (tenant_id, app, stream, start_time);

-- -----------------------------------------------------------------------------
-- iot_video_alarm：视频告警记录（视频租户表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_video_alarm_seq START 1;

CREATE TABLE IF NOT EXISTS iot_video_alarm (
    id int8 NOT NULL DEFAULT nextval('iot_video_alarm_seq'),
    device_id int8 NULL,
    channel_id int8 NULL,
    source_device_code varchar(20) NULL,
    source_channel_code varchar(20) NULL,
    alarm_priority int4 NULL,
    alarm_method int4 NULL,
    alarm_type varchar(32) NULL,
    alarm_type_param varchar(64) NULL,
    alarm_time timestamp(3) NOT NULL,
    alarm_description varchar(512) NULL,
    longitude numeric(12,8) NULL,
    latitude numeric(11,8) NULL,
    source varchar(16) NOT NULL DEFAULT 'DEVICE',
    handled bool NOT NULL DEFAULT false,
    handle_time timestamp(3) NULL,
    handler varchar(64) NULL,
    handle_remark varchar(512) NULL,
    snapshot_url varchar(1024) NULL,
    extra text NULL,
    tenant_id int8 NOT NULL,
    creator varchar(64) NOT NULL DEFAULT '',
    create_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NOT NULL DEFAULT '',
    update_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_video_alarm PRIMARY KEY (id)
);

COMMENT ON TABLE iot_video_alarm IS '视频告警记录';
COMMENT ON COLUMN iot_video_alarm.id IS '告警记录主键';
COMMENT ON COLUMN iot_video_alarm.device_id IS '来源视频设备主键，平台级告警为空';
COMMENT ON COLUMN iot_video_alarm.channel_id IS '来源视频通道主键，设备级告警为空';
COMMENT ON COLUMN iot_video_alarm.source_device_code IS '上报报文中的设备编码，保留原值便于溯源';
COMMENT ON COLUMN iot_video_alarm.source_channel_code IS '上报报文中的通道编码，保留原值便于溯源';
COMMENT ON COLUMN iot_video_alarm.alarm_priority IS '告警级别，1一级警情 2二级 3三级 4四级，空表示设备未上报';
COMMENT ON COLUMN iot_video_alarm.alarm_method IS '告警方式，1电话 2设备 3短信 4GPS 5视频 6设备故障 7其他';
COMMENT ON COLUMN iot_video_alarm.alarm_type IS '告警类型编码，含义随告警方式变化，原样保留';
COMMENT ON COLUMN iot_video_alarm.alarm_type_param IS '告警类型扩展参数，如视频报警的事件类型';
COMMENT ON COLUMN iot_video_alarm.alarm_time IS '设备上报的告警发生时间';
COMMENT ON COLUMN iot_video_alarm.alarm_description IS '告警描述';
COMMENT ON COLUMN iot_video_alarm.longitude IS '告警点经度，度';
COMMENT ON COLUMN iot_video_alarm.latitude IS '告警点纬度，度';
COMMENT ON COLUMN iot_video_alarm.source IS '告警来源，DEVICE设备上报 PLATFORM上级平台 MEDIA媒体事件';
COMMENT ON COLUMN iot_video_alarm.handled IS '是否已处置';
COMMENT ON COLUMN iot_video_alarm.handle_time IS '处置时间';
COMMENT ON COLUMN iot_video_alarm.handler IS '处置人';
COMMENT ON COLUMN iot_video_alarm.handle_remark IS '处置说明';
COMMENT ON COLUMN iot_video_alarm.snapshot_url IS '报警快照访问地址，由平台文件服务返回';
COMMENT ON COLUMN iot_video_alarm.extra IS '按原字段名保留的上报报文字段，JSON 字符串，由 JacksonTypeHandler 读写';
COMMENT ON COLUMN iot_video_alarm.tenant_id IS '租户编号，必须由登录或可信设备归属上下文填充，故意不设默认值';
COMMENT ON COLUMN iot_video_alarm.creator IS '创建者';
COMMENT ON COLUMN iot_video_alarm.create_time IS '创建时间';
COMMENT ON COLUMN iot_video_alarm.updater IS '更新者';
COMMENT ON COLUMN iot_video_alarm.update_time IS '更新时间，更新行时由触发器自动刷新';
COMMENT ON COLUMN iot_video_alarm.deleted IS '逻辑删除标志，0有效 1删除';
COMMENT ON SEQUENCE iot_video_alarm_seq IS 'iot_video_alarm 主键序列，对应实体 @KeySequence';

DO $do$
DECLARE c text[];
BEGIN
    FOREACH c SLICE 1 IN ARRAY ARRAY[
        [$c$uk_video_alarm_tenant_id$c$, $c$UNIQUE (tenant_id, id)$c$],
        [$c$ck_video_alarm_1$c$, $c$CHECK (source IN ('DEVICE','PLATFORM','MEDIA'))$c$],
        [$c$ck_video_alarm_2$c$, $c$CHECK (alarm_priority IS NULL OR alarm_priority BETWEEN 1 AND 4)$c$],
        [$c$ck_video_alarm_3$c$, $c$CHECK (longitude IS NULL OR longitude BETWEEN -180 AND 180)$c$],
        [$c$ck_video_alarm_4$c$, $c$CHECK (latitude IS NULL OR latitude BETWEEN -90 AND 90)$c$],
        [$c$ck_video_alarm_extra_json$c$, $c$CHECK (extra IS NULL OR extra::jsonb IS NOT NULL)$c$]
    ] LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'iot_video_alarm'::regclass AND conname = c[1]) THEN
            EXECUTE format('ALTER TABLE iot_video_alarm ADD CONSTRAINT %I %s', c[1], c[2]);
        END IF;
    END LOOP;
END
$do$;

CREATE INDEX IF NOT EXISTS idx_video_alarm_time ON iot_video_alarm (tenant_id, alarm_time, deleted);
CREATE INDEX IF NOT EXISTS idx_video_alarm_channel ON iot_video_alarm (tenant_id, channel_id, alarm_time);
CREATE INDEX IF NOT EXISTS idx_video_alarm_device ON iot_video_alarm (tenant_id, device_id, alarm_time);

-- -----------------------------------------------------------------------------
-- iot_video_mobile_position：视频设备移动位置轨迹（视频租户表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_video_mobile_position_seq START 1;

CREATE TABLE IF NOT EXISTS iot_video_mobile_position (
    id int8 NOT NULL DEFAULT nextval('iot_video_mobile_position_seq'),
    device_id int8 NOT NULL,
    channel_id int8 NULL,
    source_device_code varchar(20) NULL,
    source_channel_code varchar(20) NULL,
    report_time timestamp(3) NOT NULL,
    longitude numeric(12,8) NOT NULL,
    latitude numeric(11,8) NOT NULL,
    altitude numeric(10,2) NULL,
    speed numeric(8,2) NULL,
    direction numeric(6,2) NULL,
    geo_coord_sys varchar(32) NULL,
    source varchar(16) NOT NULL DEFAULT 'NOTIFY',
    tenant_id int8 NOT NULL,
    creator varchar(64) NOT NULL DEFAULT '',
    create_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NOT NULL DEFAULT '',
    update_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_video_mobile_position PRIMARY KEY (id)
);

COMMENT ON TABLE iot_video_mobile_position IS '视频设备移动位置轨迹';
COMMENT ON COLUMN iot_video_mobile_position.id IS '位置记录主键';
COMMENT ON COLUMN iot_video_mobile_position.device_id IS '来源视频设备主键';
COMMENT ON COLUMN iot_video_mobile_position.channel_id IS '来源视频通道主键，设备级位置为空';
COMMENT ON COLUMN iot_video_mobile_position.source_device_code IS '上报报文中的设备编码';
COMMENT ON COLUMN iot_video_mobile_position.source_channel_code IS '上报报文中的通道编码';
COMMENT ON COLUMN iot_video_mobile_position.report_time IS '设备上报的定位时间';
COMMENT ON COLUMN iot_video_mobile_position.longitude IS '经度，度';
COMMENT ON COLUMN iot_video_mobile_position.latitude IS '纬度，度';
COMMENT ON COLUMN iot_video_mobile_position.altitude IS '海拔高度，米';
COMMENT ON COLUMN iot_video_mobile_position.speed IS '速度，公里每小时';
COMMENT ON COLUMN iot_video_mobile_position.direction IS '方向角，度，正北为0顺时针增加';
COMMENT ON COLUMN iot_video_mobile_position.geo_coord_sys IS '坐标系，如WGS84或GCJ02';
COMMENT ON COLUMN iot_video_mobile_position.source IS '数据来源，NOTIFY订阅通知 QUERY主动查询';
COMMENT ON COLUMN iot_video_mobile_position.tenant_id IS '租户编号，必须由登录或可信设备归属上下文填充，故意不设默认值';
COMMENT ON COLUMN iot_video_mobile_position.creator IS '创建者';
COMMENT ON COLUMN iot_video_mobile_position.create_time IS '创建时间';
COMMENT ON COLUMN iot_video_mobile_position.updater IS '更新者';
COMMENT ON COLUMN iot_video_mobile_position.update_time IS '更新时间，更新行时由触发器自动刷新';
COMMENT ON COLUMN iot_video_mobile_position.deleted IS '逻辑删除标志，0有效 1删除';
COMMENT ON SEQUENCE iot_video_mobile_position_seq IS 'iot_video_mobile_position 主键序列，对应实体 @KeySequence';

DO $do$
DECLARE c text[];
BEGIN
    FOREACH c SLICE 1 IN ARRAY ARRAY[
        [$c$uk_video_mobile_position_tenant_id$c$, $c$UNIQUE (tenant_id, id)$c$],
        [$c$ck_video_position_1$c$, $c$CHECK (longitude BETWEEN -180 AND 180)$c$],
        [$c$ck_video_position_2$c$, $c$CHECK (latitude BETWEEN -90 AND 90)$c$],
        [$c$ck_video_position_3$c$, $c$CHECK (source IN ('NOTIFY','QUERY'))$c$]
    ] LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'iot_video_mobile_position'::regclass AND conname = c[1]) THEN
            EXECUTE format('ALTER TABLE iot_video_mobile_position ADD CONSTRAINT %I %s', c[1], c[2]);
        END IF;
    END LOOP;
END
$do$;

CREATE INDEX IF NOT EXISTS idx_video_position_channel_time ON iot_video_mobile_position (tenant_id, channel_id, report_time);
CREATE INDEX IF NOT EXISTS idx_video_position_device_time ON iot_video_mobile_position (tenant_id, device_id, report_time);

-- -----------------------------------------------------------------------------
-- iot_video_platform：国标级联上级平台（视频租户表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_video_platform_seq START 1;

CREATE TABLE IF NOT EXISTS iot_video_platform (
    id int8 NOT NULL DEFAULT nextval('iot_video_platform_seq'),
    name varchar(255) NOT NULL,
    server_gb_id varchar(20) NOT NULL,
    server_gb_domain varchar(10) NOT NULL,
    server_host varchar(255) NOT NULL,
    server_port int4 NOT NULL,
    local_gb_id varchar(20) NOT NULL,
    username varchar(64) NULL,
    password varchar(1024) NULL,
    transport varchar(8) NOT NULL DEFAULT 'UDP',
    character_set varchar(32) NOT NULL DEFAULT 'GB2312',
    expires int4 NOT NULL DEFAULT 3600,
    keepalive_interval int4 NOT NULL DEFAULT 60,
    keepalive_timeout_count int4 NOT NULL DEFAULT 3,
    catalog_group_size int4 NOT NULL DEFAULT 1,
    ptz_enabled bool NOT NULL DEFAULT true,
    rtcp_enabled bool NOT NULL DEFAULT false,
    auto_push_catalog bool NOT NULL DEFAULT true,
    media_server_id int8 NULL,
    send_stream_host varchar(255) NULL,
    civil_code varchar(32) NULL,
    manufacturer varchar(255) NULL,
    model varchar(255) NULL,
    address varchar(512) NULL,
    register_way int4 NOT NULL DEFAULT 1,
    secrecy int4 NOT NULL DEFAULT 0,
    enabled bool NOT NULL DEFAULT false,
    online bool NOT NULL DEFAULT false,
    last_register_time timestamp(3) NULL,
    last_keepalive_time timestamp(3) NULL,
    extra text NULL,
    tenant_id int8 NOT NULL,
    creator varchar(64) NOT NULL DEFAULT '',
    create_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NOT NULL DEFAULT '',
    update_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_video_platform PRIMARY KEY (id)
);

COMMENT ON TABLE iot_video_platform IS '国标级联上级平台';
COMMENT ON COLUMN iot_video_platform.id IS '上级平台主键';
COMMENT ON COLUMN iot_video_platform.name IS '上级平台名称';
COMMENT ON COLUMN iot_video_platform.server_gb_id IS '上级平台20位国标编码';
COMMENT ON COLUMN iot_video_platform.server_gb_domain IS '上级平台国标域，通常为编码前10位';
COMMENT ON COLUMN iot_video_platform.server_host IS '上级平台信令地址';
COMMENT ON COLUMN iot_video_platform.server_port IS '上级平台信令端口';
COMMENT ON COLUMN iot_video_platform.local_gb_id IS '本平台在该上级中的20位国标编码';
COMMENT ON COLUMN iot_video_platform.username IS '注册用户名，为空时使用本平台国标编码';
COMMENT ON COLUMN iot_video_platform.password IS '注册密码密文，使用EncryptTypeHandler';
COMMENT ON COLUMN iot_video_platform.transport IS '信令传输方式UDP或TCP';
COMMENT ON COLUMN iot_video_platform.character_set IS '与上级交互的XML字符集';
COMMENT ON COLUMN iot_video_platform.expires IS '注册有效期，秒';
COMMENT ON COLUMN iot_video_platform.keepalive_interval IS '保活周期，秒';
COMMENT ON COLUMN iot_video_platform.keepalive_timeout_count IS '允许连续保活失败次数，超过判为失联';
COMMENT ON COLUMN iot_video_platform.catalog_group_size IS '目录应答每包条数，按上级平台承受能力设置';
COMMENT ON COLUMN iot_video_platform.ptz_enabled IS '是否允许上级下发云台与设备控制';
COMMENT ON COLUMN iot_video_platform.rtcp_enabled IS '推流是否启用RTCP保活';
COMMENT ON COLUMN iot_video_platform.auto_push_catalog IS '目录变化时是否主动向上级推送通知';
COMMENT ON COLUMN iot_video_platform.media_server_id IS '指定发送媒体流的平台共享媒体节点，空表示按策略选择';
COMMENT ON COLUMN iot_video_platform.send_stream_host IS '向上级发送媒体流时对外公布的本端地址';
COMMENT ON COLUMN iot_video_platform.civil_code IS '本平台对外声明的行政区划编码';
COMMENT ON COLUMN iot_video_platform.manufacturer IS '本平台对外声明的厂商';
COMMENT ON COLUMN iot_video_platform.model IS '本平台对外声明的型号';
COMMENT ON COLUMN iot_video_platform.address IS '本平台对外声明的安装地址';
COMMENT ON COLUMN iot_video_platform.register_way IS '注册方式，国标目录字段';
COMMENT ON COLUMN iot_video_platform.secrecy IS '保密属性，国标目录字段';
COMMENT ON COLUMN iot_video_platform.enabled IS '是否启用级联，启用后才会向上级注册';
COMMENT ON COLUMN iot_video_platform.online IS '运行态注册状态，只读';
COMMENT ON COLUMN iot_video_platform.last_register_time IS '运行态最近注册成功时间，只读';
COMMENT ON COLUMN iot_video_platform.last_keepalive_time IS '运行态最近保活时间，只读';
COMMENT ON COLUMN iot_video_platform.extra IS '逐字段保留的来源元数据，JSON 字符串，由 JacksonTypeHandler 读写';
COMMENT ON COLUMN iot_video_platform.tenant_id IS '租户编号，必须由登录或可信设备归属上下文填充，故意不设默认值';
COMMENT ON COLUMN iot_video_platform.creator IS '创建者';
COMMENT ON COLUMN iot_video_platform.create_time IS '创建时间';
COMMENT ON COLUMN iot_video_platform.updater IS '更新者';
COMMENT ON COLUMN iot_video_platform.update_time IS '更新时间，更新行时由触发器自动刷新';
COMMENT ON COLUMN iot_video_platform.deleted IS '逻辑删除标志，0有效 1删除';
COMMENT ON SEQUENCE iot_video_platform_seq IS 'iot_video_platform 主键序列，对应实体 @KeySequence';

DO $do$
DECLARE c text[];
BEGIN
    FOREACH c SLICE 1 IN ARRAY ARRAY[
        [$c$uk_video_platform_tenant_id$c$, $c$UNIQUE (tenant_id, id)$c$],
        [$c$ck_video_platform_1$c$, $c$CHECK (server_gb_id ~ '^[0-9]{20}$')$c$],
        [$c$ck_video_platform_2$c$, $c$CHECK (local_gb_id ~ '^[0-9]{20}$')$c$],
        [$c$ck_video_platform_3$c$, $c$CHECK (transport IN ('UDP','TCP'))$c$],
        [$c$ck_video_platform_4$c$, $c$CHECK (server_port BETWEEN 1 AND 65535)$c$],
        [$c$ck_video_platform_5$c$, $c$CHECK (expires > 0 AND keepalive_interval > 0 AND keepalive_timeout_count > 0)$c$],
        [$c$ck_video_platform_6$c$, $c$CHECK (catalog_group_size BETWEEN 1 AND 100)$c$],
        [$c$ck_video_platform_extra_json$c$, $c$CHECK (extra IS NULL OR extra::jsonb IS NOT NULL)$c$]
    ] LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'iot_video_platform'::regclass AND conname = c[1]) THEN
            EXECUTE format('ALTER TABLE iot_video_platform ADD CONSTRAINT %I %s', c[1], c[2]);
        END IF;
    END LOOP;
END
$do$;

CREATE UNIQUE INDEX IF NOT EXISTS uk_video_platform_server ON iot_video_platform (server_gb_id) WHERE deleted = 0;
CREATE INDEX IF NOT EXISTS idx_video_platform_enabled ON iot_video_platform (tenant_id, enabled, deleted);

-- -----------------------------------------------------------------------------
-- iot_video_platform_channel：国标级联共享通道（视频租户表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_video_platform_channel_seq START 1;

CREATE TABLE IF NOT EXISTS iot_video_platform_channel (
    id int8 NOT NULL DEFAULT nextval('iot_video_platform_channel_seq'),
    platform_id int8 NOT NULL,
    channel_id int8 NOT NULL,
    custom_gb_id varchar(20) NULL,
    custom_name varchar(255) NULL,
    custom_civil_code varchar(32) NULL,
    custom_parent_id varchar(20) NULL,
    tenant_id int8 NOT NULL,
    creator varchar(64) NOT NULL DEFAULT '',
    create_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NOT NULL DEFAULT '',
    update_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_video_platform_channel PRIMARY KEY (id)
);

COMMENT ON TABLE iot_video_platform_channel IS '国标级联共享通道';
COMMENT ON COLUMN iot_video_platform_channel.id IS '共享通道关系主键';
COMMENT ON COLUMN iot_video_platform_channel.platform_id IS '同租户上级平台主键';
COMMENT ON COLUMN iot_video_platform_channel.channel_id IS '同租户视频通道主键';
COMMENT ON COLUMN iot_video_platform_channel.custom_gb_id IS '该上级平台内使用的通道编码覆盖值，为空取通道对外编码';
COMMENT ON COLUMN iot_video_platform_channel.custom_name IS '该上级平台内使用的通道名称覆盖值';
COMMENT ON COLUMN iot_video_platform_channel.custom_civil_code IS '该上级平台内使用的行政区划覆盖值';
COMMENT ON COLUMN iot_video_platform_channel.custom_parent_id IS '该上级平台内使用的父节点编码覆盖值';
COMMENT ON COLUMN iot_video_platform_channel.tenant_id IS '租户编号，必须由登录或可信设备归属上下文填充，故意不设默认值';
COMMENT ON COLUMN iot_video_platform_channel.creator IS '创建者';
COMMENT ON COLUMN iot_video_platform_channel.create_time IS '创建时间';
COMMENT ON COLUMN iot_video_platform_channel.updater IS '更新者';
COMMENT ON COLUMN iot_video_platform_channel.update_time IS '更新时间，更新行时由触发器自动刷新';
COMMENT ON COLUMN iot_video_platform_channel.deleted IS '逻辑删除标志，0有效 1删除';
COMMENT ON SEQUENCE iot_video_platform_channel_seq IS 'iot_video_platform_channel 主键序列，对应实体 @KeySequence';

DO $do$
DECLARE c text[];
BEGIN
    FOREACH c SLICE 1 IN ARRAY ARRAY[
        [$c$uk_video_platform_channel_tenant_id$c$, $c$UNIQUE (tenant_id, id)$c$],
        [$c$ck_video_platform_channel_1$c$, $c$CHECK (custom_gb_id IS NULL OR custom_gb_id ~ '^[0-9]{20}$')$c$]
    ] LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'iot_video_platform_channel'::regclass AND conname = c[1]) THEN
            EXECUTE format('ALTER TABLE iot_video_platform_channel ADD CONSTRAINT %I %s', c[1], c[2]);
        END IF;
    END LOOP;
END
$do$;

CREATE UNIQUE INDEX IF NOT EXISTS uk_video_platform_channel_active ON iot_video_platform_channel (tenant_id, platform_id, channel_id) WHERE deleted = 0;
CREATE INDEX IF NOT EXISTS idx_video_platform_channel_channel ON iot_video_platform_channel (tenant_id, channel_id, deleted);

-- -----------------------------------------------------------------------------
-- iot_video_platform_organization：国标级联共享分组与区域（视频租户表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_video_platform_organization_seq START 1;

CREATE TABLE IF NOT EXISTS iot_video_platform_organization (
    id int8 NOT NULL DEFAULT nextval('iot_video_platform_organization_seq'),
    platform_id int8 NOT NULL,
    organization_id int8 NOT NULL,
    custom_gb_id varchar(20) NULL,
    custom_name varchar(255) NULL,
    tenant_id int8 NOT NULL,
    creator varchar(64) NOT NULL DEFAULT '',
    create_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NOT NULL DEFAULT '',
    update_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_video_platform_organization PRIMARY KEY (id)
);

COMMENT ON TABLE iot_video_platform_organization IS '国标级联共享分组与区域';
COMMENT ON COLUMN iot_video_platform_organization.id IS '共享组织关系主键';
COMMENT ON COLUMN iot_video_platform_organization.platform_id IS '同租户上级平台主键';
COMMENT ON COLUMN iot_video_platform_organization.organization_id IS '同租户视频组织主键，分组或区域';
COMMENT ON COLUMN iot_video_platform_organization.custom_gb_id IS '该上级平台内使用的组织编码覆盖值';
COMMENT ON COLUMN iot_video_platform_organization.custom_name IS '该上级平台内使用的组织名称覆盖值';
COMMENT ON COLUMN iot_video_platform_organization.tenant_id IS '租户编号，必须由登录或可信设备归属上下文填充，故意不设默认值';
COMMENT ON COLUMN iot_video_platform_organization.creator IS '创建者';
COMMENT ON COLUMN iot_video_platform_organization.create_time IS '创建时间';
COMMENT ON COLUMN iot_video_platform_organization.updater IS '更新者';
COMMENT ON COLUMN iot_video_platform_organization.update_time IS '更新时间，更新行时由触发器自动刷新';
COMMENT ON COLUMN iot_video_platform_organization.deleted IS '逻辑删除标志，0有效 1删除';
COMMENT ON SEQUENCE iot_video_platform_organization_seq IS 'iot_video_platform_organization 主键序列，对应实体 @KeySequence';

DO $do$
DECLARE c text[];
BEGIN
    FOREACH c SLICE 1 IN ARRAY ARRAY[
        [$c$uk_video_platform_org_tenant_id$c$, $c$UNIQUE (tenant_id, id)$c$],
        [$c$ck_video_platform_org_1$c$, $c$CHECK (custom_gb_id IS NULL OR custom_gb_id ~ '^[0-9]{20}$')$c$]
    ] LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'iot_video_platform_organization'::regclass AND conname = c[1]) THEN
            EXECUTE format('ALTER TABLE iot_video_platform_organization ADD CONSTRAINT %I %s', c[1], c[2]);
        END IF;
    END LOOP;
END
$do$;

CREATE UNIQUE INDEX IF NOT EXISTS uk_video_platform_org_active ON iot_video_platform_organization (tenant_id, platform_id, organization_id) WHERE deleted = 0;

-- -----------------------------------------------------------------------------
-- iot_video_stream_push：外部推流来源（视频租户表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_video_stream_push_seq START 1;

CREATE TABLE IF NOT EXISTS iot_video_stream_push (
    id int8 NOT NULL DEFAULT nextval('iot_video_stream_push_seq'),
    name varchar(255) NOT NULL,
    app varchar(64) NOT NULL,
    stream varchar(255) NOT NULL,
    media_server_id int8 NULL,
    push_key varchar(1024) NULL,
    enable_audio bool NOT NULL DEFAULT true,
    enable_mp4 bool NOT NULL DEFAULT false,
    pushing bool NOT NULL DEFAULT false,
    push_start_time timestamp(3) NULL,
    extra text NULL,
    tenant_id int8 NOT NULL,
    creator varchar(64) NOT NULL DEFAULT '',
    create_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NOT NULL DEFAULT '',
    update_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_video_stream_push PRIMARY KEY (id)
);

COMMENT ON TABLE iot_video_stream_push IS '外部推流来源';
COMMENT ON COLUMN iot_video_stream_push.id IS '推流来源主键';
COMMENT ON COLUMN iot_video_stream_push.name IS '推流来源名称';
COMMENT ON COLUMN iot_video_stream_push.app IS '媒体应用名';
COMMENT ON COLUMN iot_video_stream_push.stream IS '媒体流标识';
COMMENT ON COLUMN iot_video_stream_push.media_server_id IS '推流所在平台共享媒体节点，空表示尚未推流';
COMMENT ON COLUMN iot_video_stream_push.push_key IS '推流鉴权密钥密文，使用EncryptTypeHandler';
COMMENT ON COLUMN iot_video_stream_push.enable_audio IS '是否保留音频';
COMMENT ON COLUMN iot_video_stream_push.enable_mp4 IS '推流时是否自动录制MP4';
COMMENT ON COLUMN iot_video_stream_push.pushing IS '运行态是否正在推流，只读';
COMMENT ON COLUMN iot_video_stream_push.push_start_time IS '运行态本次推流开始时间，只读';
COMMENT ON COLUMN iot_video_stream_push.extra IS '逐字段保留的来源元数据，JSON 字符串，由 JacksonTypeHandler 读写';
COMMENT ON COLUMN iot_video_stream_push.tenant_id IS '租户编号，必须由登录或可信设备归属上下文填充，故意不设默认值';
COMMENT ON COLUMN iot_video_stream_push.creator IS '创建者';
COMMENT ON COLUMN iot_video_stream_push.create_time IS '创建时间';
COMMENT ON COLUMN iot_video_stream_push.updater IS '更新者';
COMMENT ON COLUMN iot_video_stream_push.update_time IS '更新时间，更新行时由触发器自动刷新';
COMMENT ON COLUMN iot_video_stream_push.deleted IS '逻辑删除标志，0有效 1删除';
COMMENT ON SEQUENCE iot_video_stream_push_seq IS 'iot_video_stream_push 主键序列，对应实体 @KeySequence';

DO $do$
DECLARE c text[];
BEGIN
    FOREACH c SLICE 1 IN ARRAY ARRAY[
        [$c$uk_video_stream_push_tenant_id$c$, $c$UNIQUE (tenant_id, id)$c$],
        [$c$ck_video_stream_push_1$c$, $c$CHECK (app ~ '^[A-Za-z0-9_-]{1,64}$')$c$],
        [$c$ck_video_stream_push_2$c$, $c$CHECK (stream ~ '^[A-Za-z0-9_.-]{1,255}$')$c$],
        [$c$ck_video_stream_push_extra_json$c$, $c$CHECK (extra IS NULL OR extra::jsonb IS NOT NULL)$c$]
    ] LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'iot_video_stream_push'::regclass AND conname = c[1]) THEN
            EXECUTE format('ALTER TABLE iot_video_stream_push ADD CONSTRAINT %I %s', c[1], c[2]);
        END IF;
    END LOOP;
END
$do$;

CREATE UNIQUE INDEX IF NOT EXISTS uk_video_stream_push_active ON iot_video_stream_push (app, stream) WHERE deleted = 0;
CREATE INDEX IF NOT EXISTS idx_video_stream_push_media ON iot_video_stream_push (media_server_id);

-- -----------------------------------------------------------------------------
-- iot_video_stream_proxy：拉流代理来源（视频租户表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_video_stream_proxy_seq START 1;

CREATE TABLE IF NOT EXISTS iot_video_stream_proxy (
    id int8 NOT NULL DEFAULT nextval('iot_video_stream_proxy_seq'),
    name varchar(255) NOT NULL,
    app varchar(64) NOT NULL,
    stream varchar(255) NOT NULL,
    src_url varchar(1024) NOT NULL,
    proxy_type varchar(16) NOT NULL DEFAULT 'default',
    ffmpeg_cmd_key varchar(64) NULL,
    rtsp_type varchar(8) NULL,
    timeout_ms int4 NOT NULL DEFAULT 5000,
    enable_audio bool NOT NULL DEFAULT true,
    enable_mp4 bool NOT NULL DEFAULT false,
    pull_on_demand bool NOT NULL DEFAULT true,
    media_server_id int8 NULL,
    enabled bool NOT NULL DEFAULT true,
    pulling bool NOT NULL DEFAULT false,
    running_media_server_id int8 NULL,
    extra text NULL,
    tenant_id int8 NOT NULL,
    creator varchar(64) NOT NULL DEFAULT '',
    create_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NOT NULL DEFAULT '',
    update_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_video_stream_proxy PRIMARY KEY (id)
);

COMMENT ON TABLE iot_video_stream_proxy IS '拉流代理来源';
COMMENT ON COLUMN iot_video_stream_proxy.id IS '拉流代理主键';
COMMENT ON COLUMN iot_video_stream_proxy.name IS '拉流代理名称';
COMMENT ON COLUMN iot_video_stream_proxy.app IS '媒体应用名';
COMMENT ON COLUMN iot_video_stream_proxy.stream IS '媒体流标识';
COMMENT ON COLUMN iot_video_stream_proxy.src_url IS '拉流源地址，支持rtsp、rtmp、http等';
COMMENT ON COLUMN iot_video_stream_proxy.proxy_type IS '拉流方式，default使用媒体服务内置拉流，ffmpeg使用外部转码命令';
COMMENT ON COLUMN iot_video_stream_proxy.ffmpeg_cmd_key IS 'ffmpeg方式时使用的媒体服务命令模板键';
COMMENT ON COLUMN iot_video_stream_proxy.rtsp_type IS 'rtsp拉流传输方式tcp或udp';
COMMENT ON COLUMN iot_video_stream_proxy.timeout_ms IS '拉流超时时间，毫秒';
COMMENT ON COLUMN iot_video_stream_proxy.enable_audio IS '是否保留音频';
COMMENT ON COLUMN iot_video_stream_proxy.enable_mp4 IS '是否自动录制MP4';
COMMENT ON COLUMN iot_video_stream_proxy.pull_on_demand IS '是否按需拉流，有人观看才拉、无人观看即停';
COMMENT ON COLUMN iot_video_stream_proxy.media_server_id IS '指定平台共享媒体节点，空表示按策略选择';
COMMENT ON COLUMN iot_video_stream_proxy.enabled IS '是否启用该代理';
COMMENT ON COLUMN iot_video_stream_proxy.pulling IS '运行态是否正在拉流，只读';
COMMENT ON COLUMN iot_video_stream_proxy.running_media_server_id IS '运行态实际承载该流的媒体节点，只读';
COMMENT ON COLUMN iot_video_stream_proxy.extra IS '逐字段保留的来源元数据，JSON 字符串，由 JacksonTypeHandler 读写';
COMMENT ON COLUMN iot_video_stream_proxy.tenant_id IS '租户编号，必须由登录或可信设备归属上下文填充，故意不设默认值';
COMMENT ON COLUMN iot_video_stream_proxy.creator IS '创建者';
COMMENT ON COLUMN iot_video_stream_proxy.create_time IS '创建时间';
COMMENT ON COLUMN iot_video_stream_proxy.updater IS '更新者';
COMMENT ON COLUMN iot_video_stream_proxy.update_time IS '更新时间，更新行时由触发器自动刷新';
COMMENT ON COLUMN iot_video_stream_proxy.deleted IS '逻辑删除标志，0有效 1删除';
COMMENT ON SEQUENCE iot_video_stream_proxy_seq IS 'iot_video_stream_proxy 主键序列，对应实体 @KeySequence';

DO $do$
DECLARE c text[];
BEGIN
    FOREACH c SLICE 1 IN ARRAY ARRAY[
        [$c$uk_video_stream_proxy_tenant_id$c$, $c$UNIQUE (tenant_id, id)$c$],
        [$c$ck_video_stream_proxy_1$c$, $c$CHECK (app ~ '^[A-Za-z0-9_-]{1,64}$')$c$],
        [$c$ck_video_stream_proxy_2$c$, $c$CHECK (stream ~ '^[A-Za-z0-9_.-]{1,255}$')$c$],
        [$c$ck_video_stream_proxy_3$c$, $c$CHECK (proxy_type IN ('default','ffmpeg'))$c$],
        [$c$ck_video_stream_proxy_4$c$, $c$CHECK (rtsp_type IS NULL OR rtsp_type IN ('tcp','udp'))$c$],
        [$c$ck_video_stream_proxy_5$c$, $c$CHECK (timeout_ms BETWEEN 1000 AND 600000)$c$],
        [$c$ck_video_stream_proxy_extra_json$c$, $c$CHECK (extra IS NULL OR extra::jsonb IS NOT NULL)$c$]
    ] LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'iot_video_stream_proxy'::regclass AND conname = c[1]) THEN
            EXECUTE format('ALTER TABLE iot_video_stream_proxy ADD CONSTRAINT %I %s', c[1], c[2]);
        END IF;
    END LOOP;
END
$do$;

CREATE UNIQUE INDEX IF NOT EXISTS uk_video_stream_proxy_active ON iot_video_stream_proxy (app, stream) WHERE deleted = 0;
CREATE INDEX IF NOT EXISTS idx_video_stream_proxy_media ON iot_video_stream_proxy (media_server_id);

-- -----------------------------------------------------------------------------
-- iot_video_legacy_map：旧WVP主键与新表主键映射（平台级，迁移可重复执行的依据）（迁移映射表）
-- -----------------------------------------------------------------------------
CREATE SEQUENCE IF NOT EXISTS iot_video_legacy_map_seq START 1;

CREATE TABLE IF NOT EXISTS iot_video_legacy_map (
    id int8 NOT NULL DEFAULT nextval('iot_video_legacy_map_seq'),
    legacy_table varchar(64) NOT NULL,
    legacy_id varchar(64) NOT NULL,
    legacy_tenant_id int8 NULL,
    target_table varchar(64) NOT NULL,
    target_id int8 NOT NULL,
    target_tenant_id int8 NOT NULL,
    batch_no varchar(64) NOT NULL,
    note varchar(255) NULL,
    creator varchar(64) NOT NULL DEFAULT '',
    create_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) NOT NULL DEFAULT '',
    update_time timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted int2 NOT NULL DEFAULT 0,
    CONSTRAINT pk_iot_video_legacy_map PRIMARY KEY (id)
);

COMMENT ON TABLE iot_video_legacy_map IS '旧WVP主键与新表主键映射（平台级，迁移可重复执行的依据）';
COMMENT ON COLUMN iot_video_legacy_map.id IS '映射主键';
COMMENT ON COLUMN iot_video_legacy_map.legacy_table IS '旧库表名，如wvp_device';
COMMENT ON COLUMN iot_video_legacy_map.legacy_id IS '旧库主键，字符串保存以兼容非数字主键';
COMMENT ON COLUMN iot_video_legacy_map.legacy_tenant_id IS '旧库记录上的租户编号，空表示旧库未记录';
COMMENT ON COLUMN iot_video_legacy_map.target_table IS '新库表名，如iot_video_device';
COMMENT ON COLUMN iot_video_legacy_map.target_id IS '新库主键';
COMMENT ON COLUMN iot_video_legacy_map.target_tenant_id IS '新库租户编号，迁移时判定的最终归属';
COMMENT ON COLUMN iot_video_legacy_map.batch_no IS '迁移批次号，同一次迁移相同';
COMMENT ON COLUMN iot_video_legacy_map.note IS '备注，如租户判定依据或人工修正说明';
COMMENT ON COLUMN iot_video_legacy_map.creator IS '创建者';
COMMENT ON COLUMN iot_video_legacy_map.create_time IS '创建时间';
COMMENT ON COLUMN iot_video_legacy_map.updater IS '更新者';
COMMENT ON COLUMN iot_video_legacy_map.update_time IS '更新时间，更新行时由触发器自动刷新';
COMMENT ON COLUMN iot_video_legacy_map.deleted IS '逻辑删除标志，0有效 1删除';
COMMENT ON SEQUENCE iot_video_legacy_map_seq IS 'iot_video_legacy_map 主键序列，对应实体 @KeySequence';

DO $do$
DECLARE c text[];
BEGIN
    FOREACH c SLICE 1 IN ARRAY ARRAY[
        [$c$uk_video_legacy_map_source$c$, $c$UNIQUE (legacy_table, legacy_id)$c$]
    ] LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'iot_video_legacy_map'::regclass AND conname = c[1]) THEN
            EXECUTE format('ALTER TABLE iot_video_legacy_map ADD CONSTRAINT %I %s', c[1], c[2]);
        END IF;
    END LOOP;
END
$do$;

CREATE INDEX IF NOT EXISTS idx_video_legacy_map_target ON iot_video_legacy_map (target_table, target_id);
CREATE INDEX IF NOT EXISTS idx_video_legacy_map_batch ON iot_video_legacy_map (batch_no);

-- -----------------------------------------------------------------------------
-- 视频外键：同租户复合外键 + 平台共享媒体节点单列外键，全部 RESTRICT（被引用的父记录不能物理删除）
-- 复合外键为 MATCH SIMPLE：子表外键列任一为 NULL 时不检查，与 MySQL 一致
-- -----------------------------------------------------------------------------
DO $do$
DECLARE f text[];
BEGIN
    FOREACH f SLICE 1 IN ARRAY ARRAY[
        [$c$iot_video_organization$c$, $c$fk_video_organization_parent_id$c$, $c$(tenant_id, parent_id)$c$, $c$iot_video_organization (tenant_id, id)$c$],
        [$c$iot_video_device$c$, $c$fk_video_device_media_server_id$c$, $c$(media_server_id)$c$, $c$iot_video_media_server (id)$c$],
        [$c$iot_video_channel$c$, $c$fk_video_channel_device_id$c$, $c$(tenant_id, device_id)$c$, $c$iot_video_device (tenant_id, id)$c$],
        [$c$iot_video_channel$c$, $c$fk_video_channel_group_id$c$, $c$(tenant_id, group_id)$c$, $c$iot_video_organization (tenant_id, id)$c$],
        [$c$iot_video_channel$c$, $c$fk_video_channel_region_id$c$, $c$(tenant_id, region_id)$c$, $c$iot_video_organization (tenant_id, id)$c$],
        [$c$iot_video_channel$c$, $c$fk_video_channel_record_plan_id$c$, $c$(tenant_id, record_plan_id)$c$, $c$iot_video_record_plan (tenant_id, id)$c$],
        [$c$iot_video_record_plan_slot$c$, $c$fk_video_record_plan_slot_plan_id$c$, $c$(tenant_id, plan_id)$c$, $c$iot_video_record_plan (tenant_id, id)$c$],
        [$c$iot_video_record$c$, $c$fk_video_record_channel_id$c$, $c$(tenant_id, channel_id)$c$, $c$iot_video_channel (tenant_id, id)$c$],
        [$c$iot_video_record$c$, $c$fk_video_record_media_server_id$c$, $c$(media_server_id)$c$, $c$iot_video_media_server (id)$c$],
        [$c$iot_video_alarm$c$, $c$fk_video_alarm_device_id$c$, $c$(tenant_id, device_id)$c$, $c$iot_video_device (tenant_id, id)$c$],
        [$c$iot_video_alarm$c$, $c$fk_video_alarm_channel_id$c$, $c$(tenant_id, channel_id)$c$, $c$iot_video_channel (tenant_id, id)$c$],
        [$c$iot_video_mobile_position$c$, $c$fk_video_position_device_id$c$, $c$(tenant_id, device_id)$c$, $c$iot_video_device (tenant_id, id)$c$],
        [$c$iot_video_mobile_position$c$, $c$fk_video_position_channel_id$c$, $c$(tenant_id, channel_id)$c$, $c$iot_video_channel (tenant_id, id)$c$],
        [$c$iot_video_platform$c$, $c$fk_video_platform_media_server_id$c$, $c$(media_server_id)$c$, $c$iot_video_media_server (id)$c$],
        [$c$iot_video_platform_channel$c$, $c$fk_video_platform_channel_platform_id$c$, $c$(tenant_id, platform_id)$c$, $c$iot_video_platform (tenant_id, id)$c$],
        [$c$iot_video_platform_channel$c$, $c$fk_video_platform_channel_channel_id$c$, $c$(tenant_id, channel_id)$c$, $c$iot_video_channel (tenant_id, id)$c$],
        [$c$iot_video_platform_organization$c$, $c$fk_video_platform_org_platform_id$c$, $c$(tenant_id, platform_id)$c$, $c$iot_video_platform (tenant_id, id)$c$],
        [$c$iot_video_platform_organization$c$, $c$fk_video_platform_org_organization_id$c$, $c$(tenant_id, organization_id)$c$, $c$iot_video_organization (tenant_id, id)$c$],
        [$c$iot_video_stream_push$c$, $c$fk_video_stream_push_media_server_id$c$, $c$(media_server_id)$c$, $c$iot_video_media_server (id)$c$],
        [$c$iot_video_stream_proxy$c$, $c$fk_video_stream_proxy_media_server_id$c$, $c$(media_server_id)$c$, $c$iot_video_media_server (id)$c$]
    ] LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = f[1]::regclass AND conname = f[2]) THEN
            EXECUTE format('ALTER TABLE %I ADD CONSTRAINT %I FOREIGN KEY %s REFERENCES %s ON DELETE RESTRICT ON UPDATE RESTRICT',
                           f[1], f[2], f[3], f[4]);
        END IF;
    END LOOP;
END
$do$;

-- -----------------------------------------------------------------------------
-- update_time 自动刷新触发器（每张表一个）
-- -----------------------------------------------------------------------------
DO $do$
DECLARE t text;
BEGIN
    FOREACH t IN ARRAY ARRAY[
        'iot_product_category',
        'iot_product',
        'iot_thing_model',
        'iot_device_group',
        'iot_device',
        'iot_device_modbus_config',
        'iot_device_modbus_point',
        'iot_ota_firmware',
        'iot_ota_task',
        'iot_ota_task_record',
        'iot_data_sink',
        'iot_data_rule',
        'iot_scene_rule',
        'iot_alert_config',
        'iot_alert_record',
        'iot_video_organization',
        'iot_video_media_server',
        'iot_video_record_plan',
        'iot_video_device',
        'iot_video_channel',
        'iot_video_record_plan_slot',
        'iot_video_record',
        'iot_video_alarm',
        'iot_video_mobile_position',
        'iot_video_platform',
        'iot_video_platform_channel',
        'iot_video_platform_organization',
        'iot_video_stream_push',
        'iot_video_stream_proxy',
        'iot_video_legacy_map'
    ] LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_trigger WHERE tgrelid = t::regclass AND tgname = 'trg_' || t || '_update_time') THEN
            EXECUTE format('CREATE TRIGGER %I BEFORE UPDATE ON %I FOR EACH ROW EXECUTE FUNCTION iot_touch_update_time()',
                           'trg_' || t || '_update_time', t);
        END IF;
    END LOOP;
END
$do$;

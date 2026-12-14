-- 在 IoT 业务 schema 中执行。产品和设备新增字段允许为空，存量接入方式沿用原有配置。
BEGIN;

CREATE SEQUENCE IF NOT EXISTS iot_network_component_seq START 1;
CREATE SEQUENCE IF NOT EXISTS iot_protocol_definition_seq START 1;
CREATE SEQUENCE IF NOT EXISTS iot_access_gateway_seq START 1;
CREATE SEQUENCE IF NOT EXISTS iot_access_release_seq START 1;
CREATE SEQUENCE IF NOT EXISTS iot_access_runtime_status_seq START 1;

CREATE TABLE IF NOT EXISTS iot_network_component (
    id bigint PRIMARY KEY DEFAULT nextval('iot_network_component_seq'),
    name varchar(128) NOT NULL,
    enabled boolean NOT NULL DEFAULT false,
    node_code varchar(64) NOT NULL,
    transport varchar(32) NOT NULL,
    host varchar(128) NOT NULL,
    port integer NOT NULL CHECK (port BETWEEN 1 AND 65535),
    tenant_id bigint NOT NULL,
    dept_id bigint NOT NULL,
    creator varchar(64) DEFAULT '',
    create_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) DEFAULT '',
    update_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted smallint NOT NULL DEFAULT 0
);

COMMENT ON TABLE iot_network_component IS 'IoT 设备接入网络组件草稿';
COMMENT ON COLUMN iot_network_component.id IS '网络组件编号';
COMMENT ON COLUMN iot_network_component.name IS '网络组件名称';
COMMENT ON COLUMN iot_network_component.enabled IS '是否允许接入网关发布使用该网络组件';
COMMENT ON COLUMN iot_network_component.node_code IS '执行监听的接入运行节点标识';
COMMENT ON COLUMN iot_network_component.transport IS '网络传输方式';
COMMENT ON COLUMN iot_network_component.host IS '运行节点上的监听地址';
COMMENT ON COLUMN iot_network_component.port IS '运行节点上的监听端口';
COMMENT ON COLUMN iot_network_component.tenant_id IS '所属租户编号';
COMMENT ON COLUMN iot_network_component.dept_id IS '所属企业或部门编号，用于后台数据范围';
COMMENT ON COLUMN iot_network_component.creator IS '创建人账号编号';
COMMENT ON COLUMN iot_network_component.create_time IS '创建时间';
COMMENT ON COLUMN iot_network_component.updater IS '最后修改人账号编号';
COMMENT ON COLUMN iot_network_component.update_time IS '最后修改时间';
COMMENT ON COLUMN iot_network_component.deleted IS '逻辑删除标记，0 有效，1 删除';

-- TCP 监听端口由运行节点独占，通配监听可能与任何指定地址冲突，因此端口唯一性跨地址、跨租户。
CREATE UNIQUE INDEX IF NOT EXISTS uk_iot_network_component_tcp_port
    ON iot_network_component (lower(node_code), port)
    WHERE deleted = 0 AND lower(transport) = 'tcp';
CREATE INDEX IF NOT EXISTS idx_iot_network_component_scope
    ON iot_network_component (tenant_id, dept_id, id) WHERE deleted = 0;

CREATE TABLE IF NOT EXISTS iot_protocol_definition (
    id bigint PRIMARY KEY DEFAULT nextval('iot_protocol_definition_seq'),
    name varchar(128) NOT NULL,
    enabled boolean NOT NULL DEFAULT false,
    driver_key varchar(64) NOT NULL,
    version varchar(64) NOT NULL,
    artifact_key varchar(180) NOT NULL,
    sha256 varchar(64) NOT NULL CHECK (sha256 ~ '^[0-9A-Fa-f]{64}$'),
    tenant_id bigint NOT NULL,
    dept_id bigint NOT NULL,
    creator varchar(64) DEFAULT '',
    create_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) DEFAULT '',
    update_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted smallint NOT NULL DEFAULT 0
);

-- 已保存的首版协议均用于 TCP，后续显式区分 MQTT，防止在相同网关上误选。
ALTER TABLE iot_protocol_definition ADD COLUMN IF NOT EXISTS transport varchar(16)
    NOT NULL DEFAULT 'tcp' CHECK (transport IN ('tcp', 'mqtt'));
COMMENT ON COLUMN iot_protocol_definition.transport IS '协议适用的传输类型，创建后不可变';
COMMENT ON TABLE iot_protocol_definition IS 'IoT 设备接入协议定义草稿';
COMMENT ON COLUMN iot_protocol_definition.id IS '协议定义编号';
COMMENT ON COLUMN iot_protocol_definition.name IS '协议定义名称';
COMMENT ON COLUMN iot_protocol_definition.enabled IS '是否允许接入网关发布使用该协议定义';
COMMENT ON COLUMN iot_protocol_definition.driver_key IS '服务端登记的协议驱动标识';
COMMENT ON COLUMN iot_protocol_definition.version IS '协议版本，由发布快照固化';
COMMENT ON COLUMN iot_protocol_definition.artifact_key IS '受信任制品目录中已登记的协议 JAR 文件名';
COMMENT ON COLUMN iot_protocol_definition.sha256 IS '协议制品的 SHA-256 摘要，用于加载前核对文件内容';
COMMENT ON COLUMN iot_protocol_definition.tenant_id IS '所属租户编号';
COMMENT ON COLUMN iot_protocol_definition.dept_id IS '所属企业或部门编号，用于后台数据范围';
COMMENT ON COLUMN iot_protocol_definition.creator IS '创建人账号编号';
COMMENT ON COLUMN iot_protocol_definition.create_time IS '创建时间';
COMMENT ON COLUMN iot_protocol_definition.updater IS '最后修改人账号编号';
COMMENT ON COLUMN iot_protocol_definition.update_time IS '最后修改时间';
COMMENT ON COLUMN iot_protocol_definition.deleted IS '逻辑删除标记，0 有效，1 删除';

CREATE INDEX IF NOT EXISTS idx_iot_protocol_definition_scope
    ON iot_protocol_definition (tenant_id, dept_id, id) WHERE deleted = 0;

CREATE TABLE IF NOT EXISTS iot_access_gateway (
    id bigint PRIMARY KEY DEFAULT nextval('iot_access_gateway_seq'),
    name varchar(128) NOT NULL,
    enabled boolean NOT NULL DEFAULT false,
    network_id bigint NOT NULL,
    protocol_id bigint NOT NULL,
    request_timeout_millis bigint NOT NULL DEFAULT 3000 CHECK (request_timeout_millis BETWEEN 100 AND 60000),
    resync_on_connect boolean NOT NULL DEFAULT true,
    active_release_id bigint,
    tenant_id bigint NOT NULL,
    dept_id bigint NOT NULL,
    creator varchar(64) DEFAULT '',
    create_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) DEFAULT '',
    update_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted smallint NOT NULL DEFAULT 0
);

COMMENT ON TABLE iot_access_gateway IS 'IoT 设备接入网关草稿和当前发布版本';
COMMENT ON COLUMN iot_access_gateway.id IS '接入网关编号';
COMMENT ON COLUMN iot_access_gateway.name IS '接入网关名称';
COMMENT ON COLUMN iot_access_gateway.enabled IS '发布后是否监听接入，停用发布会关闭监听并清退现有连接';
COMMENT ON COLUMN iot_access_gateway.network_id IS '关联的网络组件编号';
COMMENT ON COLUMN iot_access_gateway.protocol_id IS '关联的协议定义编号';
COMMENT ON COLUMN iot_access_gateway.request_timeout_millis IS '首包、残帧或轮询应答等待的超时时间，单位为毫秒';
COMMENT ON COLUMN iot_access_gateway.resync_on_connect IS 'W610 建立连接时是否允许对齐首个校验通过的 RTU 帧';
COMMENT ON COLUMN iot_access_gateway.active_release_id IS '最新发布版本编号，尚未发布时为空';
COMMENT ON COLUMN iot_access_gateway.tenant_id IS '所属租户编号';
COMMENT ON COLUMN iot_access_gateway.dept_id IS '所属企业或部门编号，用于后台数据范围';
COMMENT ON COLUMN iot_access_gateway.creator IS '创建人账号编号';
COMMENT ON COLUMN iot_access_gateway.create_time IS '创建时间';
COMMENT ON COLUMN iot_access_gateway.updater IS '最后修改人账号编号';
COMMENT ON COLUMN iot_access_gateway.update_time IS '最后修改时间';
COMMENT ON COLUMN iot_access_gateway.deleted IS '逻辑删除标记，0 有效，1 删除';

ALTER TABLE iot_access_gateway ADD COLUMN IF NOT EXISTS last_applied_release_id bigint;
COMMENT ON COLUMN iot_access_gateway.last_applied_release_id IS '最后确认成功接管或停用的发布版本编号，尚无成功回执时为空';

CREATE INDEX IF NOT EXISTS idx_iot_access_gateway_scope
    ON iot_access_gateway (tenant_id, dept_id, id) WHERE deleted = 0;
CREATE INDEX IF NOT EXISTS idx_iot_access_gateway_network
    ON iot_access_gateway (network_id) WHERE deleted = 0;
-- 停用发布也要保留入口归属，重启时据此防止旧 YAML 重新监听。
CREATE UNIQUE INDEX IF NOT EXISTS uk_iot_access_gateway_published_network
    ON iot_access_gateway (network_id) WHERE deleted = 0 AND active_release_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_iot_access_gateway_protocol
    ON iot_access_gateway (protocol_id) WHERE deleted = 0;

CREATE TABLE IF NOT EXISTS iot_access_node_lease (
    node_code varchar(64) PRIMARY KEY,
    instance_id varchar(36) NOT NULL,
    expires_at timestamptz NOT NULL
);

COMMENT ON TABLE iot_access_node_lease IS '托管接入节点的实例租约，由 IoT 内部同步接口获取和续约';
COMMENT ON COLUMN iot_access_node_lease.node_code IS '共享部署配置登记的逻辑节点编码';
COMMENT ON COLUMN iot_access_node_lease.instance_id IS '每次持有周期的随机实例标识';
COMMENT ON COLUMN iot_access_node_lease.expires_at IS '数据库时钟上的接管时间，网关在此前停止轮询';

CREATE TABLE IF NOT EXISTS iot_access_device_claim (
    device_id bigint PRIMARY KEY,
    tenant_id bigint NOT NULL,
    gateway_id bigint NOT NULL
);

COMMENT ON TABLE iot_access_device_claim IS '接入网关对设备的独占归属，在发布及运行回执事务中同步';
COMMENT ON COLUMN iot_access_device_claim.device_id IS '受发布快照占用的 IoT 设备编号，同一设备只能由一个接入网关持有';
COMMENT ON COLUMN iot_access_device_claim.tenant_id IS '设备所属租户编号，所有读取和变更显式限定该租户';
COMMENT ON COLUMN iot_access_device_claim.gateway_id IS '持有该设备接入归属的网关编号';

CREATE INDEX IF NOT EXISTS idx_iot_access_device_claim_gateway
    ON iot_access_device_claim (tenant_id, gateway_id);

CREATE TABLE IF NOT EXISTS iot_access_legacy_binding (
    device_id bigint PRIMARY KEY,
    node_code varchar(64) NOT NULL,
    port integer NOT NULL CHECK (port BETWEEN 1 AND 65535)
);

COMMENT ON TABLE iot_access_legacy_binding IS '托管节点的旧 W610 YAML 设备归属，已接管或已移除时清理';
COMMENT ON COLUMN iot_access_legacy_binding.device_id IS '与平台设备占用共用加锁范围的 IoT 设备编号';
COMMENT ON COLUMN iot_access_legacy_binding.node_code IS '旧入口所在的逻辑节点编码';
COMMENT ON COLUMN iot_access_legacy_binding.port IS '旧入口的 TCP 监听端口';

CREATE INDEX IF NOT EXISTS idx_iot_access_legacy_node_port ON iot_access_legacy_binding (node_code, port);

CREATE TABLE IF NOT EXISTS iot_access_release (
    id bigint PRIMARY KEY DEFAULT nextval('iot_access_release_seq'),
    gateway_id bigint NOT NULL,
    snapshot text NOT NULL,
    tenant_id bigint NOT NULL,
    dept_id bigint NOT NULL,
    creator varchar(64) DEFAULT '',
    create_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) DEFAULT '',
    update_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted smallint NOT NULL DEFAULT 0
);

COMMENT ON TABLE iot_access_release IS 'IoT 设备接入网关发布历史，每次发布追加快照';
COMMENT ON COLUMN iot_access_release.id IS '发布版本编号';
COMMENT ON COLUMN iot_access_release.gateway_id IS '所属接入网关编号';
COMMENT ON COLUMN iot_access_release.snapshot IS '发布时固化的网络、协议及设备接入参数的 JSON 文本';
COMMENT ON COLUMN iot_access_release.tenant_id IS '所属租户编号，继承接入网关';
COMMENT ON COLUMN iot_access_release.dept_id IS '所属企业或部门编号，继承接入网关';
COMMENT ON COLUMN iot_access_release.creator IS '发布人账号编号';
COMMENT ON COLUMN iot_access_release.create_time IS '发布时间';
COMMENT ON COLUMN iot_access_release.updater IS '审计修改人账号编号';
COMMENT ON COLUMN iot_access_release.update_time IS '审计修改时间';
COMMENT ON COLUMN iot_access_release.deleted IS '逻辑删除标记，0 有效，1 删除';

CREATE INDEX IF NOT EXISTS idx_iot_access_release_gateway
    ON iot_access_release (tenant_id, gateway_id, id DESC) WHERE deleted = 0;

CREATE TABLE IF NOT EXISTS iot_access_runtime_status (
    id bigint PRIMARY KEY DEFAULT nextval('iot_access_runtime_status_seq'),
    gateway_id bigint NOT NULL UNIQUE,
    release_id bigint NOT NULL,
    applied_release_id bigint,
    node_code varchar(64) NOT NULL,
    status varchar(32) NOT NULL,
    error text,
    active_connections integer NOT NULL DEFAULT 0 CHECK (active_connections >= 0),
    tenant_id bigint NOT NULL,
    dept_id bigint NOT NULL,
    creator varchar(64) DEFAULT '',
    create_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater varchar(64) DEFAULT '',
    update_time timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted smallint NOT NULL DEFAULT 0
);

-- 已安装过早期接入配置时也可补齐运行实例列。
ALTER TABLE iot_access_runtime_status ADD COLUMN IF NOT EXISTS instance_id varchar(36);

COMMENT ON COLUMN iot_access_runtime_status.instance_id IS '提交本次回执的节点租约实例标识';
COMMENT ON TABLE iot_access_runtime_status IS 'IoT 接入节点回报状态，每个接入网关仅保留最新一条';
COMMENT ON COLUMN iot_access_runtime_status.id IS '运行状态记录编号';
COMMENT ON COLUMN iot_access_runtime_status.gateway_id IS '所属接入网关编号，也是状态覆盖写入的唯一键';
COMMENT ON COLUMN iot_access_runtime_status.release_id IS '本次尝试应用并回报结果的发布版本编号';
COMMENT ON COLUMN iot_access_runtime_status.applied_release_id IS '实际仍在运行的发布版本编号，未应用任何版本时为空';
COMMENT ON COLUMN iot_access_runtime_status.node_code IS '上报运行状态的接入节点标识';
COMMENT ON COLUMN iot_access_runtime_status.status IS '接入节点回报的监听或发布应用状态';
COMMENT ON COLUMN iot_access_runtime_status.error IS '发布应用失败时的诊断摘要，正常时为空';
COMMENT ON COLUMN iot_access_runtime_status.active_connections IS '回报时该网关当前活动的连接数';
COMMENT ON COLUMN iot_access_runtime_status.tenant_id IS '所属租户编号，继承接入网关';
COMMENT ON COLUMN iot_access_runtime_status.dept_id IS '所属企业或部门编号，继承接入网关';
COMMENT ON COLUMN iot_access_runtime_status.creator IS '首次写入状态的审计来源';
COMMENT ON COLUMN iot_access_runtime_status.create_time IS '首次写入运行状态的时间';
COMMENT ON COLUMN iot_access_runtime_status.updater IS '最后写入状态的审计来源';
COMMENT ON COLUMN iot_access_runtime_status.update_time IS '最后一次运行状态回报写入的时间';
COMMENT ON COLUMN iot_access_runtime_status.deleted IS '逻辑删除标记，0 有效，1 删除';

ALTER TABLE iot_product
    ADD COLUMN IF NOT EXISTS dept_id bigint,
    ADD COLUMN IF NOT EXISTS access_gateway_id bigint,
    ADD COLUMN IF NOT EXISTS access_mapping text;
COMMENT ON COLUMN iot_product.dept_id IS '所属企业或部门编号，用于后台数据范围，历史未登记时为空';
COMMENT ON COLUMN iot_product.access_gateway_id IS '产品绑定的接入网关编号，未绑定时沿用原接入配置';
COMMENT ON COLUMN iot_product.access_mapping IS '发布时固化的寄存器到物模型属性的映射，空值使用协议驱动默认点位';

CREATE INDEX IF NOT EXISTS idx_iot_product_access_gateway
    ON iot_product (tenant_id, access_gateway_id) WHERE deleted = 0 AND access_gateway_id IS NOT NULL;

ALTER TABLE iot_device ADD COLUMN IF NOT EXISTS dept_id bigint;
COMMENT ON COLUMN iot_device.dept_id IS '所属企业或部门编号，用于后台数据范围，历史未登记时为空';

ALTER TABLE iot_device_modbus_config
    ADD COLUMN IF NOT EXISTS dept_id bigint,
    ADD COLUMN IF NOT EXISTS connection_key varchar(64),
    ADD COLUMN IF NOT EXISTS peer_host varchar(45),
    ADD COLUMN IF NOT EXISTS poll_interval_millis bigint CHECK (poll_interval_millis BETWEEN 1001 AND 86400000);
COMMENT ON COLUMN iot_device_modbus_config.dept_id IS '所属企业或部门编号，随所关联设备维护，历史未登记时为空';
COMMENT ON COLUMN iot_device_modbus_config.connection_key IS '设备登记的接入连接标识，原 Modbus 配置可以为空';
COMMENT ON COLUMN iot_device_modbus_config.peer_host IS 'TCP 链路登记的源 IPv4 地址，原 Modbus 配置可以为空';
COMMENT ON COLUMN iot_device_modbus_config.poll_interval_millis IS '设备数据轮询间隔，单位为毫秒，原 Modbus 配置可以为空';

-- 产品可覆盖网关默认制品。设备路由只在建立连接时匹配，旧配置默认按来源地址识别。
ALTER TABLE iot_product ADD COLUMN IF NOT EXISTS access_protocol_id bigint;
COMMENT ON COLUMN iot_product.access_protocol_id IS '产品指定协议版本编号，空值继承网关默认协议';
ALTER TABLE iot_device_modbus_config
    ADD COLUMN IF NOT EXISTS prefix_hex varchar(128),
    ADD COLUMN IF NOT EXISTS strip_prefix boolean NOT NULL DEFAULT false,
    ADD COLUMN IF NOT EXISTS push_mode boolean NOT NULL DEFAULT false;
COMMENT ON COLUMN iot_device_modbus_config.prefix_hex IS '首包匹配的十六进制字节序列，空值仅匹配源地址';
COMMENT ON COLUMN iot_device_modbus_config.strip_prefix IS '首包匹配后是否移除一次注册报文，报文头模式不移除';
COMMENT ON COLUMN iot_device_modbus_config.push_mode IS '主动上报链路不向设备发起轮询，旧配置默认轮询';
ALTER TABLE iot_access_runtime_status ADD COLUMN IF NOT EXISTS device_stats text;
COMMENT ON COLUMN iot_access_runtime_status.device_stats IS '当前运行版本最近一次设备采集统计快照，监听重建时重置';
ALTER TABLE iot_product
    ADD COLUMN IF NOT EXISTS read_function integer,
    ADD COLUMN IF NOT EXISTS read_start integer,
    ADD COLUMN IF NOT EXISTS read_count integer;
COMMENT ON COLUMN iot_product.read_function IS '接入驱动只读功能码，空值沿用驱动默认读取方式';
COMMENT ON COLUMN iot_product.read_start IS '从零开始的只读寄存器起始地址，空值使用驱动默认';
COMMENT ON COLUMN iot_product.read_count IS '只读寄存器数量，空值使用驱动默认';
COMMIT;

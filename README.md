# MLR 物联网支撑服务

本模块以从 MLR V3 拷入的 原 IoT 工程 为源码基线，该实现源自旧项目 `mlr-backend/mlr-module-iot-hub`。来源提交和字节摘要见 [迁移来源.json](迁移来源.json)，许可证见 [LICENSE](LICENSE)。

## 工程入口

| 子模块 | 用途 | 运行服务与产物 |
| --- | --- | --- |
| `mlr-module-iot-api` | 跨服务接口与数据结构 | 普通依赖包 |
| `mlr-module-iot-core` | 消息、协议公共结构、内部签名 | 普通依赖包 |
| `mlr-module-iot-server` | 产品、设备、规则、告警、OTA、视频 | `iot-server` / `mlr-module-iot-server.jar` |
| `mlr-module-iot-gateway` | TCP、UDP、MQTT、HTTP、CoAP、Modbus、WebSocket、W610、GB28181 等接入 | `iot-gateway` / `mlr-module-iot-gateway.jar` |

Maven groupId 为 `com.mlr`，Java 根包为 `com.mlr.module.iot`。管理接口使用 `/admin-api/iot`，内部接口使用 `/rpc-api/iot`，模块配置使用 `mlr.iot`。服务端与协议网关分别运行，字典、缓存和消息沿用拷入实现定义的名称。

## 构建

构建使用 JDK 25 和 Maven 3.9。服务端依赖 V3 构件 `cn.nqkj.mlr:mlr-runtime:0.1.0`，在构建机的 Maven 仓库准备该版本。源工程位于 V3 的 `platform/mlr-runtime`。

从本仓库的 `mlr-backend` 目录构建。

```powershell
mvn -B -pl 'mlr-module-iot/mlr-module-iot-server,mlr-module-iot/mlr-module-iot-gateway' -am clean package
```

命令构建所需的 MLR 模块与 IoT 测试，再为服务端与网关分别产出可执行 JAR。服务端入口为 `MlrIotServerApplication`，网关入口为 `MlrIotGatewayApplication`。

## 运行前配置

- SIP、ZLM 和视频行为按 WVP 的 `sip`、`media`、`user-settings` 三段维护在网关资源目录的 `application-sip.yaml`。从仓库根目录启动，业务服务和协议网关均读取该文件。文件包含实际口令，由 Git 忽略，也不打入 JAR。
- 两个模块各自的 `application.yaml` 提供业务 HTTP、数据库、Redis、设备协议等基础配置。部署环境的覆盖项可以与 SIP 和视频配置一起写入同名 `application-sip.yaml`。202 的两个容器只读挂载同一份运行文件，见 [202 部署说明](../deploy/202/README.md#iot-独立配置)。
- `sip.id` 和 `media.id` 分别启用国标监听和媒体节点。有公共 SIP 口令时允许通过摘要认证的未建档设备注册。服务端按 `media.id` 同步 ZLM 档案并保留已有节点编号。
- `media.api-ip:api-port` 用于内部调用 ZLM，`media.ip:http-port` 用于播放。`media.hook-ip` 应指向 ZLM 能访问的 IoT 主机，回调端口沿用服务端发布的 HTTP 端口。RTP 端口范围仍由 ZLM 分配。

国标设备报文没有 XML 编码声明和 Unicode 字节标记时，按该已认证设备登记的 `charset` 解析，兼容 GB2312 中文目录；显式声明和字节标记仍按 XML 原规则处理。该兼容不放开 DTD、外部实体或设备身份校验。

服务端默认使用 PostgreSQL。`sql/postgresql` 保留拷入项目的四份原始 SQL，涵盖业务表、Quartz、时序数据和录像任务。普通启动关闭 SQL 自动初始化。部署接入时需单独登记迁移入口，核对现有数据库的表结构、迁移记录和运行账号权限，并在专用开发库验证。旧 WVP 数据、设备、租户和授权的导入需逐项核对。

后台登录通过 System 令牌校验，截图上传等能力依赖 Infra 文件接口。联调时分别核对 System、Infra 的服务地址、请求契约和权限。协议网关默认为非 Web 进程。启用设备协议前先确认设备范围和监听端口。

200 开发视频使用独立 ZLM、API/回调密钥、RTP 端口池和录像卷，禁止登记 101 正式 WVP 使用的节点。两套控制器会竞争 ZLM 全局 Hook，且实时流名可能相同，不能直接共管同一实例；保留原生产隔离规则。SIP 平台编码与实际设备接入参数未确认时，保持 GB28181、自动注册、级联及录像计划关闭。

媒体节点只发布已配置且实际接通的客户端协议端口；未配置WebRTC端口时不使用HTTP/HTTPS端口代替，独立节点的媒体路径接通也不代表其WebRTC信令路径已接通。APP云台仍沿逐通道实际核验配置；目录类型为空或0时保留未知，已实测的控制能力不因缺少目录类型而丢失，明确固定类型继续拒绝。

已核验国标基本云台的`runtime/camera/state`不依赖厂商HTTP管理入口。`mobile-preset-verified-channels`另登记已实测国标常看位置保存、查询及删除的通道，默认空；其状态查询及维护复用国标，名称以设备返回为准，保存/删除须查询确认，SIP确认不代替结果。`maxPreset=255`为指令可传的编号范围，不是设备容量声明；未登记者常看位置能力为false。未接通厂商巡视接口时，`features.patrol/autoFocus/calibration/presetNaming`为false，对应限制为0仅表示此入口未提供，不声称硬件不支持。APP仅显示可用功能；未核验、跨租户写入继续拒绝。

国标预置位查询的SIP接收对象使用已注册父设备，XML的DeviceID仍为目标通道，沿原WVP请求方式保持兼容；不能把SIP 200通信确认当成预置位列表已返回。真实列表仍须按本次登记、对端和SN关联接收。

兼容TPSEE现场固件的特定空列表报文：完整`PresetQuery`响应且`SumNum=0`时，仅补回漏发的`PresetList`起标签，返回0条真实结果；其他缺损报文、非零列表、DTD和外部实体仍拒绝，不把解析失败一律当成空列表。

内部 RPC 默认强制 HMAC 验签。只有媒体回调接口组免集群签名，仍由接口核验回调凭据。共享密钥能证明集群成员持有密钥，服务名是审计声明；签名不覆盖请求体、查询串，也没有一次性防重放存储，不能当作独立服务身份或完整请求签名。内部接口不得开放公网，应使用独立网络边界与访问控制。

## 平台设备监管通知

升级存量库时，使用 IoT 迁移账号在业务 schema 内按顺序执行 `sql/postgresql/20261203_monitor_notice_config.sql` 和 `sql/postgresql/20261203_monitor_notice_events.sql`，再发布 System 和 IoT。两服务在环境中共用 `MLR_IOT_MONITOR_NOTICE_TOKEN`。企业 App 推送复用 System 的业务推送配置，短信需在 System 的短信模板中为 `iot_monitor_notice` 配置已审核的供应商模板及启用通道。管理入口与字段见 [监管通知契约](../../contracts/iot/monitor-notice.md)。

## 业务边界

本模块提供设备接入、原始观测和视频能力。有效计量、库存、门禁许可和证据归档仍由所属业务服务确认。仓储通过 `IotVideoDirectoryApi` 查询当前后台账号获准预览的通道。目录只返回已登记 System 部门的通道。

原有建表脚本执行完成后，再执行 `sql/postgresql/20261130_add_iot_department_ownership.sql`。新同步的国标通道继承设备部门，保存设备部门时补齐名下归属为空的通道。已有通道登记的部门保留。后台手工建档沿用登录账号所属部门。

升级存量库时在 IoT Schema 下执行 `sql/postgresql/20261203_backfill_video_channel_department.sql`。脚本只补齐同租户、设备已登记部门且通道归属为空的活动记录。设备尚无归属时，先由租户管理员在视频设备列表设置所属部门。

202 目前沿用已部署版本。接入本模块时需重新装配协议网关、国标 SIP 配置和数据库迁移，并核对设备上报、视频目录与媒体回调契约。

## 验证范围

模块保留了单元测试、协议回环测试和基础设施集成测试。需要 PostgreSQL、Redis 等实际服务的用例由各测试类声明的环境变量启用。数据库、System 菜单与授权、媒体节点和真实设备在独立环境中联调。

使用 Modbus 串口、Netty 原生传输或 TDengine 原生驱动时，在目标系统核对原生库和 CPU 架构。对应部署环境按需通过 `JAVA_OPTS` 添加 `--enable-native-access=ALL-UNNAMED`。

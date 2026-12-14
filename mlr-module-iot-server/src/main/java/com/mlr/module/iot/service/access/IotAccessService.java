package com.mlr.module.iot.service.access;

import com.mlr.module.iot.controller.admin.access.vo.IotAccessDeploymentRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessImpactRespVO;
import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessDecodeReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessDecodeRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessDeviceRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessDeviceSaveReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessGatewayRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessGatewaySaveReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessNetworkRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessNetworkSaveReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessPageReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessProductRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessProductSaveReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessMqttDecodeReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessMqttDecodeRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessProtocolRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessProtocolSaveReqVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessReleaseRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessRouteRespVO;
import com.mlr.module.iot.controller.admin.access.vo.IotAccessStatusRespVO;

import java.util.List;

/** 管理租户及企业范围内的设备接入配置、离线解析和发布流程。 */
public interface IotAccessService {

    /** 创建网络组件。 */
    Long createNetwork(IotAccessNetworkSaveReqVO req);

    /** 更新网络组件草稿。 */
    void updateNetwork(IotAccessNetworkSaveReqVO req);

    /** 删除未被引用的网络组件。 */
    void deleteNetwork(Long id);

    /** 查询网络组件详情。 */
    IotAccessNetworkRespVO getNetwork(Long id);

    /** 列出可见的网络组件。 */
    List<IotAccessNetworkRespVO> listNetwork();

    /** 分页查询网络组件。 */
    PageResult<IotAccessNetworkRespVO> pageNetwork(IotAccessPageReqVO req);

    /** 创建协议版本。 */
    Long createProtocol(IotAccessProtocolSaveReqVO req);

    /** 更新协议版本草稿。 */
    void updateProtocol(IotAccessProtocolSaveReqVO req);

    /** 删除未被引用的协议版本。 */
    void deleteProtocol(Long id);

    /** 查询协议版本详情。 */
    IotAccessProtocolRespVO getProtocol(Long id);

    /** 列出可见的协议版本。 */
    List<IotAccessProtocolRespVO> listProtocol();

    /** 分页查询协议版本。 */
    PageResult<IotAccessProtocolRespVO> pageProtocol(IotAccessPageReqVO req);

    /** 创建接入网关。 */
    Long createGateway(IotAccessGatewaySaveReqVO req);

    /** 更新接入网关草稿。 */
    void updateGateway(IotAccessGatewaySaveReqVO req);

    /** 删除未被引用的接入网关。 */
    void deleteGateway(Long id);

    /** 查询接入网关详情。 */
    IotAccessGatewayRespVO getGateway(Long id);

    /** 列出可见的接入网关。 */
    List<IotAccessGatewayRespVO> listGateway();

    /** 分页查询接入网关。 */
    PageResult<IotAccessGatewayRespVO> pageGateway(IotAccessPageReqVO req);

    /** 查询可见网关的历史发布。 */
    List<IotAccessReleaseRespVO> listReleases(Long id);

    /** 按需加载同一网关的单个完整发布快照。 */
    IotAccessReleaseRespVO getRelease(Long id, Long releaseId);

    /** 查询最新的网关运行状态。 */
    IotAccessStatusRespVO getStatus(Long id);

    /** 按草稿、实际运行版本或历史快照离线解码，不向设备发报。 */
    IotAccessDecodeRespVO decode(IotAccessDecodeReqVO req);

    /** 生成当前草稿的不可变发布版本。 */
    Long publish(Long id, Boolean expectedEnabled, String fingerprint);

    /** 预览发布前后受影响的设备，返回待确认的配置摘要。 */
    IotAccessImpactRespVO impact(Long id);

    /** 按租户和部门查看仍在共享部署文件中声明的设备。 */
    List<IotAccessDeploymentRespVO> deployments();

    /** 将指定历史快照作为新的发布目标。 */
    Long rollback(Long id, Long releaseId);

    /** 登记产品和未设置归属的存量设备，已登记部门不允许通过此操作变更。 */
    void registerDepartment(Long productId, Long deptId);

    /** 清除一台设备的 托管链路草稿绑定，已发布的版本继续运行至重新发布。 */
    void unbindDevice(Long id);

    /** 保存已有设备的 Modbus 接入信息。 */
    void saveDevice(IotAccessDeviceSaveReqVO req);

    /** 修改已有产品的接入网关关联。 */
    void saveProduct(IotAccessProductSaveReqVO req);

    /** 查询已有产品的接入关联。 */
    IotAccessProductRespVO getProduct(Long id);

    /** 查询已有设备的接入信息。 */
    IotAccessDeviceRespVO getDevice(Long id);

    /** 预览已保存草稿的设备路由和协议，不修改发布版本。 */
    List<IotAccessRouteRespVO> previewRoutes(Long id);

    /** 通过本部门已登记的 MQTT 协议包离线试解析，不触发设备消息。 */
    IotAccessMqttDecodeRespVO decodeMqtt(IotAccessMqttDecodeReqVO req);
}

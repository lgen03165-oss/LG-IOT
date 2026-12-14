package com.mlr.module.iot.dal.dataobject.product;

import com.mlr.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * IoT 产品 DO
 *
 * @author ahh
 */
@TableName("iot_product")
@KeySequence("iot_product_seq") // 用于 Oracle、PostgreSQL、Kingbase、DB2、H2 数据库的主键自增。如果是 MySQL 等数据库，可不写。
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IotProductDO extends TenantBaseDO {

    /**
     * 产品 ID
     */
    @TableId
    private Long id;
    /**
     * 产品名称
     */
    private String name;
    /**
     * 产品标识
     */
    private String productKey;
    /**
     * 产品密钥，用于一型一密动态注册
     */
    private String productSecret;
    /**
     * 是否开启动态注册
     */
    private Boolean registerEnabled;
    /**
     * 产品分类编号
     * <p>
     * 关联 {@link IotProductCategoryDO#getId()}
     */
    private Long categoryId;
    /**
     * 产品图标
     */
    private String icon;
    /**
     * 产品图片
     */
    private String picUrl;
    /**
     * 产品描述
     */
    private String description;

    /**
     * 产品状态
     * <p>
     * 枚举 {@link com.mlr.module.iot.enums.product.IotProductStatusEnum}
     */
    private Integer status;
    /**
     * 设备类型
     * <p>
     * 枚举 {@link com.mlr.module.iot.enums.product.IotProductDeviceTypeEnum}
     */
    private Integer deviceType;
    /**
     * 联网方式
     * <p>
     * 枚举 {@link com.mlr.module.iot.enums.product.IotNetTypeEnum}
     */
    private Integer netType;
    /**
     * 协议类型
     * <p>
     * 枚举 {@link com.mlr.module.iot.core.enums.IotProtocolTypeEnum}
     */
    private String protocolType;
    /**
     * 序列化类型
     * <p>
     * 枚举 {@link com.mlr.module.iot.core.enums.IotSerializeTypeEnum}
     */
    private String serializeType;

    /** 该产品使用的平台接入网关，空值沿用既有接入流程。 */
    private Long accessGatewayId;

    /** 设备接入使用的产品归属部门，历史共享产品可为空。 */
    private Long deptId;

    /** 产品级寄存器映射 JSON，空值沿用驱动默认物模型映射。 */
    private String accessMapping;

    /** 产品专用协议版本，未指定时继承网关默认协议。 */
    private Long accessProtocolId;

    /** 只读功能码，全部读取参数为空时沿用协议默认值。 */
    private Integer readFunction;
    /** 读取首地址，从零计数。 */
    private Integer readStart;
    /** 连续读取的寄存器个数。 */
    private Integer readCount;
}

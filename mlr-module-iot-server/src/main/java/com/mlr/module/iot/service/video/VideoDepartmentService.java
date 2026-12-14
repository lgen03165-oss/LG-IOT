package com.mlr.module.iot.service.video;

import com.mlr.framework.common.biz.system.permission.dto.DeptDataPermissionRespDTO;
import com.mlr.framework.common.enums.UserTypeEnum;
import com.mlr.framework.datapermission.core.rule.dept.DeptDataPermissionRule;
import com.mlr.framework.security.core.service.SecurityFrameworkService;
import com.mlr.framework.security.core.util.SecurityFrameworkUtils;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.iot.dal.mysql.video.channel.VideoChannelMapper;
import com.mlr.module.iot.dal.mysql.video.device.VideoDeviceMapper;
import com.mlr.module.system.api.dept.DeptApi;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

import static com.mlr.framework.common.exception.enums.GlobalErrorCodeConstants.FORBIDDEN;
import static com.mlr.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.CHANNEL_NOT_EXISTS;
import static com.mlr.module.iot.enums.video.VideoErrorCodeConstants.DEVICE_NOT_EXISTS;
import static com.mlr.module.system.enums.permission.RoleCodeEnum.SUPER_ADMIN;
import static com.mlr.module.system.enums.permission.RoleCodeEnum.TENANT_ADMIN;

/** 维护视频档案的企业和部门归属，供仓储目录校验。 */
@Service
public class VideoDepartmentService {

    @Resource
    private VideoDeviceMapper deviceMapper;
    @Resource
    private VideoChannelMapper channelMapper;
    @Resource
    private DeptDataPermissionRule departmentRule;
    @Resource
    private DeptApi deptApi;
    @Resource
    private SecurityFrameworkService security;
    @Resource
    private TransactionTemplate transactions;

    /** 设置设备归属并补齐其名下尚无归属的通道，已有通道归属按原登记保留。 */
    public void updateDeviceDepartment(Long id, Long deptId) {
        var scope = requireTarget(deptId);
        boolean canAssignUnowned = canAssignUnowned();
        transactions.executeWithoutResult(status -> {
            // 与国标目录同步锁同一设备行，归属提交后的新通道读取新部门。
            var device = deviceMapper.selectForUpdate(id);
            if (device == null) {
                throw exception(DEVICE_NOT_EXISTS);
            }
            validateCurrent(scope, device.getDeptId(), canAssignUnowned);
            if (!deptId.equals(device.getDeptId())) {
                deviceMapper.updateDepartment(id, deptId);
            }
            // 保存原部门时也补齐历史通道，设备归属和本次继承在同一事务提交。
            channelMapper.inheritUnassignedDeviceDepartment(id, deptId);
        });
    }

    /** 设置单路通道归属，保存后仓储按新归属校验。 */
    public void updateChannelDepartment(Long id, Long deptId) {
        var scope = requireTarget(deptId);
        boolean canAssignUnowned = canAssignUnowned();
        transactions.executeWithoutResult(status -> {
            // 在行锁下核对现有归属，避免并发变更后仍使用旧部门的权限。
            var channel = channelMapper.selectForUpdate(id);
            if (channel == null) {
                throw exception(CHANNEL_NOT_EXISTS);
            }
            validateCurrent(scope, channel.getDeptId(), canAssignUnowned);
            if (!deptId.equals(channel.getDeptId())) {
                channelMapper.updateDepartment(id, deptId);
            }
        });
    }

    private DeptDataPermissionRespDTO requireTarget(Long deptId) {
        var user = SecurityFrameworkUtils.getLoginUser();
        if (user == null || !UserTypeEnum.ADMIN.getValue().equals(user.getUserType())
                || SecurityFrameworkUtils.skipPermissionCheck()
                || !TenantContextHolder.getRequiredTenantId().equals(user.getTenantId())) {
            throw exception(FORBIDDEN);
        }
        var scope = departmentRule.getDeptDataPermission(user);
        if (scope.getEnterpriseId() == null || !inEnterprise(scope, deptId)
                || !departmentRule.hasDeptPermission(deptId)) {
            throw exception(FORBIDDEN);
        }
        // 远程核对部门存在且启用后再开始本地事务，避免持锁等待 System。
        deptApi.validateDeptList(List.of(deptId)).checkError();
        return scope;
    }

    private boolean canAssignUnowned() {
        return security.hasAnyRoles(SUPER_ADMIN.getCode(), TENANT_ADMIN.getCode());
    }

    private static void validateCurrent(DeptDataPermissionRespDTO scope, Long currentDeptId,
                                        boolean canAssignUnowned) {
        // 自动登记的旧档案没有企业线索，只有租户管理员能确定首次归属。
        if (currentDeptId == null ? !canAssignUnowned : !canManage(scope, currentDeptId)) {
            throw exception(FORBIDDEN);
        }
    }

    private static boolean canManage(DeptDataPermissionRespDTO scope, Long deptId) {
        // 岗位全量权限仍需落在当前企业组织树内。
        return inEnterprise(scope, deptId) && (Boolean.TRUE.equals(scope.getAll())
                || (scope.getDeptIds() != null && scope.getDeptIds().contains(deptId)));
    }

    private static boolean inEnterprise(DeptDataPermissionRespDTO scope, Long deptId) {
        return scope.getEnterpriseDeptIds() != null && scope.getEnterpriseDeptIds().contains(deptId);
    }
}

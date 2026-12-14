package com.mlr.module.iot.framework.tenant;

import com.mlr.framework.common.exception.ServiceException;
import com.mlr.framework.tenant.core.context.TenantContextHolder;

import java.util.Map;
import java.util.concurrent.Callable;

import static com.mlr.framework.web.core.util.WebFrameworkUtils.HEADER_TENANT_ID;

/**
 * 多租户 Util
 *
 * @author 煤链荣源码
 */
public class IotTenantUtils {

    /**
     * 使用指定租户，执行对应的逻辑
     *
     * 注意，如果当前是忽略租户的情况下，会被强制设置成不忽略租户
     * 当然，执行完成后，还是会恢复回去
     *
     * @param tenantId 租户编号
     * @param runnable 逻辑
     */
    public static void execute(Long tenantId, Runnable runnable) {
        Long oldTenantId = TenantContextHolder.getTenantId();
        Boolean oldIgnore = TenantContextHolder.isIgnore();
        try {
            TenantContextHolder.setTenantId(tenantId);
            TenantContextHolder.setIgnore(false);
            // 执行逻辑
            runnable.run();
        } finally {
            TenantContextHolder.setTenantId(oldTenantId);
            TenantContextHolder.setIgnore(oldIgnore);
        }
    }

    /**
     * 使用指定租户，执行对应的逻辑
     *
     * 注意，如果当前是忽略租户的情况下，会被强制设置成不忽略租户
     * 当然，执行完成后，还是会恢复回去
     *
     * <p><b>注意</b>：本方法会把 callable 抛出的一切异常（含 {@link ServiceException} 业务异常）
     * 统一包成 {@link RuntimeException}，业务错误码与提示语会丢失类型。
     * 若 callable 内部会抛业务异常、且该提示需要原样透出给调用方（页面提示、
     * 调用方按 {@code ServiceException} 分支处理等），请改用
     * {@link #executeAndUnwrap(Long, Callable)}。
     *
     * @param tenantId 租户编号
     * @param callable 逻辑
     * @return 结果
     */
    public static <V> V execute(Long tenantId, Callable<V> callable) {
        Long oldTenantId = TenantContextHolder.getTenantId();
        Boolean oldIgnore = TenantContextHolder.isIgnore();
        try {
            TenantContextHolder.setTenantId(tenantId);
            TenantContextHolder.setIgnore(false);
            // 执行逻辑
            return callable.call();
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            TenantContextHolder.setTenantId(oldTenantId);
            TenantContextHolder.setIgnore(oldIgnore);
        }
    }

    /**
     * 忽略租户，执行对应的逻辑
     *
     * @param runnable 逻辑
     */
    public static void executeIgnore(Runnable runnable) {
        Boolean oldIgnore = TenantContextHolder.isIgnore();
        try {
            TenantContextHolder.setIgnore(true);
            // 执行逻辑
            runnable.run();
        } finally {
            TenantContextHolder.setIgnore(oldIgnore);
        }
    }

    /**
     * 忽略租户，执行对应的逻辑
     *
     * <p><b>注意</b>：同 {@link #execute(Long, Callable)}，callable 抛出的业务异常会被包成
     * {@link RuntimeException}；需要原样透出业务提示时请改用 {@link #executeIgnoreAndUnwrap(Callable)}。
     *
     * @param callable 逻辑
     * @return 结果
     */
    public static <V> V executeIgnore(Callable<V> callable) {
        Boolean oldIgnore = TenantContextHolder.isIgnore();
        try {
            TenantContextHolder.setIgnore(true);
            // 执行逻辑
            return callable.call();
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            TenantContextHolder.setIgnore(oldIgnore);
        }
    }

    // ========== 业务异常透传版本（推荐业务代码使用） ==========

    /**
     * 使用指定租户执行对应的逻辑，并还原被包装的业务异常
     *
     * <p>语义与 {@link #execute(Long, Callable)} 完全一致，唯一差别是：callable 内抛出的
     * {@link ServiceException} 会被原样抛出，而不是被闷成 {@code RuntimeException}——
     * 业务错误码与用户提示语得以保留，页面能显示「请签署姓名」而不是「系统异常」。
     *
     * <p>适用于 callable 内部会做业务校验的场景，尤其是：
     * <ul>
     *     <li>免登录 / 跨租户对外接口（H5、小程序、扫码页），提示语直接呈现给终端用户；</li>
     *     <li>调用方按 {@code catch (ServiceException)} 分支处理（批量导入逐行收集失败原因、
     *         MQ 消费按错误码判定是否重试等），被包装后分支会静默失效；</li>
     *     <li>被其他 Service / Feign 实现直接调用，拿不到 Web 层全局异常处理的兜底。</li>
     * </ul>
     *
     * @param tenantId 租户编号
     * @param callable 逻辑
     * @return 结果
     */
    public static <V> V executeAndUnwrap(Long tenantId, Callable<V> callable) {
        try {
            return execute(tenantId, callable);
        } catch (RuntimeException e) {
            throw unwrapServiceException(e);
        }
    }

    /**
     * 忽略租户执行对应的逻辑，并还原被包装的业务异常
     *
     * @param callable 逻辑
     * @return 结果
     * @see #executeAndUnwrap(Long, Callable)
     */
    public static <V> V executeIgnoreAndUnwrap(Callable<V> callable) {
        try {
            return executeIgnore(callable);
        } catch (RuntimeException e) {
            throw unwrapServiceException(e);
        }
    }

    /**
     * 逐层剥离本工具类的 {@code RuntimeException} 包装，还原原始业务异常
     *
     * <p>只剥离类型<b>恰好</b>为 {@code RuntimeException} 且携带 cause 的包装层
     * （即 {@code new RuntimeException(e)} 的固定形态），业务自定义的 RuntimeException 子类
     * 不会被误剥；逐层剥到底仍不是 {@link ServiceException} 时原样返回入参，
     * 保持系统异常既有的告警与错误日志行为不变。
     *
     * <p>之所以要逐层剥：租户上下文可能嵌套切换（如 MQ 消费入口按消息头切一次、
     * 消费逻辑内部再按业务单据租户切一次），业务异常会被包上两层甚至更多，
     * 而 Web 层全局异常处理只兜底剥一层。
     *
     * @param e 捕获到的运行时异常
     * @return 还原后的业务异常，或原异常
     */
    public static RuntimeException unwrapServiceException(RuntimeException e) {
        Throwable current = e;
        while (current.getClass() == RuntimeException.class && current.getCause() != null) {
            current = current.getCause();
        }
        return current instanceof ServiceException serviceException ? serviceException : e;
    }

    /**
     * 将多租户编号，添加到 header 中
     *
     * @param headers HTTP 请求 headers
     * @param tenantId 租户编号
     */
    public static void addTenantHeader(Map<String, String> headers, Long tenantId) {
        if (tenantId != null) {
            headers.put(HEADER_TENANT_ID, tenantId.toString());
        }
    }

}

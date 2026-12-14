package com.mlr.module.iot;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import jakarta.annotation.security.PermitAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * iot 模块匿名可访问端点守护测试（通道 A：方法上的 {@code @PermitAll}）。
 *
 * <p><b>为何需要</b>：{@code @PermitAll} 被框架反射扫描后注入 Security 放行清单，
 * 绕过 {@code .anyRequest().authenticated()} 兜底，且架构规则把它当作「已声明权限」不报红。
 * 没有本测试时，谁往这里再加一个 {@code @PermitAll} 都不会有任何东西报红。
 *
 * <p><b>本模块暴露面</b>：网关只配了 {@code Path=/admin-api/iot/**}，下面白名单里的端点全部在
 * {@code /rpc-api/iot/**} 下，不在公网转发面内，调用方是本模块的设备网关与媒体节点（ZLMediaKit），
 * 均无平台登录态。
 *
 * <p>⚠️ 结构性盲区：只看注解，看不见 {@code SecurityConfiguration} 里 URL 层的
 * {@code requestMatchers(...).permitAll()}（通道 B），那条由
 * {@code mlr-backend/scripts/check-anonymous-endpoints.py} + 登记表守护。两道闸要一起看。
 */
public class AnonymousAccessGuardTest {

    /**
     * 允许匿名访问的端点白名单，格式 {@code 类简名#方法名}。
     *
     * <p>新增前先自问：①响应是否含他人隐私？②是否可写入或变更状态？③入参 id 是否自增可枚举？
     * 任一命中都应让调用方带凭据，而不是放开鉴权。
     */
    private static final Set<String> ALLOWED_ANONYMOUS = Set.of(
            // 围栏目录、参考帧及源登记核专用机器范围；持续视频另核签名来源和当前用户视频/配置权。
            // 全部位于网关不转发的内部路径，分析租约独立于APP观看。
            "FenceVideoController#cameras",
            "FenceVideoController#camera",
            "FenceVideoController#source",
            "FenceVideoController#snapshot",
            "FenceVideoController#stream",
            // 仓储分析进程无用户会话，内网取流用签名凭据核租户、部门、通道和画面版本。
            "FenceVideoStreamController#stream",
            // 独立内部路径仅接受workmanagement机器令牌及supervision-read角色；
            // 专用过滤器先验签，控制器再核可信InternalScope，未持机器身份一律拒绝。
            // 网关不转发/internal，按已核授权来源租户读取准确通道；不开放设备控制。
            "SupervisionVideoController#channel",
            "SupervisionVideoController#viewer",
            // ========== ① 设备接入 RPC（芋道上游，调用方为 iot 设备网关）==========
            // 网关无 /rpc-api/** predicate，只靠网络边界，无额外凭据 —— 与其他模块 /rpc-api 同口径的已知技术债。
            // authDevice 本身就是设备凭据校验；registerDevice 校验产品密钥签名（IotProductAuthUtils#verifySign）；
            // getDevice、getModbusDeviceConfigList 只读。服务端口被直连即可调用，部署时端口不得对外暴露。
            // 【真实敞口】registerSubDevices 无任何凭据：网关身份直接取自请求体的 productKey/deviceName，
            // 能直连服务端口即可冒充任意网关注册子设备（写操作）。芋道上游原设计，已单列待办收敛，不视作审计通过。
            "IoTDeviceApiImpl#authDevice",
            "IoTDeviceApiImpl#getDevice",
            "IoTDeviceApiImpl#getModbusDeviceConfigList",
            "IoTDeviceApiImpl#registerDevice",
            "IoTDeviceApiImpl#registerSubDevices",

            // 相机接入与发布运行配置回查没有平台用户登录态；内部签名必须已验证，并限定设备网关调用身份。
            // 三个入口均在进入设备查询、文件保存或配置读取之前检查验签属性和网关身份；
            // 即使全局 RPC 过滤器处于 LOG_ONLY，未验证请求也返回 401，非网关身份返回 403。
            // 替代凭据与真实过滤器链由 IotDeviceFreshQueryTest、VideoRuntimeConfigurationApiTest 覆盖。
            "IoTDeviceApiImpl#getCameraDevice",
            "IoTDeviceApiImpl#uploadCameraImages",
            "VideoRuntimeConfigurationApi#getConfiguration",

            // ========== ② 视频设备网关 RPC（调用方为 iot 国标 SIP 网关）==========
            // 替代凭据：Authorization: Bearer <网关签名令牌>，VideoGatewayRuntimeService#authorize 用
            // VideoGatewayTokenUtils 按网关编号校验签名与有效期；视频运行时开关与密钥（≥32 字节）未就绪时一律拒绝。
            "VideoGatewayApi#authenticate",
            "VideoGatewayApi#registrations",
            "VideoGatewayApi#platformDigest",
            "VideoGatewayApi#platformEvent",
            "VideoGatewayApi#event",

            // ========== ③ 媒体节点回调（调用方为 ZLMediaKit Web Hook）==========
            // 替代凭据：查询参数 hookKey 与配置密钥定长比较（verifyHookSecret / verifyHookNode），并核对节点编码
            // 与路径中的节点 id 一致；每个入口先过 enabled()，密钥不足 32 字节时视频运行时整体拒绝。
            // 播放、推流另校验会话令牌或推流签名；失败只返回固定的失败码，不回业务数据。
            "VideoMediaHookApi#stream",
            "VideoMediaHookApi#play",
            // 文件访问回调无平台登录态：先校验节点 hookKey/编码，再核验120秒文件凭据、
            // 当前租户记录与用户查询权限；目录和跨文件拒绝，second=0 禁止缓存授权。
            "VideoMediaHookApi#file",
            "VideoMediaHookApi#noneReader",
            "VideoMediaHookApi#sendRtpStopped",
            "VideoMediaHookApi#rtpTimeout",
            "VideoMediaHookApi#publish",
            "VideoMediaHookApi#notFound",
            "VideoMediaHookApi#recordMp4",
            "VideoMediaHookApi#keepalive",
            "VideoMediaHookApi#started",
            // 图片标签不带平台登录头；必须验证签名、用途、期限、原租户对象及原用户当前权限。
            // VideoSnapshotAccessTest覆盖伪造/到期/撤权/跨租户拒绝；裸文件ID不构成凭据。
            "VideoSnapshotController#image");

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(new ImportOption.DoNotIncludeTests())
            .importPackages("com.mlr.module.iot");

    @Test
    @DisplayName("匿名端点必须在白名单内登记")
    public void permitAllEndpointsMustBeWhitelisted() {
        Set<String> unexpected = new TreeSet<>();
        for (JavaClass clazz : CLASSES) {
            for (JavaMethod method : clazz.getMethods()) {
                if (method.isAnnotatedWith(PermitAll.class)) {
                    String key = clazz.getSimpleName() + "#" + method.getName();
                    if (!ALLOWED_ANONYMOUS.contains(key)) {
                        unexpected.add(key);
                    }
                }
            }
        }
        assertTrue(unexpected.isEmpty(),
                () -> "以下端点标了 @PermitAll 但未在 ALLOWED_ANONYMOUS 白名单登记：" + unexpected
                        + "\n\n@PermitAll 的语义是【完全免登录】，会绕过 .anyRequest().authenticated() 兜底。"
                        + "\n只想表达「登录即可访问」请用 @PreAuthorize(\"isAuthenticated()\")。"
                        + "\n确有匿名必要时，在 ALLOWED_ANONYMOUS 中登记并写明业务理由与替代凭据。");
    }

    @Test
    @DisplayName("禁止在类级别标 @PermitAll")
    public void controllersMustNotBeClassLevelPermitAll() {
        // 类级注解等于整类端点免登录，且新增方法自动继承放行，方法级白名单无法体现。
        List<String> violations = CLASSES.stream()
                .filter(clazz -> clazz.isAnnotatedWith(PermitAll.class))
                .map(JavaClass::getSimpleName)
                .sorted()
                .toList();
        assertTrue(violations.isEmpty(),
                () -> "以下类在类级别标了 @PermitAll，将使其全部端点免登录：" + violations);
    }

    @Test
    @DisplayName("白名单条目必须对应真实存在的方法")
    public void whitelistEntriesMustMatchExistingMethods() {
        // 防白名单腐烂：失效条目不会报错，却会在日后出现同名方法时无声放行。
        Set<String> actual = new TreeSet<>();
        for (JavaClass clazz : CLASSES) {
            for (JavaMethod method : clazz.getMethods()) {
                actual.add(clazz.getSimpleName() + "#" + method.getName());
            }
        }
        Set<String> stale = new TreeSet<>(ALLOWED_ANONYMOUS);
        stale.removeAll(actual);
        assertTrue(stale.isEmpty(),
                () -> "ALLOWED_ANONYMOUS 中的条目已不存在于代码中，请删除或更正：" + stale);
    }

}

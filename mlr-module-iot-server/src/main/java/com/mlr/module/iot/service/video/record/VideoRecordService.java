package com.mlr.module.iot.service.video.record;

import com.mlr.framework.common.pojo.PageResult;
import com.mlr.module.iot.controller.admin.video.record.vo.VideoRecordPageReqVO;
import com.mlr.module.iot.dal.dataobject.video.record.VideoRecordDO;

import java.util.Map;

/**
 * 云录像：索引由媒体节点的录像完成回调写入，页面负责查询、播放、收藏与删除。
 *
 * <p>索引的租户来自流所属通道，不从回调参数读取；删除先删文件再删索引，文件删不掉就保留索引，
 * 避免出现“库里没有、盘上还在”的无主文件。
 */
public interface VideoRecordService {

    /** 查看录像索引。 */
    VideoRecordDO get(Long id);

    /** 返回指定通道在查询日内有时间重叠的录像索引。 */
    java.util.List<VideoRecordDO> dayTimeline(Long channelId, java.time.LocalDate date);

    /** 分页查询录像索引。 */
    PageResult<VideoRecordDO> page(VideoRecordPageReqVO req);

    /**
     * 录像完成回调入库。
     *
     * @param nodeCode 媒体节点编码，来自回调
     * @param payload 回调原始字段
     * @return 新增索引主键；无法定位通道时返回空并保留原始字段待人工处理
     */
    Long recordFromHook(String nodeCode, Map<String, Object> payload);

    /** 收藏或取消收藏；收藏的录像不参与保留期清理。 */
    void collect(Long id, boolean collected);

    /** 删除录像：先删媒体节点上的文件，成功后再删索引。 */
    void delete(Long id);

    /** 生成录像文件的播放地址，带有效期凭据。 */
    String playUrl(Long id);

    /** 支持登录网关的客户端可显式选择受控代理，优先使用已验收的 HTTPS 入口。 */
    String playUrl(Long id, boolean allowGateway);

    /** 按媒体节点的保留天数清理过期录像，返回删除条数。 */
    int cleanupExpired(int limitPerNode);

    /** 对在播的通道开始云端录像；已在录制则原样返回。 */
    void startManualRecord(Long channelId);
    boolean manualRecordingStatus(Long channelId);

    /** 停止云端录像；文件在录像完成回调里入索引。 */
    void stopManualRecord(Long channelId);

    /** 某月有录像的日期，用于日历打点。 */
    java.util.List<String> recordDates(Long channelId, int year, int month);

    /** 兼容云录像地址接口，返回逐请求授权的 HTTPS 单文件地址。 */
    java.util.Map<String, String> loadRecord(Long id);

    /** 旧云文件拖动接口仅返回升级提示，新版使用浏览器本地控制。 */
    void seekRecord(Long id, long stamp);

    /** 旧云文件倍速接口仅返回升级提示。 */
    void speedRecord(Long id, double speed);

    /**
     * 云打包任务归属及最终文件授权完成前暂不可用。
     *
     * <p>助手是异步做的，这里只拿得到任务号；下载地址要等任务结束后从任务列表里取。
     *
     * @return 助手给出的任务号
     */
    String createDownloadTask(Long channelId, java.time.LocalDateTime from, java.time.LocalDateTime to);

    /** 云打包任务归属验证完成前暂不可用，不能透传助手全域列表。 */
    java.util.List<java.util.Map<String, Object>> downloadTasks(
            Long mediaServerId, String taskId, Boolean ended);

    /** 按时间段合并成一个文件，返回录像助手给出的下载地址。 */

    /** 按节点磁盘水位淘汰最旧的未收藏录像，返回删除条数。 */
    /**
     * 按容量预算淘汰最旧的未收藏录像。
     *
     * @return 实际删除的条数
     */
    int cleanupByBudget();

    /**
     * 索引与磁盘对账。
     *
     * <p>两个方向都查：索引里有、磁盘上没有的（文件被手工删了），磁盘上有、索引里没有的（回调丢了）。
     * 只报不删——两种情况都可能是正常运维动作，自动删掉反而可能删错。
     *
     * @return 对账结果，含两类差异的条目
     */
    /**
     * 录像索引自查。
     *
     * <p>只查索引这一侧能查出来的问题：文件路径为空、指向的节点已经没了、同一个文件被登记了多次。
     * **查不到"磁盘上有、索引里没有"**——录像助手不提供文件清单接口，平台读不到节点磁盘。
     */
    java.util.Map<String, java.util.List<String>> reconcileFiles(Long mediaServerId);
}

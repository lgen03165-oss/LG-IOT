package com.mlr.module.iot.controller.admin.video.recordplan.vo;

import lombok.Data;

import java.util.List;

/**
 * 通道关联录像计划。
 *
 * <p>三种用法，按优先级：
 *
 * <ul>
 *   <li>{@code allLink=true}：当前租户全部通道都按这个计划录，整场统一时段时用
 *   <li>{@code allLink=false}：解除这个计划下全部通道的关联
 *   <li>不传 {@code allLink}：按 {@code channelIds} 或 {@code deviceIds} 批量关联；
 *       {@code planId} 留空表示解除这批通道的关联
 * </ul>
 */
@Data
public class VideoRecordPlanLinkReqVO {

    /** 录像计划编号；解除关联时留空。 */
    private Long planId;

    /** 要关联的通道编号。 */
    private List<Long> channelIds;

    /** 要关联的设备编号，按设备关联未分配计划的视频通道；与 channelIds 二选一。 */
    private List<Long> deviceIds;

    /** 整体操作：true 全部关联，false 全部解除；传了这个就不看通道与设备编号。 */
    private Boolean allLink;
}

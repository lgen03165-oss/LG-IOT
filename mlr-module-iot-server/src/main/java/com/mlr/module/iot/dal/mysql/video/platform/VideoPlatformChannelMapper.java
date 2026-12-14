package com.mlr.module.iot.dal.mysql.video.platform;

import com.mlr.framework.mybatis.core.mapper.BaseMapperX;
import com.mlr.framework.mybatis.core.query.LambdaQueryWrapperX;
import com.mlr.module.iot.dal.dataobject.video.platform.VideoPlatformChannelDO;

import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/** 共享通道关系访问。 */
@Mapper
public interface VideoPlatformChannelMapper extends BaseMapperX<VideoPlatformChannelDO> {

    default List<VideoPlatformChannelDO> selectByPlatformId(Long platformId) {
        return selectList(
                new LambdaQueryWrapperX<VideoPlatformChannelDO>()
                        .eq(VideoPlatformChannelDO::getPlatformId, platformId)
                        .orderByAsc(VideoPlatformChannelDO::getId));
    }

    default VideoPlatformChannelDO selectOneByPlatformAndChannel(Long platformId, Long channelId) {
        return selectOne(
                new LambdaQueryWrapperX<VideoPlatformChannelDO>()
                        .eq(VideoPlatformChannelDO::getPlatformId, platformId)
                        .eq(VideoPlatformChannelDO::getChannelId, channelId));
    }

    default Long countByPlatformId(Long platformId) {
        return selectCount(
                new LambdaQueryWrapperX<VideoPlatformChannelDO>()
                        .eq(VideoPlatformChannelDO::getPlatformId, platformId));
    }

    default Long countByChannelId(Long channelId) {
        return selectCount(
                new LambdaQueryWrapperX<VideoPlatformChannelDO>()
                        .eq(VideoPlatformChannelDO::getChannelId, channelId));
    }
}

package com.mlr.module.iot.service.video.mediaserver;

import com.mlr.framework.common.util.object.BeanUtils;
import com.mlr.module.iot.controller.admin.video.mediaserver.vo.VideoMediaServerSaveReqVO;
import com.mlr.module.iot.service.video.runtime.VideoRuntimeProperties;
import jakarta.annotation.Resource;
import jakarta.validation.Validator;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;

/** 视频启用后将 YAML 显式声明的节点写入共享媒体目录，供现有运行服务按节点编号引用。 */
@Component
@ConditionalOnProperty(prefix = "mlr.iot.video", name = "enabled", havingValue = "true")
public class ConfiguredVideoMediaNodes implements ApplicationRunner {

    @Resource
    private VideoRuntimeProperties properties;
    @Resource
    private VideoMediaServerService mediaServers;
    @Resource
    private Validator validator;

    /** 保留既有节点主键和录像引用，在同一事务内应用本次部署中的配置变更。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void run(ApplicationArguments args) {
        var codes = new HashSet<String>();
        for (VideoMediaServerSaveReqVO configured : properties.getMediaNodes()) {
            if (!validator.validate(configured).isEmpty() || !codes.add(configured.getNodeCode())
                    || configured.getId() != null) {
                throw new IllegalArgumentException("请检查 mlr.iot.video.media-nodes 的节点编码和必填项");
            }
        }
        for (VideoMediaServerSaveReqVO configured : properties.getMediaNodes()) {
            var current = mediaServers.getMediaServerByNodeCode(configured.getNodeCode());
            if (current == null && !Boolean.TRUE.equals(configured.getEnabled())) {
                continue;
            }
            var request = BeanUtils.toBean(configured, VideoMediaServerSaveReqVO.class);
            if (current == null) {
                mediaServers.createMediaServer(request);
            } else {
                request.setId(current.getId());
                var persisted = BeanUtils.toBean(current, VideoMediaServerSaveReqVO.class);
                if (request.getSecret() == null || request.getSecret().isBlank()) {
                    // 与更新接口的留空语义一致，已有密钥不参与此时的差异比较。
                    persisted.setSecret(request.getSecret());
                }
                // 在播会话会锁定媒体节点，重启时相同配置无需触发写入保护。
                if (!request.equals(persisted)) {
                    mediaServers.updateMediaServer(request);
                }
            }
        }
    }
}

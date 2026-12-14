package com.mlr.module.iot.service.device;

import com.mlr.module.iot.constants.ErrorCodeConstants;

import com.mlr.module.iot.framework.tenant.IotTenantUtils;
import com.mlr.module.infra.api.file.FileApi;
import com.mlr.module.iot.core.biz.dto.*;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceDO;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import cn.hutool.json.JSONObject;
import java.io.ByteArrayInputStream;
import java.util.Iterator;
import java.util.UUID;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/** 将通过权威设备校验的识别图片交给平台文件服务。 */
@Service
public class IotCameraImageService {
    public static final int MAX_IMAGE_BYTES = 5 * 1024 * 1024;
    @Resource private IotDeviceService deviceService;
    @Resource private FileApi fileApi;
    @Resource private com.mlr.module.iot.service.product.IotProductService productService;

    public IotCameraImageUploadRespDTO upload(IotCameraImageUploadReqDTO req) {
        if (req.getTenantId() == null || req.getTenantId() <= 0 || req.getDeviceId() == null || req.getExternalId() == null) throw new IllegalArgumentException(ErrorCodeConstants.IOT_CAMERA_IMAGE_SERVICE_UPLOAD_MESSAGE);
        try {
        return IotTenantUtils.executeAndUnwrap(req.getTenantId(), () -> {
            IotDeviceDO device = deviceService.getDevice(req.getDeviceId());
            if (device == null || !req.getTenantId().equals(device.getTenantId())) throw new IllegalArgumentException(ErrorCodeConstants.IOT_CAMERA_IMAGE_SERVICE_UPLOAD_MESSAGE_2);
            com.mlr.module.iot.dal.dataobject.product.IotProductDO product = productService.getProduct(device.getProductId());
            if (product == null || !req.getTenantId().equals(product.getTenantId()) || !"http".equalsIgnoreCase(product.getProtocolType())) throw new IllegalArgumentException(ErrorCodeConstants.IOT_CAMERA_IMAGE_SERVICE_UPLOAD_MESSAGE_3);
            JSONObject camera = IotHttpCameraConfig.camera(device.getConfig());
            if (camera == null || !Boolean.TRUE.equals(camera.getBool("enabled")) || !"ipnc-v1".equals(camera.getStr("adapter")) || !req.getExternalId().equals(camera.getStr("externalId"))) throw new IllegalArgumentException(ErrorCodeConstants.IOT_CAMERA_IMAGE_SERVICE_UPLOAD_MESSAGE_4);
            String fullType = validate(req.getFullImage()), plateType = validate(req.getPlateImage());
            IotCameraImageUploadRespDTO result = new IotCameraImageUploadRespDTO();
            if (fullType != null) result.setFullImageUrl(save(req, req.getFullImage(), fullType, "full"));
            if (plateType != null) result.setPlateImageUrl(save(req, req.getPlateImage(), plateType, "plate"));
            return result;
        });
        } catch (RuntimeException e) {
            if (e.getClass() == RuntimeException.class && e.getCause() instanceof IllegalArgumentException invalid) throw invalid;
            throw e;
        }
    }
    private String save(IotCameraImageUploadReqDTO req, byte[] bytes, String type, String kind) {
        return fileApi.createFile(bytes, UUID.randomUUID() + "-" + kind + ("image/png".equals(type) ? ".png" : ".jpg"), "iot-camera/" + req.getTenantId() + "/" + req.getDeviceId(), type);
    }
    static String validate(byte[] bytes) {
        if (bytes == null) return null;
        if (bytes.length == 0 || bytes.length > MAX_IMAGE_BYTES) throw new IllegalArgumentException(ErrorCodeConstants.IOT_CAMERA_IMAGE_SERVICE_VALIDATE_MESSAGE);
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) throw new IllegalArgumentException(ErrorCodeConstants.IOT_CAMERA_IMAGE_SERVICE_VALIDATE_MESSAGE_2);
            ImageReader reader = readers.next();
            try {
                String format = reader.getFormatName();
                if (!"JPEG".equalsIgnoreCase(format) && !"PNG".equalsIgnoreCase(format)) throw new IllegalArgumentException(ErrorCodeConstants.IOT_CAMERA_IMAGE_SERVICE_VALIDATE_MESSAGE_3);
                reader.setInput(in);
                long pixels = (long) reader.getWidth(0) * reader.getHeight(0);
                if (pixels <= 0 || pixels > 40_000_000L || reader.read(0) == null) throw new IllegalArgumentException(ErrorCodeConstants.IOT_CAMERA_IMAGE_SERVICE_VALIDATE_MESSAGE_4);
                return "PNG".equalsIgnoreCase(format) ? "image/png" : "image/jpeg";
            } finally { reader.dispose(); }
        } catch (java.io.IOException | RuntimeException e) { throw new IllegalArgumentException(ErrorCodeConstants.IOT_CAMERA_IMAGE_SERVICE_VALIDATE_MESSAGE_5); }
    }
}

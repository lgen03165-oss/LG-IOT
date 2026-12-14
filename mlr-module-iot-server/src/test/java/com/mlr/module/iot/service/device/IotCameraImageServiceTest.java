package com.mlr.module.iot.service.device;
import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.infra.api.file.FileApi;
import com.mlr.module.iot.core.biz.dto.IotCameraImageUploadReqDTO;
import com.mlr.module.iot.dal.dataobject.device.IotDeviceDO;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
/** 图片权限、解码及平台文件写入边界回归。 */
@ExtendWith(MockitoExtension.class)
class IotCameraImageServiceTest {
    @Mock IotDeviceService deviceService;
    @Mock FileApi fileApi;
    @Mock com.mlr.module.iot.service.product.IotProductService productService;
    void httpProduct() {
        var product = new com.mlr.module.iot.dal.dataobject.product.IotProductDO().setId(9L).setProtocolType("http"); product.setTenantId(1L);
        when(productService.getProduct(9L)).thenReturn(product);
    }
    @InjectMocks IotCameraImageService service;
    @AfterEach void clear() { TenantContextHolder.clear(); }
    IotCameraImageUploadReqDTO request() { return new IotCameraImageUploadReqDTO().setDeviceId(7L).setTenantId(1L).setExternalId("camera-1"); }
    IotDeviceDO device(Long tenant) { IotDeviceDO result = new IotDeviceDO().setId(7L).setProductId(9L).setConfig(IotHttpCameraConfigTest.config("source_ip", "")); result.setTenantId(tenant); return result; }
    byte[] png() throws Exception { ByteArrayOutputStream out = new ByteArrayOutputStream(); ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", out); return out.toByteArray(); }
    @Test void rejectsCrossTenantBeforeFileWrite() {
        when(deviceService.getDevice(7L)).thenReturn(device(2L));
        assertThrows(IllegalArgumentException.class, () -> service.upload(request()));
        verifyNoInteractions(fileApi);
    }
    @Test void rejectsDisabledOrWrongExternalId() {
        httpProduct();
        when(deviceService.getDevice(7L)).thenReturn(device(1L));
        assertThrows(IllegalArgumentException.class, () -> service.upload(request().setExternalId("other")));
        verifyNoInteractions(fileApi);
    }
    @Test void validatesBothImagesBeforeAnyFileWrite() throws Exception {
        httpProduct();
        when(deviceService.getDevice(7L)).thenReturn(device(1L));
        assertThrows(IllegalArgumentException.class, () -> service.upload(request().setFullImage(png()).setPlateImage(new byte[] {1,2,3})));
        verifyNoInteractions(fileApi);
    }
    @Test void rejectsWithdrawnHttpProductBeforeFileWrite() {
        when(deviceService.getDevice(7L)).thenReturn(device(1L));
        assertThrows(IllegalArgumentException.class, () -> service.upload(request()));
        verifyNoInteractions(fileApi);
    }
    @Test void rejectsOversizeAndFakeImage() {
        assertThrows(IllegalArgumentException.class, () -> IotCameraImageService.validate(new byte[IotCameraImageService.MAX_IMAGE_BYTES + 1]));
        assertThrows(IllegalArgumentException.class, () -> IotCameraImageService.validate(new byte[] {(byte)137,80,78,71}));
    }
    @Test void savesValidImageInTargetTenantAndRestoresContext() throws Exception {
        httpProduct();
        TenantContextHolder.setTenantId(99L);
        when(deviceService.getDevice(7L)).thenAnswer(invocation -> { assertEquals(1L, TenantContextHolder.getTenantId()); return device(1L); });
        when(fileApi.createFile(any(byte[].class), anyString(), eq("iot-camera/1/7"), eq("image/png"))).thenAnswer(invocation -> { assertEquals(1L, TenantContextHolder.getTenantId()); return "https://files/image.png"; });
        assertEquals("https://files/image.png", service.upload(request().setFullImage(png())).getFullImageUrl());
        assertEquals(99L, TenantContextHolder.getTenantId());
    }
}

package com.mlr.module.iot.gateway.protocol.http;

import com.mlr.module.iot.gateway.constants.ErrorCodeConstants;
import com.mlr.module.iot.core.biz.IotDeviceCommonApi;
import com.mlr.module.iot.core.biz.dto.*;
import com.mlr.module.iot.core.enums.IotDeviceMessageMethodEnum;
import com.mlr.module.iot.core.mq.message.IotDeviceMessage;
import com.mlr.module.iot.core.mq.producer.IotDeviceMessageProducer;
import com.mlr.module.iot.core.topic.event.IotDeviceEventPostReqDTO;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.handler.BodyHandler;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.security.MessageDigest;
import java.util.*;
/** 仅接受权威配置中启用的车牌相机，不支持设备动态注册。 */
public final class IotCameraHttpHandler {
    private static final int MAX_IMAGE_BYTES = 5 * 1024 * 1024;
    private final IotHttpConfig.CameraHttpConfig config;
    private final IotDeviceCommonApi devices;
    private final IotDeviceMessageProducer producer;
    private final String serverId;
    public IotCameraHttpHandler(IotHttpConfig.CameraHttpConfig config, IotDeviceCommonApi devices,
                                IotDeviceMessageProducer producer, String serverId) {
        this.config=config;this.devices=devices;this.producer=producer;this.serverId=serverId;
    }
    public void register(Router router) {
        if(!config.isEnabled()) return;
        if(config.getTenantId()==null || config.getTenantId()<=0) throw new IllegalArgumentException(ErrorCodeConstants.IOT_CAMERA_HTTP_HANDLER_REGISTER_MESSAGE);
        for(String event:List.of("keep_alive","ivs_result","httpresult")) {
            router.post("/device/:cameraExternalId/message/up/"+event)
                    .handler(BodyHandler.create().setHandleFileUploads(false).setBodyLimit(16L*1024*1024))
                    .blockingHandler(context -> handle(context,event));
        }
        for(String suffix:List.of("online","offline","event/keep_alive","event/ivs_result","event/httpresult")) {
            String event=suffix.startsWith("event/") ? suffix.substring(6) : suffix;
            router.post("/:cameraProductKey/:cameraExternalId/"+suffix)
                    .handler(BodyHandler.create().setHandleFileUploads(false).setBodyLimit(16L*1024*1024))
                    .blockingHandler(context -> handle(context,event));
        }
    }
    private void handle(RoutingContext context,String event) {
        String externalId=context.pathParam("cameraExternalId");
        if(externalId==null || !externalId.matches("[A-Za-z0-9_-]{1,128}")){reply(context,404,com.mlr.module.iot.gateway.constants.ErrorCodeConstants.IOT_CAMERA_HTTP_HANDLER_HANDLE_MESSAGE);return;}
        IotDeviceRespDTO device;JsonObject camera;
        try {
            device=devices.getCameraDevice(new IotCameraDeviceGetReqDTO().setTenantId(config.getTenantId()).setExternalId(externalId)).getCheckedData();
            if(device==null){
                if(context.pathParam("cameraProductKey")!=null) context.next();
                else reply(context,404,com.mlr.module.iot.gateway.constants.ErrorCodeConstants.IOT_CAMERA_HTTP_HANDLER_HANDLE_MESSAGE);
                return;
            }
            camera=new JsonObject(device.getConfig()).getJsonObject("httpCamera");
            if(!Boolean.TRUE.equals(device.getAuthoritative()) || device.getId()==null || !Objects.equals(config.getTenantId(),device.getTenantId())
                    || !"http".equals(device.getProtocolType()) || camera==null || !Boolean.TRUE.equals(camera.getBoolean("enabled"))
                    || !externalId.equals(camera.getString("externalId")) || !"ipnc-v1".equals(camera.getString("adapter"))
                    || !context.request().remoteAddress().host().equals(camera.getString("peerHost"))) {
                reply(context,401,com.mlr.module.iot.gateway.constants.ErrorCodeConstants.IOT_CAMERA_HTTP_HANDLER_HANDLE_MESSAGE_2);return;
            }
            String productKey=context.pathParam("cameraProductKey");
            if(productKey!=null && (!productKey.equals(device.getProductKey()) || !externalId.equals(device.getDeviceName()))) {
                reply(context,401,com.mlr.module.iot.gateway.constants.ErrorCodeConstants.IOT_CAMERA_HTTP_HANDLER_HANDLE_MESSAGE_3);return;
            }
            String mode=camera.getString("authMode");
            if(!"source_ip".equals(mode) && !("query_token".equals(mode) && tokenMatches(camera.getString("token"),context.request().getParam("token")))) {
                reply(context,401,com.mlr.module.iot.gateway.constants.ErrorCodeConstants.IOT_CAMERA_HTTP_HANDLER_HANDLE_MESSAGE_2);return;
            }
        } catch(RuntimeException failure){reply(context,401,com.mlr.module.iot.gateway.constants.ErrorCodeConstants.IOT_CAMERA_HTTP_HANDLER_HANDLE_MESSAGE_4);return;}
        IotDeviceMessage message;
        try {
            String type=context.request().getHeader("Content-Type");
            boolean state="online".equals(event) || "offline".equals(event);
            String mediaType=type==null ? "" : type.split(";",2)[0].trim();
            boolean json="application/json".equalsIgnoreCase(mediaType);
            if(!json && !(state && "multipart/form-data".equalsIgnoreCase(mediaType)))throw new IllegalArgumentException();
            JsonObject body=json ? context.body().asJsonObject() : null;
            if(json && body==null)throw new IllegalArgumentException();
            if(state) {
                message="online".equals(event) ? IotDeviceMessage.buildStateUpdateOnline() : IotDeviceMessage.buildStateOffline();
            } else if("keep_alive".equals(event)) {
                JsonObject inner=body.getJsonObject("payload").getJsonObject("body");
                if(inner==null || !(inner.getValue("timestamp") instanceof Number)) throw new IllegalArgumentException();
                message=IotDeviceMessage.buildStateUpdateOnline();
            } else {
                JsonObject alarm="httpresult".equals(event) && body.containsKey("AlarmInfoPlate") ? body.getJsonObject("AlarmInfoPlate")
                        :body.getJsonObject("payload").getJsonObject("AlarmInfoPlate");
                JsonObject plate=alarm.getJsonObject("result").getJsonObject("PlateResult");
                String license;
                if ("httpresult".equals(event) && plate.containsKey("plates")) {
                    license=plate.getJsonArray("plates").getJsonObject(0).getString("license");
                } else { license=decodeText(plate.getString("license")); }
                if(license.isBlank() || license.length()>32) throw new IllegalArgumentException();
                byte[] full=decodeImage(plate.getString("full_image_content"));
                byte[] small=decodeImage(plate.getString("small_image_content"));
                Map<String,Object> values=new LinkedHashMap<>();values.put("licensePlate",license);
                values.put("externalId",externalId);
                Object messageId=body.getValue("messageId",body.getValue("id"));
                if(messageId instanceof String && ((String)messageId).length()<=128)values.put("messageId",messageId);
                if(body.getValue("timestamp") instanceof Number)values.put("timestamp",body.getValue("timestamp"));
                if(full!=null || small!=null) {
                    IotCameraImageUploadRespDTO images;
                    try {images=devices.uploadCameraImages(new IotCameraImageUploadReqDTO().setDeviceId(device.getId()).setTenantId(device.getTenantId())
                            .setExternalId(externalId).setFullImage(full).setPlateImage(small)).getCheckedData();}
                    catch(RuntimeException failure){reply(context,503,com.mlr.module.iot.gateway.constants.ErrorCodeConstants.IOT_CAMERA_HTTP_HANDLER_HANDLE_MESSAGE_5);return;}
                    if(images==null || (full!=null && blank(images.getFullImageUrl())) || (small!=null && blank(images.getPlateImageUrl()))) {
                        reply(context,503,com.mlr.module.iot.gateway.constants.ErrorCodeConstants.IOT_CAMERA_HTTP_HANDLER_HANDLE_MESSAGE_5);return;
                    }
                    if(full!=null)values.put("fullImageUrl",images.getFullImageUrl());
                    if(small!=null)values.put("plateImageUrl",images.getPlateImageUrl());
                }
                message=IotDeviceMessage.requestOf(null,IotDeviceMessageMethodEnum.EVENT_POST.getMethod(),IotDeviceEventPostReqDTO.of(event,values));
            }
        }catch(RuntimeException failure){reply(context,400,com.mlr.module.iot.gateway.constants.ErrorCodeConstants.IOT_CAMERA_HTTP_HANDLER_HANDLE_MESSAGE_6);return;}
        try {
            producer.sendDeviceMessage(message.setDeviceId(device.getId()).setTenantId(device.getTenantId()).setServerId(serverId));
            context.response().putHeader("Content-Type","application/json").end("{\"success\":true,\"code\":0}");
        }catch(RuntimeException failure){reply(context,503,com.mlr.module.iot.gateway.constants.ErrorCodeConstants.IOT_CAMERA_HTTP_HANDLER_HANDLE_MESSAGE_7);}
    }
    private static boolean tokenMatches(String expected,String actual) {
        return !blank(expected) && !blank(actual) && MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),actual.getBytes(StandardCharsets.UTF_8));
    }
    private static String decodeText(String value) {
        try {return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(Base64.getDecoder().decode(value))).toString();}
        catch(CharacterCodingException failure){throw new IllegalArgumentException(ErrorCodeConstants.IOT_CAMERA_HTTP_HANDLER_DECODE_TEXT_MESSAGE);}
    }
    private static byte[] decodeImage(String value) {
        if(value==null)return null;
        if(value.isBlank() || value.length()>((MAX_IMAGE_BYTES+2)/3)*4)throw new IllegalArgumentException(ErrorCodeConstants.IOT_CAMERA_HTTP_HANDLER_DECODE_IMAGE_MESSAGE);
        byte[] bytes=Base64.getDecoder().decode(value);
        if(bytes.length==0 || bytes.length>MAX_IMAGE_BYTES)throw new IllegalArgumentException(ErrorCodeConstants.IOT_CAMERA_HTTP_HANDLER_DECODE_IMAGE_MESSAGE);
        boolean jpeg=bytes.length>3 && bytes[0]==(byte)0xff && bytes[1]==(byte)0xd8 && bytes[2]==(byte)0xff;
        boolean png=bytes.length>8 && bytes[0]==(byte)0x89 && bytes[1]==0x50 && bytes[2]==0x4e && bytes[3]==0x47;
        if(!jpeg && !png)throw new IllegalArgumentException(ErrorCodeConstants.IOT_CAMERA_HTTP_HANDLER_DECODE_IMAGE_MESSAGE_2);
        try (java.io.ByteArrayInputStream input=new java.io.ByteArrayInputStream(bytes);
             javax.imageio.stream.ImageInputStream stream=javax.imageio.ImageIO.createImageInputStream(input)) {
            Iterator<javax.imageio.ImageReader> readers=javax.imageio.ImageIO.getImageReaders(stream);
            if(!readers.hasNext())throw new IllegalArgumentException(ErrorCodeConstants.IOT_CAMERA_HTTP_HANDLER_DECODE_IMAGE_MESSAGE_3);
            javax.imageio.ImageReader reader=readers.next();
            try {
                reader.setInput(stream);
                int width=reader.getWidth(0),height=reader.getHeight(0);
                if(width<=0 || height<=0 || (long)width*height>20_000_000L || reader.read(0)==null)throw new IllegalArgumentException(ErrorCodeConstants.IOT_CAMERA_HTTP_HANDLER_DECODE_IMAGE_MESSAGE_3);
            } finally {reader.dispose();}
        } catch(java.io.IOException failure){throw new IllegalArgumentException(ErrorCodeConstants.IOT_CAMERA_HTTP_HANDLER_DECODE_IMAGE_MESSAGE_3);}
        return bytes;
    }
    private static boolean blank(String value){return value==null || value.isBlank();}
    private static void reply(RoutingContext context,int status,String message){context.response().setStatusCode(status).putHeader("Content-Type","application/json").end(new JsonObject().put("success",false).put("code",status).put("message",message).encode());}
}

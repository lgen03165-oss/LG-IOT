package com.mlr.module.iot.gateway.protocol.http;
import com.mlr.framework.common.pojo.CommonResult;
import com.mlr.module.iot.core.biz.IotDeviceCommonApi;
import com.mlr.module.iot.core.biz.dto.IotDeviceRespDTO;
import com.mlr.module.iot.core.mq.message.IotDeviceMessage;
import com.mlr.module.iot.core.mq.producer.IotDeviceMessageProducer;
import com.mlr.module.iot.core.topic.event.IotDeviceEventPostReqDTO;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.ext.web.Router;
import io.vertx.core.json.JsonObject;
import org.junit.jupiter.api.*;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;
class IotCameraHttpHandlerTest {
 Vertx vertx; HttpServer server; IotDeviceCommonApi devices; IotDeviceMessageProducer producer;
 IotDeviceRespDTO device; JsonObject camera; final List<IotDeviceMessage> messages=new ArrayList<>();
 @BeforeEach void 启动() throws Exception {
 camera=new JsonObject().put("enabled",true).put("externalId","CAM01").put("peerHost","127.0.0.1").put("authMode","source_ip").put("adapter","ipnc-v1");
 device=new IotDeviceRespDTO().setId(13L).setTenantId(1L).setProtocolType("http").setAuthoritative(true);
 devices=mock(IotDeviceCommonApi.class);producer=mock(IotDeviceMessageProducer.class);
 when(devices.getCameraDevice(any())).thenAnswer(i->{com.mlr.module.iot.core.biz.dto.IotCameraDeviceGetReqDTO req=i.getArgument(0);assertEquals(1L,req.getTenantId());return CommonResult.success("CAM01".equals(req.getExternalId())?device.setConfig(new JsonObject().put("httpCamera",camera).encode()):null);});
 doAnswer(i->{messages.add(i.getArgument(0));return null;}).when(producer).sendDeviceMessage(any());
 vertx=Vertx.vertx();Router router=Router.router(vertx);
 new IotCameraHttpHandler(new IotHttpConfig.CameraHttpConfig().setEnabled(true).setTenantId(1L),devices,producer,"相机测试").register(router);
 server=vertx.createHttpServer().requestHandler(router).listen(0,"127.0.0.1").toCompletionStage().toCompletableFuture().get();
 }
 @AfterEach void 关闭() throws Exception {if(server!=null)server.close().toCompletionStage().toCompletableFuture().get();if(vertx!=null)vertx.close().toCompletionStage().toCompletableFuture().get();}
 @Test void 心跳转为标准在线() throws Exception {assertEquals(200,post("CAM01","keep_alive","{\"payload\":{\"body\":{\"timestamp\":123}}}").statusCode());assertEquals("thing.state.update",messages.get(0).getMethod());}
 @Test void 未登记路径不受理() throws Exception {assertEquals(404,post("OTHER","keep_alive","{}").statusCode());assertTrue(messages.isEmpty());}
 @Test void 来源错误拒绝() throws Exception {camera.put("peerHost","192.0.2.1");assertEquals(401,post("CAM01","keep_alive","{}").statusCode());assertTrue(messages.isEmpty());}
 @Test void 权威撤销拒绝() throws Exception {camera.put("enabled",false);assertEquals(401,post("CAM01","keep_alive","{}").statusCode());assertTrue(messages.isEmpty());}
 @Test void 畸形拒绝() throws Exception {assertEquals(400,post("CAM01","keep_alive","{").statusCode());assertEquals(400,post("CAM01","keep_alive","{}").statusCode());}
 @Test void 车牌提取() throws Exception {assertEquals(200,post("CAM01","ivs_result","{\"payload\":{\"AlarmInfoPlate\":{\"result\":{\"PlateResult\":{\"license\":\"5pmLQTEyMzQ1\"}}}}}").statusCode());IotDeviceEventPostReqDTO event=(IotDeviceEventPostReqDTO)messages.get(0).getParams();assertEquals("晋A12345",((Map<?,?>)event.getValue()).get("licensePlate"));}
 @Test void 非法图片拒绝() throws Exception {assertEquals(400,post("CAM01","httpresult","{\"AlarmInfoPlate\":{\"result\":{\"PlateResult\":{\"license\":\"QQ==\",\"full_image_content\":\"bad!\"}}}}").statusCode());assertTrue(messages.isEmpty());}
 @Test void 总线失败拒绝() throws Exception {doThrow(new IllegalStateException()).when(producer).sendDeviceMessage(any());assertEquals(503,post("CAM01","keep_alive","{\"payload\":{\"body\":{\"timestamp\":1}}}").statusCode());}
 @Test void 直根数组车牌保留厂家标识() throws Exception {
 assertEquals(200,post("CAM01","httpresult","{\"id\":\"厂家消息01\",\"timestamp\":123,\"AlarmInfoPlate\":{\"result\":{\"PlateResult\":{\"plates\":[{\"license\":\"晋A12345\"}]}}}}").statusCode());
 Map<?,?> values=(Map<?,?>)((IotDeviceEventPostReqDTO)messages.get(0).getParams()).getValue();
 assertEquals("晋A12345",values.get("licensePlate"));assertEquals("CAM01",values.get("externalId"));assertEquals("厂家消息01",values.get("messageId"));assertEquals(123,values.get("timestamp"));
 }
 @Test void 图片关联只发送落图地址() throws Exception {
 byte[] png=Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jfuUAAAAASUVORK5CYII=");
 when(devices.uploadCameraImages(any())).thenAnswer(i->{com.mlr.module.iot.core.biz.dto.IotCameraImageUploadReqDTO req=i.getArgument(0);assertArrayEquals(png,req.getFullImage());assertArrayEquals(png,req.getPlateImage());assertEquals(13L,req.getDeviceId());return CommonResult.success(new com.mlr.module.iot.core.biz.dto.IotCameraImageUploadRespDTO().setFullImageUrl("https://files.test/full.png").setPlateImageUrl("https://files.test/plate.png"));});
 String image=Base64.getEncoder().encodeToString(png);
 assertEquals(200,post("CAM01","httpresult","{\"AlarmInfoPlate\":{\"result\":{\"PlateResult\":{\"license\":\"QQ==\",\"full_image_content\":\""+image+"\",\"small_image_content\":\""+image+"\"}}}}").statusCode());
 Map<?,?> value=(Map<?,?>)((IotDeviceEventPostReqDTO)messages.get(0).getParams()).getValue();assertEquals("https://files.test/full.png",value.get("fullImageUrl"));assertEquals("https://files.test/plate.png",value.get("plateImageUrl"));assertFalse(value.containsKey("full_image_content"));
 }
 @Test void 配置身份变更立即拒绝() throws Exception {camera.put("externalId","CAM02");assertEquals(401,post("CAM01","keep_alive","{}").statusCode());device.setTenantId(2L);assertEquals(401,post("CAM01","keep_alive","{}").statusCode());}
 @Test void 非法媒体类型拒绝() throws Exception {HttpResponse<String> response=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+server.actualPort()+"/device/CAM01/message/up/keep_alive")).header("Content-Type","application/json-evil").POST(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());assertEquals(400,response.statusCode());}
 @Test void 伪造图片文件头仍拒绝() throws Exception {assertEquals(400,post("CAM01","httpresult","{\"AlarmInfoPlate\":{\"result\":{\"PlateResult\":{\"license\":\"QQ==\",\"full_image_content\":\"/9j/AAAA\"}}}}").statusCode());assertTrue(messages.isEmpty());verify(devices,never()).uploadCameraImages(any());}
 @Test void 查询凭据缺失不受理() throws Exception {camera.put("authMode","query_token").put("token","秘密凭据");assertEquals(401,post("CAM01","keep_alive","{}").statusCode());assertTrue(messages.isEmpty());}
 @Test void 图片存储失败不能冒充成功() throws Exception {when(devices.uploadCameraImages(any())).thenThrow(new IllegalStateException());String image="iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jfuUAAAAASUVORK5CYII=";assertEquals(503,post("CAM01","httpresult","{\"AlarmInfoPlate\":{\"result\":{\"PlateResult\":{\"license\":\"QQ==\",\"full_image_content\":\""+image+"\"}}}}").statusCode());assertTrue(messages.isEmpty());}
 @Test void 默认关闭不注册入口() throws Exception {Router router=Router.router(vertx);new IotCameraHttpHandler(new IotHttpConfig().getCamera(),devices,producer,"关闭").register(router);HttpServer disabled=vertx.createHttpServer().requestHandler(router).listen(0,"127.0.0.1").toCompletionStage().toCompletableFuture().get();try {assertEquals(404,HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+disabled.actualPort()+"/device/CAM01/message/up/keep_alive")).POST(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString()).statusCode());}finally {disabled.close().toCompletionStage().toCompletableFuture().get();}}
 @Test void 未知事件不注册() throws Exception {assertEquals(404,post("CAM01","register","{}").statusCode());verifyNoInteractions(devices);}
 @Test void 权威确认和协议必须有效() throws Exception {device.setAuthoritative(false);assertEquals(401,post("CAM01","keep_alive","{}").statusCode());device.setAuthoritative(true).setProtocolType("mqtt");assertEquals(401,post("CAM01","keep_alive","{}").statusCode());}
 @Test void 图片超过上限拒绝() throws Exception {String image=Base64.getEncoder().encodeToString(new byte[5*1024*1024+1]);assertEquals(400,post("CAM01","httpresult","{\"AlarmInfoPlate\":{\"result\":{\"PlateResult\":{\"license\":\"QQ==\",\"full_image_content\":\""+image+"\"}}}}").statusCode());verify(devices,never()).uploadCameraImages(any());}
 @Test void 报文超过上限拒绝() throws Exception {assertEquals(413,post("CAM01","keep_alive"," ".repeat(16*1024*1024+1)).statusCode());assertTrue(messages.isEmpty());verifyNoInteractions(devices);}
 @Test void 查询凭据验证成功() throws Exception {camera.put("authMode","query_token").put("token","token-test");assertEquals(200,post("CAM01","keep_alive?token=token-test","{\"payload\":{\"body\":{\"timestamp\":1}}}").statusCode());assertEquals(401,post("CAM01","keep_alive?token=wrong","{\"payload\":{\"body\":{\"timestamp\":1}}}").statusCode());assertEquals(1,messages.size());}
 @Test void 心跳编号不误认为设备编号() throws Exception {assertEquals(200,post("CAM01","keep_alive","{\"id\":\"厂家心跳消息123\",\"payload\":{\"body\":{\"timestamp\":1}}}").statusCode());}
 @Test void 旧路径multipart上下线转换状态() throws Exception {
 device.setProductKey("JRCPSB00B").setDeviceName("CAM01");
 String body="--camera\r\nContent-Disposition: form-data; name=\"status\"\r\n\r\nonline\r\n--camera--\r\n";
 assertEquals(200,postLegacy("JRCPSB00B","CAM01","online","multipart/form-data; boundary=camera",body).statusCode());
 assertEquals(200,postLegacy("JRCPSB00B","CAM01","offline","application/json","{}").statusCode());
 assertEquals("thing.state.update",messages.get(0).getMethod());assertEquals(IotDeviceMessage.buildStateUpdateOnline().getParams(),messages.get(0).getParams());
 assertEquals(IotDeviceMessage.buildStateOffline().getParams(),messages.get(1).getParams());
 }
 @Test void 旧路径原始JSON事件复用相机解析() throws Exception {
 device.setProductKey("JRCPSB00B").setDeviceName("CAM01");
 assertEquals(200,postLegacy("JRCPSB00B","CAM01","event/ivs_result","application/json","{\"payload\":{\"AlarmInfoPlate\":{\"result\":{\"PlateResult\":{\"license\":\"5pmLQTEyMzQ1\"}}}}}").statusCode());
 assertEquals("晋A12345",((Map<?,?>)((IotDeviceEventPostReqDTO)messages.get(0).getParams()).getValue()).get("licensePlate"));
 assertEquals(200,postLegacy("JRCPSB00B","CAM01","event/httpresult","application/json","{\"AlarmInfoPlate\":{\"result\":{\"PlateResult\":{\"plates\":[{\"license\":\"晋A12345\"}]}}}}").statusCode());
 assertEquals(200,postLegacy("JRCPSB00B","CAM01","event/keep_alive","application/json","{\"payload\":{\"body\":{\"timestamp\":1}}}").statusCode());
 }
 @Test void 旧路径错误产品和设备名称拒绝() throws Exception {
 device.setProductKey("JRCPSB00B").setDeviceName("CAM01");
 assertEquals(401,postLegacy("WRONG","CAM01","online","application/json","{}").statusCode());
 device.setDeviceName("OTHER");assertEquals(401,postLegacy("JRCPSB00B","CAM01","online","application/json","{}").statusCode());assertTrue(messages.isEmpty());
 }
 @Test void 旧路径状态非法类型畸形JSON与事件multipart拒绝() throws Exception {
 device.setProductKey("JRCPSB00B").setDeviceName("CAM01");
 assertEquals(400,postLegacy("JRCPSB00B","CAM01","online","text/plain","online").statusCode());
 assertEquals(400,postLegacy("JRCPSB00B","CAM01","online","application/json","{").statusCode());
 assertEquals(400,postLegacy("JRCPSB00B","CAM01","event/ivs_result","multipart/form-data; boundary=camera","--camera--\r\n").statusCode());assertTrue(messages.isEmpty());
 }
 HttpResponse<String> postLegacy(String product,String id,String suffix,String type,String body) throws Exception {return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+server.actualPort()+"/"+product+"/"+id+"/"+suffix)).header("Content-Type",type).POST(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());}
 void 启动组合入口() throws Exception {
 server.close().toCompletionStage().toCompletableFuture().get();
 device.setProductKey("JRCPSB00B").setDeviceName("CAM01");
 IotHttpConfig config=new IotHttpConfig();config.getCamera().setEnabled(true).setTenantId(1L);
 config.getLegacy().setEnabled(true).setBindings(List.of(
 new IotHttpConfig.Binding().setProductKey("JRCPSB00B").setDeviceName("CAM01").setDeviceId(13L).setTenantId(1L).setPeerHost("127.0.0.1").setExpectedToken("legacy-token").setMissingTokenValue("legacy-token"),
 new IotHttpConfig.Binding().setProductKey("OLD").setDeviceName("LEGACY").setDeviceId(14L).setTenantId(1L).setPeerHost("127.0.0.1").setExpectedToken("legacy-token").setMissingTokenValue("legacy-token")));
 when(devices.getDevice(any())).thenAnswer(i->{com.mlr.module.iot.core.biz.dto.IotDeviceGetReqDTO req=i.getArgument(0);return CommonResult.success(new IotDeviceRespDTO().setId(req.getId()).setTenantId(1L).setProductKey(req.getId()==14L?"OLD":"JRCPSB00B").setDeviceName(req.getId()==14L?"LEGACY":"CAM01").setProtocolType("http").setAuthoritative(true));});
 Router router=Router.router(vertx);IotHttpProtocol.registerCompatibilityRoutes(router,config,devices,producer,"组合测试");
 router.route().handler(io.vertx.ext.web.handler.BodyHandler.create());
 server=vertx.createHttpServer().requestHandler(router).listen(0,"127.0.0.1").toCompletionStage().toCompletableFuture().get();
 }
 @Test void 组合路由相机状态识别优先() throws Exception {
 启动组合入口();camera.put("authMode","source_ip");
 assertEquals(200,postLegacy("JRCPSB00B","CAM01","online?token=wrong","multipart/form-data; boundary=camera","--camera--\r\n").statusCode());
 assertEquals(200,postLegacy("JRCPSB00B","CAM01","event/ivs_result","application/json","{\"payload\":{\"AlarmInfoPlate\":{\"result\":{\"PlateResult\":{\"license\":\"5pmLQTEyMzQ1\"}}}}}").statusCode());
 assertEquals("晋A12345",((Map<?,?>)((IotDeviceEventPostReqDTO)messages.get(1).getParams()).getValue()).get("licensePlate"));verify(devices,never()).getDevice(any());
 }
 @Test void 组合路由非相机回退旧兼容且保留JSON正文() throws Exception {
 启动组合入口();assertEquals(200,postLegacy("OLD","LEGACY","event/ivs_result","application/json","{\"data\":{\"level\":2}}").statusCode());
 assertEquals(Map.of("level",2),((IotDeviceEventPostReqDTO)messages.get(0).getParams()).getValue());assertEquals(14L,messages.get(0).getDeviceId());
 }
 @Test void 组合路由认证失败与查询异常绝不降级() throws Exception {
 启动组合入口();camera.put("peerHost","192.0.2.1");assertEquals(401,postLegacy("JRCPSB00B","CAM01","online","application/json","{}").statusCode());
 camera.put("peerHost","127.0.0.1").put("authMode","query_token").put("token","camera-token");assertEquals(401,postLegacy("JRCPSB00B","CAM01","online?token=legacy-token","application/json","{}").statusCode());
 doThrow(new IllegalStateException()).when(devices).getCameraDevice(any());assertEquals(401,postLegacy("JRCPSB00B","CAM01","online","application/json","{}").statusCode());
 assertTrue(messages.isEmpty());verify(devices,never()).getDevice(any());
 }
 @Test void 组合路由相机映射拒绝响应不能降级() throws Exception {
 启动组合入口();
 doReturn(CommonResult.error(401,"相机身份配置失效")).when(devices).getCameraDevice(any());
 assertEquals(401,postLegacy("JRCPSB00B","CAM01","online","application/json","{}").statusCode());
 assertTrue(messages.isEmpty());verify(devices,never()).getDevice(any());
 }
 HttpResponse<String> post(String id,String event,String body) throws Exception {return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+server.actualPort()+"/device/"+id+"/message/up/"+event)).header("Content-Type","application/json").header("X-Forwarded-For","192.0.2.1").POST(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());}
}

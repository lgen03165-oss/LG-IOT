package com.mlr.module.iot.gateway.protocol.gb28181;

import com.mlr.module.iot.gateway.constants.ErrorCodeConstants;

import org.w3c.dom.*;
import org.xml.sax.InputSource;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.XMLConstants;
import java.io.ByteArrayInputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

/** 国标 XML 编解码，禁止 DTD、外部实体及外部模式，限定报文大小。 */
public final class GbXmlCodec {
    private static final Pattern XML_ENCODING = Pattern.compile("^<\\?xml\\s[^?]*\\bencoding\\s*=", Pattern.CASE_INSENSITIVE);
    // TPSEE部分固件在空预置位应答中漏发PresetList起标签；只兼容现场确认的完整零条报文。
    private static final Pattern EMPTY_PRESET_RESPONSE = Pattern.compile(
            "\\s*(?:<\\?xml[^?]*\\?>\\s*)?<Response>\\s*<CmdType>PresetQuery</CmdType>\\s*"
            + "<SN>[0-9]{1,10}</SN>\\s*<DeviceID>[0-9]{20}</DeviceID>\\s*"
            + "<SumNum>0</SumNum>\\s*</PresetList>\\s*</Response>\\s*");
    private GbXmlCodec() { }
    /**
     * 解码结果。
     *
     * @param root 根标签，如 Response、Notify、Query
     * @param cmdType 命令类型，如 Catalog、DeviceInfo、Alarm
     * @param sn 命令序号，用于与下发命令关联
     * @param deviceId 报文中的设备或通道编码，身份仍以认证连接为准
     * @param total 分片结果总条数，非分片报文为空
     * @param items 分片条目，字段名保留原标签名
     * @param fields 根节点下的标量字段，设备信息、告警、位置等单对象结果放在这里
     */
    public record Message(String root, String cmdType, String sn, String deviceId, Integer total,
                          List<Map<String, String>> items, Map<String, String> fields) { }
    public static Message parse(byte[] bytes, int maximum) throws Exception {
        return parse(bytes, maximum, null);
    }
    /** 无编码声明的设备报文使用已登记字符集；显式声明及 Unicode 字节标记仍由 XML 解析器处理。 */
    public static Message parse(byte[] bytes, int maximum, String deviceCharset) throws Exception {
        if (bytes == null || bytes.length == 0 || bytes.length > maximum) throw new IllegalArgumentException(ErrorCodeConstants.GB_XML_CODEC_PARSE_MESSAGE);
        String wire = new String(bytes, StandardCharsets.ISO_8859_1);
        if (EMPTY_PRESET_RESPONSE.matcher(wire).matches())
            bytes = wire.replace("</PresetList>", "<PresetList Num=\"0\"></PresetList>").getBytes(StandardCharsets.ISO_8859_1);
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        factory.setXIncludeAware(false); factory.setExpandEntityReferences(false);
        InputSource source = new InputSource(new ByteArrayInputStream(bytes));
        boolean unicodeSignature = bytes[0] == 0 || (bytes.length > 1 && bytes[1] == 0)
                || (bytes[0] & 0xff) == 0xff || (bytes[0] & 0xff) == 0xfe
                || (bytes.length >= 3 && (bytes[0] & 0xff) == 0xef
                    && (bytes[1] & 0xff) == 0xbb && (bytes[2] & 0xff) == 0xbf);
        if (deviceCharset != null && !deviceCharset.isBlank() && !unicodeSignature
                && !XML_ENCODING.matcher(new String(bytes, StandardCharsets.US_ASCII)).find()) {
            source.setEncoding(Charset.forName(deviceCharset).name());
        }
        Element root = factory.newDocumentBuilder().parse(source).getDocumentElement();
        String cmd = child(root, "CmdType"), sn = child(root, "SN"), device = child(root, "DeviceID");
        // 目录、录像等响应的根 DeviceID 为设备国标编码；部分设备在通知类报文中上报行政区划等短编码，放宽到 2~20 位数字。
        if (cmd == null || sn == null || !sn.matches("[0-9]{1,10}") || device == null || !device.matches("[0-9]{2,20}"))
            throw new IllegalArgumentException(ErrorCodeConstants.GB_XML_CODEC_PARSE_MESSAGE_2);
        String totalText = child(root, "SumNum");
        Integer total = totalText == null ? null : Integer.valueOf(totalText);
        List<Map<String, String>> items = new ArrayList<>();
        Element list = direct(root, "DeviceList");
        if (list == null) list = direct(root, "RecordList");
        if (list == null) list = direct(root, "PresetList");
        // 历史报警查询应答的列表节点（GB/T 28181 报警查询应答）
        if (list == null) list = direct(root, "AlarmList");
        if (list != null) {
            for (Node node = list.getFirstChild(); node != null; node = node.getNextSibling()) {
                if (!(node instanceof Element element) || !"Item".equals(element.getTagName())) continue;
                Map<String, String> item = new LinkedHashMap<>();
                collect(element, item, 0);
                items.add(item);
            }
        }
        Map<String, String> fields = new LinkedHashMap<>();
        collect(root, fields, 1);
        fields.remove("DeviceList");
        fields.remove("RecordList");
        fields.remove("PresetList");
        fields.remove("AlarmList");
        return new Message(root.getTagName(), cmd, sn, device, total, items, fields);
    }
    /**
     * 收集目录条目字段。
     *
     * <p>国标把云台类型等能力字段放在嵌套的 {@code <Info>} 里（如 Info/PTZType），只取直接子节点会丢字段。
     * 这里最多向下展开两层：嵌套子节点既按原标签名写入（不覆盖同名的直接子节点），
     * 也按 {@code 父标签/子标签} 写入，便于需要时区分来源。
     */
    private static void collect(Element parent, Map<String, String> item, int depth) {
        for (Node field = parent.getFirstChild(); field != null; field = field.getNextSibling()) {
            if (!(field instanceof Element value)) continue;
            if (item.size() >= 128) throw new IllegalArgumentException(ErrorCodeConstants.GB_XML_CODEC_COLLECT_MESSAGE);
            boolean nested = false;
            for (Node child = value.getFirstChild(); child != null; child = child.getNextSibling()) {
                if (child instanceof Element) {
                    nested = true;
                    break;
                }
            }
            if (nested) {
                if (depth >= 2) continue;
                for (Node child = value.getFirstChild(); child != null; child = child.getNextSibling()) {
                    if (!(child instanceof Element inner)) continue;
                    String content = text(inner);
                    item.putIfAbsent(inner.getTagName(), content);
                    item.put(value.getTagName() + "/" + inner.getTagName(), content);
                }
                continue;
            }
            item.put(value.getTagName(), text(value));
        }
    }

    private static String text(Element value) {
        String content = value.getTextContent();
        if (content != null && content.length() > 4096) throw new IllegalArgumentException(ErrorCodeConstants.GB_XML_CODEC_TEXT_MESSAGE);
        return content;
    }

    private static Element direct(Element parent, String key) {
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling())
            if (node instanceof Element element && key.equals(element.getTagName())) return element;
        return null;
    }
    private static String child(Element parent, String key) {
        Element value = direct(parent, key); return value == null ? null : value.getTextContent().trim();
    }
    /** 只将转义后的配置值放入 XML。 */
    public static String escape(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;");
    }
    /**
     * 构造设备控制报文体。
     *
     * <p>控制类型与参数键都来自固定模板，参数值统一转义后写入，业务侧无法通过参数注入任意 XML。
     *
     * @param controlType 控制类型
     * @param params 控制参数，缺失时用模板默认值
     * @return DeviceControl 的报文片段
     */
    public static String control(String controlType, Map<String, String> params) {
        Map<String, String> values = params == null ? Map.of() : params;
        return switch (controlType == null ? "" : controlType) {
            case "TELEBOOT" -> "<TeleBoot>Boot</TeleBoot>";
            case "RECORD" -> "<RecordCmd>"
                    + ("STOP".equalsIgnoreCase(values.get("action")) ? "StopRecord" : "Record")
                    + "</RecordCmd>";
            case "GUARD" -> "<GuardCmd>"
                    + ("RESET".equalsIgnoreCase(values.get("action")) ? "ResetGuard" : "SetGuard")
                    + "</GuardCmd>";
            case "ALARM_RESET" -> "<AlarmCmd>ResetAlarm</AlarmCmd><Info><AlarmMethod>"
                    + number(values.get("alarmMethod"), 0, 9, 0)
                    + "</AlarmMethod><AlarmType>"
                    + number(values.get("alarmType"), 0, 99, 0)
                    + "</AlarmType></Info>";
            case "IFRAME" -> "<IFameCmd>Send</IFameCmd>";
            case "HOME_POSITION" -> "<HomePosition><Enabled>"
                    + ("0".equals(values.get("enabled")) ? 0 : 1)
                    + "</Enabled><ResetTime>"
                    + number(values.get("resetTime"), 0, 65535, 60)
                    + "</ResetTime><PresetIndex>"
                    + number(values.get("presetIndex"), 0, 255, 1)
                    + "</PresetIndex></HomePosition>";
            case "DRAG_ZOOM_IN", "DRAG_ZOOM_OUT" -> dragZoom(controlType, values);
            default -> throw new IllegalArgumentException(ErrorCodeConstants.GB_XML_CODEC_CONTROL_MESSAGE);
        };
    }

    private static String dragZoom(String controlType, Map<String, String> values) {
        String tag = "DRAG_ZOOM_IN".equals(controlType) ? "DragZoomIn" : "DragZoomOut";
        return "<"
                + tag
                + "><Length>"
                + number(values.get("length"), 0, 4096, 0)
                + "</Length><Width>"
                + number(values.get("width"), 0, 4096, 0)
                + "</Width><MidPointX>"
                + number(values.get("midPointX"), 0, 4096, 0)
                + "</MidPointX><MidPointY>"
                + number(values.get("midPointY"), 0, 4096, 0)
                + "</MidPointY><LengthX>"
                + number(values.get("lengthX"), 0, 4096, 0)
                + "</LengthX><LengthY>"
                + number(values.get("lengthY"), 0, 4096, 0)
                + "</LengthY></"
                + tag
                + ">";
    }

    /** 控制参数一律按整数范围校验，越界或非数字直接拒绝，不把原值写进报文。 */
    private static int number(String value, int min, int max, int fallback) {
        if (value == null || value.isBlank()) return fallback;
        int parsed;
        try {
            parsed = Integer.parseInt(value.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(ErrorCodeConstants.GB_XML_CODEC_NUMBER_MESSAGE);
        }
        if (parsed < min || parsed > max) throw new IllegalArgumentException(ErrorCodeConstants.GB_XML_CODEC_NUMBER_MESSAGE_2);
        return parsed;
    }

    /**
     * 通知类报文。
     *
     * <p>语音广播用 Notify，携带平台编码与目标通道编码；设备据此反向发起点播来接收音频。
     */
    public static String notify(String type, String sn, String sourceId, String targetId) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Notify><CmdType>" + escape(type)
                + "</CmdType><SN>" + escape(sn) + "</SN><SourceID>" + escape(sourceId)
                + "</SourceID><TargetID>" + escape(targetId) + "</TargetID></Notify>";
    }

    /**
     * 设备基本参数下发。
     *
     * <p>只下发国标定义的四项：设备名称、注册有效期、心跳间隔与心跳超时次数。
     * 没填的项不进报文——下发空值会被部分设备当成清零。
     */
    public static String basicParam(Map<String, String> params) {
        Map<String, String> values = params == null ? Map.of() : params;
        StringBuilder body = new StringBuilder("<BasicParam>");
        if (values.get("name") != null && !values.get("name").isBlank())
            body.append("<Name>").append(escape(values.get("name"))).append("</Name>");
        if (values.get("expiration") != null)
            body.append("<Expiration>")
                    .append(number(values.get("expiration"), 60, 86400, 3600))
                    .append("</Expiration>");
        if (values.get("heartBeatInterval") != null)
            body.append("<HeartBeatInterval>")
                    .append(number(values.get("heartBeatInterval"), 1, 3600, 60))
                    .append("</HeartBeatInterval>");
        if (values.get("heartBeatCount") != null)
            body.append("<HeartBeatCount>")
                    .append(number(values.get("heartBeatCount"), 1, 100, 3))
                    .append("</HeartBeatCount>");
        if (body.length() == "<BasicParam>".length())
            throw new IllegalArgumentException(ErrorCodeConstants.GB_XML_CODEC_BASIC_PARAM_MESSAGE);
        return body.append("</BasicParam>").toString();
    }

    /**
     * 历史报警查询条件。
     *
     * <p>级别与方式按国标取值范围校验；时间由服务端按 ISO 传入，这里只做转义。
     */
    public static String alarmQuery(Map<String, String> params, String startTime, String endTime) {
        Map<String, String> values = params == null ? Map.of() : params;
        return "<StartAlarmPriority>"
                + number(values.get("startPriority"), 0, 4, 0)
                + "</StartAlarmPriority><EndAlarmPriority>"
                + number(values.get("endPriority"), 0, 4, 0)
                + "</EndAlarmPriority><AlarmMethod>"
                + number(values.get("alarmMethod"), 0, 9, 0)
                + "</AlarmMethod><StartTime>"
                + escape(startTime)
                + "</StartTime><EndTime>"
                + escape(endTime)
                + "</EndTime>";
    }

    /** 转发设备告警，仅接受服务端登记的字段并进行 XML 转义。 */
    public static String forwardAlarm(String sn, String deviceId, Map<String, String> params) {
        StringBuilder body = new StringBuilder();
        for (String key : java.util.List.of("AlarmPriority", "AlarmMethod", "AlarmTime", "AlarmDescription", "Longitude", "Latitude")) {
            String value = params == null ? null : params.get(key);
            if (value != null) body.append('<').append(key).append('>').append(escape(value))
                    .append("</").append(key).append('>');
        }
        return query("Alarm", sn, deviceId, body.toString()).replace("<Query>", "<Notify>").replace("</Query>", "</Notify>");
    }

    public static String query(String type, String sn, String deviceId, String body) {
        String root = "DeviceControl".equals(type) || "DeviceConfig".equals(type) ? "Control" : "Query";
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><" + root + "><CmdType>" + escape(type)
                + "</CmdType><SN>" + escape(sn) + "</SN><DeviceID>" + escape(deviceId) + "</DeviceID>"
                + body + "</" + root + ">";
    }
}

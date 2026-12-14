package com.mlr.module.iot.service.video.position;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 坐标系换算。
 *
 * <p>国标设备大多报 WGS84，国内地图（高德、腾讯）用 GCJ02，两者在同一点上能差出几百米——
 * 直接把 WGS84 画到国内地图上，点会明显偏。这里提供两个方向的换算。
 *
 * <p>换算是公开的近似算法，不是测绘级精度；只用于展示，不用于计量。
 */
public final class VideoCoordinateUtils {

    /** 克拉索夫斯基椭球长半轴，米。 */
    private static final double AXIS = 6378245.0;
    /** 椭球偏心率平方。 */
    private static final double ECCENTRICITY = 0.00669342162296594323;
    private static final double PI = Math.PI;

    private VideoCoordinateUtils() {}

    /** WGS84 转 GCJ02；落在国境外的点原样返回。 */
    public static double[] wgs84ToGcj02(double longitude, double latitude) {
        if (outOfChina(longitude, latitude)) return new double[] {longitude, latitude};
        double[] delta = delta(longitude, latitude);
        return new double[] {longitude + delta[0], latitude + delta[1]};
    }

    /** GCJ02 转 WGS84；用一次反向修正，误差在米级。 */
    public static double[] gcj02ToWgs84(double longitude, double latitude) {
        if (outOfChina(longitude, latitude)) return new double[] {longitude, latitude};
        double[] delta = delta(longitude, latitude);
        return new double[] {longitude - delta[0], latitude - delta[1]};
    }

    /** 按坐标系名换算到目标坐标系；名字对不上时原样返回。 */
    public static BigDecimal[] convert(BigDecimal longitude, BigDecimal latitude, String from, String to) {
        if (longitude == null || latitude == null || from == null || to == null || from.equalsIgnoreCase(to))
            return new BigDecimal[] {longitude, latitude};
        double[] value;
        if ("WGS84".equalsIgnoreCase(from) && "GCJ02".equalsIgnoreCase(to))
            value = wgs84ToGcj02(longitude.doubleValue(), latitude.doubleValue());
        else if ("GCJ02".equalsIgnoreCase(from) && "WGS84".equalsIgnoreCase(to))
            value = gcj02ToWgs84(longitude.doubleValue(), latitude.doubleValue());
        else return new BigDecimal[] {longitude, latitude};
        return new BigDecimal[] {
            BigDecimal.valueOf(value[0]).setScale(8, RoundingMode.HALF_UP),
            BigDecimal.valueOf(value[1]).setScale(8, RoundingMode.HALF_UP)
        };
    }

    private static double[] delta(double longitude, double latitude) {
        double dLat = transformLatitude(longitude - 105.0, latitude - 35.0);
        double dLon = transformLongitude(longitude - 105.0, latitude - 35.0);
        double radLat = latitude / 180.0 * PI;
        double magic = Math.sin(radLat);
        magic = 1 - ECCENTRICITY * magic * magic;
        double sqrtMagic = Math.sqrt(magic);
        dLat = (dLat * 180.0) / ((AXIS * (1 - ECCENTRICITY)) / (magic * sqrtMagic) * PI);
        dLon = (dLon * 180.0) / (AXIS / sqrtMagic * Math.cos(radLat) * PI);
        return new double[] {dLon, dLat};
    }

    private static double transformLatitude(double x, double y) {
        double result = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x));
        result += (20.0 * Math.sin(6.0 * x * PI) + 20.0 * Math.sin(2.0 * x * PI)) * 2.0 / 3.0;
        result += (20.0 * Math.sin(y * PI) + 40.0 * Math.sin(y / 3.0 * PI)) * 2.0 / 3.0;
        result += (160.0 * Math.sin(y / 12.0 * PI) + 320 * Math.sin(y * PI / 30.0)) * 2.0 / 3.0;
        return result;
    }

    private static double transformLongitude(double x, double y) {
        double result = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x));
        result += (20.0 * Math.sin(6.0 * x * PI) + 20.0 * Math.sin(2.0 * x * PI)) * 2.0 / 3.0;
        result += (20.0 * Math.sin(x * PI) + 40.0 * Math.sin(x / 3.0 * PI)) * 2.0 / 3.0;
        result += (150.0 * Math.sin(x / 12.0 * PI) + 300.0 * Math.sin(x / 30.0 * PI)) * 2.0 / 3.0;
        return result;
    }

    /** 粗略判断是否在国境外；境外点不做偏移。 */
    private static boolean outOfChina(double longitude, double latitude) {
        return longitude < 72.004 || longitude > 137.8347 || latitude < 0.8293 || latitude > 55.8271;
    }
}

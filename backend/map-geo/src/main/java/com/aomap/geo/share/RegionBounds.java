package com.aomap.geo.share;

import java.util.List;
import java.util.Map;

/**
 * 省级近似范围，只在该省还没有已发布几何时给 TileJSON 用。
 * 有数据时以 PostGIS 的 ST_Extent 为准。
 */
public final class RegionBounds {

    private static final Map<String, double[]> BOXES = Map.ofEntries(
            entry("beijing", 115.42, 39.44, 117.51, 41.06),
            entry("tianjin", 116.70, 38.55, 118.07, 40.25),
            entry("hebei", 113.46, 36.05, 119.85, 42.62),
            entry("shanxi", 110.23, 34.58, 114.56, 40.74),
            entry("neimenggu", 97.17, 37.41, 126.07, 53.33),
            entry("liaoning", 118.83, 38.72, 125.79, 43.49),
            entry("jilin", 121.64, 40.86, 131.31, 46.30),
            entry("heilongjiang", 121.18, 43.42, 135.09, 53.56),
            entry("shanghai", 120.85, 30.68, 122.12, 31.87),
            entry("jiangsu", 116.36, 30.76, 121.93, 35.12),
            entry("zhejiang", 118.02, 27.14, 122.95, 31.18),
            entry("anhui", 114.88, 29.39, 119.65, 34.65),
            entry("fujian", 115.85, 23.53, 120.73, 28.32),
            entry("jiangxi", 113.57, 24.49, 118.48, 30.08),
            entry("shandong", 114.81, 34.38, 122.71, 38.40),
            entry("henan", 110.35, 31.38, 116.65, 36.37),
            entry("hubei", 108.36, 29.03, 116.13, 33.27),
            entry("hunan", 108.79, 24.64, 114.26, 30.13),
            entry("guangdong", 109.66, 20.22, 117.19, 25.52),
            entry("guangxi", 104.45, 20.90, 112.06, 26.39),
            entry("hainan", 108.62, 18.15, 111.05, 20.16),
            entry("chongqing", 105.29, 28.16, 110.20, 32.20),
            entry("sichuan", 97.35, 26.05, 108.54, 34.32),
            entry("guizhou", 103.60, 24.62, 109.59, 29.22),
            entry("yunnan", 97.53, 21.14, 106.20, 29.22),
            entry("xizang", 78.39, 26.86, 99.12, 36.48),
            entry("shaanxi", 105.49, 31.71, 111.24, 39.58),
            entry("gansu", 92.34, 32.59, 108.71, 42.80),
            entry("qinghai", 89.40, 31.60, 103.07, 39.21),
            entry("ningxia", 104.28, 35.24, 107.66, 39.38),
            entry("xinjiang", 73.50, 34.33, 96.39, 49.18)
    );

    private RegionBounds() {
    }

    public static double[] union(List<String> codes) {
        if (codes == null || codes.isEmpty()) {
            throw new IllegalArgumentException("请选择省份");
        }
        double minLon = 180;
        double minLat = 90;
        double maxLon = -180;
        double maxLat = -90;
        for (String code : codes) {
            double[] box = BOXES.get(code);
            if (box == null) {
                throw new IllegalArgumentException("未知省份: " + code);
            }
            minLon = Math.min(minLon, box[0]);
            minLat = Math.min(minLat, box[1]);
            maxLon = Math.max(maxLon, box[2]);
            maxLat = Math.max(maxLat, box[3]);
        }
        return new double[] {minLon, minLat, maxLon, maxLat};
    }

    public static boolean known(String code) {
        return code != null && BOXES.containsKey(code);
    }

    private static Map.Entry<String, double[]> entry(String code, double minLon, double minLat, double maxLon, double maxLat) {
        return Map.entry(code, new double[] {minLon, minLat, maxLon, maxLat});
    }
}

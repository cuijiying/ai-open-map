package com.aomap.geo.export;

public final class ExportLimits {

    /** 单次导出的要素上限。超过后要求缩小视野或减少图层，避免一次扫完整省。 */
    public static final int MAX_FEATURES = 50_000;

    /** 地图上只画这么多条，用来看清将要导出的内容。下载上限仍是 {@link #MAX_FEATURES}。 */
    public static final int SAMPLE_FEATURES = 200;

    public static final String CRS = "EPSG:4326";

    /**
     * Esri WKT，GDAL / QGIS 会把它认成 EPSG:4326。与库里 geometry(..., 4326) 一致。
     */
    public static final String WGS84_PRJ = "GEOGCS[\"GCS_WGS_1984\",DATUM[\"D_WGS_1984\",SPHEROID[\"WGS_1984\",6378137.0,298.257223563]],PRIMEM[\"Greenwich\",0.0],UNIT[\"Degree\",0.0174532925199433]]";

    public static final String GEOJSON_CRS = "urn:ogc:def:crs:EPSG::4326";

    private ExportLimits() {
    }
}

package com.aomap.geo.export;

public enum ExportFormat {
    GEOJSON,
    SHP,
    KML;

    public static ExportFormat parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("请选择导出格式");
        }
        return switch (raw.trim().toLowerCase()) {
            case "geojson", "json" -> GEOJSON;
            case "shp", "shapefile", "zip" -> SHP;
            case "kml" -> KML;
            default -> throw new IllegalArgumentException("不支持的导出格式: " + raw + "。可选 geojson、shp、kml");
        };
    }

    public String extension() {
        return switch (this) {
            case GEOJSON -> "geojson";
            case SHP -> "zip";
            case KML -> "kml";
        };
    }
}

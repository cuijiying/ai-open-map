package com.aomap.geo.share;

import java.util.List;

/**
 * 分享瓦片的 SQL。省份、图层和矩形都走占位符；图层名只在通过白名单后写进 ST_AsMVT。
 * 缩放过滤与 {@code TileMapper.xml} 保持一致。源几何是 EPSG:4326，切片输出 EPSG:3857。
 */
public final class ShareTileSql {

    private ShareTileSql() {
    }

    public static String mvt(ShareSpec spec, int z, int x, int y, List<Object> params) {
        if (spec.layers().isEmpty()) {
            throw new IllegalArgumentException("请选择要分享的图层");
        }
        StringBuilder sql = new StringBuilder();
        sql.append("WITH bounds AS (");
        sql.append("SELECT ST_TileEnvelope(?, ?, ?) AS g3857, ");
        sql.append("ST_Transform(ST_TileEnvelope(?, ?, ?), 4326) AS g4326) ");
        params.add(z);
        params.add(x);
        params.add(y);
        params.add(z);
        params.add(x);
        params.add(y);
        sql.append("SELECT encode(");
        for (int i = 0; i < spec.layers().size(); i++) {
            if (i > 0) {
                sql.append(" || ");
            }
            sql.append("COALESCE((");
            appendLayer(sql, spec, spec.layers().get(i), z, params);
            sql.append("), ''::bytea)");
        }
        sql.append(", 'base64')");
        return sql.toString();
    }

    public static String extent(List<String> regions, List<Object> params) {
        if (regions == null || regions.isEmpty()) {
            throw new IllegalArgumentException("请选择省份");
        }
        StringBuilder sql = new StringBuilder();
        sql.append("SELECT ST_XMin(ext), ST_YMin(ext), ST_XMax(ext), ST_YMax(ext) FROM (");
        sql.append("SELECT ST_Extent(geom) AS ext FROM osm_feature WHERE region_code IN (");
        appendPlaceholders(sql, regions.size());
        sql.append(") AND geom IS NOT NULL) s");
        params.addAll(regions);
        return sql.toString();
    }

    /** TileJSON 里提示客户端从哪一级开始能看到这个图层。和缩放过滤的第一档对齐。 */
    public static int minZoom(String layer) {
        return switch (layer) {
            case "building", "poi" -> 13;
            case "landuse" -> 10;
            case "railway" -> 8;
            case "waterway" -> 7;
            case "water" -> 6;
            case "boundary" -> 4;
            case "highway", "place" -> 0;
            default -> 0;
        };
    }

    private static void appendLayer(StringBuilder sql, ShareSpec spec, String layer, int z, List<Object> params) {
        if (!layer.matches("[a-z]+")) {
            throw new IllegalArgumentException("未知图层: " + layer);
        }
        sql.append("SELECT ST_AsMVT(q, '").append(layer).append("', 4096, 'geom') FROM (");
        sql.append("SELECT ST_AsMVTGeom(ST_Transform(");
        appendGeom(sql, layer, z, params);
        sql.append(", 3857), b.g3857, 4096, 64, true) AS geom, ");
        sql.append("COALESCE(f.name, '') AS name, f.sub_type AS subtype, f.layer AS layer, ");
        sql.append("f.region_code AS region, CAST(f.osm_id AS text) AS osm_id ");
        sql.append("FROM osm_feature f CROSS JOIN bounds b WHERE f.layer = ? AND f.region_code IN (");
        params.add(layer);
        appendPlaceholders(sql, spec.regions().size());
        sql.append(") AND f.geom IS NOT NULL AND f.geom && b.g4326 ");
        params.addAll(spec.regions());
        if (spec.clipToBbox()) {
            sql.append("AND f.geom && ST_MakeEnvelope(?, ?, ?, ?, 4326) ");
            params.add(spec.bbox()[0]);
            params.add(spec.bbox()[1]);
            params.add(spec.bbox()[2]);
            params.add(spec.bbox()[3]);
        }
        appendZoom(sql, layer, z, params);
        sql.append(") q WHERE q.geom IS NOT NULL");
    }

    private static void appendGeom(StringBuilder sql, String layer, int z, List<Object> params) {
        if ("place".equals(layer) || "poi".equals(layer)) {
            sql.append("f.geom");
            return;
        }
        sql.append("CASE WHEN ? <= 8 THEN ST_SimplifyPreserveTopology(f.geom, 0.002) ");
        sql.append("WHEN ? <= 11 THEN ST_SimplifyPreserveTopology(f.geom, 0.00035) ELSE f.geom END");
        params.add(z);
        params.add(z);
    }

    private static void appendZoom(StringBuilder sql, String layer, int z, List<Object> params) {
        switch (layer) {
            case "highway" -> {
                sql.append("AND (? >= 14 OR f.sub_type NOT IN ('service','footway','path','cycleway','track','steps','pedestrian','bridleway','corridor')) ");
                sql.append("AND (? >= 11 OR f.sub_type IN ('motorway','motorway_link','trunk','trunk_link','primary','primary_link','secondary','secondary_link','tertiary','tertiary_link')) ");
                sql.append("AND (? >= 6 OR f.sub_type IN ('motorway','motorway_link','trunk','trunk_link','primary','primary_link')) ");
                params.add(z);
                params.add(z);
                params.add(z);
            }
            case "building", "poi" -> {
                sql.append("AND ? >= 13 ");
                params.add(z);
            }
            case "landuse" -> {
                sql.append("AND ? >= 10 ");
                params.add(z);
            }
            case "waterway" -> {
                sql.append("AND ? >= 7 AND (? >= 12 OR f.sub_type IN ('river','canal','flowline')) ");
                params.add(z);
                params.add(z);
            }
            case "water" -> {
                sql.append("AND ? >= 6 ");
                params.add(z);
            }
            case "railway" -> {
                sql.append("AND ? >= 8 ");
                params.add(z);
            }
            case "boundary" -> {
                sql.append("AND ? >= 4 ");
                params.add(z);
            }
            case "place" -> {
                sql.append("AND (? >= 11 OR (? >= 8 AND f.sub_type IN ('city','town','county','suburb','quarter')) OR f.sub_type IN ('city','town')) ");
                params.add(z);
                params.add(z);
            }
            default -> throw new IllegalArgumentException("未知图层: " + layer);
        }
    }

    private static void appendPlaceholders(StringBuilder sql, int count) {
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                sql.append(',');
            }
            sql.append('?');
        }
    }
}

package com.aomap.geo.export;

import com.aomap.common.geo.Layers;

import java.util.List;

/**
 * 导出 SQL 只拼占位符。省份和图层先经过白名单，值放在参数里。
 */
public final class ExportSql {

    private ExportSql() {
    }

    public static String census(ExportQuery query, List<Object> params) {
        return "SELECT layer, COUNT(*) AS count FROM osm_feature" + where(query, params) + " GROUP BY layer";
    }

    public static String stream(ExportQuery query, int maxFeatures, List<Object> params) {
        String sql = """
                SELECT osm_id, osm_type, layer, COALESCE(sub_type, ''), COALESCE(name, ''),
                       region_code, COALESCE(props::text, '{}'), ST_AsGeoJSON(ST_Force2D(geom), 6)
                  FROM osm_feature"""
                + where(query, params)
                + " ORDER BY " + layerOrder() + ", id LIMIT ?";
        params.add(maxFeatures);
        return sql;
    }

    static String where(ExportQuery query, List<Object> params) {
        StringBuilder sql = new StringBuilder();
        sql.append(" WHERE region_code IN (");
        appendPlaceholders(sql, query.regions().size());
        params.addAll(query.regions());
        sql.append(") AND layer IN (");
        appendPlaceholders(sql, query.layers().size());
        params.addAll(query.layers());
        sql.append(") AND geom IS NOT NULL AND NOT ST_IsEmpty(geom)");
        if (query.useBbox()) {
            sql.append(" AND geom && ST_MakeEnvelope(?, ?, ?, ?, 4326)");
            params.add(query.minLon());
            params.add(query.minLat());
            params.add(query.maxLon());
            params.add(query.maxLat());
        }
        return sql.toString();
    }

    static String layerOrder() {
        StringBuilder sql = new StringBuilder("CASE layer");
        int index = 1;
        for (String layer : Layers.ORDER) {
            sql.append(" WHEN '").append(layer).append("' THEN ").append(index++);
        }
        sql.append(" ELSE 100 END");
        return sql.toString();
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

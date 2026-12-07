package com.aomap.geo.export;

import com.aomap.common.geo.Layers;
import com.aomap.geo.admin.AdminId;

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
        return select(query, maxFeatures, params, "ST_AsGeoJSON(ST_Force2D(geom), 6)");
    }

    /**
     * 预览几何做轻度简化。点保持原样，线和面才简化，避免 ST_SimplifyPreserveTopology 拒绝点。
     */
    public static String sample(ExportQuery query, int limit, List<Object> params) {
        String geometry = """
                CASE WHEN ST_Dimension(geom) = 0 THEN ST_AsGeoJSON(ST_Force2D(geom), 5)
                     ELSE ST_AsGeoJSON(ST_SimplifyPreserveTopology(ST_MakeValid(ST_Force2D(geom)), 0.0005), 5)
                END""";
        return select(query, limit, params, geometry);
    }

    private static String select(ExportQuery query, int limit, List<Object> params, String geometry) {
        String sql = """
                SELECT osm_id, osm_type, layer, COALESCE(sub_type, ''), COALESCE(name, ''),
                       region_code, COALESCE(props::text, '{}'), """
                + geometry
                + " FROM osm_feature"
                + where(query, params)
                + " ORDER BY " + layerOrder() + ", id LIMIT ?";
        params.add(limit);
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
        if (query.useAdmins()) {
            // 与视野一样只做相交，不把要素裁到区划边上。
            sql.append(" AND EXISTS (SELECT 1 FROM osm_feature admin");
            sql.append(" WHERE admin.layer = 'boundary'");
            sql.append(" AND admin.region_code = osm_feature.region_code");
            sql.append(" AND admin.region_code IN (");
            appendPlaceholders(sql, query.regions().size());
            params.addAll(query.regions());
            sql.append(") AND ST_Dimension(admin.geom) = 2");
            sql.append(" AND osm_feature.geom && admin.geom");
            sql.append(" AND ST_Intersects(osm_feature.geom, admin.geom) AND (");
            for (int i = 0; i < query.admins().size(); i++) {
                if (i > 0) {
                    sql.append(" OR ");
                }
                sql.append("(admin.osm_type = ? AND admin.osm_id = ?)");
                AdminId id = query.admins().get(i);
                params.add(id.osmType());
                params.add(id.osmId());
            }
            sql.append("))");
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

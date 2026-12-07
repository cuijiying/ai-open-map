package com.aomap.geo.admin;

import java.util.List;

/**
 * 行政区 SQL 只拼占位符。级别是固定的 4/5/6/7，省份和 OSM id 都走参数。
 */
public final class AdminSql {

    private static final String CATALOG = """
            WITH raw AS (
                SELECT region_code, osm_id, osm_type, sub_type AS admin_level,
                       COALESCE(NULLIF(BTRIM(name), ''), NULLIF(BTRIM(props->>'name:zh'), '')) AS name,
                       geom
                  FROM osm_feature
                 WHERE region_code IN (__REGIONS__)
                   AND layer = 'boundary'
                   AND sub_type IN ('4', '5', '6', '7')
                   AND geom IS NOT NULL
                   AND NOT ST_IsEmpty(geom)
                   AND ST_Dimension(geom) = 2
            ),
            named AS (
                SELECT DISTINCT ON (region_code, admin_level, name)
                       region_code, osm_id, osm_type, admin_level, name,
                       ST_MakeValid(geom) AS geom
                  FROM raw
                 WHERE name IS NOT NULL AND BTRIM(name) <> ''
                 ORDER BY region_code, admin_level, name, ST_Area(geom::geography) DESC, osm_id
            ),
            shaped AS MATERIALIZED (
                SELECT region_code, osm_id, osm_type, admin_level, name,
                       ST_XMin(geom) AS min_lon,
                       ST_YMin(geom) AS min_lat,
                       ST_XMax(geom) AS max_lon,
                       ST_YMax(geom) AS max_lat,
                       CASE WHEN ST_Dimension(geom) = 2
                            THEN ST_AsGeoJSON(ST_SimplifyPreserveTopology(geom, 0.008), 4)
                            ELSE NULL END AS geometry,
                       ST_PointOnSurface(geom) AS anchor,
                       geom,
                       ST_Area(geom::geography) AS area_m2
                  FROM named
            )
            SELECT child.region_code, child.osm_id, child.osm_type, child.admin_level, child.name,
                   child.min_lon, child.min_lat, child.max_lon, child.max_lat, child.geometry,
                   parent.osm_type, parent.osm_id
              FROM shaped child
              LEFT JOIN LATERAL (
                    SELECT p.osm_type, p.osm_id
                      FROM shaped p
                     WHERE p.region_code = child.region_code
                       AND child.admin_level = '7'
                       AND p.admin_level IN ('5', '6')
                       AND ST_Contains(p.geom, child.anchor)
                     ORDER BY p.area_m2 ASC
                     LIMIT 1
              ) parent ON TRUE
             ORDER BY child.region_code, child.admin_level, child.name
            """;

    private AdminSql() {
    }

    public static String catalog(List<String> regions, List<Object> params) {
        if (regions == null || regions.isEmpty()) {
            throw new IllegalArgumentException("请选择省份");
        }
        params.addAll(regions);
        return CATALOG.replace("__REGIONS__", placeholders(regions.size()));
    }

    public static String find(List<String> regions, List<AdminId> ids, List<Object> params) {
        if (regions == null || regions.isEmpty()) {
            throw new IllegalArgumentException("请选择省份");
        }
        if (ids == null || ids.isEmpty()) {
            throw new IllegalArgumentException("请选择市或县");
        }
        StringBuilder sql = new StringBuilder();
        sql.append("""
                SELECT region_code, osm_id, osm_type, sub_type,
                       COALESCE(NULLIF(BTRIM(name), ''), NULLIF(BTRIM(props->>'name:zh'), ''), ''),
                       ST_XMin(geom), ST_YMin(geom), ST_XMax(geom), ST_YMax(geom)
                  FROM osm_feature
                 WHERE region_code IN (""");
        sql.append(placeholders(regions.size()));
        params.addAll(regions);
        sql.append("""
                )
                   AND layer = 'boundary'
                   AND geom IS NOT NULL
                   AND NOT ST_IsEmpty(geom)
                   AND ST_Dimension(geom) = 2
                   AND (""");
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) {
                sql.append(" OR ");
            }
            sql.append("(osm_type = ? AND osm_id = ?)");
            params.add(ids.get(i).osmType());
            params.add(ids.get(i).osmId());
        }
        sql.append(")");
        return sql.toString();
    }

    static String placeholders(int count) {
        StringBuilder sql = new StringBuilder();
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                sql.append(',');
            }
            sql.append('?');
        }
        return sql.toString();
    }
}

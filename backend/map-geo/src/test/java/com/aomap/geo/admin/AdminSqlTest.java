package com.aomap.geo.admin;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdminSqlTest {

    @Test
    void catalogSqlKeepsRegionCodesOutOfTheText() {
        List<Object> params = new ArrayList<>();
        String sql = AdminSql.catalog(List.of("anhui", "zhejiang"), params);
        assertEquals(List.of("anhui", "zhejiang"), params);
        assertFalse(sql.contains("anhui"));
        assertTrue(sql.contains("region_code IN (?,?)"));
        assertTrue(sql.contains("sub_type IN ('4', '5', '6', '7')"));
        assertFalse(sql.contains("'8'"));
        assertTrue(sql.contains("ST_Dimension(geom) = 2"));
        assertTrue(sql.contains("ST_Contains(p.geom, child.anchor)"));
        assertTrue(sql.contains("ST_SimplifyPreserveTopology"));
    }

    @Test
    void findSqlBindsOsmIds() {
        List<Object> params = new ArrayList<>();
        String sql = AdminSql.find(List.of("anhui"), List.of(AdminId.parse("anhui:relation:42")), params);
        assertFalse(sql.contains("42"));
        assertFalse(sql.contains("anhui"));
        assertTrue(sql.contains("layer = 'boundary'"));
        assertTrue(sql.contains("osm_type = ? AND osm_id = ?"));
        assertEquals(List.of("anhui", "relation", 42L), params);
    }
}

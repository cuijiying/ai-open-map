package com.aomap.ingest.repo;

import com.aomap.common.geo.RegionSelection;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PublishPlanTest {

    @Test
    void keepsSeveralProvincesInOrder() {
        assertEquals(List.of("zhejiang", "anhui", "guangdong"), RegionSelection.parse("zhejiang, anhui, zhejiang, guangdong"));
        assertEquals(List.of("jiangsu", "shanghai"), RegionSelection.resolve("jiangsu,shanghai", "anhui"));
        assertEquals(List.of(), RegionSelection.resolve("  ", "anhui"));
        assertEquals(List.of(), RegionSelection.resolve(null, null));
        assertEquals(List.of("zhejiang"), RegionSelection.resolve(null, "Zhejiang"));
        assertThrows(IllegalArgumentException.class, () -> RegionSelection.resolve("not-a-province", null));
    }

    @Test
    void loadWritesAPrivateTable() {
        String table = FeatureTables.build("zhejiang");
        String sql = PublishSql.insertBuild(table);
        assertEquals("osm_feature_b_zhejiang", table);
        assertTrue(sql.contains("INSERT INTO osm_feature_b_zhejiang"));
        assertTrue(sql.contains("FROM osm_feature_stage"));
        assertTrue(sql.contains("job_id = ?"));
        assertTrue(sql.contains("ST_GeomFromText"));
        assertFalse(sql.contains("DELETE FROM osm_feature"));
        assertFalse(sql.contains("TRUNCATE osm_feature"));
    }

    @Test
    void invalidGeometryIsSkippedInsteadOfFailingTheProvince() {
        String sql = PublishSql.insertParsed("osm_feature_b_beijing");
        assertTrue(sql.contains("INSERT INTO osm_feature_b_beijing"));
        assertTrue(sql.contains("FROM osm_ingest_parsed"));
        assertTrue(sql.contains("WHERE geom IS NOT NULL"));
        assertFalse(sql.contains("DELETE FROM osm_feature"));
        assertFalse(sql.contains("TRUNCATE"));
        assertTrue(PublishSql.tryGeomFunction().contains("ST_GeomFromText"));
        assertTrue(PublishSql.tryGeomFunction().contains("RETURN NULL"));
        assertTrue(PublishSql.parseStageGeoms(7).contains("job_id = 7"));
        assertTrue(PublishSql.selectUnparsed().contains("WHERE geom IS NULL"));

        SQLException geometry = new SQLException("""
                ERROR: geometry contains non-closed rings
                  Hint: "...5464241 39.8540444))" <-- parse error at position 210 within geometry""");
        assertTrue(FeatureRepository.isGeometryParseFailure(geometry));
        assertTrue(FeatureRepository.isGeometryParseFailure(new IllegalStateException("写入发布缓冲失败", geometry)));
        assertFalse(FeatureRepository.isGeometryParseFailure(new SQLException("relation \"osm_feature_b_beijing\" does not exist")));
    }

    @Test
    void swapTouchesOnlyTheChosenPartition() {
        List<String> replacing = PublishSql.swap(
                "osm_feature_p_guangdong",
                "osm_feature_b_guangdong",
                "osm_feature_o_guangdong",
                "guangdong",
                true
        );
        String sql = String.join("\n", replacing);
        assertTrue(sql.contains("DETACH PARTITION osm_feature_p_guangdong"));
        assertTrue(sql.contains("ATTACH PARTITION osm_feature_p_guangdong FOR VALUES IN ('guangdong')"));
        assertFalse(sql.contains("TRUNCATE"));
        assertFalse(sql.contains("anhui"));

        String first = String.join("\n", PublishSql.swap(
                "osm_feature_p_xinjiang",
                "osm_feature_b_xinjiang",
                "osm_feature_o_xinjiang",
                "xinjiang",
                false
        ));
        assertFalse(first.contains("DETACH"));
        assertTrue(first.contains("FOR VALUES IN ('xinjiang')"));
    }

    @Test
    void copyCheckUsesTheParentConstraintName() {
        String parent = "CHECK (((layer)::text = ANY ((ARRAY['highway'::character varying])::text[])))";
        List<String> sql = PublishSql.copyCheck("osm_feature_b_anhui", "ck_osm_feature_next_layer", parent);
        assertEquals(List.of(
                "ALTER TABLE osm_feature_b_anhui DROP CONSTRAINT IF EXISTS ck_osm_feature_next_layer",
                "ALTER TABLE osm_feature_b_anhui ADD CONSTRAINT ck_osm_feature_next_layer CHECK (layer IN ('highway', 'railway', 'waterway', 'water', 'building', 'landuse', 'boundary', 'poi', 'place'))"
        ), sql);
        assertTrue(PublishSql.equivalentCheck("CHECK (((osm_type)::text = ANY (ARRAY['node'::text])))").contains("osm_type"));
        assertThrows(IllegalArgumentException.class, () -> PublishSql.copyCheck("osm_feature_b_anhui", "bad-name", parent));
        assertThrows(IllegalArgumentException.class, () -> PublishSql.equivalentCheck("CHECK (true)"));
    }

    @Test
    void rejectsCodesThatAreNotProvinces() {
        assertEquals("osm_feature_p_xinjiang", FeatureTables.partition("xinjiang"));
        assertThrows(IllegalArgumentException.class, () -> FeatureTables.partition("anhui;drop"));
        assertThrows(IllegalArgumentException.class, () -> FeatureTables.build("../anhui"));
    }
}

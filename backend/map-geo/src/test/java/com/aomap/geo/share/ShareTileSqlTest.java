package com.aomap.geo.share;

import com.aomap.common.geo.Layers;
import com.aomap.common.geo.Regions;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShareTileSqlTest {

    @Test
    void highwayBboxUsesPlaceholdersAndWebMercator() {
        ShareSpec spec = new ShareSpec(
                List.of("anhui", "zhejiang"),
                List.of("highway"),
                "bbox",
                new double[] {117, 31, 118, 32},
                new double[] {117, 31, 118, 32},
                2_000_000_000L
        );
        List<Object> params = new ArrayList<>();
        String sql = ShareTileSql.mvt(spec, 8, 10, 20, params);
        assertFalse(sql.contains("anhui"));
        assertFalse(sql.contains("zhejiang"));
        assertTrue(sql.contains("ST_TileEnvelope(?, ?, ?)"));
        assertTrue(sql.contains("ST_Transform(ST_TileEnvelope(?, ?, ?), 4326)"));
        assertTrue(sql.contains("ST_Transform("));
        assertTrue(sql.contains(", 3857)"));
        assertTrue(sql.contains("ST_AsMVT(q, 'highway', 4096, 'geom')"));
        assertTrue(sql.contains("ST_MakeEnvelope(?, ?, ?, ?, 4326)"));
        assertTrue(sql.contains("ST_SimplifyPreserveTopology"));
        assertEquals(List.of(8, 10, 20, 8, 10, 20), params.subList(0, 6));
        assertEquals(8, params.get(6));
        assertEquals(8, params.get(7));
        assertEquals("highway", params.get(8));
        assertEquals("anhui", params.get(9));
        assertEquals("zhejiang", params.get(10));
        assertEquals(117.0, (Double) params.get(11));
        assertEquals(31.0, (Double) params.get(12));
        assertEquals(118.0, (Double) params.get(13));
        assertEquals(32.0, (Double) params.get(14));
        assertEquals(List.of(8, 8, 8), params.subList(15, 18));
    }

    @Test
    void allLayersAreEncodedAndPointsAreNotSimplified() {
        ShareSpec spec = new ShareSpec(List.of("anhui"), new ArrayList<>(Layers.ORDER), "regions", null, RegionBounds.union(List.of("anhui")), 2_000_000_000L);
        List<Object> params = new ArrayList<>();
        String sql = ShareTileSql.mvt(spec, 14, 1, 2, params);
        for (String layer : Layers.ORDER) {
            assertTrue(sql.contains("ST_AsMVT(q, '" + layer + "', 4096, 'geom')"), layer);
        }
        assertTrue(sql.contains("ST_Transform(f.geom, 3857)"));
        assertFalse(sql.contains("ST_MakeEnvelope"));
        int place = sql.indexOf("ST_AsMVT(q, 'place'");
        int poi = sql.indexOf("ST_AsMVT(q, 'poi'");
        assertTrue(place > 0 && poi > 0);
        assertFalse(sql.substring(Math.min(place, poi)).contains("ST_SimplifyPreserveTopology"));

        List<Object> extentParams = new ArrayList<>();
        String extent = ShareTileSql.extent(List.of("anhui", "zhejiang"), extentParams);
        assertTrue(extent.contains("ST_Extent(geom)"));
        assertTrue(extent.contains("region_code IN (?,?)"));
        assertEquals(List.of("anhui", "zhejiang"), extentParams);
        assertFalse(extent.contains("anhui"));
    }

    @Test
    void zoomFiltersStayAlignedWithMapTiles() throws Exception {
        Path xml = Path.of("src/main/resources/mapper/TileMapper.xml");
        if (!Files.exists(xml)) {
            xml = Path.of("backend/map-geo/src/main/resources/mapper/TileMapper.xml");
        }
        String mapper = Files.readString(xml, StandardCharsets.UTF_8);
        ShareSpec spec = new ShareSpec(List.of("anhui"), new ArrayList<>(Layers.ORDER), "regions", null, RegionBounds.union(List.of("anhui")), 2_000_000_000L);
        String sql = ShareTileSql.mvt(spec, 13, 0, 0, new ArrayList<>());
        for (String token : List.of(
                "motorway_link", "footway", "bridleway", "tertiary_link", "flowline",
                "city','town','county','suburb','quarter"
        )) {
            assertTrue(mapper.contains(token), token);
            assertTrue(sql.contains(token), token);
        }
        assertTrue(sql.contains("? >= 13"));
        assertTrue(sql.contains("? >= 10"));
        assertTrue(sql.contains("? >= 8"));
        assertTrue(sql.contains("? >= 7"));
        assertTrue(sql.contains("? >= 6"));
        assertTrue(sql.contains("? >= 4"));
    }

    @Test
    void everyProvinceHasAFallbackBox() {
        for (var region : Regions.ALL) {
            assertTrue(RegionBounds.known(region.code()), region.code());
            double[] box = RegionBounds.union(List.of(region.code()));
            assertTrue(box[0] < box[2] && box[1] < box[3], region.code());
            assertTrue(box[0] >= 70 && box[2] <= 140, region.code());
            assertTrue(box[1] >= 15 && box[3] <= 55, region.code());
        }
        double[] both = RegionBounds.union(List.of("anhui", "zhejiang"));
        assertEquals(114.88, both[0]);
        assertEquals(27.14, both[1]);
        assertEquals(122.95, both[2]);
        assertEquals(34.65, both[3]);
    }

    @Test
    void blankTilePayloadDecodesToEmptyBytes() {
        assertEquals(0, JdbcShareTileSource.decode(null).length);
        assertEquals(0, JdbcShareTileSource.decode("  ").length);
        assertEquals("a", new String(JdbcShareTileSource.decode("YQ=="), StandardCharsets.UTF_8));
    }
}

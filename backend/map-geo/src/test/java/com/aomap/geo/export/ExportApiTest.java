package com.aomap.geo.export;

import com.aomap.common.web.ApiExceptionHandler;
import com.aomap.geo.admin.AdminId;
import com.aomap.geo.admin.AdminService;
import com.aomap.geo.admin.AdminSource;
import com.aomap.geo.admin.AdminUnit;
import com.aomap.geo.web.ExportController;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ExportApiTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        ListSource source = new ListSource(List.of(road(), building(), place()));
        ExportService service = new ExportService(source, 10);
        mvc = MockMvcBuilders.standaloneSetup(new ExportController(service))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    void geojsonDownloadIs4326FeatureCollection() throws Exception {
        byte[] body = mvc.perform(post("/api/v1/geo/export")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"regions":"anhui","layers":["highway","building"],"format":"geojson","scope":"regions"}
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"aomap-anhui-building-highway.geojson\""))
                .andReturn().getResponse().getContentAsByteArray();
        JsonNode json = MAPPER.readTree(body);
        assertEquals("FeatureCollection", json.get("type").asText());
        assertEquals("urn:ogc:def:crs:EPSG::4326", json.get("crs").get("properties").get("name").asText());
        assertEquals(2, json.get("features").size());
        JsonNode road = json.get("features").get(0);
        assertEquals("LineString", road.get("geometry").get("type").asText());
        assertEquals(117.1, road.get("geometry").get("coordinates").get(0).get(0).asDouble());
        assertEquals(31.2, road.get("geometry").get("coordinates").get(0).get(1).asDouble());
        assertEquals("道路", road.get("properties").get("layer_name").asText());
        assertEquals("长江西路", road.get("properties").get("name").asText());
        assertEquals("anhui", road.get("properties").get("region").asText());
        JsonNode building = json.get("features").get(1);
        assertEquals("Polygon", building.get("geometry").get("type").asText());
        assertEquals("yes", building.get("properties").get("building").asText());
    }

    @Test
    void shapefileDownloadIsZippedAndReadable() throws Exception {
        byte[] body = mvc.perform(post("/api/v1/geo/export")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"regions":"anhui","layers":["highway","building","place"],"format":"shp","scope":"bbox",
                                 "minLon":117.0,"minLat":31.0,"maxLon":118.0,"maxLat":32.0}
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/zip"))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("aomap-anhui-building-highway-place-shp.zip")))
                .andReturn().getResponse().getContentAsByteArray();
        Map<String, byte[]> entries = unzip(body);
        assertTrue(entries.containsKey("highway_line.shp"));
        assertTrue(entries.containsKey("highway_line.shx"));
        assertTrue(entries.containsKey("highway_line.dbf"));
        assertTrue(entries.containsKey("highway_line.prj"));
        assertTrue(entries.containsKey("highway_line.cpg"));
        assertTrue(entries.containsKey("building_polygon.shp"));
        assertTrue(entries.containsKey("place_point.shp"));
        assertTrue(entries.containsKey("README.txt"));
        assertTrue(new String(entries.get("highway_line.prj"), StandardCharsets.US_ASCII).contains("WGS_1984"));
        assertTrue(new String(entries.get("highway_line.cpg"), StandardCharsets.US_ASCII).contains("UTF-8"));
        assertTrue(new String(entries.get("README.txt"), StandardCharsets.UTF_8).contains("EPSG:4326"));
        JsonNode manifest = MAPPER.readTree(entries.get("manifest.json"));
        assertEquals("EPSG:4326", manifest.get("crs").asText());

        byte[] shp = entries.get("highway_line.shp");
        assertEquals(9994, readIntBE(shp, 0));
        assertEquals(1000, readIntLE(shp, 28));
        assertEquals(3, readIntLE(shp, 32));
        assertEquals(117.1, readDoubleLE(shp, 156), 1e-9);
        assertEquals(31.2, readDoubleLE(shp, 164), 1e-9);

        byte[] point = entries.get("place_point.shp");
        assertEquals(1, readIntLE(point, 32));
        assertEquals(117.28, readDoubleLE(point, 100 + 8 + 4), 1e-9);
        assertEquals(31.86, readDoubleLE(point, 100 + 8 + 12), 1e-9);

        String name = dbfText(entries.get("place_point.dbf"), "NAME");
        assertEquals("合肥", name);
        for (String field : dbfNames(entries.get("highway_line.dbf"))) {
            assertTrue(field.length() <= 10, field);
            assertTrue(field.matches("[A-Z][A-Z0-9_]{0,9}"), field);
        }
        assertTrue(dbfNames(entries.get("highway_line.dbf")).contains("ADMIN_LVL"));

        byte[] polygon = entries.get("building_polygon.shp");
        assertEquals(5, readIntLE(polygon, 32));
        List<List<Geometry.LonLat>> rings = readPolygonRings(polygon);
        assertEquals(2, rings.size());
        assertTrue(ShapefileArchive.signedArea(rings.get(0)) < 0, "外环应为顺时针");
        assertTrue(ShapefileArchive.signedArea(rings.get(1)) > 0, "内环应为逆时针");
    }

    @Test
    void emptyScopeReturnsJsonError() throws Exception {
        mvc.perform(post("/api/v1/geo/export")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"regions":"anhui","layers":["highway"],"format":"geojson","scope":"bbox",
                                 "minLon":1.0,"minLat":1.0,"maxLon":2.0,"maxLat":2.0}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("没有可导出的道路")));
    }

    @Test
    void previewCountsAndRejectsHugeExport() throws Exception {
        mvc.perform(get("/api/v1/geo/export/preview")
                        .param("regions", "anhui")
                        .param("layers", "highway,building")
                        .param("scope", "regions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.crs").value("EPSG:4326"))
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.exceedsLimit").value(false))
                .andExpect(jsonPath("$.data.layers[0].layer").value("building"))
                .andExpect(jsonPath("$.data.layers[1].label").value("道路"));

        ListSource crowded = new ListSource(List.of(road(), road(), road()));
        ExportService limited = new ExportService(crowded, 2);
        try {
            limited.prepare("anhui", List.of("highway"), "shp", "regions", null, null, null, null);
        } catch (IllegalArgumentException ex) {
            assertTrue(ex.getMessage().contains("超过单次上限 2"));
            return;
        }
        throw new AssertionError("超过上限时应该拒绝");
    }

    @Test
    void unknownLayerAndMissingBboxAreRejected() throws Exception {
        mvc.perform(post("/api/v1/geo/export")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"regions":"anhui","layers":["roads"],"format":"kml","scope":"regions"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("未知图层")));
        mvc.perform(post("/api/v1/geo/export")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"regions":"anhui","layers":["highway"],"format":"geojson","scope":"bbox"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("视野范围无效")));
    }

    @Test
    void kmlContainsPlacemarkAndDoesNotDumpUnfilteredSql() {
        List<Object> params = new ArrayList<>();
        ExportQuery query = ExportQuery.parse("anhui,zhejiang", "highway,building", "bbox", 117.0, 31.0, 118.0, 32.0);
        String sql = ExportSql.stream(query, 10, params);
        assertTrue(sql.startsWith("SELECT osm_id"), sql);
        assertTrue(sql.contains("ST_AsGeoJSON(ST_Force2D(geom), 6) FROM osm_feature WHERE"), sql);
        assertFalse(sql.contains("anhui"));
        assertTrue(sql.contains("region_code IN (?,?)"));
        assertTrue(sql.contains("ST_MakeEnvelope(?, ?, ?, ?, 4326)"));
        assertFalse(sql.contains("ST_Intersects"));
        assertEquals(List.of("anhui", "zhejiang", "building", "highway"), params.subList(0, 4));
        assertEquals(117.0, (Double) params.get(4));
        assertEquals(10, params.get(params.size() - 1));

        byte[] kml = new byte[0];
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            new ExportService(new ListSource(List.of(road())), 10)
                    .write(new ExportService(new ListSource(List.of(road())), 10)
                            .prepare("anhui", List.of("highway"), "kml", "regions", null, null, null, null), out);
            kml = out.toByteArray();
        } catch (IOException ex) {
            throw new AssertionError(ex);
        }
        String text = new String(kml, StandardCharsets.UTF_8);
        assertTrue(text.contains("<kml"));
        assertTrue(text.contains("长江西路"));
        assertTrue(text.contains("117.100000,31.200000"));
        assertTrue(text.contains("<Folder><name>道路</name>"));
    }

    @Test
    void parsesPostgisGeoJsonIncludingElevation() {
        Geometry geometry = Geometry.Parser.parse("{\"type\":\"Point\",\"coordinates\":[117.2,31.8,12]}");
        assertTrue(geometry instanceof Geometry.Point);
        assertEquals(31.8, ((Geometry.Point) geometry).lat());
        Geometry polygon = Geometry.Parser.parse("""
                {"type":"Polygon","coordinates":[[[0,0],[1,0],[1,1],[0,0]],[[0.2,0.2],[0.4,0.2],[0.4,0.4],[0.2,0.2]]]}
                """);
        assertTrue(polygon instanceof Geometry.Polygon);
        assertEquals(2, ((Geometry.Polygon) polygon).rings().size());
        assertFalse(((Geometry.Polygon) polygon).rings().get(0).hole());
        assertTrue(((Geometry.Polygon) polygon).rings().get(1).hole());
    }

    @Test
    void dbfTruncatesUtf8OnCharacterBoundary() {
        byte[] fitted = ShapefileArchive.DbfFields.fitText("一".repeat(80), 10);
        String text = new String(fitted, StandardCharsets.UTF_8).trim();
        assertEquals(3, text.codePointCount(0, text.length()));
        assertEquals(9, text.getBytes(StandardCharsets.UTF_8).length);
    }

    @Test
    void adminScopeExportsOnlyFeaturesInsideTheDivision() throws Exception {
        AdminUnit district = district();
        ListSource source = new ListSource(List.of(road(), building(), place(), office()), Map.of(district.id(), districtPolygon()));
        ExportService service = new ExportService(source, new AdminService(new MemoryAdmins(List.of(district, provinceUnit()))), 10);
        MockMvc adminMvc = MockMvcBuilders.standaloneSetup(new ExportController(service))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();

        byte[] body = adminMvc.perform(post("/api/v1/geo/export")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"regions":"anhui","layers":["highway","place"],"format":"geojson","scope":"admins",
                                 "admins":["anhui:relation:9001"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"aomap-anhui-admins1-highway-place.geojson\""))
                .andReturn().getResponse().getContentAsByteArray();
        JsonNode json = MAPPER.readTree(body);
        assertEquals(2, json.get("features").size());
        assertEquals("合肥", json.get("features").get(0).get("properties").get("name").asText());
        assertEquals("市政府", json.get("features").get(1).get("properties").get("name").asText());

        adminMvc.perform(get("/api/v1/geo/export/preview")
                        .param("regions", "anhui")
                        .param("layers", "highway,place")
                        .param("scope", "admins")
                        .param("admins", "anhui:relation:9001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scope").value("admins"))
                .andExpect(jsonPath("$.data.scopeLabel").value("庐阳区"))
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.admins[0].levelLabel").value("县"))
                .andExpect(jsonPath("$.data.bbox[0]").value(117.2));

        adminMvc.perform(get("/api/v1/geo/export/sample")
                        .param("regions", "anhui")
                        .param("layers", "place")
                        .param("scope", "admins")
                        .param("admins", "anhui:relation:9001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.returned").value(2))
                .andExpect(jsonPath("$.data.truncated").value(false))
                .andExpect(jsonPath("$.data.geojson.type").value("FeatureCollection"))
                .andExpect(jsonPath("$.data.geojson.features[0].properties.name").value("合肥"));

        ExportSample limited = new ExportService(source, new AdminService(new MemoryAdmins(List.of(district))), 1)
                .sample("anhui", "place", "admins", null, null, null, null, "anhui:relation:9001");
        assertEquals(1, limited.returned());
        assertTrue(limited.truncated());
        assertEquals(2, limited.total());

        adminMvc.perform(post("/api/v1/geo/export")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"regions":"anhui","layers":["highway"],"format":"geojson","scope":"admins",
                                 "admins":["anhui:relation:9001"]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("庐阳区")))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("没有可导出的道路")));

        adminMvc.perform(post("/api/v1/geo/export")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"regions":"anhui","layers":["highway"],"format":"geojson","scope":"admins"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("请选择市或县")));

        adminMvc.perform(post("/api/v1/geo/export")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"regions":"anhui","layers":["highway"],"format":"geojson","scope":"admins",
                                 "admins":["anhui:relation:1"]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("请选择市或县")));

        adminMvc.perform(post("/api/v1/geo/export")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"regions":"anhui","layers":["highway"],"format":"geojson","scope":"admins",
                                 "admins":["anhui:relation:404"]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("未知行政区")));
    }

    @Test
    void adminSqlUsesPlaceholdersAndIntersectsWithoutClipping() {
        List<Object> params = new ArrayList<>();
        ExportQuery query = ExportQuery.parse("anhui", "highway", "admins", null, null, null, null, "anhui:relation:9001,anhui:way:8");
        String sql = ExportSql.census(query, params);
        assertTrue(sql.startsWith("SELECT layer, COUNT(*)"), sql);
        assertFalse(sql.contains("9001"));
        assertFalse(sql.contains("anhui"));
        assertTrue(sql.contains("ST_Intersects(osm_feature.geom, admin.geom)"));
        assertFalse(sql.contains("ST_Intersection("));
        assertEquals(List.of("anhui", "highway", "anhui", "relation", 9001L, "way", 8L), params);
        List<Object> sampleParams = new ArrayList<>();
        String sample = ExportSql.sample(query, 200, sampleParams);
        assertTrue(sample.contains("ST_SimplifyPreserveTopology"), sample);
        assertTrue(sample.contains("ST_Dimension(geom) = 0"), sample);
        assertTrue(sample.contains(" FROM osm_feature WHERE"), sample);
        assertEquals(200, sampleParams.get(sampleParams.size() - 1));

        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> ExportQuery.parse("anhui", "highway", "admins", null, null, null, null, "zhejiang:relation:5"));
    }

    private static AdminUnit district() {
        return new AdminUnit(
                "anhui:relation:9001", "anhui", 9001, "relation", "7", "county", "庐阳区", null,
                117.2, 31.8, 117.4, 31.95, null
        );
    }

    private static AdminUnit provinceUnit() {
        return new AdminUnit(
                "anhui:relation:1", "anhui", 1, "relation", "4", "province", "安徽省", null,
                114.8, 29.4, 119.6, 34.6, null
        );
    }

    private static Geometry districtPolygon() {
        return new Geometry.Polygon(List.of(new Geometry.Ring(List.of(
                new Geometry.LonLat(117.2, 31.8),
                new Geometry.LonLat(117.4, 31.8),
                new Geometry.LonLat(117.4, 31.95),
                new Geometry.LonLat(117.2, 31.95),
                new Geometry.LonLat(117.2, 31.8)
        ), false)));
    }

    private static ExportFeature office() {
        return new ExportFeature(
                44, "node", "place", "city", "市政府", "anhui",
                Map.of("place", "city"),
                new Geometry.Point(117.3, 31.85)
        );
    }

    private static ExportFeature road() {
        return new ExportFeature(
                11, "way", "highway", "primary", "长江西路", "anhui",
                Map.of("highway", "primary", "name:zh", "长江西路"),
                new Geometry.Line(List.of(List.of(
                        new Geometry.LonLat(117.1, 31.2),
                        new Geometry.LonLat(117.4, 31.5)
                )))
        );
    }

    private static ExportFeature building() {
        return new ExportFeature(
                22, "way", "building", "yes", "政务中心", "anhui",
                Map.of("building", "yes"),
                new Geometry.Polygon(List.of(
                        new Geometry.Ring(List.of(
                                new Geometry.LonLat(117.2, 31.5),
                                new Geometry.LonLat(117.4, 31.5),
                                new Geometry.LonLat(117.4, 31.7),
                                new Geometry.LonLat(117.2, 31.7),
                                new Geometry.LonLat(117.2, 31.5)
                        ), false),
                        new Geometry.Ring(List.of(
                                new Geometry.LonLat(117.25, 31.55),
                                new Geometry.LonLat(117.25, 31.65),
                                new Geometry.LonLat(117.35, 31.65),
                                new Geometry.LonLat(117.35, 31.55),
                                new Geometry.LonLat(117.25, 31.55)
                        ), true)
                ))
        );
    }

    private static ExportFeature place() {
        return new ExportFeature(
                33, "node", "place", "city", "合肥", "anhui",
                Map.of("place", "city"),
                new Geometry.Point(117.28, 31.86)
        );
    }

    private static Map<String, byte[]> unzip(byte[] zip) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream input = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry entry;
            while ((entry = input.getNextEntry()) != null) {
                entries.put(entry.getName(), input.readAllBytes());
            }
        }
        return entries;
    }

    private static int readIntBE(byte[] bytes, int offset) {
        return ((bytes[offset] & 0xFF) << 24) | ((bytes[offset + 1] & 0xFF) << 16)
                | ((bytes[offset + 2] & 0xFF) << 8) | (bytes[offset + 3] & 0xFF);
    }

    private static int readIntLE(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFF) | ((bytes[offset + 1] & 0xFF) << 8)
                | ((bytes[offset + 2] & 0xFF) << 16) | ((bytes[offset + 3] & 0xFF) << 24);
    }

    private static double readDoubleLE(byte[] bytes, int offset) {
        return Double.longBitsToDouble(readLongLE(bytes, offset));
    }

    private static long readLongLE(byte[] bytes, int offset) {
        long value = 0;
        for (int i = 7; i >= 0; i--) {
            value = (value << 8) | (bytes[offset + i] & 0xFF);
        }
        return value;
    }

    private static List<String> dbfNames(byte[] dbf) {
        int headerLength = (dbf[8] & 0xFF) | ((dbf[9] & 0xFF) << 8);
        List<String> names = new ArrayList<>();
        for (int offset = 32; offset + 32 <= headerLength - 1; offset += 32) {
            int end = offset;
            while (end < offset + 11 && dbf[end] != 0) {
                end++;
            }
            names.add(new String(dbf, offset, end - offset, StandardCharsets.US_ASCII));
        }
        return names;
    }

    private static String dbfText(byte[] dbf, String field) {
        List<String> names = dbfNames(dbf);
        int index = names.indexOf(field);
        assertTrue(index >= 0, field);
        int headerLength = (dbf[8] & 0xFF) | ((dbf[9] & 0xFF) << 8);
        int recordLength = (dbf[10] & 0xFF) | ((dbf[11] & 0xFF) << 8);
        int offset = 1;
        for (int i = 0; i < index; i++) {
            offset += dbf[32 + i * 32 + 16] & 0xFF;
        }
        int width = dbf[32 + index * 32 + 16] & 0xFF;
        return new String(dbf, headerLength + offset, width, StandardCharsets.UTF_8).trim();
    }

    private static List<List<Geometry.LonLat>> readPolygonRings(byte[] shp) {
        int contentStart = 100 + 8;
        assertEquals(5, readIntLE(shp, contentStart));
        int numParts = readIntLE(shp, contentStart + 36);
        int numPoints = readIntLE(shp, contentStart + 40);
        int partsAt = contentStart + 44;
        int[] parts = new int[numParts];
        for (int i = 0; i < numParts; i++) {
            parts[i] = readIntLE(shp, partsAt + i * 4);
        }
        int pointsAt = partsAt + numParts * 4;
        List<Geometry.LonLat> points = new ArrayList<>();
        for (int i = 0; i < numPoints; i++) {
            points.add(new Geometry.LonLat(
                    readDoubleLE(shp, pointsAt + i * 16),
                    readDoubleLE(shp, pointsAt + i * 16 + 8)
            ));
        }
        List<List<Geometry.LonLat>> rings = new ArrayList<>();
        for (int i = 0; i < numParts; i++) {
            int from = parts[i];
            int to = i + 1 < numParts ? parts[i + 1] : numPoints;
            rings.add(points.subList(from, to));
        }
        return rings;
    }

    private static final class ListSource implements FeatureExportSource {
        private final List<ExportFeature> features;
        private final Map<String, Geometry> areas;

        private ListSource(List<ExportFeature> features) {
            this(features, Map.of());
        }

        private ListSource(List<ExportFeature> features, Map<String, Geometry> areas) {
            this.features = features;
            this.areas = areas;
        }

        @Override
        public ExportCensus census(ExportQuery query) {
            Map<String, Long> counts = new LinkedHashMap<>();
            for (ExportFeature feature : features) {
                if (matches(query, feature)) {
                    counts.merge(feature.layer(), 1L, Long::sum);
                }
            }
            return new ExportCensus(counts);
        }

        @Override
        public void forEach(ExportQuery query, int maxFeatures, ExportConsumer consumer) throws IOException {
            int sent = 0;
            for (ExportFeature feature : features) {
                if (!matches(query, feature)) {
                    continue;
                }
                if (sent >= maxFeatures) {
                    return;
                }
                consumer.accept(feature);
                sent++;
            }
        }

        private boolean matches(ExportQuery query, ExportFeature feature) {
            if (!query.layers().contains(feature.layer()) || !query.regions().contains(feature.regionCode())) {
                return false;
            }
            if (query.useAdmins() && !insideAdmin(query, feature)) {
                return false;
            }
            if (!query.useBbox()) {
                return true;
            }
            double[] box = envelope(feature.geometry());
            return box[0] <= query.maxLon() && box[2] >= query.minLon()
                    && box[1] <= query.maxLat() && box[3] >= query.minLat();
        }

        /** 测试替身用顶点落在区划面内判断相交。正式 SQL 用 ST_Intersects，并且不裁切。 */
        private boolean insideAdmin(ExportQuery query, ExportFeature feature) {
            for (AdminId id : query.admins()) {
                Geometry area = areas.get(id.text());
                if (area == null) {
                    continue;
                }
                for (Geometry.LonLat point : vertices(feature.geometry())) {
                    if (contains(area, point.lon(), point.lat())) {
                        return true;
                    }
                }
            }
            return false;
        }

        private List<Geometry.LonLat> vertices(Geometry geometry) {
            List<Geometry.LonLat> points = new ArrayList<>();
            collect(points, geometry);
            return points;
        }

        private void collect(List<Geometry.LonLat> points, Geometry geometry) {
            if (geometry instanceof Geometry.Point point) {
                points.add(new Geometry.LonLat(point.lon(), point.lat()));
            } else if (geometry instanceof Geometry.MultiPoint multi) {
                points.addAll(multi.points());
            } else if (geometry instanceof Geometry.Line line) {
                line.parts().forEach(points::addAll);
            } else if (geometry instanceof Geometry.Polygon polygon) {
                polygon.rings().forEach(ring -> points.addAll(ring.points()));
            } else if (geometry instanceof Geometry.Collection collection) {
                collection.parts().forEach(part -> collect(points, part));
            }
        }

        private boolean contains(Geometry geometry, double lon, double lat) {
            if (!(geometry instanceof Geometry.Polygon polygon)) {
                return false;
            }
            boolean inside = false;
            for (Geometry.Ring ring : polygon.rings()) {
                boolean hit = pointInRing(ring.points(), lon, lat);
                if (ring.hole()) {
                    if (hit) {
                        return false;
                    }
                } else if (hit) {
                    inside = true;
                }
            }
            return inside;
        }

        private boolean pointInRing(List<Geometry.LonLat> ring, double x, double y) {
            boolean inside = false;
            for (int i = 0, j = ring.size() - 1; i < ring.size(); j = i++) {
                double xi = ring.get(i).lon();
                double yi = ring.get(i).lat();
                double xj = ring.get(j).lon();
                double yj = ring.get(j).lat();
                boolean cross = (yi > y) != (yj > y)
                        && x < (xj - xi) * (y - yi) / ((yj - yi) == 0 ? 1e-12 : (yj - yi)) + xi;
                if (cross) {
                    inside = !inside;
                }
            }
            return inside;
        }

        private double[] envelope(Geometry geometry) {
            double[] box = new double[] {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
            expand(box, geometry);
            return box;
        }

        private void expand(double[] box, Geometry geometry) {
            if (geometry instanceof Geometry.Point point) {
                include(box, point.lon(), point.lat());
            } else if (geometry instanceof Geometry.MultiPoint multi) {
                multi.points().forEach(point -> include(box, point.lon(), point.lat()));
            } else if (geometry instanceof Geometry.Line line) {
                line.parts().forEach(part -> part.forEach(point -> include(box, point.lon(), point.lat())));
            } else if (geometry instanceof Geometry.Polygon polygon) {
                polygon.rings().forEach(ring -> ring.points().forEach(point -> include(box, point.lon(), point.lat())));
            } else if (geometry instanceof Geometry.Collection collection) {
                collection.parts().forEach(part -> expand(box, part));
            }
        }

        private void include(double[] box, double lon, double lat) {
            box[0] = Math.min(box[0], lon);
            box[1] = Math.min(box[1], lat);
            box[2] = Math.max(box[2], lon);
            box[3] = Math.max(box[3], lat);
        }
    }

    private static final class MemoryAdmins implements AdminSource {
        private final List<AdminUnit> units;

        private MemoryAdmins(List<AdminUnit> units) {
            this.units = units;
        }

        @Override
        public List<AdminUnit> list(List<String> regions) {
            return units.stream().filter(unit -> regions.contains(unit.region())).toList();
        }

        @Override
        public List<AdminUnit> find(List<String> regions, List<AdminId> ids) {
            List<String> wanted = ids.stream().map(AdminId::text).toList();
            return units.stream().filter(unit -> regions.contains(unit.region()) && wanted.contains(unit.id())).toList();
        }
    }
}

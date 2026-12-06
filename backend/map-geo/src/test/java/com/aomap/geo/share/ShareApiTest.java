package com.aomap.geo.share;

import com.aomap.common.geo.Layers;
import com.aomap.common.web.ApiExceptionHandler;
import com.aomap.geo.service.TileCache;
import com.aomap.geo.web.TileShareController;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ShareApiTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final byte[] TILE = new byte[] {10, 20, 30};

    private RecordingSource source;
    private ShareTileService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        source = new RecordingSource();
        service = new ShareTileService(source, SECRET, "", new TileCache(8, 60_000));
        mvc = MockMvcBuilders.standaloneSetup(new TileShareController(service))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    void createReturnsTileJsonAndPbfForTheSelectedLayers() throws Exception {
        MvcResult created = mvc.perform(post("/api/v1/geo/tiles/shares")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"regions":"anhui,zhejiang","layers":["highway","building"],"days":7}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.layers[0]").value("building"))
                .andExpect(jsonPath("$.data.layers[1]").value("highway"))
                .andExpect(jsonPath("$.data.layerDetails[0].label").value("建筑"))
                .andExpect(jsonPath("$.data.layerDetails[0].minzoom").value(13))
                .andExpect(jsonPath("$.data.scope").value("regions"))
                .andExpect(jsonPath("$.data.hasFeatures").value(true))
                .andExpect(jsonPath("$.data.crs").value("Web Mercator（EPSG:3857），源数据 WGS84（EPSG:4326）"))
                .andExpect(jsonPath("$.data.minzoom").value(0))
                .andExpect(jsonPath("$.data.maxzoom").value(16))
                .andExpect(jsonPath("$.data.bounds[0]").value(114.9))
                .andExpect(jsonPath("$.data.bounds[2]").value(119.6))
                .andReturn();
        JsonNode data = MAPPER.readTree(created.getResponse().getContentAsString()).get("data");
        Instant expires = Instant.parse(data.get("expiresAt").asText());
        assertTrue(expires.isAfter(Instant.now().plus(6, ChronoUnit.DAYS)));
        assertTrue(expires.isBefore(Instant.now().plus(8, ChronoUnit.DAYS)));
        String token = data.get("token").asText();
        assertTrue(data.get("tilejsonPath").asText().endsWith("/tilejson.json"));
        assertTrue(data.get("xyzTemplate").asText().endsWith("/{z}/{x}/{y}.pbf"));
        assertEquals(1, source.extentCalls);

        mvc.perform(get(data.get("tilejsonPath").asText())
                        .header("X-Forwarded-Proto", "https")
                        .header("X-Forwarded-Host", "gis.example.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tilejson").value("3.0.0"))
                .andExpect(jsonPath("$.scheme").value("xyz"))
                .andExpect(jsonPath("$.tiles[0]").value("https://gis.example.com/api/v1/tiles/shares/" + token + "/{z}/{x}/{y}.pbf"))
                .andExpect(jsonPath("$.vector_layers[0].id").value("building"))
                .andExpect(jsonPath("$.vector_layers[1].id").value("highway"))
                .andExpect(jsonPath("$.vector_layers[0].fields.osm_id").value("String"))
                .andExpect(jsonPath("$.attribution").value("© OpenStreetMap contributors"));

        mvc.perform(get("/api/v1/tiles/shares/" + token + "/8/10/20.pbf"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/vnd.mapbox-vector-tile"))
                .andExpect(content().bytes(TILE));
        assertArrayEquals(TILE, service.tile(token, 8, 10, 20));
        assertEquals(1, source.mvtCalls);
        assertEquals(List.of("building", "highway"), source.lastLayers);

        int calls = source.mvtCalls;
        mvc.perform(get("/api/v1/tiles/shares/" + token + "/17/0/0.pbf"))
                .andExpect(status().isOk())
                .andExpect(content().bytes(new byte[0]));
        assertEquals(calls, source.mvtCalls);
    }

    @Test
    void emptyOrUnknownSelectionDoesNotIssueAService() throws Exception {
        mvc.perform(post("/api/v1/geo/tiles/shares")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"regions":"anhui","layers":[]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请选择要分享的图层"));
        mvc.perform(post("/api/v1/geo/tiles/shares")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"regions":"anhui","layers":["roads"]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("未知图层")));
        mvc.perform(post("/api/v1/geo/tiles/shares")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"regions":"anhui","layers":["highway"],"scope":"bbox"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("视野范围无效"));
        mvc.perform(post("/api/v1/geo/tiles/shares")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"regions":"anhui","layers":["highway"],"days":0}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("有效期")));
        assertEquals(0, source.extentCalls);
        assertEquals(0, source.mvtCalls);
    }

    @Test
    void bboxScopeClipsAndSkipsExtent() throws Exception {
        mvc.perform(post("/api/v1/geo/tiles/shares")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"regions":"anhui","layers":["water","poi","highway"],"scope":"bbox",
                                 "minLon":117.1,"minLat":31.2,"maxLon":117.6,"maxLat":31.9,"days":30}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scope").value("bbox"))
                .andExpect(jsonPath("$.data.hasFeatures").value(true))
                .andExpect(jsonPath("$.data.layers[0]").value("water"))
                .andExpect(jsonPath("$.data.layers[1]").value("highway"))
                .andExpect(jsonPath("$.data.layers[2]").value("poi"))
                .andExpect(jsonPath("$.data.bounds[0]").value(117.1))
                .andExpect(jsonPath("$.data.bounds[3]").value(31.9));
        assertEquals(0, source.extentCalls);
    }

    @Test
    void unpublishedProvinceStillGetsAUsableDocument() throws Exception {
        source.extent = null;
        MvcResult created = mvc.perform(post("/api/v1/geo/tiles/shares")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"regions":"anhui","layers":["place"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hasFeatures").value(false))
                .andExpect(jsonPath("$.data.bounds[0]").value(114.88))
                .andExpect(jsonPath("$.data.bounds[3]").value(34.65))
                .andReturn();
        String path = MAPPER.readTree(created.getResponse().getContentAsString()).get("data").get("tilejsonPath").asText();
        mvc.perform(get(path))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vector_layers[0].id").value("place"))
                .andExpect(jsonPath("$.vector_layers[0].minzoom").value(0))
                .andExpect(jsonPath("$.bounds[0]").value(114.88));
    }

    @Test
    void badTokenIsUnauthorizedRatherThanAnEmptyTile() throws Exception {
        ShareSpec expired = new ShareSpec(List.of("anhui"), List.of("highway"), "regions", null,
                RegionBounds.union(List.of("anhui")), Instant.now().minusSeconds(30).getEpochSecond());
        String old = ShareTokens.sign(SECRET, expired);
        mvc.perform(get("/api/v1/tiles/shares/" + old + "/4/12/6.pbf"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("分享已过期"));
        mvc.perform(get("/api/v1/tiles/shares/not-a-token/tilejson.json"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("分享链接无效"));
        assertEquals(0, source.mvtCalls);
    }

    @Test
    void everyLayerCanBeSharedAndConfiguredBaseWins() throws Exception {
        String body = MAPPER.writeValueAsString(java.util.Map.of(
                "regions", "anhui",
                "layers", Layers.ORDER
        ));
        mvc.perform(post("/api/v1/geo/tiles/shares").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.layers.length()").value(9))
                .andExpect(jsonPath("$.data.layers[0]").value("landuse"))
                .andExpect(jsonPath("$.data.layers[8]").value("place"));

        ShareTileService fixed = new ShareTileService(source, SECRET, "https://maps.example.com/", new TileCache(4, 1_000));
        assertEquals("https://maps.example.com", fixed.publicBase(null, "http", "evil.example", "evil.example", "http", "localhost", 8082));
        assertThrows(IllegalArgumentException.class, () -> new ShareTileService(source, "short", "", new TileCache(2, 1_000)));
        assertThrows(IllegalArgumentException.class, () -> new ShareTileService(source, SECRET, "maps.example.com", new TileCache(2, 1_000)));
        assertFalse(fixed.publicBase(null, "https,http", "gis.example.com,proxy", null, "http", "localhost", 80).contains("evil"));
    }
}

class RecordingSource implements ShareTileSource {

    int extentCalls;
    int mvtCalls;
    double[] extent = new double[] {114.9, 29.4, 119.6, 34.6};
    List<String> lastLayers = List.of();

    @Override
    public byte[] mvt(ShareSpec spec, int z, int x, int y) {
        mvtCalls++;
        lastLayers = spec.layers();
        return new byte[] {10, 20, 30};
    }

    @Override
    public double[] extent(List<String> regions) {
        extentCalls++;
        return extent == null ? null : extent.clone();
    }
}

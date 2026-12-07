package com.aomap.geo.admin;

import com.aomap.common.web.ApiExceptionHandler;
import com.aomap.geo.web.AdminController;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminCatalogTest {

    @Test
    void catalogReturnsOnlyPublishedDivisionsAndSkipsMissingLevels() throws Exception {
        AdminService service = new AdminService(new MemoryAdmins(List.of(
                unit("anhui:relation:1", 1, "4", "province", "安徽省", null),
                unit("anhui:relation:2", 2, "6", "city", "合肥市", null),
                unit("anhui:relation:3", 3, "7", "county", "蜀山区", "anhui:relation:2"),
                unit("anhui:relation:9", 9, "7", "county", "悬空县", "anhui:relation:404")
        )));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new AdminController(service))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();

        mvc.perform(get("/api/v1/geo/admins").param("regions", "anhui"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.levels[0].code").value("province"))
                .andExpect(jsonPath("$.data.levels[0].available").value(true))
                .andExpect(jsonPath("$.data.levels[1].code").value("city"))
                .andExpect(jsonPath("$.data.levels[1].count").value(1))
                .andExpect(jsonPath("$.data.levels[2].code").value("county"))
                .andExpect(jsonPath("$.data.levels[2].adminLevels[0]").value("7"))
                .andExpect(jsonPath("$.data.units.length()").value(4));

        AdminCatalog catalog = service.catalog("anhui");
        AdminCatalog.UnitView hefei = catalog.units().stream().filter(unit -> unit.name().equals("合肥市")).findFirst().orElseThrow();
        AdminCatalog.UnitView shushan = catalog.units().stream().filter(unit -> unit.name().equals("蜀山区")).findFirst().orElseThrow();
        AdminCatalog.UnitView dangling = catalog.units().stream().filter(unit -> unit.name().equals("悬空县")).findFirst().orElseThrow();
        assertEquals("Polygon", hefei.geometry().get("type").asText());
        assertEquals("anhui:relation:2", shushan.parentId());
        assertNull(dangling.parentId());

        mvc.perform(get("/api/v1/geo/admins").param("regions", "zhejiang"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.levels[0].available").value(true))
                .andExpect(jsonPath("$.data.levels[0].count").value(0))
                .andExpect(jsonPath("$.data.levels[0].note").value(org.hamcrest.Matchers.containsString("没有省级区划面")))
                .andExpect(jsonPath("$.data.levels[1].available").value(false))
                .andExpect(jsonPath("$.data.levels[1].note").value(org.hamcrest.Matchers.containsString("admin_level 5")))
                .andExpect(jsonPath("$.data.levels[2].available").value(false))
                .andExpect(jsonPath("$.data.levels[2].note").value(org.hamcrest.Matchers.containsString("admin_level 8")))
                .andExpect(jsonPath("$.data.units.length()").value(0));

        mvc.perform(get("/api/v1/geo/admins"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("请选择省份")));
        mvc.perform(get("/api/v1/geo/admins").param("regions", "atlantis"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("未知省份")));
    }

    @Test
    void idsRejectUnknownTokensAndDuplicates() {
        assertEquals(1, AdminId.parseList("anhui:relation:5, anhui:relation:5").size());
        assertEquals("anhui:way:8", AdminId.parse(" anhui:way:8 ").text());
        assertThrows(IllegalArgumentException.class, () -> AdminId.parse("anhui:relation:0"));
        assertThrows(IllegalArgumentException.class, () -> AdminId.parse("anhui:site:3"));
        assertThrows(IllegalArgumentException.class, () -> AdminId.parse("not-a-province:relation:3"));
        AdminLevel city = AdminLevel.ofStored("6");
        assertEquals(AdminLevel.CITY, city);
        assertEquals(null, AdminLevel.ofStored("8"));
    }

    @Test
    void requireRejectsProvincePolygonsAndUnknownIds() {
        AdminService service = new AdminService(new MemoryAdmins(List.of(
                unit("anhui:relation:1", 1, "4", "province", "安徽省", null),
                unit("anhui:relation:2", 2, "6", "city", "合肥市", null)
        )));
        IllegalArgumentException province = assertThrows(IllegalArgumentException.class,
                () -> service.require(List.of("anhui"), List.of(AdminId.parse("anhui:relation:1"))));
        assertEquals(true, province.getMessage().contains("请选择市或县"));
        IllegalArgumentException missing = assertThrows(IllegalArgumentException.class,
                () -> service.require(List.of("anhui"), List.of(AdminId.parse("anhui:relation:9"))));
        assertEquals(true, missing.getMessage().contains("未知行政区"));
        assertEquals("合肥市", service.require(List.of("anhui"), List.of(AdminId.parse("anhui:relation:2"))).get(0).name());
    }

    private static AdminUnit unit(String id, long osmId, String adminLevel, String level, String name, String parentId) {
        return new AdminUnit(
                id, "anhui", osmId, "relation", adminLevel, level, name, parentId,
                117.0, 31.0, 118.0, 32.0,
                "{\"type\":\"Polygon\",\"coordinates\":[[[117,31],[118,31],[118,32],[117,32],[117,31]]]}"
        );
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

package com.aomap.ai.dialogue;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuleDialogueEngineTest {

    private final RuleDialogueEngine engine = new RuleDialogueEngine();

    @Test
    void fliesToHangzhouAndResetsToCurrentProvince() {
        DialoguePlan hangzhou = engine.plan("定位到杭州").orElseThrow();
        MapAction fly = hangzhou.actions().stream().filter(action -> "fly_to".equals(action.type())).findFirst().orElseThrow();
        assertEquals(120.155, fly.center().get(0), 0.01);
        assertEquals(30.274, fly.center().get(1), 0.01);
        assertEquals("zhejiang", fly.regionCode());
        assertTrue(hangzhou.reply().contains("浙江省"));
        DialoguePlan reset = engine.plan("重置地图", "zhejiang").orElseThrow();
        MapAction back = reset.actions().stream().filter(action -> "fly_to".equals(action.type())).findFirst().orElseThrow();
        assertEquals(120.20, back.center().get(0), 0.01);
        assertTrue(reset.reply().contains("浙江省"));
        DialoguePlan nationwide = engine.plan("重置地图").orElseThrow();
        MapAction overview = nationwide.actions().stream().filter(action -> "fly_to".equals(action.type())).findFirst().orElseThrow();
        assertEquals(104.195, overview.center().get(0), 0.01);
        assertTrue(nationwide.reply().contains("全国"));
    }

    @Test
    void fliesToHefei() {
        DialoguePlan plan = engine.plan("定位到合肥").orElseThrow();
        MapAction fly = plan.actions().stream().filter(action -> "fly_to".equals(action.type())).findFirst().orElseThrow();
        assertEquals(117.227, fly.center().get(0), 0.01);
        assertEquals(31.821, fly.center().get(1), 0.01);
        assertEquals("anhui", fly.regionCode());
    }

    @Test
    void filtersMotorways() {
        DialoguePlan plan = engine.plan("只显示高速公路").orElseThrow();
        MapAction action = plan.actions().get(0);
        assertEquals("only_layers", action.type());
        assertEquals("highway", action.layers().get(0));
        assertTrue(action.filters().get("highway").contains("motorway"));
    }

    @Test
    void showsRoadsAndHidesBuildings() {
        DialoguePlan show = engine.plan("显示道路").orElseThrow();
        assertEquals("show_layers", show.actions().get(0).type());
        assertEquals("highway", show.actions().get(0).layers().get(0));
        DialoguePlan hide = engine.plan("隐藏建筑").orElseThrow();
        assertEquals("hide_layers", hide.actions().get(0).type());
        assertEquals("building", hide.actions().get(0).layers().get(0));
    }

    @Test
    void switchesStyleAndRecolorsRoads() {
        DialoguePlan dark = engine.plan("切换深色风格").orElseThrow();
        assertEquals("set_style", dark.actions().get(0).type());
        assertEquals("dark", dark.actions().get(0).label());
        DialoguePlan imagery = engine.plan("切换影像风格").orElseThrow();
        assertEquals("imagery", imagery.actions().get(0).label());
        DialoguePlan color = engine.plan("把道路改成红色").orElseThrow();
        assertEquals("paint_layer", color.actions().get(0).type());
        assertEquals("highway", color.actions().get(0).layers().get(0));
        assertEquals("#dc2626", color.actions().get(0).label());
        DialoguePlan motorway = engine.plan("把高速公路改成蓝色").orElseThrow();
        assertTrue(motorway.actions().get(0).filters().get("highway").contains("motorway"));
        assertEquals("#2563eb", motorway.actions().get(0).label());
        DialoguePlan reset = engine.plan("恢复默认样式").orElseThrow();
        assertEquals("reset", reset.actions().get(0).label());
        assertTrue(engine.plan("显示道路").orElseThrow().actions().stream().noneMatch(action -> "set_style".equals(action.type())));
    }

    @Test
    void helpAndUnknown() {
        assertTrue(engine.plan("你能做什么").orElseThrow().reply().contains("显示道路"));
        assertTrue(engine.plan("今天天气怎么样").isEmpty());
    }

    @Test
    void asksWhenExportIsAmbiguousAndRunsAClearExport() {
        DialoguePlan vague = engine.plan("导出").orElseThrow();
        assertTrue(vague.actions().isEmpty());
        assertTrue(vague.choices().stream().anyMatch(item -> item.contains("GeoJSON")));

        DialoguePlan bbox = engine.plan("导出当前视野的 GeoJSON").orElseThrow();
        MapAction export = bbox.actions().stream().filter(action -> "export_data".equals(action.type())).findFirst().orElseThrow();
        assertEquals("geojson", export.args().get("format"));
        assertEquals("bbox", export.args().get("scope"));
        assertEquals("true", export.args().get("run"));
        assertTrue(bbox.actions().stream().anyMatch(action -> "open_dock".equals(action.type())));

        DialoguePlan city = engine.plan("按市导出合肥的道路为 KML").orElseThrow();
        MapAction admin = city.actions().stream().filter(action -> "export_data".equals(action.type())).findFirst().orElseThrow();
        assertEquals("kml", admin.args().get("format"));
        assertEquals("admins", admin.args().get("scope"));
        assertEquals("city", admin.args().get("adminLevel"));
        assertEquals("合肥", admin.args().get("adminNames"));
        assertEquals("anhui", admin.args().get("regions"));
        assertEquals("highway", admin.layers().get(0));
        assertTrue(city.actions().stream().anyMatch(action -> "fly_to".equals(action.type())));

        DialoguePlan province = engine.plan("导出安徽省的道路为 Shapefile").orElseThrow();
        MapAction regionExport = province.actions().stream().filter(action -> "export_data".equals(action.type())).findFirst().orElseThrow();
        assertEquals("shp", regionExport.args().get("format"));
        assertEquals("regions", regionExport.args().get("scope"));
        assertEquals("anhui", regionExport.args().get("regions"));
    }

    @Test
    void createsTileShareAndCopiesAddress() {
        DialoguePlan share = engine.plan("生成 30 天的道路矢量切片").orElseThrow();
        MapAction action = share.actions().stream().filter(item -> "tile_share".equals(item.type())).findFirst().orElseThrow();
        assertEquals("30", action.args().get("days"));
        assertEquals("true", action.args().get("run"));
        assertEquals("highway", action.args().get("layers"));
        DialoguePlan copy = engine.plan("复制 TileJSON").orElseThrow();
        MapAction copyAction = copy.actions().stream().filter(item -> "tile_share".equals(item.type())).findFirst().orElseThrow();
        assertEquals("false", copyAction.args().get("run"));
        assertEquals("tilejson", copyAction.args().get("copy"));
        DialoguePlan which = engine.plan("分享一下").orElseThrow();
        assertTrue(which.choices().size() >= 2);
    }

    @Test
    void drivesViewIngestAndLogin() {
        assertEquals("1", engine.plan("放大一点").orElseThrow().actions().get(0).args().get("delta"));
        assertEquals("layers", engine.plan("打开图层").orElseThrow().actions().get(0).args().get("panel"));
        DialoguePlan provinces = engine.plan("勾选安徽和浙江").orElseThrow();
        assertEquals("anhui,zhejiang", provinces.actions().get(0).args().get("codes"));
        DialoguePlan download = engine.plan("下载安徽省").orElseThrow();
        MapAction job = download.actions().stream().filter(action -> "ingest_job".equals(action.type())).findFirst().orElseThrow();
        assertEquals("start", job.args().get("op"));
        assertEquals("anhui", job.args().get("region"));
        assertEquals("sign_out", engine.plan("退出登录").orElseThrow().actions().get(0).type());
        assertTrue(engine.plan("切换风格").orElseThrow().choices().contains("切换深色风格"));
        assertEquals("imagery", engine.plan("换成卫星底图").orElseThrow().actions().get(0).args().get("id"));
        assertTrue(engine.plan("下载数据").orElseThrow().choices().stream().anyMatch(item -> item.contains("安徽")));
    }

    @Test
    void keepsLayerCommandsAwayFromPageActions() {
        DialoguePlan roads = engine.plan("显示道路").orElseThrow();
        assertEquals("show_layers", roads.actions().get(0).type());
        assertTrue(roads.actions().stream().noneMatch(action -> "export_data".equals(action.type()) || "open_dock".equals(action.type())));
        assertFalse(engine.plan("只显示高速公路").orElseThrow().actions().isEmpty());
    }
}

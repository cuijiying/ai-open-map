package com.aomap.ai.dialogue;

import com.aomap.common.geo.Layers;
import com.aomap.common.geo.Regions;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public class RuleDialogueEngine {

    public static final String HELP = """
            我可以帮你把页面上的操作做完。未配置模型时，直接说这些指令即可：
            · 显示道路 / 水系 / 建筑 / 铁路 / 土地利用 / 兴趣点 / 地名 / 行政区划
            · 只显示高速公路，或隐藏建筑
            · 定位到合肥、杭州、成都，或各省名称；放大、缩小、回到全国
            · 勾选安徽和浙江，或缩放到已选省份
            · 统计道路数量，查找大学，分析当前视野内的道路里程
            · 导出当前视野的 GeoJSON，或按市导出合肥的道路
            · 生成道路的矢量切片，复制 TileJSON
            · 下载安徽省的数据，预生成低缩放瓦片
            · 切换深色、影像、纸图或素底风格，把道路改成红色，关闭注记
            · 打开图层、数据或风格面板，保存项目，退出登录
            说得不清楚时我会先问一句。配置模型后也可以用自己的话。右下角麦克风可以语音输入。""";

    private static final List<String> DEFAULT_LAYERS = List.of("highway", "waterway", "water", "place", "boundary");

    private static final List<Place> PLACES = places();

    private static List<Place> places() {
        List<Place> places = new ArrayList<>();
        for (Regions.Region region : Regions.ALL) {
            places.add(new Place(region.name(), region.code(), region.lon(), region.lat(), region.zoom()));
            if (!region.shortName().equals(region.name())) {
                places.add(new Place(region.shortName(), region.code(), region.lon(), region.lat(), region.zoom()));
            }
            if (!region.capital().equals(region.shortName()) && !region.capital().equals(region.name())) {
                places.add(new Place(region.capital(), region.code(), region.capitalLon(), region.capitalLat(), 11));
            }
        }
        places.addAll(List.of(
            anhui("黄山市", 118.338, 29.715, 10),
            anhui("合肥市", 117.227, 31.821, 11),
            anhui("马鞍山", 118.508, 31.670, 11),
            anhui("淮南市", 117.000, 32.626, 11),
            anhui("淮北市", 116.798, 33.956, 11),
            anhui("铜陵市", 117.812, 30.945, 11),
            anhui("安庆市", 117.064, 30.544, 11),
            anhui("滁州市", 118.316, 32.304, 11),
            anhui("阜阳市", 115.814, 32.890, 11),
            anhui("宿州市", 116.964, 33.646, 11),
            anhui("六安市", 116.522, 31.736, 11),
            anhui("亳州市", 115.779, 33.845, 11),
            anhui("池州市", 117.491, 30.665, 11),
            anhui("宣城市", 118.759, 30.941, 11),
            anhui("蚌埠市", 117.389, 32.917, 11),
            anhui("芜湖市", 118.376, 31.326, 11),
            anhui("黄山", 118.167, 30.133, 11),
            anhui("合肥", 117.227, 31.821, 11),
            anhui("芜湖", 118.376, 31.326, 11),
            anhui("蚌埠", 117.389, 32.917, 11),
            anhui("淮南", 117.000, 32.626, 11),
            anhui("淮北", 116.798, 33.956, 11),
            anhui("铜陵", 117.812, 30.945, 11),
            anhui("安庆", 117.064, 30.544, 11),
            anhui("滁州", 118.316, 32.304, 11),
            anhui("阜阳", 115.814, 32.890, 11),
            anhui("宿州", 116.964, 33.646, 11),
            anhui("六安", 116.522, 31.736, 11),
            anhui("亳州", 115.779, 33.845, 11),
            anhui("池州", 117.491, 30.665, 11),
            anhui("宣城", 118.759, 30.941, 11),
            anhui("巢湖", 117.874, 31.598, 11),
            anhui("九华山", 117.803, 30.478, 12)
        ));
        return List.copyOf(places);
    }

    private static final List<LayerWord> LAYER_WORDS = List.of(
            new LayerWord(List.of("water", "waterway"), List.of("水系", "河流", "湖泊", "水体"), null),
            new LayerWord(List.of("highway"), List.of("高速公路", "高速路", "高速"), List.of("motorway", "motorway_link", "trunk", "trunk_link")),
            new LayerWord(List.of("highway"), List.of("主干道", "主干路", "主要道路"), List.of("motorway", "motorway_link", "trunk", "trunk_link", "primary", "primary_link")),
            new LayerWord(List.of("highway"), List.of("道路", "公路", "路网"), null),
            new LayerWord(List.of("railway"), List.of("铁路", "高铁"), null),
            new LayerWord(List.of("building"), List.of("建筑物", "建筑", "房屋"), null),
            new LayerWord(List.of("landuse"), List.of("土地利用", "用地"), null),
            new LayerWord(List.of("boundary"), List.of("行政区划", "行政区", "边界", "区划"), null),
            new LayerWord(List.of("poi"), List.of("兴趣点", "poi", "设施"), null),
            new LayerWord(List.of("place"), List.of("地名", "居民点"), null)
    );

    public Optional<DialoguePlan> plan(String raw) {
        return plan(raw, null);
    }

    public Optional<DialoguePlan> plan(String raw, String regionCode) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String text = raw.trim().toLowerCase(Locale.ROOT);
        if (containsAny(text, "帮助", "你能做什么", "怎么用", "有哪些指令")) {
            return Optional.of(new DialoguePlan(HELP, List.of(), List.of()));
        }
        Optional<DialoguePlan> style = stylePlan(text);
        if (style.isPresent()) {
            return style;
        }
        if (containsAny(text, "重置地图", "恢复默认")) {
            Optional<Regions.Region> current = Regions.find(regionCode);
            if (current.isEmpty()) {
                return Optional.of(new DialoguePlan("已恢复默认图层，并回到全国范围。", List.of(
                        action("only_layers", DEFAULT_LAYERS, null),
                        new MapAction("fly_to", null, null, List.of(Regions.OVERVIEW_LON, Regions.OVERVIEW_LAT), Regions.OVERVIEW_ZOOM, "全国", null, null),
                        action("clear_markers", null, null)
                ), List.of()));
            }
            Regions.Region region = current.get();
            return Optional.of(new DialoguePlan("已恢复默认图层，并回到" + region.name() + "。", List.of(
                    action("only_layers", DEFAULT_LAYERS, null),
                    new MapAction("fly_to", null, null, List.of(region.lon(), region.lat()), region.zoom(), region.name(), null, region.code()),
                    action("clear_markers", null, null)
            ), List.of()));
        }
        if (containsAny(text, "清除标记", "清空标记")) {
            return Optional.of(new DialoguePlan("已清除地图标记。", List.of(action("clear_markers", null, null)), List.of()));
        }
        Optional<DialoguePlan> page = pagePlan(text);
        if (page.isPresent()) {
            return page;
        }

        Place place = findPlace(text);
        LayerMatch layers = findLayers(text);
        if (containsAny(text, "统计", "有多少", "数量", "多少条", "多少个")) {
            return Optional.of(statsPlan(text, place, layers));
        }
        if (containsAny(text, "搜索", "查找", "找一下", "查询")) {
            String keyword = cleanup(text, layers, place);
            if (keyword.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(searchPlan(keyword, layers, place));
        }
        if (containsAny(text, "分析", "视野", "范围内", "当前范围")) {
            String layer = layers.layers().isEmpty() ? "highway" : layers.layers().get(0);
            String metric = text.contains("面积") ? "area" : text.contains("长度") || text.contains("里程") ? "length" : "count";
            return Optional.of(new DialoguePlan("正在统计当前视野。", List.of(), List.of(new FollowUp("analyze", layer, null, metric))));
        }
        if (place != null && containsAny(text, "定位", "飞到", "跳转", "前往", "去到", "看看", "放大到")) {
            return Optional.of(flyPlan(place, layers));
        }
        if (containsAny(text, "只显示", "只看", "仅显示", "只加载")) {
            if (layers.layers().isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(new DialoguePlan("已只显示" + labels(layers.layers()) + filterText(layers) + "。",
                    List.of(action("only_layers", layers.layers(), layers.filters())), List.of()));
        }
        if (containsAny(text, "隐藏", "关掉", "关闭")) {
            if (layers.layers().isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(new DialoguePlan("已隐藏" + labels(layers.layers()) + "。",
                    List.of(action("hide_layers", layers.layers(), null)), List.of()));
        }
        if (containsAny(text, "显示", "加载", "打开")) {
            if (layers.layers().isEmpty() && place == null) {
                return Optional.empty();
            }
            return Optional.of(showPlan(place, layers));
        }
        if (place != null && text.replace(place.name().toLowerCase(Locale.ROOT), "").isBlank()) {
            return Optional.of(flyPlan(place, new LayerMatch(List.of(), Map.of())));
        }
        return Optional.empty();
    }

    private DialoguePlan statsPlan(String text, Place place, LayerMatch layers) {
        List<MapAction> actions = new ArrayList<>();
        if (place != null) {
            actions.add(fly(place));
        }
        if (!layers.layers().isEmpty()) {
            actions.add(action("show_layers", layers.layers(), layers.filters()));
            return new DialoguePlan("正在统计" + labels(layers.layers()) + "。", actions,
                    List.of(new FollowUp("stats", layers.layers().get(0), null, null)));
        }
        String keyword = cleanup(text, layers, place);
        if (!keyword.isBlank()) {
            return searchPlan(keyword, layers, place);
        }
        return new DialoguePlan("正在统计各类数据。", actions, List.of(new FollowUp("layers", null, null, null)));
    }

    private DialoguePlan searchPlan(String keyword, LayerMatch layers, Place place) {
        List<MapAction> actions = new ArrayList<>();
        if (place != null) {
            actions.add(fly(place));
        }
        String layer = layers.layers().isEmpty() ? null : layers.layers().get(0);
        return new DialoguePlan("正在查找“" + keyword + "”。", actions, List.of(new FollowUp("search", layer, keyword, null)));
    }

    private DialoguePlan showPlan(Place place, LayerMatch layers) {
        List<MapAction> actions = new ArrayList<>();
        StringBuilder reply = new StringBuilder();
        if (!layers.layers().isEmpty()) {
            actions.add(action("show_layers", layers.layers(), layers.filters()));
            reply.append("已显示").append(labels(layers.layers())).append(filterText(layers));
        }
        if (place != null) {
            actions.add(fly(place));
            if (!reply.isEmpty()) {
                reply.append("，");
            }
            reply.append("已定位到").append(place.name()).append(regionHint(place));
        }
        reply.append("。");
        return new DialoguePlan(reply.toString(), actions, List.of());
    }

    private DialoguePlan flyPlan(Place place, LayerMatch layers) {
        List<MapAction> actions = new ArrayList<>();
        actions.add(fly(place));
        String extra = "";
        if (!layers.layers().isEmpty()) {
            actions.add(0, action("show_layers", layers.layers(), layers.filters()));
            extra = "，并显示" + labels(layers.layers());
        }
        return new DialoguePlan("已定位到" + place.name() + regionHint(place) + extra + "。", actions, List.of());
    }

    private Optional<DialoguePlan> stylePlan(String text) {
        if (text.contains("底图")) {
            return Optional.empty();
        }
        if (themeId(text) == null
                && containsAny(text, "风格", "主题", "配色")
                && containsAny(text, "切换", "换成", "改成", "改为")
                && !text.contains("面板")) {
            return Optional.of(DialoguePlan.ask("要换成哪种地图风格？", List.of(
                    "切换深色风格", "切换影像风格", "切换纸图风格", "切换浅色风格"
            )));
        }
        String theme = themeId(text);
        if (theme != null && containsAny(text, "风格", "样式", "主题", "底图", "配色", "切换", "换成", "改成", "改为", "调成", "打开", "显示", "使用", "地图")) {
            return Optional.of(new DialoguePlan("已切换为" + themeLabel(theme) + "。", List.of(
                    new MapAction("set_style", null, null, null, null, theme, null, null)
            ), List.of()));
        }
        if (containsAny(text, "风格", "样式", "主题", "配色") && containsAny(text, "默认", "重置", "恢复")) {
            return Optional.of(new DialoguePlan("已恢复浅色风格。", List.of(
                    new MapAction("set_style", null, null, null, null, "reset", null, null)
            ), List.of()));
        }
        if (containsAny(text, "改成", "换成", "改为", "调成", "设为", "变成")) {
            String color = colorOf(text);
            LayerMatch layers = findLayers(text);
            if (color != null && !layers.layers().isEmpty()) {
                return Optional.of(new DialoguePlan("已把" + labels(layers.layers()) + "调整为指定颜色。", List.of(
                        new MapAction("paint_layer", layers.layers(), layers.filters().isEmpty() ? null : layers.filters(), null, null, color, null, null)
                ), List.of()));
            }
        }
        return Optional.empty();
    }

    private static String themeId(String text) {
        if (containsAny(text, "卫星", "影像", "航拍")) {
            return "imagery";
        }
        if (containsAny(text, "纸图", "复古")) {
            return "paper";
        }
        if (containsAny(text, "素底", "素净", "无底图")) {
            return "plain";
        }
        if (containsAny(text, "深色", "黑夜", "夜间", "暗色")) {
            return "dark";
        }
        if (containsAny(text, "彩色", "航行")) {
            return "voyager";
        }
        if (containsAny(text, "浅色", "亮色")) {
            return "light";
        }
        return null;
    }

    private static String themeLabel(String theme) {
        return switch (theme) {
            case "dark" -> "深色风格";
            case "voyager" -> "彩色风格";
            case "paper" -> "纸图风格";
            case "imagery" -> "影像风格";
            case "plain" -> "素底风格";
            default -> "浅色风格";
        };
    }

    private static String colorOf(String text) {
        List<ColorWord> words = List.of(
                new ColorWord("深红", "#991b1b"),
                new ColorWord("红色", "#dc2626"),
                new ColorWord("橙色", "#ea580c"),
                new ColorWord("黄色", "#ca8a04"),
                new ColorWord("绿色", "#16a34a"),
                new ColorWord("青色", "#0891b2"),
                new ColorWord("蓝色", "#2563eb"),
                new ColorWord("紫色", "#7c3aed"),
                new ColorWord("粉色", "#db2777"),
                new ColorWord("棕色", "#92400e"),
                new ColorWord("灰色", "#6b7280"),
                new ColorWord("黑色", "#111827"),
                new ColorWord("白色", "#f8fafc"),
                new ColorWord("红", "#dc2626"),
                new ColorWord("橙", "#ea580c"),
                new ColorWord("黄", "#ca8a04"),
                new ColorWord("绿", "#16a34a"),
                new ColorWord("青", "#0891b2"),
                new ColorWord("蓝", "#2563eb"),
                new ColorWord("紫", "#7c3aed"),
                new ColorWord("粉", "#db2777"),
                new ColorWord("棕", "#92400e"),
                new ColorWord("灰", "#6b7280"),
                new ColorWord("黑", "#111827"),
                new ColorWord("白", "#f8fafc")
        );
        return words.stream()
                .sorted((a, b) -> Integer.compare(b.word().length(), a.word().length()))
                .filter(item -> text.contains(item.word()))
                .map(ColorWord::hex)
                .findFirst()
                .orElse(null);
    }

    private static MapAction action(String type, List<String> layers, Map<String, List<String>> filters) {
        return new MapAction(type, layers, filters == null || filters.isEmpty() ? null : filters, null, null, null, null, null);
    }

    private static MapAction fly(Place place) {
        return new MapAction("fly_to", null, null, List.of(place.lon(), place.lat()), place.zoom(), place.name(), null, place.regionCode());
    }

    private static String regionHint(Place place) {
        if (place.regionCode() == null || place.regionCode().isBlank()) {
            return "";
        }
        return "，地图包含" + Regions.require(place.regionCode()).name();
    }

    private static Place anhui(String name, double lon, double lat, double zoom) {
        return new Place(name, "anhui", lon, lat, zoom);
    }

    private static LayerMatch findLayers(String text) {
        String rest = text;
        List<String> layers = new ArrayList<>();
        Map<String, List<String>> filters = new LinkedHashMap<>();
        List<LayerWord> words = new ArrayList<>(LAYER_WORDS);
        words.sort((a, b) -> Integer.compare(longest(b), longest(a)));
        for (LayerWord word : words) {
            for (String token : word.tokens()) {
                if (rest.contains(token)) {
                    for (String layer : word.layers()) {
                        if (!layers.contains(layer)) {
                            layers.add(layer);
                        }
                    }
                    if (word.filter() != null && word.layers().size() == 1) {
                        filters.put(word.layers().get(0), word.filter());
                    }
                    rest = rest.replace(token, " ");
                    break;
                }
            }
        }
        return new LayerMatch(layers, filters);
    }

    private static Place findPlace(String text) {
        return PLACES.stream()
                .sorted((a, b) -> Integer.compare(b.name().length(), a.name().length()))
                .filter(place -> text.contains(place.name().toLowerCase(Locale.ROOT)))
                .findFirst()
                .orElse(null);
    }

    private static Place place(String name) {
        return PLACES.stream().filter(item -> item.name().equals(name)).findFirst().orElseThrow();
    }

    private static String cleanup(String text, LayerMatch layers, Place place) {
        String rest = text;
        for (String token : List.of("统计", "有多少", "数量", "多少条", "多少个", "搜索", "查找", "找一下", "查询",
                "显示", "加载", "打开", "请", "帮我", "一下", "的", "吗", "呢", "地图", "数据", "当前")) {
            rest = rest.replace(token, " ");
        }
        for (LayerWord word : LAYER_WORDS) {
            for (String token : word.tokens()) {
                rest = rest.replace(token, " ");
            }
        }
        if (place != null) {
            rest = rest.replace(place.name().toLowerCase(Locale.ROOT), " ");
        }
        return rest.replaceAll("\\s+", "").trim();
    }

    private static String labels(List<String> layers) {
        return String.join("、", layers.stream().map(Layers::label).toList());
    }

    private static String filterText(LayerMatch layers) {
        if (layers.filters().isEmpty()) {
            return "";
        }
        return "（已按类型过滤）";
    }

    private static boolean containsAny(String text, String... tokens) {
        for (String token : tokens) {
            if (text.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private static int longest(LayerWord word) {
        return word.tokens().stream().mapToInt(String::length).max().orElse(0);
    }

    private Optional<DialoguePlan> pagePlan(String text) {
        if (containsAny(text, "退出登录", "退出账号")) {
            return Optional.of(new DialoguePlan("正在退出登录。", List.of(command("sign_out", Map.of())), List.of()));
        }
        if (containsAny(text, "我要登录", "去登录", "请登录")) {
            return Optional.of(new DialoguePlan("如果登录已失效，我会打开登录页。", List.of(command("sign_in", Map.of())), List.of()));
        }
        if (containsAny(text, "打开模型", "模型配置", "配置模型", "模型设置")) {
            return Optional.of(new DialoguePlan("已打开模型配置。", List.of(command("open_models", Map.of())), List.of()));
        }
        Optional<DialoguePlan> project = projectPlan(text);
        if (project.isPresent()) {
            return project;
        }
        if (text.contains("导出")) {
            return Optional.of(exportPlan(text));
        }
        Optional<DialoguePlan> share = sharePlan(text);
        if (share.isPresent()) {
            return share;
        }
        Optional<DialoguePlan> ingest = ingestPlan(text);
        if (ingest.isPresent()) {
            return ingest;
        }
        Optional<DialoguePlan> view = viewPlan(text);
        if (view.isPresent()) {
            return view;
        }
        return Optional.empty();
    }

    private Optional<DialoguePlan> projectPlan(String text) {
        if (!text.contains("项目")) {
            return Optional.empty();
        }
        if (containsAny(text, "分享项目", "分享当前项目")) {
            return Optional.of(new DialoguePlan("正在生成项目分享链接。", List.of(
                    command("project", Map.of("op", "share"))
            ), List.of()));
        }
        if (text.contains("保存")) {
            String name = named(text);
            Map<String, String> args = new LinkedHashMap<>();
            args.put("op", "save");
            if (!name.isBlank()) {
                args.put("name", name);
            }
            String reply = name.isBlank() ? "正在保存当前项目。" : "正在把项目保存为「" + name + "」。";
            return Optional.of(new DialoguePlan(reply, List.of(command("project", args)), List.of()));
        }
        if (text.contains("打开") || text.contains("切换到")) {
            if (containsAny(text, "列表", "菜单") || text.replace("打开", "").replace("项目", "").isBlank()) {
                return Optional.of(new DialoguePlan("已打开项目列表。", List.of(command("project", Map.of("op", "open"))), List.of()));
            }
            String name = text.replace("打开", "").replace("切换到", "").replace("项目", "").trim();
            if (name.isBlank()) {
                return Optional.of(DialoguePlan.ask("要打开哪个项目？", List.of("打开项目列表")));
            }
            return Optional.of(new DialoguePlan("正在打开项目「" + name + "」。", List.of(
                    command("project", Map.of("op", "load", "name", name))
            ), List.of()));
        }
        return Optional.empty();
    }

    private DialoguePlan exportPlan(String text) {
        if (text.contains("框选") && exportFormat(text) == null) {
            return new DialoguePlan("请在地图上拖拽框选导出范围。", List.of(
                    command("open_dock", Map.of("panel", "data")),
                    command("export_data", Map.of("scope", "bbox", "draw", "true", "run", "false"))
            ), List.of());
        }
        if (containsAny(text, "打开导出", "导出面板")
                && exportFormat(text) == null
                && exportScope(text) == null
                && findLayers(text).layers().isEmpty()
                && mentionedProvinces(text).isEmpty()) {
            return new DialoguePlan("已打开导出。", List.of(command("open_dock", Map.of("panel", "data"))), List.of());
        }
        String format = exportFormat(text);
        String scope = exportScope(text);
        LayerMatch layers = findLayers(text);
        List<String> provinces = mentionedProvinces(text);
        Place place = findPlace(text);
        boolean city = place != null && isCity(place);
        if (scope == null && (text.contains("市县") || text.contains("按市") || text.contains("按县"))) {
            scope = "admins";
        }
        if (scope == null && city && (text.contains("市") || text.contains("县") || text.contains("区"))) {
            scope = "admins";
        }
        if (scope == null && !provinces.isEmpty() && !city) {
            scope = "regions";
        }
        if (format == null && scope == null && layers.layers().isEmpty() && provinces.isEmpty() && !city) {
            return DialoguePlan.ask("要按哪种方式和格式导出？", List.of(
                    "导出当前视野的 GeoJSON",
                    "导出已选省份的 Shapefile",
                    "按市导出合肥的道路为 KML"
            ));
        }
        if (format == null) {
            return DialoguePlan.ask("要用哪种格式导出？", List.of(
                    "导出为 GeoJSON",
                    "导出为 Shapefile",
                    "导出为 KML"
            ));
        }
        if (scope == null) {
            String label = formatLabel(format);
            return DialoguePlan.ask("导出哪一块范围？", List.of(
                    "导出当前视野的 " + label,
                    "导出已选省份的 " + label,
                    "按市县导出 " + label
            ));
        }
        Map<String, String> args = new LinkedHashMap<>();
        args.put("format", format);
        args.put("scope", scope);
        args.put("run", text.contains("框选") ? "false" : "true");
        if (!layers.layers().isEmpty()) {
            args.put("layers", String.join(",", layers.layers()));
        }
        if ("admins".equals(scope)) {
            args.put("adminLevel", adminLevel(text));
            String name = city ? place.name() : "";
            if (name.isBlank()) {
                return DialoguePlan.ask("要导出哪个市或县？", List.of(
                        "按市导出合肥的道路为 " + formatLabel(format),
                        "按县导出合肥的道路为 " + formatLabel(format)
                ));
            }
            args.put("adminNames", stripAdminSuffix(name));
            if (place.regionCode() != null) {
                args.put("regions", place.regionCode());
            }
        } else if (!provinces.isEmpty()) {
            args.put("regions", String.join(",", provinces));
        }
        if (text.contains("框选")) {
            args.put("draw", "true");
            args.put("scope", "bbox");
        }
        List<MapAction> actions = new ArrayList<>();
        actions.add(command("open_dock", Map.of("panel", "data")));
        if ("admins".equals(scope) && place != null && place.regionCode() != null) {
            actions.add(command("set_map_regions", Map.of("codes", place.regionCode(), "mode", "add")));
            actions.add(fly(place));
        } else if (provinces.size() == 1) {
            actions.add(command("set_map_regions", Map.of("codes", provinces.get(0), "mode", "replace")));
            Regions.Region region = Regions.require(provinces.get(0));
            actions.add(new MapAction("fly_to", null, null, List.of(region.lon(), region.lat()), region.zoom(), region.name(), null, region.code()));
        } else if (provinces.size() > 1) {
            actions.add(command("set_map_regions", Map.of("codes", String.join(",", provinces), "mode", "replace")));
            actions.add(command("fit_regions", Map.of()));
        }
        actions.add(new MapAction(
                "export_data",
                layers.layers().isEmpty() ? null : layers.layers(),
                layers.filters().isEmpty() ? null : layers.filters(),
                null, null, null, null, null,
                args
        ));
        if ("false".equals(args.get("run"))) {
            return new DialoguePlan("已打开导出。请在地图上拖拽框选范围。", actions, List.of());
        }
        String where = switch (scope) {
            case "bbox" -> "当前视野";
            case "admins" -> args.getOrDefault("adminNames", "市县");
            default -> provinces.isEmpty() ? "已选省份" : describeCodes(provinces);
        };
        String layerText = layers.layers().isEmpty() ? "当前可见图层" : labels(layers.layers());
        return new DialoguePlan("正在导出" + where + "的" + layerText + "，格式为 " + formatLabel(format) + "。", actions, List.of());
    }

    private Optional<DialoguePlan> sharePlan(String text) {
        boolean tile = containsAny(text, "切片", "矢量服务", "tilejson", "xyz");
        boolean bare = text.contains("分享") && !text.contains("项目") && !tile;
        if (bare) {
            return Optional.of(DialoguePlan.ask("要分享哪一种？", List.of(
                    "生成道路的矢量切片",
                    "复制 TileJSON",
                    "分享当前项目"
            )));
        }
        if (!tile) {
            return Optional.empty();
        }
        boolean copyOnly = text.contains("复制") && !containsAny(text, "生成", "创建", "签发");
        LayerMatch layers = findLayers(text);
        Map<String, String> args = new LinkedHashMap<>();
        args.put("scope", containsAny(text, "视野", "当前范围") ? "bbox" : "regions");
        args.put("days", text.contains("90") ? "90" : text.contains("30") ? "30" : "7");
        args.put("run", copyOnly ? "false" : "true");
        if (text.contains("复制") || copyOnly) {
            args.put("copy", text.contains("xyz") ? "xyz" : "tilejson");
        }
        if (!layers.layers().isEmpty()) {
            args.put("layers", String.join(",", layers.layers()));
        }
        String reply = copyOnly
                ? "正在复制矢量切片地址。"
                : "正在生成矢量切片地址，有效期 " + args.get("days") + " 天。";
        return Optional.of(new DialoguePlan(reply, List.of(
                command("open_dock", Map.of("panel", "data")),
                new MapAction("tile_share", layers.layers().isEmpty() ? null : layers.layers(), null, null, null, null, null, null, args)
        ), List.of()));
    }

    private Optional<DialoguePlan> ingestPlan(String text) {
        if (text.contains("预生成")) {
            return Optional.of(new DialoguePlan("正在预生成全国低缩放瓦片。", List.of(
                    command("open_dock", Map.of("panel", "data")),
                    command("ingest_job", Map.of("op", "prebuild"))
            ), List.of()));
        }
        if (containsAny(text, "测试连接", "测试下载源", "测试数据源")) {
            return Optional.of(new DialoguePlan("正在测试当前下载源。", List.of(
                    command("open_dock", Map.of("panel", "data")),
                    command("ingest_job", Map.of("op", "test"))
            ), List.of()));
        }
        if (text.contains("取消") && containsAny(text, "下载", "入库", "任务")) {
            return Optional.of(new DialoguePlan("正在取消当前入库任务。", List.of(
                    command("ingest_job", Map.of("op", "cancel"))
            ), List.of()));
        }
        if (text.contains("重试") && containsAny(text, "下载", "入库", "任务")) {
            return Optional.of(new DialoguePlan("正在按原省份和下载源重试。", List.of(
                    command("ingest_job", Map.of("op", "retry"))
            ), List.of()));
        }
        if ((containsAny(text, "geofabrik", "法国源", "osm france")) && containsAny(text, "换", "改用", "使用")) {
            String source = text.contains("geofabrik") ? "geofabrik" : "osm-france";
            return Optional.of(new DialoguePlan("已切换下载源。", List.of(
                    command("open_dock", Map.of("panel", "data")),
                    command("ingest_job", Map.of("op", "source", "source", source))
            ), List.of()));
        }
        if ((text.contains("下载") || (text.contains("入库") && !text.contains("打开"))) && !text.contains("导出")) {
            List<String> provinces = mentionedProvinces(text);
            if (provinces.isEmpty()) {
                return Optional.of(DialoguePlan.ask("要下载哪个省的数据？", List.of("下载安徽省", "下载浙江省")));
            }
            Map<String, String> args = new LinkedHashMap<>();
            args.put("op", "start");
            args.put("region", provinces.get(0));
            if (text.contains("geofabrik")) {
                args.put("source", "geofabrik");
            } else if (text.contains("france") || text.contains("法国")) {
                args.put("source", "osm-france");
            }
            Regions.Region region = Regions.require(provinces.get(0));
            return Optional.of(new DialoguePlan("正在把" + region.name() + "加入下载队列。", List.of(
                    command("open_dock", Map.of("panel", "data")),
                    command("set_map_regions", Map.of("codes", region.code(), "mode", "add")),
                    new MapAction("fly_to", null, null, List.of(region.lon(), region.lat()), region.zoom(), region.name(), null, region.code()),
                    command("ingest_job", args)
            ), List.of()));
        }
        return Optional.empty();
    }

    private Optional<DialoguePlan> viewPlan(String text) {
        Place place = findPlace(text);
        if (place == null && containsAny(text, "放大", "拉近") && !text.contains("导出")) {
            String delta = containsAny(text, "很多", "两级") ? "2" : "1";
            return Optional.of(new DialoguePlan("地图已放大。", List.of(command("zoom", Map.of("delta", delta))), List.of()));
        }
        if (place == null && containsAny(text, "缩小", "拉远")) {
            String delta = containsAny(text, "很多", "两级") ? "-2" : "-1";
            return Optional.of(new DialoguePlan("地图已缩小。", List.of(command("zoom", Map.of("delta", delta))), List.of()));
        }
        if (containsAny(text, "回到全国", "看全国", "全国范围", "缩放到全国")) {
            return Optional.of(new DialoguePlan("已回到全国范围。", List.of(
                    new MapAction("fly_to", null, null, List.of(Regions.OVERVIEW_LON, Regions.OVERVIEW_LAT), Regions.OVERVIEW_ZOOM, "全国", null, null)
            ), List.of()));
        }
        if (containsAny(text, "适配省份", "看全所选", "缩放到已选", "缩放至省份", "看全这些省")) {
            return Optional.of(new DialoguePlan("已缩放到已选省份。", List.of(command("fit_regions", Map.of())), List.of()));
        }
        if (containsAny(text, "关闭侧栏", "收起面板", "关闭面板")) {
            return Optional.of(new DialoguePlan("已关闭侧栏。", List.of(command("close_dock", Map.of())), List.of()));
        }
        if (containsAny(text, "收起助手", "关闭助手")) {
            return Optional.of(new DialoguePlan("已收起助手。", List.of(command("close_assistant", Map.of())), List.of()));
        }
        LayerMatch layers = findLayers(text);
        if (layers.layers().isEmpty() && containsAny(text, "图层面板", "打开图层")) {
            return Optional.of(new DialoguePlan("已打开图层面板。", List.of(command("open_dock", Map.of("panel", "layers"))), List.of()));
        }
        if (containsAny(text, "数据面板", "打开数据", "打开入库", "打开导出")) {
            return Optional.of(new DialoguePlan("已打开数据面板。", List.of(command("open_dock", Map.of("panel", "data"))), List.of()));
        }
        if (containsAny(text, "风格面板", "打开风格")) {
            return Optional.of(new DialoguePlan("已打开风格面板。", List.of(command("open_dock", Map.of("panel", "style"))), List.of()));
        }
        if (text.contains("注记") && containsAny(text, "关闭", "隐藏", "关掉")) {
            return Optional.of(new DialoguePlan("已关闭注记。", List.of(command("set_labels", Map.of("on", "false"))), List.of()));
        }
        if (text.contains("注记") && containsAny(text, "打开", "显示")) {
            return Optional.of(new DialoguePlan("已打开注记。", List.of(command("set_labels", Map.of("on", "true"))), List.of()));
        }
        if (text.contains("线宽")) {
            String width = widthOf(text);
            if (width == null) {
                return Optional.of(DialoguePlan.ask("线宽要调到多少？", List.of("线宽调到 1.5", "线宽调粗", "线宽调细")));
            }
            return Optional.of(new DialoguePlan("已把线宽调到 " + width + " 倍。", List.of(command("set_width", Map.of("value", width))), List.of()));
        }
        if (text.contains("底图")) {
            String basemap = basemapOf(text);
            if (basemap == null) {
                return Optional.of(DialoguePlan.ask("要换成哪种底图？", List.of("换成卫星底图", "换成浅色底图", "换成无底图")));
            }
            return Optional.of(new DialoguePlan("已切换底图。", List.of(command("set_basemap", Map.of("id", basemap))), List.of()));
        }
        if (text.contains("透明")) {
            String key = text.contains("建筑") ? "buildingOpacity" : containsAny(text, "用地", "土地") ? "landuseOpacity" : containsAny(text, "水面", "水系", "水体") ? "waterOpacity" : null;
            if (key == null) {
                return Optional.of(DialoguePlan.ask("要调整哪一层的透明度？", List.of("水面透明度 0.5", "建筑透明度 0.6", "用地透明度 0.4")));
            }
            String value = opacityOf(text);
            return Optional.of(new DialoguePlan("已调整透明度。", List.of(command("set_opacity", Map.of("key", key, "value", value))), List.of()));
        }
        List<String> provinces = mentionedProvinces(text);
        if (containsAny(text, "清空省份", "取消所有省份", "不选省份")) {
            return Optional.of(new DialoguePlan("已取消地图上的省份。", List.of(
                    command("set_map_regions", Map.of("codes", "", "mode", "replace"))
            ), List.of()));
        }
        if (!provinces.isEmpty() && layers.layers().isEmpty() && containsAny(text, "勾选", "同时显示", "地图上显示", "地图显示", "只看")) {
            String reply = provinces.size() == 1
                    ? "已在地图上勾选" + Regions.require(provinces.get(0)).name() + "。"
                    : "已在地图上勾选" + describeCodes(provinces) + "。";
            List<MapAction> actions = new ArrayList<>();
            actions.add(command("set_map_regions", Map.of("codes", String.join(",", provinces), "mode", "replace")));
            if (provinces.size() == 1) {
                Regions.Region region = Regions.require(provinces.get(0));
                actions.add(new MapAction("fly_to", null, null, List.of(region.lon(), region.lat()), region.zoom(), region.name(), null, region.code()));
            } else {
                actions.add(command("fit_regions", Map.of()));
            }
            return Optional.of(new DialoguePlan(reply, actions, List.of()));
        }
        if (text.contains("框选") && containsAny(text, "范围", "导出", "视野")) {
            return Optional.of(new DialoguePlan("请在地图上拖拽框选范围。", List.of(
                    command("open_dock", Map.of("panel", "data")),
                    command("export_data", Map.of("scope", "bbox", "draw", "true", "run", "false"))
            ), List.of()));
        }
        return Optional.empty();
    }

    private static String named(String text) {
        String rest = text;
        for (String token : List.of("把项目", "项目", "保存为", "命名为", "叫做", "叫", "保存", "当前", "一下", "帮我")) {
            rest = rest.replace(token, " ");
        }
        return rest.replaceAll("\\s+", "").trim();
    }

    private static String exportFormat(String text) {
        if (containsAny(text, "shapefile", "shp")) {
            return "shp";
        }
        if (text.contains("kml")) {
            return "kml";
        }
        if (containsAny(text, "geojson", "json")) {
            return "geojson";
        }
        return null;
    }

    private static String formatLabel(String format) {
        return switch (format) {
            case "shp" -> "Shapefile";
            case "kml" -> "KML";
            default -> "GeoJSON";
        };
    }

    private static String exportScope(String text) {
        if (containsAny(text, "当前视野", "这个视野", "屏幕", "视野内", "框选")) {
            return "bbox";
        }
        if (containsAny(text, "已选省份", "这些省", "全省", "整个省", "所选省")) {
            return "regions";
        }
        if (containsAny(text, "市县", "按市", "按县", "县域")) {
            return "admins";
        }
        return null;
    }

    private static String adminLevel(String text) {
        if (text.contains("市县")) {
            return "all";
        }
        if (text.contains("县") && !text.contains("市")) {
            return "county";
        }
        if (text.contains("市") && !text.contains("县")) {
            return "city";
        }
        return "all";
    }

    private static String stripAdminSuffix(String name) {
        if (name.endsWith("市") || name.endsWith("县") || name.endsWith("区")) {
            return name.substring(0, name.length() - 1);
        }
        return name;
    }

    private static boolean isCity(Place place) {
        return Regions.find(place.regionCode())
                .map(region -> !place.name().equals(region.name()) && !place.name().equals(region.shortName()))
                .orElse(true);
    }

    private static List<String> mentionedProvinces(String text) {
        List<int[]> hits = new ArrayList<>();
        int index = 0;
        for (Regions.Region region : Regions.ALL) {
            String name = region.name().toLowerCase(Locale.ROOT);
            String shortName = region.shortName().toLowerCase(Locale.ROOT);
            int at = text.indexOf(name);
            int shortAt = shortName.equals(name) ? -1 : text.indexOf(shortName);
            if (at < 0 || (shortAt >= 0 && shortAt < at)) {
                at = shortAt;
            }
            if (at >= 0) {
                hits.add(new int[]{at, index});
            }
            index++;
        }
        hits.sort((a, b) -> Integer.compare(a[0], b[0]));
        Set<String> codes = new LinkedHashSet<>();
        for (int[] hit : hits) {
            codes.add(Regions.ALL.get(hit[1]).code());
        }
        return List.copyOf(codes);
    }

    private static String describeCodes(List<String> codes) {
        return Regions.describe(codes);
    }

    private static String widthOf(String text) {
        if (text.contains("调粗") || text.contains("加粗")) {
            return "1.6";
        }
        if (text.contains("调细") || text.contains("变细")) {
            return "0.7";
        }
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)?)").matcher(text);
        if (matcher.find()) {
            double value = Double.parseDouble(matcher.group(1));
            if (value >= 0.6 && value <= 2) {
                return matcher.group(1);
            }
        }
        return null;
    }

    private static String opacityOf(String text) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("(0\\.\\d+|1(?:\\.0+)?)").matcher(text);
        if (matcher.find()) {
            return matcher.group(1);
        }
        if (containsAny(text, "更透明", "淡一点", "透明一点")) {
            return "0.45";
        }
        return "0.7";
    }

    private static String basemapOf(String text) {
        if (containsAny(text, "无底图", "不要底图", "关掉底图")) {
            return "none";
        }
        if (containsAny(text, "卫星", "影像")) {
            return "imagery";
        }
        if (containsAny(text, "彩色", "航行")) {
            return "voyager";
        }
        if (containsAny(text, "深色", "暗色")) {
            return "dark";
        }
        if (containsAny(text, "浅色", "亮色")) {
            return "light";
        }
        return null;
    }

    private static MapAction command(String type, Map<String, String> args) {
        return new MapAction(type, null, null, null, null, null, null, null, args.isEmpty() ? null : args);
    }

    private record Place(String name, String regionCode, double lon, double lat, double zoom) {
    }

    private record LayerWord(List<String> layers, List<String> tokens, List<String> filter) {
    }

    private record LayerMatch(List<String> layers, Map<String, List<String>> filters) {
    }

    private record ColorWord(String word, String hex) {
    }
}

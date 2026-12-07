package com.aomap.geo.share;

import com.aomap.common.geo.Layers;
import com.aomap.common.geo.Regions;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** TileJSON 3.0。tiles 必须是客户端能直接请求的绝对地址。 */
public record TileJsonDocument(
        String tilejson,
        String name,
        String description,
        String attribution,
        String scheme,
        List<String> tiles,
        int minzoom,
        int maxzoom,
        double[] bounds,
        double[] center,
        List<VectorLayer> vector_layers
) {

    public record VectorLayer(String id, String description, int minzoom, int maxzoom, Map<String, String> fields) {
    }

    public static TileJsonDocument of(ShareSpec spec, String tileUrl) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("name", "String");
        fields.put("subtype", "String");
        fields.put("layer", "String");
        fields.put("region", "String");
        fields.put("osm_id", "String");
        List<VectorLayer> layers = new ArrayList<>();
        for (String layer : spec.layers()) {
            layers.add(new VectorLayer(layer, Layers.label(layer), ShareTileSql.minZoom(layer), ShareSpec.MAX_ZOOM, fields));
        }
        double[] bounds = spec.bounds();
        double span = Math.max(bounds[2] - bounds[0], bounds[3] - bounds[1]);
        double zoom = span > 20 ? 5 : span > 8 ? 6 : span > 3 ? 8 : span > 1 ? 10 : 12;
        String where = Regions.describe(spec.regions());
        String names = String.join("、", spec.layers().stream().map(Layers::label).toList());
        String scopeNote = spec.clipToBbox() ? "只包含签发时视野内的要素。" : "包含这些省已发布的要素。";
        String description = names + "。" + where + "。" + scopeNote
                + "切片坐标系为 Web Mercator（EPSG:3857），源数据为 WGS84（EPSG:4326）。";
        String name = spec.regions().size() > 3
                ? "开放地图矢量切片（" + spec.regions().size() + " 个省）"
                : "开放地图 · " + where;
        return new TileJsonDocument(
                "3.0.0",
                name,
                description,
                "© OpenStreetMap contributors",
                "xyz",
                List.of(tileUrl),
                ShareSpec.MIN_ZOOM,
                ShareSpec.MAX_ZOOM,
                bounds.clone(),
                new double[] {(bounds[0] + bounds[2]) / 2.0, (bounds[1] + bounds[3]) / 2.0, zoom},
                List.copyOf(layers)
        );
    }
}

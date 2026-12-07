package com.aomap.geo.share;

import com.aomap.common.geo.Layers;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

public record ShareLink(
        String token,
        String expiresAt,
        String tilejsonPath,
        String xyzTemplate,
        List<String> layers,
        List<LayerInfo> layerDetails,
        List<String> regions,
        String scope,
        double[] bounds,
        int minzoom,
        int maxzoom,
        String crs,
        boolean hasFeatures
) {

    public record LayerInfo(String id, String label, int minzoom, int maxzoom) {
    }

    public static ShareLink of(String token, ShareSpec spec, boolean hasFeatures) {
        List<LayerInfo> details = spec.layers().stream()
                .map(id -> new LayerInfo(id, Layers.label(id), ShareTileSql.minZoom(id), ShareSpec.MAX_ZOOM))
                .toList();
        return new ShareLink(
                token,
                OffsetDateTime.ofInstant(Instant.ofEpochSecond(spec.expiresAt()), ZoneOffset.UTC).toString(),
                tilejsonPath(token),
                xyzTemplate(token),
                spec.layers(),
                details,
                spec.regions(),
                spec.scope(),
                spec.bounds().clone(),
                ShareSpec.MIN_ZOOM,
                ShareSpec.MAX_ZOOM,
                "Web Mercator（EPSG:3857），源数据 WGS84（EPSG:4326）",
                hasFeatures
        );
    }

    public static String tilejsonPath(String token) {
        return "/api/v1/tiles/shares/" + token + "/tilejson.json";
    }

    public static String xyzTemplate(String token) {
        return "/api/v1/tiles/shares/" + token + "/{z}/{x}/{y}.pbf";
    }
}

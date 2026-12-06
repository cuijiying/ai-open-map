package com.aomap.geo.share;

import com.aomap.common.geo.Layers;
import com.aomap.common.geo.Regions;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 一份已校验的切片分享。图层和省份都经过白名单，范围要么是这些省，要么是一个 WGS84 矩形。
 */
public record ShareSpec(
        List<String> regions,
        List<String> layers,
        String scope,
        double[] bbox,
        double[] bounds,
        long expiresAt
) {

    public static final int DEFAULT_DAYS = 7;
    public static final int MAX_DAYS = 90;
    public static final int MIN_ZOOM = 0;
    public static final int MAX_ZOOM = 16;

    public ShareSpec {
        LinkedHashSet<String> canonicalRegions = new LinkedHashSet<>();
        if (regions != null) {
            for (String code : regions) {
                if (code == null || code.isBlank()) {
                    throw new IllegalArgumentException("请选择省份");
                }
                canonicalRegions.add(Regions.require(code).code());
            }
        }
        if (canonicalRegions.isEmpty()) {
            throw new IllegalArgumentException("请选择省份");
        }
        regions = List.copyOf(canonicalRegions);

        LinkedHashSet<String> canonicalLayers = new LinkedHashSet<>();
        if (layers != null) {
            for (String layer : layers) {
                if (layer == null || layer.isBlank()) {
                    throw new IllegalArgumentException("请选择要分享的图层");
                }
                if (!Layers.known(layer) || !layer.matches("[a-z]+")) {
                    throw new IllegalArgumentException("未知图层: " + layer);
                }
                canonicalLayers.add(layer);
            }
        }
        if (canonicalLayers.isEmpty()) {
            throw new IllegalArgumentException("请选择要分享的图层");
        }
        layers = List.copyOf(canonicalLayers);

        if (!"regions".equals(scope) && !"bbox".equals(scope)) {
            throw new IllegalArgumentException("未知范围: " + scope + "。可选 regions（已选省份）或 bbox（当前视野）");
        }
        bbox = bbox == null ? null : bbox.clone();
        if ("bbox".equals(scope)) {
            checkBox(bbox, "视野范围无效");
        } else if (bbox != null) {
            throw new IllegalArgumentException("视野范围无效");
        }
        bounds = bounds == null ? null : bounds.clone();
        checkBox(bounds, "服务范围无效");
        if (expiresAt <= 0) {
            throw new IllegalArgumentException("有效期无效");
        }
    }

    public boolean clipToBbox() {
        return "bbox".equals(scope);
    }

    public static int daysOf(Integer days) {
        int value = days == null ? DEFAULT_DAYS : days;
        if (value < 1 || value > MAX_DAYS) {
            throw new IllegalArgumentException("有效期须在 1 到 " + MAX_DAYS + " 天之间");
        }
        return value;
    }

    public static String scopeOf(String raw) {
        if (raw == null || raw.isBlank() || "regions".equalsIgnoreCase(raw.trim())) {
            return "regions";
        }
        if ("bbox".equalsIgnoreCase(raw.trim())) {
            return "bbox";
        }
        throw new IllegalArgumentException("未知范围: " + raw + "。可选 regions（已选省份）或 bbox（当前视野）");
    }

    /** 空选择直接拒绝，避免签发一个没有任何图层的服务。 */
    public static List<String> layersOf(Collection<String> raw) {
        if (raw == null || raw.isEmpty()) {
            throw new IllegalArgumentException("请选择要分享的图层");
        }
        LinkedHashSet<String> chosen = new LinkedHashSet<>();
        for (String item : raw) {
            if (item == null || item.isBlank()) {
                continue;
            }
            for (String part : item.split(",")) {
                String token = part.trim();
                if (token.isEmpty()) {
                    continue;
                }
                if (!Layers.known(token)) {
                    throw new IllegalArgumentException("未知图层: " + token);
                }
                chosen.add(token);
            }
        }
        if (chosen.isEmpty()) {
            throw new IllegalArgumentException("请选择要分享的图层");
        }
        List<String> ordered = new ArrayList<>();
        for (String layer : Layers.ORDER) {
            if (chosen.contains(layer)) {
                ordered.add(layer);
            }
        }
        return List.copyOf(ordered);
    }

    public static double[] boxOf(Double minLon, Double minLat, Double maxLon, Double maxLat) {
        if (minLon == null || minLat == null || maxLon == null || maxLat == null) {
            throw new IllegalArgumentException("视野范围无效");
        }
        double[] box = new double[] {minLon, minLat, maxLon, maxLat};
        checkBox(box, "视野范围无效");
        return box;
    }

    static void checkBox(double[] box, String message) {
        if (box == null || box.length != 4
                || !finite(box[0]) || !finite(box[1]) || !finite(box[2]) || !finite(box[3])
                || !(box[0] < box[2]) || !(box[1] < box[3])
                || box[0] < -180 || box[2] > 180 || box[1] < -90 || box[3] > 90) {
            throw new IllegalArgumentException(message);
        }
    }

    private static boolean finite(double value) {
        return Double.isFinite(value);
    }
}

package com.aomap.geo.export;

import com.aomap.common.geo.Layers;
import com.aomap.common.geo.Regions;
import com.aomap.geo.admin.AdminId;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public record ExportQuery(
        List<String> regions,
        List<String> layers,
        ExportScope scope,
        double minLon,
        double minLat,
        double maxLon,
        double maxLat,
        List<AdminId> admins
) {

    public ExportQuery {
        admins = admins == null ? List.of() : List.copyOf(admins);
    }

    public boolean useBbox() {
        return scope == ExportScope.BBOX;
    }

    public boolean useAdmins() {
        return scope == ExportScope.ADMINS;
    }

    public static ExportQuery parse(String regions, String layers, String scope,
                                    Double minLon, Double minLat, Double maxLon, Double maxLat) {
        return parse(regions, layers == null ? List.of() : List.of(layers), scope, minLon, minLat, maxLon, maxLat, null);
    }

    public static ExportQuery parse(String regions, Collection<String> layers, String scope,
                                    Double minLon, Double minLat, Double maxLon, Double maxLat) {
        return parse(regions, layers, scope, minLon, minLat, maxLon, maxLat, null);
    }

    public static ExportQuery parse(String regions, String layers, String scope,
                                    Double minLon, Double minLat, Double maxLon, Double maxLat, String admins) {
        return parse(regions, layers == null ? List.of() : List.of(layers), scope, minLon, minLat, maxLon, maxLat, admins);
    }

    public static ExportQuery parse(String regions, Collection<String> layers, String scope,
                                    Double minLon, Double minLat, Double maxLon, Double maxLat, String admins) {
        List<String> codes = Regions.requireCodes(regions);
        List<String> wanted = normalizeLayers(layers);
        ExportScope parsed = ExportScope.parse(scope);
        if (parsed == ExportScope.REGIONS) {
            return new ExportQuery(codes, wanted, parsed, Double.NaN, Double.NaN, Double.NaN, Double.NaN, List.of());
        }
        if (parsed == ExportScope.ADMINS) {
            List<AdminId> ids = AdminId.parseList(admins);
            if (ids.isEmpty()) {
                throw new IllegalArgumentException("请选择市或县");
            }
            for (AdminId id : ids) {
                if (!codes.contains(id.region())) {
                    throw new IllegalArgumentException("行政区不在已选省份内: " + id.text());
                }
            }
            return new ExportQuery(codes, wanted, parsed, Double.NaN, Double.NaN, Double.NaN, Double.NaN, ids);
        }
        if (minLon == null || minLat == null || maxLon == null || maxLat == null
                || !(minLon < maxLon) || !(minLat < maxLat)
                || minLon < -180 || maxLon > 180 || minLat < -90 || maxLat > 90) {
            throw new IllegalArgumentException("视野范围无效");
        }
        return new ExportQuery(codes, wanted, parsed, minLon, minLat, maxLon, maxLat, List.of());
    }

    private static List<String> normalizeLayers(Collection<String> raw) {
        if (raw == null || raw.isEmpty()) {
            throw new IllegalArgumentException("请选择要导出的图层");
        }
        Set<String> chosen = new LinkedHashSet<>();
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
            throw new IllegalArgumentException("请选择要导出的图层");
        }
        List<String> ordered = new ArrayList<>();
        for (String layer : Layers.ORDER) {
            if (chosen.contains(layer)) {
                ordered.add(layer);
            }
        }
        return List.copyOf(ordered);
    }
}

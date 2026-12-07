package com.aomap.geo.export;

import com.aomap.common.geo.Layers;
import com.aomap.common.geo.Regions;
import com.aomap.geo.admin.AdminLevel;
import com.aomap.geo.admin.AdminService;
import com.aomap.geo.admin.AdminSource;
import com.aomap.geo.admin.AdminUnit;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

@Service
public class ExportService {

    private static final Logger log = LoggerFactory.getLogger(ExportService.class);

    private final FeatureExportSource source;
    private final AdminService admins;
    private final int maxFeatures;

    @Autowired
    public ExportService(FeatureExportSource source, AdminService admins) {
        this(source, admins, ExportLimits.MAX_FEATURES);
    }

    ExportService(FeatureExportSource source, int maxFeatures) {
        this(source, new AdminService(AdminSource.empty()), maxFeatures);
    }

    ExportService(FeatureExportSource source, AdminService admins, int maxFeatures) {
        this.source = source;
        this.admins = admins;
        this.maxFeatures = maxFeatures;
    }

    public ExportPreview preview(String regions, String layers, String scope,
                                 Double minLon, Double minLat, Double maxLon, Double maxLat, String adminIds) {
        Resolved resolved = resolve(regions, layers == null ? List.of() : List.of(layers), scope,
                minLon, minLat, maxLon, maxLat, adminIds);
        return previewOf(resolved, source.census(resolved.query()));
    }

    public ExportSample sample(String regions, String layers, String scope,
                               Double minLon, Double minLat, Double maxLon, Double maxLat, String adminIds) throws IOException {
        Resolved resolved = resolve(regions, layers == null ? List.of() : List.of(layers), scope,
                minLon, minLat, maxLon, maxLat, adminIds);
        ExportCensus census = source.census(resolved.query());
        int limit = Math.min(ExportLimits.SAMPLE_FEATURES, maxFeatures);
        List<ExportFeature> features = source.sample(resolved.query(), limit);
        JsonNode geojson = GeoJsonWriter.collection(features);
        return new ExportSample(limit, features.size(), census.total() > features.size(), census.total(), geojson);
    }

    public PreparedExport prepare(String regions, Collection<String> layers, String format, String scope,
                                  Double minLon, Double minLat, Double maxLon, Double maxLat) {
        return prepare(regions, layers, format, scope, minLon, minLat, maxLon, maxLat, null);
    }

    public PreparedExport prepare(String regions, Collection<String> layers, String format, String scope,
                                  Double minLon, Double minLat, Double maxLon, Double maxLat, String adminIds) {
        Resolved resolved = resolve(regions, layers, scope, minLon, minLat, maxLon, maxLat, adminIds);
        ExportFormat parsed = ExportFormat.parse(format);
        ExportCensus census = source.census(resolved.query());
        if (census.total() <= 0) {
            throw new IllegalArgumentException(emptyMessage(resolved));
        }
        if (census.total() > maxFeatures) {
            throw new IllegalArgumentException(tooLargeMessage(resolved, census.total(), maxFeatures));
        }
        log.info("导出 {}，范围 {}，省份 {}，图层 {}，约 {} 条",
                parsed, resolved.query().scope(), resolved.query().regions(), resolved.query().layers(), census.total());
        return new PreparedExport(resolved.query(), parsed, census, filename(resolved.query(), parsed), PreparedExport.mediaTypeOf(parsed));
    }

    public void write(PreparedExport prepared, OutputStream out) throws IOException {
        switch (prepared.format()) {
            case GEOJSON -> GeoJsonWriter.write(prepared.query(), source, maxFeatures, out);
            case KML -> KmlWriter.write(prepared.query(), source, maxFeatures, out);
            case SHP -> writeShapefile(prepared, out);
        }
    }

    private Resolved resolve(String regions, Collection<String> layers, String scope,
                             Double minLon, Double minLat, Double maxLon, Double maxLat, String adminIds) {
        ExportQuery query = ExportQuery.parse(regions, layers, scope, minLon, minLat, maxLon, maxLat, adminIds);
        List<AdminUnit> picked = query.useAdmins()
                ? admins.require(query.regions(), query.admins())
                : List.of();
        return new Resolved(query, picked);
    }

    private void writeShapefile(PreparedExport prepared, OutputStream out) throws IOException {
        ShapefileArchive archive = ShapefileArchive.create();
        try {
            source.forEach(prepared.query(), maxFeatures, archive::add);
            if (archive.written() == 0) {
                throw new IllegalArgumentException(emptyMessage(new Resolved(prepared.query(), List.of())));
            }
            archive.zipTo(out, prepared.query(), prepared.census());
        } finally {
            archive.close();
        }
    }

    private ExportPreview previewOf(Resolved resolved, ExportCensus census) {
        ExportQuery query = resolved.query();
        List<ExportPreview.LayerPreview> layers = new ArrayList<>();
        for (String layer : query.layers()) {
            long count = census.count(layer);
            layers.add(new ExportPreview.LayerPreview(layer, Layers.label(layer), count, count == 0));
        }
        double[] bbox = switch (query.scope()) {
            case BBOX -> new double[] {query.minLon(), query.minLat(), query.maxLon(), query.maxLat()};
            case ADMINS -> union(resolved.units());
            case REGIONS -> null;
        };
        List<ExportPreview.AdminBrief> briefs = new ArrayList<>();
        for (AdminUnit unit : resolved.units()) {
            AdminLevel level = AdminLevel.byCode(unit.level());
            briefs.add(new ExportPreview.AdminBrief(
                    unit.id(),
                    unit.name(),
                    unit.level(),
                    level == null ? unit.level() : level.label(),
                    unit.region()
            ));
        }
        return new ExportPreview(
                query.regions(),
                scopeName(query.scope()),
                bbox,
                ExportLimits.CRS,
                maxFeatures,
                census.total(),
                census.total() > maxFeatures,
                layers,
                List.of("geojson", "shp", "kml"),
                briefs,
                place(resolved)
        );
    }

    static String emptyMessage(Resolved resolved) {
        String names = String.join("、", resolved.query().layers().stream().map(Layers::label).toList());
        String hint = switch (resolved.query().scope()) {
            case BBOX -> "请更换省份、图层或视野。";
            case ADMINS -> "请更换市县、图层，或改用省份、当前视野。";
            case REGIONS -> "请更换省份、图层或视野。";
        };
        return place(resolved) + "内没有可导出的" + names + "。" + hint;
    }

    static String tooLargeMessage(Resolved resolved, long total, int limit) {
        String next = switch (resolved.query().scope()) {
            case BBOX -> "请缩小矩形或减少图层。";
            case ADMINS -> "请减少市县或图层，或改用当前视野。";
            case REGIONS -> "请改用当前视野或市县，或减少图层。";
        };
        return place(resolved) + "约有 " + total + " 条要素，超过单次上限 " + limit + "。" + next;
    }

    static String filename(ExportQuery query, ExportFormat format) {
        String area = query.regions().size() > 3
                ? query.regions().size() + "provinces"
                : String.join("-", query.regions());
        if (query.useAdmins()) {
            area = area + "-admins" + query.admins().size();
        }
        String layers = query.layers().size() > 3
                ? query.layers().size() + "layers"
                : String.join("-", query.layers());
        String base = "aomap-" + area + "-" + layers;
        return switch (format) {
            case GEOJSON -> base + ".geojson";
            case SHP -> base + "-shp.zip";
            case KML -> base + ".kml";
        };
    }

    private static String place(Resolved resolved) {
        return switch (resolved.query().scope()) {
            case BBOX -> "当前视野";
            case ADMINS -> adminPlace(resolved.units());
            case REGIONS -> Regions.describe(resolved.query().regions());
        };
    }

    private static String adminPlace(List<AdminUnit> units) {
        if (units == null || units.isEmpty()) {
            return "所选市县";
        }
        if (units.size() > 3) {
            return "所选 " + units.size() + " 个市县";
        }
        return String.join("、", units.stream().map(AdminUnit::name).toList());
    }

    private static double[] union(List<AdminUnit> units) {
        double minLon = 180;
        double minLat = 90;
        double maxLon = -180;
        double maxLat = -90;
        boolean any = false;
        for (AdminUnit unit : units) {
            if (!unit.finiteBbox()) {
                continue;
            }
            any = true;
            minLon = Math.min(minLon, unit.minLon());
            minLat = Math.min(minLat, unit.minLat());
            maxLon = Math.max(maxLon, unit.maxLon());
            maxLat = Math.max(maxLat, unit.maxLat());
        }
        return any ? new double[] {minLon, minLat, maxLon, maxLat} : null;
    }

    private static String scopeName(ExportScope scope) {
        return switch (scope) {
            case BBOX -> "bbox";
            case ADMINS -> "admins";
            case REGIONS -> "regions";
        };
    }

    private record Resolved(ExportQuery query, List<AdminUnit> units) {
    }
}

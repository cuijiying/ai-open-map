package com.aomap.geo.export;

import com.aomap.common.geo.Layers;
import com.aomap.common.geo.Regions;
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
    private final int maxFeatures;

    @Autowired
    public ExportService(FeatureExportSource source) {
        this(source, ExportLimits.MAX_FEATURES);
    }

    ExportService(FeatureExportSource source, int maxFeatures) {
        this.source = source;
        this.maxFeatures = maxFeatures;
    }

    public ExportPreview preview(String regions, String layers, String scope,
                                 Double minLon, Double minLat, Double maxLon, Double maxLat) {
        ExportQuery query = ExportQuery.parse(regions, layers, scope, minLon, minLat, maxLon, maxLat);
        return previewOf(query, source.census(query));
    }

    public PreparedExport prepare(String regions, Collection<String> layers, String format, String scope,
                                  Double minLon, Double minLat, Double maxLon, Double maxLat) {
        ExportQuery query = ExportQuery.parse(regions, layers, scope, minLon, minLat, maxLon, maxLat);
        ExportFormat parsed = ExportFormat.parse(format);
        ExportCensus census = source.census(query);
        if (census.total() <= 0) {
            throw new IllegalArgumentException(emptyMessage(query));
        }
        if (census.total() > maxFeatures) {
            throw new IllegalArgumentException(tooLargeMessage(query, census.total(), maxFeatures));
        }
        log.info("导出 {}，省份 {}，图层 {}，约 {} 条", parsed, query.regions(), query.layers(), census.total());
        return new PreparedExport(query, parsed, census, filename(query, parsed), PreparedExport.mediaTypeOf(parsed));
    }

    public void write(PreparedExport prepared, OutputStream out) throws IOException {
        switch (prepared.format()) {
            case GEOJSON -> GeoJsonWriter.write(prepared.query(), source, maxFeatures, out);
            case KML -> KmlWriter.write(prepared.query(), source, maxFeatures, out);
            case SHP -> writeShapefile(prepared, out);
        }
    }

    private void writeShapefile(PreparedExport prepared, OutputStream out) throws IOException {
        ShapefileArchive archive = ShapefileArchive.create();
        try {
            source.forEach(prepared.query(), maxFeatures, archive::add);
            if (archive.written() == 0) {
                throw new IllegalArgumentException(emptyMessage(prepared.query()));
            }
            archive.zipTo(out, prepared.query(), prepared.census());
        } finally {
            archive.close();
        }
    }

    private ExportPreview previewOf(ExportQuery query, ExportCensus census) {
        List<ExportPreview.LayerPreview> layers = new ArrayList<>();
        for (String layer : query.layers()) {
            long count = census.count(layer);
            layers.add(new ExportPreview.LayerPreview(layer, Layers.label(layer), count, count == 0));
        }
        double[] bbox = query.useBbox()
                ? new double[] {query.minLon(), query.minLat(), query.maxLon(), query.maxLat()}
                : null;
        return new ExportPreview(
                query.regions(),
                query.useBbox() ? "bbox" : "regions",
                bbox,
                ExportLimits.CRS,
                maxFeatures,
                census.total(),
                census.total() > maxFeatures,
                layers,
                List.of("geojson", "shp", "kml")
        );
    }

    static String emptyMessage(ExportQuery query) {
        String names = String.join("、", query.layers().stream().map(Layers::label).toList());
        String where = query.useBbox() ? "当前视野" : Regions.describe(query.regions());
        return where + "内没有可导出的" + names + "。请更换省份、图层或视野。";
    }

    static String tooLargeMessage(ExportQuery query, long total, int limit) {
        String where = query.useBbox() ? "当前视野" : "所选省份";
        String next = query.useBbox() ? "请放大地图缩小范围，或减少图层。" : "请改用当前视野，或减少图层。";
        return where + "约有 " + total + " 条要素，超过单次上限 " + limit + "。" + next;
    }

    static String filename(ExportQuery query, ExportFormat format) {
        String regions = query.regions().size() > 3
                ? query.regions().size() + "provinces"
                : String.join("-", query.regions());
        String layers = query.layers().size() > 3
                ? query.layers().size() + "layers"
                : String.join("-", query.layers());
        String base = "aomap-" + regions + "-" + layers;
        return switch (format) {
            case GEOJSON -> base + ".geojson";
            case SHP -> base + "-shp.zip";
            case KML -> base + ".kml";
        };
    }
}

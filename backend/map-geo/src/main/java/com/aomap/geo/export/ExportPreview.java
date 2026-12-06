package com.aomap.geo.export;

import java.util.List;

public record ExportPreview(
        List<String> regions,
        String scope,
        double[] bbox,
        String crs,
        int limit,
        long total,
        boolean exceedsLimit,
        List<LayerPreview> layers,
        List<String> formats
) {
    public record LayerPreview(String layer, String label, long count, boolean empty) {
    }
}

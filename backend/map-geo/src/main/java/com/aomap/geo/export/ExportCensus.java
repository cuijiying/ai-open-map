package com.aomap.geo.export;

import java.util.Map;

public record ExportCensus(Map<String, Long> countByLayer) {

    public ExportCensus {
        countByLayer = countByLayer == null || countByLayer.isEmpty() ? Map.of() : Map.copyOf(countByLayer);
    }

    public long total() {
        long sum = 0;
        for (Long count : countByLayer.values()) {
            sum += count == null ? 0 : count;
        }
        return sum;
    }

    public long count(String layer) {
        Long count = countByLayer.get(layer);
        return count == null ? 0 : count;
    }
}

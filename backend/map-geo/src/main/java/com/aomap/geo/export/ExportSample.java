package com.aomap.geo.export;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 地图上的导出预览。returned 不超过 {@link ExportLimits#SAMPLE_FEATURES}，total 是范围内的实际条数。
 */
public record ExportSample(int limit, int returned, boolean truncated, long total, JsonNode geojson) {
}

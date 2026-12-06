package com.aomap.geo.export;

import org.springframework.http.MediaType;

import java.nio.charset.StandardCharsets;

public record PreparedExport(
        ExportQuery query,
        ExportFormat format,
        ExportCensus census,
        String filename,
        MediaType mediaType
) {
    public static MediaType mediaTypeOf(ExportFormat format) {
        return switch (format) {
            case GEOJSON -> new MediaType("application", "geo+json", StandardCharsets.UTF_8);
            case SHP -> MediaType.parseMediaType("application/zip");
            case KML -> new MediaType("application", "vnd.google-earth.kml+xml", StandardCharsets.UTF_8);
        };
    }
}

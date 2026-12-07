package com.aomap.geo.export;

import com.aomap.common.geo.Layers;
import com.aomap.common.geo.Regions;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.ObjectMapper;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import java.util.Map;

public final class GeoJsonWriter {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private GeoJsonWriter() {
    }

    public static void write(ExportQuery query, FeatureExportSource source, int maxFeatures, OutputStream out) throws IOException {
        writeDocument(out, generator -> source.forEach(query, maxFeatures, feature -> writeFeature(generator, feature)));
    }

    public static JsonNode collection(List<ExportFeature> features) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeDocument(out, generator -> {
            for (ExportFeature feature : features) {
                writeFeature(generator, feature);
            }
        });
        return MAPPER.readTree(out.toByteArray());
    }

    private static void writeDocument(OutputStream out, FeatureBody body) throws IOException {
        JsonGenerator generator = MAPPER.createGenerator(out);
        generator.disable(JsonGenerator.Feature.AUTO_CLOSE_TARGET);
        generator.writeStartObject();
        generator.writeStringField("type", "FeatureCollection");
        generator.writeStringField("name", "GeoMind 导出");
        generator.writeObjectFieldStart("crs");
        generator.writeStringField("type", "name");
        generator.writeObjectFieldStart("properties");
        generator.writeStringField("name", ExportLimits.GEOJSON_CRS);
        generator.writeEndObject();
        generator.writeEndObject();
        generator.writeArrayFieldStart("features");
        body.write(generator);
        generator.writeEndArray();
        generator.writeEndObject();
        generator.flush();
        generator.close();
    }

    @FunctionalInterface
    private interface FeatureBody {
        void write(JsonGenerator generator) throws IOException;
    }

    private static void writeFeature(JsonGenerator generator, ExportFeature feature) throws IOException {
        generator.writeStartObject();
        generator.writeStringField("type", "Feature");
        generator.writeStringField("id", feature.regionCode() + "/" + feature.osmType() + "/" + feature.osmId());
        writeGeometry(generator, feature.geometry());
        generator.writeObjectFieldStart("properties");
        generator.writeNumberField("osm_id", feature.osmId());
        generator.writeStringField("osm_type", feature.osmType());
        generator.writeStringField("layer", feature.layer());
        generator.writeStringField("layer_name", Layers.label(feature.layer()));
        generator.writeStringField("subtype", feature.subtype());
        generator.writeStringField("name", feature.name());
        generator.writeStringField("region", feature.regionCode());
        String regionName = Regions.find(feature.regionCode()).map(region -> region.name()).orElse("");
        if (!regionName.isEmpty()) {
            generator.writeStringField("region_name", regionName);
        }
        for (Map.Entry<String, String> entry : feature.props().entrySet()) {
            if (isCore(entry.getKey())) {
                continue;
            }
            generator.writeStringField(entry.getKey(), entry.getValue());
        }
        generator.writeEndObject();
        generator.writeEndObject();
    }

    private static boolean isCore(String key) {
        return "name".equals(key) || "osm_id".equals(key) || "osm_type".equals(key)
                || "layer".equals(key) || "subtype".equals(key) || "region".equals(key);
    }

    private static void writeGeometry(JsonGenerator generator, Geometry geometry) throws IOException {
        generator.writeFieldName("geometry");
        writeGeometryValue(generator, geometry);
    }

    private static void writeGeometryValue(JsonGenerator generator, Geometry geometry) throws IOException {
        if (geometry instanceof Geometry.Point point) {
            generator.writeStartObject();
            generator.writeStringField("type", "Point");
            generator.writeFieldName("coordinates");
            writePosition(generator, point.lon(), point.lat());
            generator.writeEndObject();
        } else if (geometry instanceof Geometry.MultiPoint multi) {
            generator.writeStartObject();
            generator.writeStringField("type", "MultiPoint");
            generator.writeFieldName("coordinates");
            generator.writeStartArray();
            for (Geometry.LonLat point : multi.points()) {
                writePosition(generator, point.lon(), point.lat());
            }
            generator.writeEndArray();
            generator.writeEndObject();
        } else if (geometry instanceof Geometry.Line line) {
            boolean multi = line.parts().size() > 1;
            generator.writeStartObject();
            generator.writeStringField("type", multi ? "MultiLineString" : "LineString");
            generator.writeFieldName("coordinates");
            if (multi) {
                generator.writeStartArray();
                for (java.util.List<Geometry.LonLat> part : line.parts()) {
                    writeLine(generator, part);
                }
                generator.writeEndArray();
            } else {
                writeLine(generator, line.parts().get(0));
            }
            generator.writeEndObject();
        } else if (geometry instanceof Geometry.Polygon polygon) {
            writePolygonGeometry(generator, polygon);
        } else if (geometry instanceof Geometry.Collection collection) {
            generator.writeStartObject();
            generator.writeStringField("type", "GeometryCollection");
            generator.writeArrayFieldStart("geometries");
            for (Geometry part : collection.parts()) {
                writeGeometryValue(generator, part);
            }
            generator.writeEndArray();
            generator.writeEndObject();
        }
    }

    private static void writePolygonGeometry(JsonGenerator generator, Geometry.Polygon polygon) throws IOException {
        int exteriors = 0;
        for (Geometry.Ring ring : polygon.rings()) {
            if (!ring.hole()) {
                exteriors++;
            }
        }
        boolean multi = exteriors > 1;
        generator.writeStartObject();
        generator.writeStringField("type", multi ? "MultiPolygon" : "Polygon");
        generator.writeFieldName("coordinates");
        if (multi) {
            generator.writeStartArray();
            writeMultiPolygon(generator, polygon);
            generator.writeEndArray();
        } else {
            writeRings(generator, polygon.rings());
        }
        generator.writeEndObject();
    }

    private static void writeMultiPolygon(JsonGenerator generator, Geometry.Polygon polygon) throws IOException {
        ListBatch batch = new ListBatch();
        for (Geometry.Ring ring : polygon.rings()) {
            if (!ring.hole() && !batch.rings.isEmpty()) {
                writeRings(generator, batch.rings);
                batch.rings.clear();
            }
            batch.rings.add(ring);
        }
        if (!batch.rings.isEmpty()) {
            writeRings(generator, batch.rings);
        }
    }

    private static void writeRings(JsonGenerator generator, java.util.List<Geometry.Ring> rings) throws IOException {
        generator.writeStartArray();
        for (Geometry.Ring ring : rings) {
            writeLine(generator, ring.points());
        }
        generator.writeEndArray();
    }

    private static void writeLine(JsonGenerator generator, java.util.List<Geometry.LonLat> points) throws IOException {
        generator.writeStartArray();
        for (Geometry.LonLat point : points) {
            writePosition(generator, point.lon(), point.lat());
        }
        generator.writeEndArray();
    }

    private static void writePosition(JsonGenerator generator, double lon, double lat) throws IOException {
        generator.writeStartArray();
        generator.writeNumber(lon);
        generator.writeNumber(lat);
        generator.writeEndArray();
    }

    private static final class ListBatch {
        private final java.util.ArrayList<Geometry.Ring> rings = new java.util.ArrayList<>();
    }
}

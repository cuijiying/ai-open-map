package com.aomap.geo.export;

import com.aomap.common.geo.Layers;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class KmlWriter {

    private KmlWriter() {
    }

    public static void write(ExportQuery query, FeatureExportSource source, int maxFeatures, OutputStream out) throws IOException {
        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8));
        writer.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        writer.write("<kml xmlns=\"http://www.opengis.net/kml/2.2\">\n<Document>\n");
        writer.write("<name>");
        writer.write(escape("GeoMind 导出"));
        writer.write("</name>\n");
        writer.write("<description>CRS EPSG:4326</description>\n");
        FolderState state = new FolderState();
        source.forEach(query, maxFeatures, feature -> {
            if (!feature.layer().equals(state.layer)) {
                closeFolder(writer, state);
                state.layer = feature.layer();
                writer.write("<Folder><name>");
                writer.write(escape(Layers.label(feature.layer())));
                writer.write("</name>\n");
                state.open = true;
            }
            writePlacemark(writer, feature);
        });
        closeFolder(writer, state);
        writer.write("</Document>\n</kml>\n");
        writer.flush();
    }

    private static void closeFolder(BufferedWriter writer, FolderState state) throws IOException {
        if (state.open) {
            writer.write("</Folder>\n");
            state.open = false;
        }
    }

    private static void writePlacemark(BufferedWriter writer, ExportFeature feature) throws IOException {
        writer.write("<Placemark><name>");
        String title = feature.name().isBlank() ? feature.subtype() : feature.name();
        if (title.isBlank()) {
            title = Layers.label(feature.layer());
        }
        writer.write(escape(title));
        writer.write("</name><ExtendedData>");
        data(writer, "osm_id", Long.toString(feature.osmId()));
        data(writer, "osm_type", feature.osmType());
        data(writer, "layer", feature.layer());
        data(writer, "subtype", feature.subtype());
        data(writer, "region", feature.regionCode());
        writer.write("</ExtendedData>");
        writeGeometry(writer, feature.geometry());
        writer.write("</Placemark>\n");
    }

    private static void data(BufferedWriter writer, String name, String value) throws IOException {
        writer.write("<Data name=\"");
        writer.write(escape(name));
        writer.write("\"><value>");
        writer.write(escape(value));
        writer.write("</value></Data>");
    }

    private static void writeGeometry(BufferedWriter writer, Geometry geometry) throws IOException {
        if (geometry instanceof Geometry.Point point) {
            writer.write("<Point><coordinates>");
            coordinate(writer, point.lon(), point.lat());
            writer.write("</coordinates></Point>");
        } else if (geometry instanceof Geometry.MultiPoint multi) {
            writer.write("<MultiGeometry>");
            for (Geometry.LonLat point : multi.points()) {
                writer.write("<Point><coordinates>");
                coordinate(writer, point.lon(), point.lat());
                writer.write("</coordinates></Point>");
            }
            writer.write("</MultiGeometry>");
        } else if (geometry instanceof Geometry.Line line) {
            if (line.parts().size() == 1) {
                lineString(writer, line.parts().get(0));
            } else {
                writer.write("<MultiGeometry>");
                for (List<Geometry.LonLat> part : line.parts()) {
                    lineString(writer, part);
                }
                writer.write("</MultiGeometry>");
            }
        } else if (geometry instanceof Geometry.Polygon polygon) {
            writePolygons(writer, polygon.rings());
        } else if (geometry instanceof Geometry.Collection collection) {
            writer.write("<MultiGeometry>");
            for (Geometry part : collection.parts()) {
                writeGeometry(writer, part);
            }
            writer.write("</MultiGeometry>");
        }
    }

    private static void writePolygons(BufferedWriter writer, List<Geometry.Ring> rings) throws IOException {
        List<List<Geometry.Ring>> polygons = new ArrayList<>();
        List<Geometry.Ring> current = new ArrayList<>();
        for (Geometry.Ring ring : rings) {
            if (!ring.hole() && !current.isEmpty()) {
                polygons.add(current);
                current = new ArrayList<>();
            }
            current.add(ring);
        }
        if (!current.isEmpty()) {
            polygons.add(current);
        }
        boolean multi = polygons.size() > 1;
        if (multi) {
            writer.write("<MultiGeometry>");
        }
        for (List<Geometry.Ring> polygon : polygons) {
            writer.write("<Polygon>");
            boolean outer = true;
            for (Geometry.Ring ring : polygon) {
                writer.write(outer ? "<outerBoundaryIs>" : "<innerBoundaryIs>");
                writer.write("<LinearRing><coordinates>");
                coordinates(writer, ring.points());
                writer.write("</coordinates></LinearRing>");
                writer.write(outer ? "</outerBoundaryIs>" : "</innerBoundaryIs>");
                outer = false;
            }
            writer.write("</Polygon>");
        }
        if (multi) {
            writer.write("</MultiGeometry>");
        }
    }

    private static void lineString(BufferedWriter writer, List<Geometry.LonLat> points) throws IOException {
        writer.write("<LineString><coordinates>");
        coordinates(writer, points);
        writer.write("</coordinates></LineString>");
    }

    private static void coordinates(BufferedWriter writer, List<Geometry.LonLat> points) throws IOException {
        boolean first = true;
        for (Geometry.LonLat point : points) {
            if (!first) {
                writer.write(' ');
            }
            first = false;
            coordinate(writer, point.lon(), point.lat());
        }
    }

    private static void coordinate(BufferedWriter writer, double lon, double lat) throws IOException {
        writer.write(String.format(Locale.US, "%.6f,%.6f", lon, lat));
    }

    static String escape(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&apos;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    private static final class FolderState {
        private String layer = "";
        private boolean open;
    }
}

package com.aomap.geo.export;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 导出用的二维几何。只覆盖 PostGIS ST_AsGeoJSON 会写出的类型。
 */
public sealed interface Geometry permits Geometry.Point, Geometry.MultiPoint, Geometry.Line, Geometry.Polygon, Geometry.Collection {

    record LonLat(double lon, double lat) {
    }

    /** 多边形环。hole 为 true 时是内环。 */
    record Ring(List<LonLat> points, boolean hole) {
    }

    record Point(double lon, double lat) implements Geometry {
    }

    record MultiPoint(List<LonLat> points) implements Geometry {
    }

    /** 一条或多条折线。LineString 和 MultiLineString 都落在这里，Shapefile 用同一 polyline 类型。 */
    record Line(List<List<LonLat>> parts) implements Geometry {
    }

    /** 一个或多个多边形，环已按外环、内环交替排好。 */
    record Polygon(List<Ring> rings) implements Geometry {
    }

    record Collection(List<Geometry> parts) implements Geometry {
    }

    final class Parser {

        private static final ObjectMapper MAPPER = new ObjectMapper();

        private Parser() {
        }

        public static Geometry parse(String geoJson) {
            if (geoJson == null || geoJson.isBlank()) {
                return null;
            }
            try {
                return parseNode(MAPPER.readTree(geoJson));
            } catch (IOException ex) {
                return null;
            }
        }

        private static Geometry parseNode(JsonNode node) {
            if (node == null || !node.isObject()) {
                return null;
            }
            String type = text(node.get("type"));
            if (type == null) {
                return null;
            }
            return switch (type) {
                case "Point" -> point(node.get("coordinates"));
                case "MultiPoint" -> multiPoint(node.get("coordinates"));
                case "LineString" -> line(List.of(linePart(node.get("coordinates"))));
                case "MultiLineString" -> multiLine(node.get("coordinates"));
                case "Polygon" -> polygon(node.get("coordinates"));
                case "MultiPolygon" -> multiPolygon(node.get("coordinates"));
                case "GeometryCollection" -> collection(node.get("geometries"));
                default -> null;
            };
        }

        private static Geometry point(JsonNode coordinates) {
            LonLat position = position(coordinates);
            return position == null ? null : new Point(position.lon(), position.lat());
        }

        private static Geometry multiPoint(JsonNode coordinates) {
            List<LonLat> points = positions(coordinates);
            return points.isEmpty() ? null : new MultiPoint(points);
        }

        private static Geometry line(List<List<LonLat>> parts) {
            List<List<LonLat>> kept = new ArrayList<>();
            for (List<LonLat> part : parts) {
                if (part != null && part.size() >= 2) {
                    kept.add(part);
                }
            }
            return kept.isEmpty() ? null : new Line(List.copyOf(kept));
        }

        private static Geometry multiLine(JsonNode coordinates) {
            if (coordinates == null || !coordinates.isArray()) {
                return null;
            }
            List<List<LonLat>> parts = new ArrayList<>();
            for (JsonNode part : coordinates) {
                parts.add(linePart(part));
            }
            return line(parts);
        }

        private static Geometry polygon(JsonNode coordinates) {
            List<Ring> rings = ringsOf(coordinates);
            return rings.isEmpty() ? null : new Polygon(List.copyOf(rings));
        }

        private static Geometry multiPolygon(JsonNode coordinates) {
            if (coordinates == null || !coordinates.isArray()) {
                return null;
            }
            List<Ring> rings = new ArrayList<>();
            for (JsonNode polygon : coordinates) {
                rings.addAll(ringsOf(polygon));
            }
            return rings.isEmpty() ? null : new Polygon(List.copyOf(rings));
        }

        private static Geometry collection(JsonNode geometries) {
            if (geometries == null || !geometries.isArray()) {
                return null;
            }
            List<Geometry> parts = new ArrayList<>();
            for (JsonNode child : geometries) {
                Geometry geometry = parseNode(child);
                if (geometry instanceof Collection nested) {
                    parts.addAll(nested.parts());
                } else if (geometry != null) {
                    parts.add(geometry);
                }
            }
            return parts.isEmpty() ? null : new Collection(List.copyOf(parts));
        }

        private static List<Ring> ringsOf(JsonNode coordinates) {
            List<Ring> rings = new ArrayList<>();
            if (coordinates == null || !coordinates.isArray()) {
                return rings;
            }
            boolean first = true;
            for (JsonNode ring : coordinates) {
                List<LonLat> closed = closeRing(positions(ring));
                if (!closed.isEmpty()) {
                    rings.add(new Ring(closed, !first));
                    first = false;
                }
            }
            return rings;
        }

        private static List<LonLat> linePart(JsonNode coordinates) {
            return positions(coordinates);
        }

        private static List<LonLat> positions(JsonNode coordinates) {
            List<LonLat> points = new ArrayList<>();
            if (coordinates == null || !coordinates.isArray()) {
                return points;
            }
            for (JsonNode item : coordinates) {
                LonLat position = position(item);
                if (position != null) {
                    points.add(position);
                }
            }
            return points;
        }

        private static LonLat position(JsonNode node) {
            if (node == null || !node.isArray() || node.size() < 2 || !node.get(0).isNumber() || !node.get(1).isNumber()) {
                return null;
            }
            double lon = node.get(0).asDouble();
            double lat = node.get(1).asDouble();
            if (!Double.isFinite(lon) || !Double.isFinite(lat)) {
                return null;
            }
            return new LonLat(lon, lat);
        }

        static List<LonLat> closeRing(List<LonLat> points) {
            if (points.size() < 3) {
                return List.of();
            }
            LonLat first = points.get(0);
            LonLat last = points.get(points.size() - 1);
            List<LonLat> closed = new ArrayList<>(points);
            if (first.lon() != last.lon() || first.lat() != last.lat()) {
                closed.add(first);
            }
            return closed.size() >= 4 ? List.copyOf(closed) : List.of();
        }

        private static String text(JsonNode node) {
            if (node == null || !node.isTextual()) {
                return null;
            }
            String value = node.asText();
            return value == null || value.isBlank() ? null : value;
        }
    }
}

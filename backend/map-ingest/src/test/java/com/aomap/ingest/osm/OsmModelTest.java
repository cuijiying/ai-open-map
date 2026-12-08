package com.aomap.ingest.osm;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OsmModelTest {

    @Test
    void classifiesRoadsBuildingsAndSkipsProposed() {
        OsmTagClassifier.Kind road = OsmTagClassifier.classifyWay(Map.of("highway", "primary", "name", "长江路"), true);
        assertNotNull(road);
        assertEquals("highway", road.layer());
        assertEquals("primary", road.subType());

        OsmTagClassifier.Kind building = OsmTagClassifier.classifyWay(Map.of("building", "yes"), true);
        assertNotNull(building);
        assertTrue(building.polygon());
        assertNull(OsmTagClassifier.classifyWay(Map.of("building", "yes"), false));
        assertNull(OsmTagClassifier.classifyWay(Map.of("highway", "proposed"), true));
    }

    @Test
    void namedPlaceAndPoiArePointsWithoutNameAreDropped() {
        OsmTagClassifier.Kind place = OsmTagClassifier.classifyNode(Map.of("place", "city", "name:zh", "合肥"));
        assertNotNull(place);
        assertEquals("place", place.layer());
        assertEquals("合肥", OsmTagClassifier.nameOf(Map.of("place", "city", "name:zh", "合肥", "name", "Hefei")));
        assertNull(OsmTagClassifier.classifyNode(Map.of("amenity", "school")));

        OsmTagClassifier.Kind poi = OsmTagClassifier.classifyNode(Map.of("amenity", "school", "name", "安徽大学"));
        assertNotNull(poi);
        assertEquals("poi", poi.layer());
        assertEquals("amenity=school", poi.subType());
    }

    @Test
    void classifiesAreaRelationsAndSkipsRoutes() {
        OsmTagClassifier.Kind water = OsmTagClassifier.classifyRelation(
                Map.of("type", "multipolygon", "natural", "water", "name", "巢湖"), true);
        assertNotNull(water);
        assertEquals("water", water.layer());
        assertTrue(water.polygon());

        OsmTagClassifier.Kind boundary = OsmTagClassifier.classifyRelation(
                Map.of("type", "boundary", "boundary", "administrative", "admin_level", "4"), true);
        assertNotNull(boundary);
        assertEquals("boundary", boundary.layer());
        assertTrue(boundary.polygon());

        assertNull(OsmTagClassifier.classifyRelation(Map.of("type", "route", "route", "bus"), true));
        assertNull(OsmTagClassifier.classifyRelation(Map.of("type", "multipolygon", "highway", "primary"), true));
    }

    @Test
    void chainsRelationRingsIntoPolygons() {
        String single = RelationGeometry.areaWkt(List.of(
                List.of(point(0, 0), point(1, 0), point(1, 1)),
                List.of(point(1, 1), point(0, 1), point(0, 0))
        ), List.of(
                List.of(point(0.2, 0.2), point(0.8, 0.2), point(0.8, 0.8), point(0.2, 0.8), point(0.2, 0.2))
        ));
        assertNotNull(single);
        assertTrue(single.startsWith("POLYGON(("));
        assertTrue(single.contains("),(0.2000000 0.2000000"));

        String multi = RelationGeometry.areaWkt(List.of(
                List.of(point(0, 0), point(2, 0), point(2, 2), point(0, 2), point(0, 0)),
                List.of(point(3, 0), point(5, 0), point(5, 2), point(3, 2), point(3, 0))
        ), List.of());
        assertNotNull(multi);
        assertTrue(multi.startsWith("MULTIPOLYGON((("));
        assertTrue(multi.contains("3.0000000 0.0000000"));
        assertTrue(multi.endsWith("))"));

        String reversed = RelationGeometry.areaWkt(List.of(
                List.of(point(0, 0), point(1, 0)),
                List.of(point(1, 1), point(1, 0)),
                List.of(point(0, 1), point(1, 1)),
                List.of(point(0, 0), point(0, 1))
        ), List.of());
        assertNotNull(reversed);
        assertTrue(reversed.startsWith("POLYGON(("));
        assertTrue(reversed.endsWith("))"));

        assertNull(RelationGeometry.areaWkt(List.of(
                List.of(point(0, 0), point(1, 0), point(1, 1))
        ), List.of()));
    }

    @Test
    void closesBeijingBuildingWhenPrintedEndpointsDiffer() {
        List<double[]> ring = beijingBuilding();
        double[] first = ring.get(0);
        double[] last = ring.get(ring.size() - 1);
        assertTrue(Math.abs(first[0] - last[0]) < 1e-7);
        assertEquals(0, Math.abs(first[1] - last[1]));
        assertNotEquals(printed(first), printed(last));

        String polygon = WktBuilder.polygon(ring);
        assertNotNull(polygon);
        assertRingsClosed(polygon);
        assertTrue(polygon.startsWith("POLYGON((116.5464240 39.8540444,"));
        assertTrue(polygon.contains("116.5464241 39.8540444"));
        assertTrue(polygon.endsWith("116.5464240 39.8540444))"));

        String relation = RelationGeometry.areaWkt(List.of(
                ring.subList(0, 4),
                ring.subList(3, ring.size())
        ), List.of());
        assertNotNull(relation);
        assertRingsClosed(relation);
        assertTrue(relation.contains("116.5462142 39.8536675"));
        assertTrue(relation.contains("116.5464241 39.8540444"));
        assertTrue(relation.endsWith("116.5464240 39.8540444))"));
    }

    @Test
    void closesRelationHoleWhenPrintedEndpointsDiffer() {
        double gap = (1165464241d / 1e7) - (1165464240d / 1e7);
        assertTrue(gap > 0 && gap < 1e-7);
        List<double[]> hole = List.of(
                new double[]{1, 1},
                new double[]{2, 1},
                new double[]{2, 2},
                new double[]{1, 2},
                new double[]{1 + gap, 1}
        );
        assertNotEquals(printed(hole.get(0)), printed(hole.get(hole.size() - 1)));

        String area = RelationGeometry.areaWkt(List.of(
                List.of(point(0, 0), point(3, 0), point(3, 3), point(0, 3), point(0, 0))
        ), List.of(hole));
        assertNotNull(area);
        assertTrue(area.contains("),("), area);
        assertRingsClosed(area);
    }

    @Test
    void buildsLineAndClosedPolygon() {
        String line = WktBuilder.lineString(List.of(new double[]{117.1, 31.2}, new double[]{117.2, 31.3}));
        assertEquals("LINESTRING(117.1000000 31.2000000,117.2000000 31.3000000)", line);

        String polygon = WktBuilder.polygon(List.of(
                new double[]{117.0, 31.0},
                new double[]{117.1, 31.0},
                new double[]{117.1, 31.1}
        ));
        assertNotNull(polygon);
        assertTrue(polygon.startsWith("POLYGON(("));
        assertTrue(polygon.endsWith("117.0000000 31.0000000))"));
        assertNull(WktBuilder.lineString(List.of(new double[]{117.0, 31.0})));
    }

    @Test
    void packsCoordinatesRoundTrip() {
        long packed = OsmImporter.pack(117.227239, 31.820567);
        assertEquals(117.227239, OsmImporter.unpackLon(packed), 1e-6);
        assertEquals(31.820567, OsmImporter.unpackLat(packed), 1e-6);
    }

    private static double[] point(double lon, double lat) {
        return new double[]{lon, lat};
    }

    private static double[] e7(long lonE7, long latE7) {
        return new double[]{lonE7 / 1e7, latE7 / 1e7};
    }

    /**
     * 北京建筑 way 1583906683。两端经度差小于 1e-7，但按 7 位小数写出后并不相同。
     */
    private static List<double[]> beijingBuilding() {
        return List.of(
                e7(1165464240L, 398540444L),
                e7(1165464160L, 398536650L),
                e7(1165462142L, 398536675L),
                e7(1165462223L, 398540435L),
                e7(1165459842L, 398540424L),
                e7(1165459836L, 398541288L),
                e7(1165464234L, 398541308L),
                e7(1165464241L, 398540444L)
        );
    }

    private static String printed(double[] point) {
        return String.format(Locale.ROOT, "%.7f %.7f", point[0], point[1]);
    }

    private static void assertRingsClosed(String wkt) {
        int rings = 0;
        for (int i = 0; i < wkt.length(); i++) {
            if (wkt.charAt(i) != '(') {
                continue;
            }
            int next = i + 1;
            if (next >= wkt.length() || wkt.charAt(next) == '(') {
                continue;
            }
            int end = wkt.indexOf(')', next);
            String ring = wkt.substring(next, end);
            int comma = ring.indexOf(',');
            assertTrue(comma > 0, ring);
            assertEquals(ring.substring(0, comma), ring.substring(ring.lastIndexOf(',') + 1), wkt);
            rings++;
            i = end;
        }
        assertTrue(rings > 0, wkt);
    }
}

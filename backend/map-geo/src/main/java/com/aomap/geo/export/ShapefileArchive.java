package com.aomap.geo.export;

import com.aomap.common.geo.Layers;
import com.aomap.common.geo.Regions;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 把要素写成 shp/shx/dbf/prj/cpg 并打成 zip。
 * 一个 shp 只能有一种几何，所以按图层和点/多点/线/面拆开。
 * DBF 字段名最长 10 个 ASCII 字符，文本按 UTF-8 截断，并附 .cpg。
 */
public final class ShapefileArchive implements AutoCloseable {

    private static final int SHAPE_POINT = 1;
    private static final int SHAPE_POLYLINE = 3;
    private static final int SHAPE_POLYGON = 5;
    private static final int SHAPE_MULTIPOINT = 8;

    private final Path directory;
    private final Map<String, Shapefile> files = new LinkedHashMap<>();
    private int written;

    private ShapefileArchive(Path directory) {
        this.directory = directory;
    }

    public static ShapefileArchive create() throws IOException {
        return new ShapefileArchive(Files.createTempDirectory("aomap-shp-"));
    }

    public int written() {
        return written;
    }

    public void add(ExportFeature feature) throws IOException {
        addGeometry(feature, feature.geometry());
    }

    private void addGeometry(ExportFeature feature, Geometry geometry) throws IOException {
        if (geometry instanceof Geometry.Collection collection) {
            for (Geometry part : collection.parts()) {
                addGeometry(feature, part);
            }
        } else if (geometry instanceof Geometry.Point point) {
            file(feature.layer(), "point", SHAPE_POINT).addPoint(feature, point.lon(), point.lat());
        } else if (geometry instanceof Geometry.MultiPoint multi) {
            file(feature.layer(), "multipoint", SHAPE_MULTIPOINT).addMultiPoint(feature, multi.points());
        } else if (geometry instanceof Geometry.Line line) {
            file(feature.layer(), "line", SHAPE_POLYLINE).addPoly(feature, line.parts(), false);
        } else if (geometry instanceof Geometry.Polygon polygon) {
            file(feature.layer(), "polygon", SHAPE_POLYGON).addPoly(feature, orient(polygon.rings()), true);
        }
    }

    private Shapefile file(String layer, String kind, int shapeType) throws IOException {
        String base = layer + "_" + kind;
        Shapefile existing = files.get(base);
        if (existing != null) {
            return existing;
        }
        Shapefile created = openFile(base, shapeType);
        files.put(base, created);
        return created;
    }

    private Shapefile openFile(String base, int shapeType) throws IOException {
        Files.writeString(directory.resolve(base + ".prj"), ExportLimits.WGS84_PRJ, StandardCharsets.US_ASCII);
        Files.writeString(directory.resolve(base + ".cpg"), "UTF-8\n", StandardCharsets.US_ASCII);
        return new Shapefile(
                base,
                shapeType,
                new RandomAccessFile(directory.resolve(base + ".shp").toFile(), "rw"),
                new RandomAccessFile(directory.resolve(base + ".shx").toFile(), "rw"),
                new RandomAccessFile(directory.resolve(base + ".dbf").toFile(), "rw")
        );
    }

    public void zipTo(OutputStream out, ExportQuery query, ExportCensus census) throws IOException {
        for (Shapefile file : files.values()) {
            if (file.count > 0) {
                file.finish();
            }
            file.close();
        }
        ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8);
        for (Shapefile file : files.values()) {
            if (file.count == 0) {
                continue;
            }
            for (String suffix : List.of(".shp", ".shx", ".dbf", ".prj", ".cpg")) {
                put(zip, file.base + suffix, file.path(suffix));
            }
        }
        putBytes(zip, "README.txt", readme(query, census).getBytes(StandardCharsets.UTF_8));
        putBytes(zip, "manifest.json", manifest(query, census).getBytes(StandardCharsets.UTF_8));
        zip.finish();
    }

    private String readme(ExportQuery query, ExportCensus census) {
        StringBuilder text = new StringBuilder();
        text.append("GeoMind 导出\n");
        text.append("坐标系: EPSG:4326（WGS84）\n");
        text.append("范围: ").append(query.useBbox() ? "当前视野" : "已选省份").append(' ')
                .append(Regions.describe(query.regions())).append('\n');
        if (query.useBbox()) {
            text.append(String.format(java.util.Locale.US, "视野: %.6f, %.6f, %.6f, %.6f%n",
                    query.minLon(), query.minLat(), query.maxLon(), query.maxLat()));
            text.append("几何按视野矩形筛选，不裁剪到边界。\n");
        }
        text.append("要素约 ").append(census.total()).append(" 条，实际写入 ").append(written).append(" 条。\n");
        for (String layer : query.layers()) {
            long count = census.count(layer);
            text.append(Layers.label(layer)).append(" (").append(layer).append("): ").append(count).append(" 条");
            if (count == 0) {
                text.append("，当前范围内没有要素，未生成文件");
            }
            text.append('\n');
        }
        text.append("Shapefile 按图层和几何类型拆分。属性名最长 10 个 ASCII 字符，过长的值按 UTF-8 截断。\n");
        text.append("数据来自 OpenStreetMap，使用时需保留署名，许可为 ODbL。\n");
        return text.toString();
    }

    private String manifest(ExportQuery query, ExportCensus census) {
        StringBuilder json = new StringBuilder();
        json.append("{\"crs\":\"EPSG:4326\",\"format\":\"shapefile\",\"scope\":\"")
                .append(query.useBbox() ? "bbox" : "regions")
                .append("\",\"regions\":[");
        for (int i = 0; i < query.regions().size(); i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append('"').append(query.regions().get(i)).append('"');
        }
        json.append("],\"files\":[");
        boolean first = true;
        for (Shapefile file : files.values()) {
            if (!first) {
                json.append(',');
            }
            first = false;
            json.append('"').append(file.base).append(".shp\"");
        }
        json.append("],\"emptyLayers\":[");
        first = true;
        for (String layer : query.layers()) {
            if (census.count(layer) != 0) {
                continue;
            }
            if (!first) {
                json.append(',');
            }
            first = false;
            json.append('"').append(layer).append('"');
        }
        json.append("],\"featureCount\":").append(written).append('}');
        return json.toString();
    }

    private static void put(ZipOutputStream zip, String name, Path path) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(0);
        zip.putNextEntry(entry);
        try (InputStream input = Files.newInputStream(path)) {
            input.transferTo(zip);
        }
        zip.closeEntry();
    }

    private static void putBytes(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(0);
        zip.putNextEntry(entry);
        zip.write(bytes);
        zip.closeEntry();
    }

    @Override
    public void close() throws IOException {
        IOException failure = null;
        for (Shapefile file : files.values()) {
            try {
                file.close();
            } catch (IOException ex) {
                failure = ex;
            }
        }
        deleteTree(directory);
        if (failure != null) {
            throw failure;
        }
    }

    private static void deleteTree(Path root) {
        try (var walk = Files.walk(root)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // 临时目录清不掉不影响已经写出的响应。
                }
            });
        } catch (IOException ignored) {
            // 同上。
        }
    }

    /**
     * Shapefile 外环顺时针、内环逆时针。GeoJSON 不保证方向，这里按环的角色强制。
     */
    static List<List<Geometry.LonLat>> orient(List<Geometry.Ring> rings) {
        List<List<Geometry.LonLat>> parts = new ArrayList<>();
        for (Geometry.Ring ring : rings) {
            boolean clockwise = !ring.hole();
            List<Geometry.LonLat> oriented = force(ring.points(), clockwise);
            if (oriented.size() >= 4) {
                parts.add(oriented);
            }
        }
        return parts;
    }

    static List<Geometry.LonLat> force(List<Geometry.LonLat> ring, boolean clockwise) {
        double area = signedArea(ring);
        boolean isClockwise = area < 0;
        if (area == 0 || clockwise == isClockwise) {
            return ring;
        }
        List<Geometry.LonLat> reversed = new ArrayList<>(ring.size());
        for (int i = ring.size() - 1; i >= 0; i--) {
            reversed.add(ring.get(i));
        }
        return reversed;
    }

    static double signedArea(List<Geometry.LonLat> ring) {
        double sum = 0;
        for (int i = 0; i < ring.size() - 1; i++) {
            Geometry.LonLat a = ring.get(i);
            Geometry.LonLat b = ring.get(i + 1);
            sum += a.lon() * b.lat() - b.lon() * a.lat();
        }
        return sum / 2.0;
    }

    private final class Shapefile implements AutoCloseable {
        private final String base;
        private final int shapeType;
        private final RandomAccessFile shp;
        private final RandomAccessFile shx;
        private final RandomAccessFile dbf;
        private final int recordLength;
        private int count;
        private boolean closed;
        private double xmin = Double.POSITIVE_INFINITY;
        private double ymin = Double.POSITIVE_INFINITY;
        private double xmax = Double.NEGATIVE_INFINITY;
        private double ymax = Double.NEGATIVE_INFINITY;

        private Shapefile(String base, int shapeType, RandomAccessFile shp, RandomAccessFile shx, RandomAccessFile dbf) throws IOException {
            this.base = base;
            this.shapeType = shapeType;
            this.shp = shp;
            this.shx = shx;
            this.dbf = dbf;
            this.recordLength = 1 + DbfFields.totalWidth();
            byte[] header = new byte[100];
            shp.write(header);
            shx.write(header);
            dbf.write(DbfFields.header(0));
        }

        Path path(String suffix) {
            return directory.resolve(base + suffix);
        }

        void addPoint(ExportFeature feature, double lon, double lat) throws IOException {
            grow(lon, lat);
            int contentWords = 10;
            beginRecord(contentWords);
            writeIntLE(shp, SHAPE_POINT);
            writeDoubleLE(shp, lon);
            writeDoubleLE(shp, lat);
            endRecord(feature);
        }

        void addMultiPoint(ExportFeature feature, List<Geometry.LonLat> points) throws IOException {
            if (points.isEmpty()) {
                return;
            }
            double[] box = new double[] {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
            for (Geometry.LonLat point : points) {
                grow(point.lon(), point.lat());
                expand(box, point.lon(), point.lat());
            }
            int contentBytes = 40 + 16 * points.size();
            beginRecord(contentBytes / 2);
            writeIntLE(shp, SHAPE_MULTIPOINT);
            writeBox(box);
            writeIntLE(shp, points.size());
            for (Geometry.LonLat point : points) {
                writeDoubleLE(shp, point.lon());
                writeDoubleLE(shp, point.lat());
            }
            endRecord(feature);
        }

        void addPoly(ExportFeature feature, List<List<Geometry.LonLat>> parts, boolean polygon) throws IOException {
            List<List<Geometry.LonLat>> kept = new ArrayList<>();
            int numPoints = 0;
            for (List<Geometry.LonLat> part : parts) {
                if (part.size() >= (polygon ? 4 : 2)) {
                    kept.add(part);
                    numPoints += part.size();
                }
            }
            if (kept.isEmpty()) {
                return;
            }
            double[] box = new double[] {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
            for (List<Geometry.LonLat> part : kept) {
                for (Geometry.LonLat point : part) {
                    grow(point.lon(), point.lat());
                    expand(box, point.lon(), point.lat());
                }
            }
            int contentBytes = 44 + 4 * kept.size() + 16 * numPoints;
            beginRecord(contentBytes / 2);
            writeIntLE(shp, polygon ? SHAPE_POLYGON : SHAPE_POLYLINE);
            writeBox(box);
            writeIntLE(shp, kept.size());
            writeIntLE(shp, numPoints);
            int cursor = 0;
            for (List<Geometry.LonLat> part : kept) {
                writeIntLE(shp, cursor);
                cursor += part.size();
            }
            for (List<Geometry.LonLat> part : kept) {
                for (Geometry.LonLat point : part) {
                    writeDoubleLE(shp, point.lon());
                    writeDoubleLE(shp, point.lat());
                }
            }
            endRecord(feature);
        }

        private void beginRecord(int contentWords) throws IOException {
            long offset = shp.getFilePointer();
            if (offset % 2 != 0 || offset / 2 > Integer.MAX_VALUE) {
                throw new IOException("Shapefile 超过 2GB 上限");
            }
            writeIntBE(shx, (int) (offset / 2));
            writeIntBE(shx, contentWords);
            writeIntBE(shp, count + 1);
            writeIntBE(shp, contentWords);
        }

        private void endRecord(ExportFeature feature) throws IOException {
            dbf.write(DbfFields.record(feature));
            count++;
            written++;
        }

        void finish() throws IOException {
            if (count == 0 || xmin == Double.POSITIVE_INFINITY) {
                throw new IOException("Shapefile 没有可写的几何: " + base);
            }
            long shpBytes = shp.length();
            long shxBytes = shx.length();
            if (shpBytes / 2 > Integer.MAX_VALUE || shxBytes / 2 > Integer.MAX_VALUE) {
                throw new IOException("Shapefile 超过 2GB 上限");
            }
            writeFileHeader(shp, shapeType, (int) (shpBytes / 2));
            writeFileHeader(shx, shapeType, (int) (shxBytes / 2));
            dbf.seek(4);
            writeIntLE(dbf, count);
            dbf.seek(dbf.length());
            dbf.write(0x1A);
        }

        private void writeFileHeader(RandomAccessFile file, int type, int fileWords) throws IOException {
            file.seek(0);
            writeIntBE(file, 9994);
            writeIntBE(file, 0);
            writeIntBE(file, 0);
            writeIntBE(file, 0);
            writeIntBE(file, 0);
            writeIntBE(file, 0);
            writeIntBE(file, fileWords);
            writeIntLE(file, 1000);
            writeIntLE(file, type);
            writeDoubleLE(file, xmin);
            writeDoubleLE(file, ymin);
            writeDoubleLE(file, xmax);
            writeDoubleLE(file, ymax);
            writeDoubleLE(file, 0);
            writeDoubleLE(file, 0);
            writeDoubleLE(file, 0);
            writeDoubleLE(file, 0);
        }

        private void writeBox(double[] box) throws IOException {
            writeDoubleLE(shp, box[0]);
            writeDoubleLE(shp, box[1]);
            writeDoubleLE(shp, box[2]);
            writeDoubleLE(shp, box[3]);
        }

        private void grow(double lon, double lat) {
            xmin = Math.min(xmin, lon);
            ymin = Math.min(ymin, lat);
            xmax = Math.max(xmax, lon);
            ymax = Math.max(ymax, lat);
        }

        @Override
        public void close() throws IOException {
            if (closed) {
                return;
            }
            closed = true;
            IOException failure = null;
            for (RandomAccessFile file : List.of(shp, shx, dbf)) {
                try {
                    file.close();
                } catch (IOException ex) {
                    failure = ex;
                }
            }
            if (failure != null) {
                throw failure;
            }
        }
    }

    private static void expand(double[] box, double lon, double lat) {
        box[0] = Math.min(box[0], lon);
        box[1] = Math.min(box[1], lat);
        box[2] = Math.max(box[2], lon);
        box[3] = Math.max(box[3], lat);
    }

    static void writeIntBE(RandomAccessFile file, int value) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN);
        buffer.putInt(value);
        file.write(buffer.array());
    }

    static void writeIntLE(RandomAccessFile file, int value) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(value);
        file.write(buffer.array());
    }

    static void writeDoubleLE(RandomAccessFile file, double value) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putDouble(value);
        file.write(buffer.array());
    }

    /**
     * DBF III。字段名已压到 10 字符以内；.cpg 声明 UTF-8。
     */
    static final class DbfFields {
        private record Field(String name, char type, int length, java.util.function.Function<ExportFeature, String> value) {
        }

        private static final List<Field> FIELDS = List.of(
                new Field("OSM_ID", 'N', 20, feature -> Long.toString(feature.osmId())),
                new Field("OSM_TYPE", 'C', 10, ExportFeature::osmType),
                new Field("LAYER", 'C', 16, ExportFeature::layer),
                new Field("SUBTYPE", 'C', 64, ExportFeature::subtype),
                new Field("NAME", 'C', 200, ExportFeature::name),
                new Field("REGION", 'C', 32, ExportFeature::regionCode),
                text("HIGHWAY", 40, "highway"),
                text("RAILWAY", 40, "railway"),
                text("WATERWAY", 40, "waterway"),
                text("BUILDING", 40, "building"),
                text("LANDUSE", 40, "landuse"),
                text("NATURAL", 32, "natural"),
                text("AMENITY", 48, "amenity"),
                text("SHOP", 32, "shop"),
                text("TOURISM", 32, "tourism"),
                text("HISTORIC", 32, "historic"),
                text("OFFICE", 32, "office"),
                text("LEISURE", 32, "leisure"),
                text("PLACE", 32, "place"),
                text("BOUNDARY", 32, "boundary"),
                text("ADMIN_LVL", 8, "admin_level"),
                text("REF", 48, "ref"),
                text("ONEWAY", 8, "oneway"),
                text("BRIDGE", 8, "bridge"),
                text("TUNNEL", 8, "tunnel"),
                text("POPULATION", 16, "population"),
                text("NAME_ZH", 200, "name:zh")
        );

        private static Field text(String name, int length, String key) {
            return new Field(name, 'C', length, feature -> feature.prop(key));
        }

        static int totalWidth() {
            int width = 0;
            for (Field field : FIELDS) {
                width += field.length;
            }
            return width;
        }

        static List<String> names() {
            return FIELDS.stream().map(Field::name).toList();
        }

        static byte[] header(int records) {
            int headerLength = 32 + 32 * FIELDS.size() + 1;
            byte[] bytes = new byte[headerLength];
            bytes[0] = 0x03;
            LocalDate today = LocalDate.now();
            bytes[1] = (byte) (today.getYear() - 1900);
            bytes[2] = (byte) today.getMonthValue();
            bytes[3] = (byte) today.getDayOfMonth();
            putIntLE(bytes, 4, records);
            putShortLE(bytes, 8, headerLength);
            putShortLE(bytes, 10, 1 + totalWidth());
            int offset = 32;
            for (Field field : FIELDS) {
                byte[] name = field.name.getBytes(StandardCharsets.US_ASCII);
                System.arraycopy(name, 0, bytes, offset, Math.min(name.length, 10));
                bytes[offset + 11] = (byte) field.type;
                bytes[offset + 16] = (byte) field.length;
                bytes[offset + 17] = 0;
                offset += 32;
            }
            bytes[headerLength - 1] = 0x0D;
            return bytes;
        }

        static byte[] record(ExportFeature feature) {
            byte[] bytes = new byte[1 + totalWidth()];
            bytes[0] = 0x20;
            int offset = 1;
            for (Field field : FIELDS) {
                byte[] fitted = field.type == 'N'
                        ? fitNumber(field.value.apply(feature), field.length)
                        : fitText(field.value.apply(feature), field.length);
                System.arraycopy(fitted, 0, bytes, offset, field.length);
                offset += field.length;
            }
            return bytes;
        }

        static byte[] fitText(String value, int width) {
            byte[] raw = (value == null ? "" : value).getBytes(StandardCharsets.UTF_8);
            byte[] padded = spaces(width);
            int end = 0;
            int index = 0;
            while (index < raw.length) {
                int need = utf8Length(raw[index] & 0xFF);
                if (need < 1 || index + need > raw.length || index + need > width) {
                    break;
                }
                index += need;
                end = index;
            }
            if (end > 0) {
                System.arraycopy(raw, 0, padded, 0, end);
            }
            return padded;
        }

        private static int utf8Length(int lead) {
            if ((lead & 0x80) == 0) {
                return 1;
            }
            if ((lead & 0xE0) == 0xC0) {
                return 2;
            }
            if ((lead & 0xF0) == 0xE0) {
                return 3;
            }
            if ((lead & 0xF8) == 0xF0) {
                return 4;
            }
            return 0;
        }

        static byte[] fitNumber(String value, int width) {
            String text = value == null ? "" : value;
            if (text.length() > width) {
                text = text.substring(text.length() - width);
            }
            byte[] padded = spaces(width);
            byte[] raw = text.getBytes(StandardCharsets.US_ASCII);
            System.arraycopy(raw, 0, padded, width - raw.length, raw.length);
            return padded;
        }

        private static byte[] spaces(int width) {
            byte[] padded = new byte[width];
            Arrays.fill(padded, (byte) ' ');
            return padded;
        }

        private static void putIntLE(byte[] bytes, int offset, int value) {
            bytes[offset] = (byte) value;
            bytes[offset + 1] = (byte) (value >>> 8);
            bytes[offset + 2] = (byte) (value >>> 16);
            bytes[offset + 3] = (byte) (value >>> 24);
        }

        private static void putShortLE(byte[] bytes, int offset, int value) {
            bytes[offset] = (byte) value;
            bytes[offset + 1] = (byte) (value >>> 8);
        }
    }
}

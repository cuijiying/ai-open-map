package com.aomap.ingest.repo;

import com.aomap.ingest.domain.LayerCountRow;
import com.aomap.ingest.domain.RegionCountRow;
import com.aomap.ingest.mapper.FeatureMapper;
import org.postgresql.copy.CopyManager;
import org.postgresql.core.BaseConnection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.io.StringReader;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Repository
public class FeatureRepository {

    private static final Logger log = LoggerFactory.getLogger(FeatureRepository.class);
    private static final String COPY_SQL = """
            COPY osm_feature_stage (osm_id, osm_type, layer, sub_type, name, props, wkt, job_id)
            FROM STDIN WITH (FORMAT csv)
            """;

    private final FeatureMapper features;
    private final DataSource dataSource;
    private final OsmFeatureSchema schema;

    public FeatureRepository(FeatureMapper features, DataSource dataSource, OsmFeatureSchema schema) {
        this.features = features;
        this.dataSource = dataSource;
        this.schema = schema;
    }

    public void deleteStage(long jobId) {
        features.deleteStage(jobId);
    }

    public void copy(long jobId, List<StagedFeature> rows) {
        if (rows.isEmpty()) {
            return;
        }
        StringBuilder csv = new StringBuilder(rows.size() * 160);
        for (StagedFeature row : rows) {
            csv.append(row.osmId()).append(',')
                    .append(row.osmType()).append(',')
                    .append(csv(row.layer())).append(',')
                    .append(csv(row.subType())).append(',')
                    .append(csv(row.name())).append(',')
                    .append(csv(row.props())).append(',')
                    .append(csv(row.wkt())).append(',')
                    .append(jobId)
                    .append('\n');
        }
        try (Connection connection = dataSource.getConnection()) {
            CopyManager copyManager = new CopyManager(connection.unwrap(BaseConnection.class));
            copyManager.copyIn(COPY_SQL, new StringReader(csv.toString()));
        } catch (Exception ex) {
            throw new IllegalStateException("写入解析缓冲表失败: " + ex.getMessage(), ex);
        }
    }

    public long countStage(long jobId) {
        return features.countStage(jobId);
    }

    public long countStored(String regionCode) {
        return features.countFeatures(FeatureTables.requireCode(regionCode));
    }

    public void startBuild(String regionCode) {
        schema.ensureReady();
        String code = FeatureTables.requireCode(regionCode);
        String table = FeatureTables.build(code);
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("SET statement_timeout = 0");
            try {
                statement.execute(PublishSql.drop(FeatureTables.retired(code)));
                statement.execute(PublishSql.drop(table));
                statement.execute("CREATE SEQUENCE IF NOT EXISTS osm_feature_id_seq");
                statement.execute(PublishSql.createBuild(table, code));
            } finally {
                statement.execute("RESET statement_timeout");
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("创建发布缓冲失败: " + ex.getMessage(), ex);
        }
    }

    public CopyResult copyIntoBuild(long jobId, String regionCode) {
        String code = FeatureTables.requireCode(regionCode);
        String table = FeatureTables.build(code);
        try {
            return new CopyResult(insertAll(jobId, code, table), 0, "");
        } catch (SQLException ex) {
            if (!isGeometryParseFailure(ex)) {
                throw new IllegalStateException("写入发布缓冲失败: " + ex.getMessage(), ex);
            }
            log.warn("整批写入发布缓冲失败，改为跳过无法解析的几何: {}", ex.getMessage());
            try {
                return insertSkippingUnparsed(jobId, code, table);
            } catch (SQLException nested) {
                throw new IllegalStateException("写入发布缓冲失败: " + nested.getMessage(), nested);
            }
        }
    }

    private long insertAll(long jobId, String code, String table) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                try (Statement statement = connection.createStatement()) {
                    statement.execute("SET LOCAL statement_timeout = 0");
                }
                long count;
                try (PreparedStatement statement = connection.prepareStatement(PublishSql.insertBuild(table))) {
                    statement.setString(1, code);
                    statement.setLong(2, jobId);
                    statement.setLong(3, jobId);
                    count = statement.executeUpdate();
                }
                connection.commit();
                return count;
            } catch (SQLException ex) {
                connection.rollback();
                throw ex;
            } finally {
                restoreAutoCommit(connection);
            }
        }
    }

    private CopyResult insertSkippingUnparsed(long jobId, String code, String table) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                try (Statement statement = connection.createStatement()) {
                    statement.execute("SET LOCAL statement_timeout = 0");
                    statement.execute(PublishSql.tryGeomFunction());
                    statement.execute(PublishSql.dropParsedGeoms());
                    statement.execute(PublishSql.parseStageGeoms(jobId));
                }
                long loaded;
                try (PreparedStatement statement = connection.prepareStatement(PublishSql.insertParsed(table))) {
                    statement.setString(1, code);
                    statement.setLong(2, jobId);
                    loaded = statement.executeUpdate();
                }
                List<String> skipped = new ArrayList<>();
                try (Statement statement = connection.createStatement();
                     ResultSet rows = statement.executeQuery(PublishSql.selectUnparsed())) {
                    while (rows.next()) {
                        skipped.add(skippedLabel(rows));
                    }
                }
                connection.commit();
                String note = skipNote(loaded, skipped);
                logSkipped(skipped, note);
                return new CopyResult(loaded, skipped.size(), note);
            } catch (SQLException ex) {
                connection.rollback();
                throw ex;
            } finally {
                restoreAutoCommit(connection);
            }
        }
    }

    private static void logSkipped(List<String> skipped, String note) {
        if (skipped.isEmpty()) {
            return;
        }
        int limit = Math.min(skipped.size(), 50);
        for (int i = 0; i < limit; i++) {
            log.warn("跳过无法入库的几何 {}", skipped.get(i));
        }
        if (skipped.size() > limit) {
            log.warn("另有 {} 条无法入库的几何未逐条列出", skipped.size() - limit);
        }
        log.warn(note);
    }

    private static String skippedLabel(ResultSet rows) throws SQLException {
        String subType = rows.getString(4);
        String label = rows.getString(2) + "/" + rows.getLong(1) + "/" + rows.getString(3);
        if (subType != null && !subType.isBlank()) {
            label += "/" + subType;
        }
        return label;
    }

    private static String skipNote(long loaded, List<String> skipped) {
        if (skipped.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        builder.append("已写入 ").append(loaded).append(" 条，跳过 ").append(skipped.size()).append(" 条无法解析的几何：");
        int limit = Math.min(skipped.size(), 20);
        for (int i = 0; i < limit; i++) {
            if (i > 0) {
                builder.append('，');
            }
            builder.append(skipped.get(i));
        }
        if (skipped.size() > limit) {
            builder.append(" 等");
        }
        return builder.toString();
    }

    static boolean isGeometryParseFailure(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            String message = current.getMessage();
            if (message == null) {
                continue;
            }
            String text = message.toLowerCase(Locale.ROOT);
            if (text.contains("non-closed")
                    || text.contains("parse error")
                    || text.contains("linearring")
                    || text.contains("invalid number of points")
                    || text.contains("geometry requires more points")
                    || text.contains("too few points")
                    || text.contains("geometry contains")) {
                return true;
            }
        }
        return false;
    }

    public void indexBuild(String regionCode) {
        String table = FeatureTables.build(regionCode);
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                try (Statement statement = connection.createStatement()) {
                    statement.execute("SET LOCAL statement_timeout = 0");
                    for (String sql : PublishSql.indexBuild(table)) {
                        statement.execute(sql);
                    }
                    statement.execute("ANALYZE " + table);
                }
                connection.commit();
            } catch (SQLException ex) {
                connection.rollback();
                throw ex;
            } finally {
                restoreAutoCommit(connection);
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("为发布缓冲建索引失败: " + ex.getMessage(), ex);
        }
    }

    public void publishBuild(String regionCode) {
        String code = FeatureTables.requireCode(regionCode);
        IllegalStateException last = null;
        for (int attempt = 1; attempt <= 4; attempt++) {
            try {
                swapOnce(code);
                return;
            } catch (IllegalStateException ex) {
                last = ex;
                if (!isLockTimeout(ex) || attempt == 4) {
                    throw ex;
                }
                sleep(attempt);
            }
        }
        throw last == null ? new IllegalStateException("切换省份数据失败") : last;
    }

    public void abortBuild(String regionCode) {
        try {
            String table = FeatureTables.build(regionCode);
            try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
                statement.execute(PublishSql.drop(table));
            }
        } catch (RuntimeException | SQLException ex) {
            log.warn("清理发布缓冲失败: {}", ex.getMessage());
        }
    }

    private void swapOnce(String code) {
        String partition = FeatureTables.partition(code);
        String build = FeatureTables.build(code);
        String retired = FeatureTables.retired(code);
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                boolean replace = partitionExists(connection, partition);
                copyParentChecks(connection, build);
                try (Statement statement = connection.createStatement()) {
                    for (String sql : PublishSql.swap(partition, build, retired, code, replace)) {
                        statement.execute(sql);
                    }
                }
                connection.commit();
            } catch (SQLException ex) {
                connection.rollback();
                throw new IllegalStateException("切换省份数据失败: " + ex.getMessage(), ex);
            } finally {
                restoreAutoCommit(connection);
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("切换省份数据失败: " + ex.getMessage(), ex);
        }
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("ANALYZE " + partition);
            statement.execute(PublishSql.drop(retired));
        } catch (SQLException ex) {
            log.warn("省份 {} 已切换，整理统计信息失败: {}", code, ex.getMessage());
        }
    }

    private static void copyParentChecks(Connection connection, String table) throws SQLException {
        List<String> names = new ArrayList<>();
        List<String> definitions = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT conname, pg_get_constraintdef(oid)
                  FROM pg_constraint
                 WHERE conrelid = 'public.osm_feature'::regclass
                   AND contype = 'c'
                 ORDER BY conname
                """)) {
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    names.add(rs.getString(1));
                    definitions.add(rs.getString(2));
                }
            }
        }
        try (Statement statement = connection.createStatement()) {
            for (int i = 0; i < names.size(); i++) {
                for (String sql : PublishSql.copyCheck(table, names.get(i), definitions.get(i))) {
                    statement.execute(sql);
                }
            }
        }
    }

    private static boolean partitionExists(Connection connection, String partition) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT EXISTS (
                    SELECT 1
                      FROM pg_class child
                      JOIN pg_inherits inh ON inh.inhrelid = child.oid
                      JOIN pg_class parent ON parent.oid = inh.inhparent
                     WHERE parent.relname = 'osm_feature'
                       AND child.relname = ?
                )
                """)) {
            statement.setString(1, partition);
            try (ResultSet rs = statement.executeQuery()) {
                rs.next();
                return rs.getBoolean(1);
            }
        }
    }

    private static void restoreAutoCommit(Connection connection) {
        try {
            connection.setAutoCommit(true);
        } catch (SQLException ex) {
            log.warn("归还连接时恢复自动提交失败: {}", ex.getMessage());
        }
    }

    private static boolean isLockTimeout(Throwable ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof SQLException sql && "55P03".equals(sql.getSQLState())) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static void sleep(int attempt) {
        try {
            Thread.sleep(400L * attempt);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("切换省份数据被中断");
        }
    }

    public Map<String, Long> countByLayer(String regionCode) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (LayerCountRow row : features.countByLayer(regionCode)) {
            counts.put(row.getLayer(), row.getCount());
        }
        return counts;
    }

    public Map<String, Long> countByRegion() {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (RegionCountRow row : features.countByRegion()) {
            counts.put(row.getRegionCode(), row.getCount() == null ? 0L : row.getCount());
        }
        return counts;
    }

    static String csv(String value) {
        if (value == null) {
            return "";
        }
        boolean quote = value.indexOf(',') >= 0
                || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0
                || value.indexOf('\r') >= 0;
        String escaped = value.replace("\"", "\"\"");
        return quote ? "\"" + escaped + "\"" : escaped;
    }

    public record CopyResult(long loaded, long skipped, String note) {
    }

    public record StagedFeature(
            long osmId,
            String osmType,
            String layer,
            String subType,
            String name,
            String props,
            String wkt
    ) {
    }
}

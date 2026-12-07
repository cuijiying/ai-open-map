package com.aomap.geo.export;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Repository
public class JdbcFeatureExportSource implements FeatureExportSource {

    private static final Logger log = LoggerFactory.getLogger(JdbcFeatureExportSource.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final DataSource dataSource;

    public JdbcFeatureExportSource(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public ExportCensus census(ExportQuery query) {
        List<Object> params = new ArrayList<>();
        String sql = ExportSql.census(query, params);
        Map<String, Long> counts = new LinkedHashMap<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, params);
            statement.setQueryTimeout(90);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    counts.put(rows.getString(1), rows.getLong(2));
                }
            }
        } catch (SQLException ex) {
            throw new UncategorizedSQLException("统计导出要素", sql, ex);
        }
        return new ExportCensus(counts);
    }

    @Override
    public List<ExportFeature> sample(ExportQuery query, int limit) {
        List<Object> params = new ArrayList<>();
        String sql = ExportSql.sample(query, limit, params);
        List<ExportFeature> features = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, params);
            statement.setQueryTimeout(60);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    Geometry geometry = Geometry.Parser.parse(rows.getString(8));
                    if (geometry == null) {
                        continue;
                    }
                    features.add(feature(rows, geometry));
                }
            }
        } catch (SQLException ex) {
            throw new UncategorizedSQLException("预览导出要素", sql, ex);
        }
        return features;
    }

    @Override
    public void forEach(ExportQuery query, int maxFeatures, ExportConsumer consumer) throws IOException {
        List<Object> params = new ArrayList<>();
        String sql = ExportSql.stream(query, maxFeatures, params);
        int skipped = 0;
        try (Connection connection = dataSource.getConnection()) {
            connection.setReadOnly(true);
            connection.setAutoCommit(false);
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                bind(statement, params);
                statement.setQueryTimeout(90);
                statement.setFetchSize(500);
                try (ResultSet rows = statement.executeQuery()) {
                    while (rows.next()) {
                        Geometry geometry = Geometry.Parser.parse(rows.getString(8));
                        if (geometry == null) {
                            skipped++;
                            continue;
                        }
                        consumer.accept(feature(rows, geometry));
                    }
                }
            }
            connection.commit();
        } catch (SQLException ex) {
            throw new UncategorizedSQLException("读取导出要素", sql, ex);
        }
        if (skipped > 0) {
            log.warn("导出时跳过 {} 条无法解析的几何", skipped);
        }
    }

    private static void bind(PreparedStatement statement, List<Object> params) throws SQLException {
        for (int i = 0; i < params.size(); i++) {
            Object value = params.get(i);
            if (value instanceof Long number) {
                statement.setLong(i + 1, number);
            } else if (value instanceof Integer number) {
                statement.setInt(i + 1, number);
            } else if (value instanceof Double number) {
                statement.setDouble(i + 1, number);
            } else {
                statement.setString(i + 1, String.valueOf(value));
            }
        }
    }

    private static ExportFeature feature(ResultSet rows, Geometry geometry) throws SQLException {
        return new ExportFeature(
                rows.getLong(1),
                rows.getString(2),
                rows.getString(3),
                rows.getString(4),
                rows.getString(5),
                rows.getString(6),
                props(rows.getString(7)),
                geometry
        );
    }

    static Map<String, String> props(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            JsonNode node = MAPPER.readTree(json);
            if (!node.isObject()) {
                return Map.of();
            }
            Map<String, String> values = new LinkedHashMap<>();
            node.fields().forEachRemaining(entry -> {
                JsonNode value = entry.getValue();
                if (value != null && value.isValueNode() && !value.isNull()) {
                    values.put(entry.getKey(), value.asText());
                }
            });
            return values;
        } catch (IOException ex) {
            return Map.of();
        }
    }
}

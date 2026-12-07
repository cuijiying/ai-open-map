package com.aomap.geo.admin;

import com.aomap.common.geo.Regions;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

@Repository
public class JdbcAdminSource implements AdminSource {

    private final DataSource dataSource;

    public JdbcAdminSource(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public List<AdminUnit> list(List<String> regions) {
        List<Object> params = new ArrayList<>();
        String sql = AdminSql.catalog(regions, params);
        List<AdminUnit> units = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, params);
            statement.setQueryTimeout(60);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    AdminUnit unit = mapCatalog(rows);
                    if (unit != null) {
                        units.add(unit);
                    }
                }
            }
        } catch (SQLException ex) {
            throw new UncategorizedSQLException("读取行政区划", sql, ex);
        }
        return units;
    }

    @Override
    public List<AdminUnit> find(List<String> regions, List<AdminId> ids) {
        List<Object> params = new ArrayList<>();
        String sql = AdminSql.find(regions, ids, params);
        List<AdminUnit> units = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, params);
            statement.setQueryTimeout(30);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    AdminUnit unit = mapFound(rows);
                    if (unit != null) {
                        units.add(unit);
                    }
                }
            }
        } catch (SQLException ex) {
            throw new UncategorizedSQLException("核对行政区划", sql, ex);
        }
        return units;
    }

    private static AdminUnit mapCatalog(ResultSet rows) throws SQLException {
        String region = canonicalRegion(rows.getString(1));
        if (region == null) {
            return null;
        }
        long osmId = rows.getLong(2);
        String osmType = rows.getString(3);
        String adminLevel = rows.getString(4);
        String name = rows.getString(5);
        AdminLevel level = AdminLevel.ofStored(adminLevel);
        if (level == null || name == null || name.isBlank() || osmType == null) {
            return null;
        }
        String parentType = rows.getString(11);
        long parentOsmId = rows.getLong(12);
        String parentId = rows.wasNull() || parentType == null || parentType.isBlank()
                ? null
                : new AdminId(region, parentType.trim().toLowerCase(), parentOsmId).text();
        return new AdminUnit(
                new AdminId(region, osmType.trim().toLowerCase(), osmId).text(),
                region,
                osmId,
                osmType.trim().toLowerCase(),
                adminLevel.trim(),
                level.code(),
                name.trim(),
                parentId,
                rows.getDouble(6),
                rows.getDouble(7),
                rows.getDouble(8),
                rows.getDouble(9),
                rows.getString(10)
        );
    }

    private static AdminUnit mapFound(ResultSet rows) throws SQLException {
        String region = canonicalRegion(rows.getString(1));
        if (region == null) {
            return null;
        }
        long osmId = rows.getLong(2);
        String osmType = rows.getString(3);
        String adminLevel = rows.getString(4);
        String name = rows.getString(5);
        if (osmType == null || osmType.isBlank()) {
            return null;
        }
        AdminLevel level = AdminLevel.ofStored(adminLevel);
        return new AdminUnit(
                new AdminId(region, osmType.trim().toLowerCase(), osmId).text(),
                region,
                osmId,
                osmType.trim().toLowerCase(),
                adminLevel == null ? "" : adminLevel.trim(),
                level == null ? "" : level.code(),
                name == null ? "" : name.trim(),
                null,
                rows.getDouble(6),
                rows.getDouble(7),
                rows.getDouble(8),
                rows.getDouble(9),
                null
        );
    }

    private static String canonicalRegion(String code) {
        return Regions.find(code).map(Regions.Region::code).orElse(null);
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
}

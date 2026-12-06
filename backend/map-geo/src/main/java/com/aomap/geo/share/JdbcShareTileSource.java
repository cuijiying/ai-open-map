package com.aomap.geo.share;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

@Component
public class JdbcShareTileSource implements ShareTileSource {

    private final JdbcTemplate jdbc;

    public JdbcShareTileSource(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public byte[] mvt(ShareSpec spec, int z, int x, int y) {
        if (z >= 12) {
            jdbc.execute("SET LOCAL enable_bitmapscan = off");
            jdbc.execute("SET LOCAL max_parallel_workers_per_gather = 0");
        }
        List<Object> params = new ArrayList<>();
        String sql = ShareTileSql.mvt(spec, z, x, y, params);
        String encoded = jdbc.query(sql, rs -> rs.next() ? rs.getString(1) : null, params.toArray());
        return decode(encoded);
    }

    @Override
    @Transactional(readOnly = true)
    public double[] extent(List<String> regions) {
        List<Object> params = new ArrayList<>();
        String sql = ShareTileSql.extent(regions, params);
        return jdbc.query(sql, rs -> {
            if (!rs.next() || rs.getObject(1) == null) {
                return null;
            }
            return new double[] {rs.getDouble(1), rs.getDouble(2), rs.getDouble(3), rs.getDouble(4)};
        }, params.toArray());
    }

    static byte[] decode(String encoded) {
        if (encoded == null || encoded.isBlank()) {
            return new byte[0];
        }
        return Base64.getMimeDecoder().decode(encoded);
    }
}

package com.aomap.geo.admin;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

public record AdminCatalog(List<String> regions, List<LevelInfo> levels, List<UnitView> units) {

    public record LevelInfo(
            String code,
            String label,
            List<String> adminLevels,
            int count,
            boolean available,
            String note
    ) {
    }

    public record UnitView(
            String id,
            String region,
            String regionName,
            long osmId,
            String osmType,
            String level,
            String levelLabel,
            String adminLevel,
            String name,
            String parentId,
            double[] bbox,
            JsonNode geometry
    ) {
    }
}

package com.aomap.geo.admin;

/**
 * 已发布数据里的一块行政区划面。geometryJson 只给地图画简化边界，导出仍用库里的原几何。
 */
public record AdminUnit(
        String id,
        String region,
        long osmId,
        String osmType,
        String adminLevel,
        String level,
        String name,
        String parentId,
        double minLon,
        double minLat,
        double maxLon,
        double maxLat,
        String geometryJson
) {

    public AdminUnit {
        parentId = parentId == null || parentId.isBlank() ? null : parentId;
        geometryJson = geometryJson == null || geometryJson.isBlank() ? null : geometryJson;
        name = name == null ? "" : name;
        level = level == null ? "" : level;
        adminLevel = adminLevel == null ? "" : adminLevel;
    }

    public AdminUnit detachParent() {
        return new AdminUnit(id, region, osmId, osmType, adminLevel, level, name, null,
                minLon, minLat, maxLon, maxLat, geometryJson);
    }

    public boolean finiteBbox() {
        return Double.isFinite(minLon) && Double.isFinite(minLat)
                && Double.isFinite(maxLon) && Double.isFinite(maxLat)
                && minLon < maxLon && minLat < maxLat;
    }
}

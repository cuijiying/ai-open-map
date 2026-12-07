package com.aomap.geo.export;

public enum ExportScope {
    REGIONS,
    ADMINS,
    BBOX;

    public static ExportScope parse(String raw) {
        if (raw == null || raw.isBlank() || "regions".equalsIgnoreCase(raw.trim())) {
            return REGIONS;
        }
        if ("admins".equalsIgnoreCase(raw.trim())) {
            return ADMINS;
        }
        if ("bbox".equalsIgnoreCase(raw.trim())) {
            return BBOX;
        }
        throw new IllegalArgumentException("未知导出范围: " + raw + "。可选 regions（已选省份）、admins（市县）或 bbox（当前视野）");
    }
}

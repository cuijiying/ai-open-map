package com.aomap.geo.admin;

import java.util.List;

/**
 * 中国 OSM 行政区划里，本系统实际用来筛选导出的三级。
 * 4 是省，5 和 6 是市（含地级和部分直辖市下的区），7 是县。
 * 8 是乡镇，不并进县，避免把没有县级面的数据假装成县。
 */
public enum AdminLevel {
    PROVINCE("province", "省", List.of("4")),
    CITY("city", "市", List.of("5", "6")),
    COUNTY("county", "县", List.of("7"));

    private final String code;
    private final String label;
    private final List<String> adminLevels;

    AdminLevel(String code, String label, List<String> adminLevels) {
        this.code = code;
        this.label = label;
        this.adminLevels = adminLevels;
    }

    public String code() {
        return code;
    }

    public String label() {
        return label;
    }

    public List<String> adminLevels() {
        return adminLevels;
    }

    public static AdminLevel ofStored(String adminLevel) {
        if (adminLevel == null) {
            return null;
        }
        return switch (adminLevel.trim()) {
            case "4" -> PROVINCE;
            case "5", "6" -> CITY;
            case "7" -> COUNTY;
            default -> null;
        };
    }

    public static AdminLevel byCode(String code) {
        if (code == null) {
            return null;
        }
        for (AdminLevel level : values()) {
            if (level.code.equals(code)) {
                return level;
            }
        }
        return null;
    }
}

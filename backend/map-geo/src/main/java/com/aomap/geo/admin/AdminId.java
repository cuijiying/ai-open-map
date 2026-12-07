package com.aomap.geo.admin;

import com.aomap.common.geo.Regions;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 一条行政区划面的稳定编号：省份代码、OSM 类型、OSM id。
 * 省份代码把查询留在对应分区里，类型和 id 一起才能唯一。
 */
public record AdminId(String region, String osmType, long osmId) {

    public static final int MAX_SELECTED = 300;

    public AdminId {
        if (region == null || region.isBlank() || osmType == null || osmType.isBlank() || osmId <= 0) {
            throw new IllegalArgumentException("行政区编号无效");
        }
    }

    public String text() {
        return region + ":" + osmType + ":" + osmId;
    }

    public static AdminId parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("行政区编号无效");
        }
        String token = raw.trim();
        String[] parts = token.split(":");
        if (parts.length != 3) {
            throw new IllegalArgumentException("行政区编号无效: " + token);
        }
        String region = Regions.find(parts[0])
                .map(Regions.Region::code)
                .orElseThrow(() -> new IllegalArgumentException("未知省份: " + parts[0].trim()));
        String type = parts[1].trim().toLowerCase(Locale.ROOT);
        if (!Set.of("node", "way", "relation").contains(type)) {
            throw new IllegalArgumentException("行政区编号无效: " + token);
        }
        long id;
        try {
            id = Long.parseLong(parts[2].trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("行政区编号无效: " + token);
        }
        if (id <= 0) {
            throw new IllegalArgumentException("行政区编号无效: " + token);
        }
        return new AdminId(region, type, id);
    }

    public static List<AdminId> parseList(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        LinkedHashSet<AdminId> ids = new LinkedHashSet<>();
        for (String part : raw.split(",")) {
            if (part == null || part.isBlank()) {
                continue;
            }
            ids.add(parse(part));
        }
        if (ids.size() > MAX_SELECTED) {
            throw new IllegalArgumentException("一次最多选择 " + MAX_SELECTED + " 个市县");
        }
        return new ArrayList<>(ids);
    }
}

package com.aomap.geo.admin;

import com.aomap.common.geo.Regions;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class AdminService {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int MAX_UNITS = 4000;

    private final AdminSource source;

    public AdminService(AdminSource source) {
        this.source = source;
    }

    public AdminCatalog catalog(String regions) {
        List<String> codes = Regions.requireCodes(regions);
        List<AdminUnit> units = sanitize(source.list(codes));
        if (units.size() > MAX_UNITS) {
            throw new IllegalArgumentException("行政区过多，请减少省份后再筛选市县");
        }
        Collator chinese = Collator.getInstance(Locale.CHINA);
        units.sort(Comparator
                .comparingInt((AdminUnit unit) -> rank(unit.level()))
                .thenComparing(AdminUnit::region)
                .thenComparing(AdminUnit::name, chinese));
        return new AdminCatalog(List.copyOf(codes), levelInfos(units), views(units));
    }

    /**
     * 导出只接受市、县的区划面。省用 region_code，不把省界面再套一层空间过滤。
     */
    public List<AdminUnit> require(List<String> regions, List<AdminId> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new IllegalArgumentException("请选择市或县");
        }
        Map<String, AdminUnit> byId = new LinkedHashMap<>();
        for (AdminUnit unit : source.find(regions, ids)) {
            byId.putIfAbsent(unit.id(), unit);
        }
        List<AdminUnit> ordered = new ArrayList<>();
        for (AdminId id : ids) {
            AdminUnit unit = byId.get(id.text());
            if (unit == null || !regions.contains(unit.region())) {
                throw new IllegalArgumentException("未知行政区: " + id.text() + "。请重新选择市或县。");
            }
            if (!AdminLevel.CITY.code().equals(unit.level()) && !AdminLevel.COUNTY.code().equals(unit.level())) {
                String name = unit.name().isBlank() ? id.text() : unit.name();
                throw new IllegalArgumentException("请选择市或县: " + name);
            }
            ordered.add(unit);
        }
        return List.copyOf(ordered);
    }

    private static List<AdminUnit> sanitize(List<AdminUnit> raw) {
        List<AdminUnit> units = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (raw != null) {
            for (AdminUnit unit : raw) {
                if (unit == null || unit.name().isBlank() || unit.level().isBlank() || !seen.add(unit.id())) {
                    continue;
                }
                units.add(unit);
            }
        }
        Set<String> ids = new HashSet<>();
        for (AdminUnit unit : units) {
            ids.add(unit.id());
        }
        List<AdminUnit> linked = new ArrayList<>();
        for (AdminUnit unit : units) {
            if (unit.parentId() != null && !ids.contains(unit.parentId())) {
                linked.add(unit.detachParent());
            } else {
                linked.add(unit);
            }
        }
        return linked;
    }

    private static List<AdminCatalog.LevelInfo> levelInfos(List<AdminUnit> units) {
        List<AdminCatalog.LevelInfo> levels = new ArrayList<>();
        for (AdminLevel level : AdminLevel.values()) {
            int count = 0;
            for (AdminUnit unit : units) {
                if (level.code().equals(unit.level())) {
                    count++;
                }
            }
            boolean available = level == AdminLevel.PROVINCE || count > 0;
            levels.add(new AdminCatalog.LevelInfo(
                    level.code(),
                    level.label(),
                    level.adminLevels(),
                    count,
                    available,
                    note(level, count)
            ));
        }
        return levels;
    }

    private static String note(AdminLevel level, int count) {
        if (level == AdminLevel.PROVINCE) {
            return count > 0
                    ? "省级区划面可以在地图上点选，用来增减已选省份。按省导出使用省级分区，不按省界面裁切。"
                    : "这些省还没有省级区划面。按省导出仍使用已入库的省级分区，地图上不会画出省界。";
        }
        if (count > 0) {
            return "";
        }
        if (level == AdminLevel.CITY) {
            return "已选省份的已发布数据里没有市（admin_level 5 或 6）的区划面，不能按市筛选。";
        }
        return "已选省份的已发布数据里没有县（admin_level 7）的区划面，不能按县筛选。乡镇（admin_level 8）不会当成县。";
    }

    private static List<AdminCatalog.UnitView> views(List<AdminUnit> units) {
        List<AdminCatalog.UnitView> views = new ArrayList<>();
        for (AdminUnit unit : units) {
            AdminLevel level = AdminLevel.byCode(unit.level());
            views.add(new AdminCatalog.UnitView(
                    unit.id(),
                    unit.region(),
                    Regions.find(unit.region()).map(Regions.Region::name).orElse(unit.region()),
                    unit.osmId(),
                    unit.osmType(),
                    unit.level(),
                    level == null ? unit.level() : level.label(),
                    unit.adminLevel(),
                    unit.name(),
                    unit.parentId(),
                    unit.finiteBbox() ? new double[] {unit.minLon(), unit.minLat(), unit.maxLon(), unit.maxLat()} : null,
                    geometry(unit.geometryJson())
            ));
        }
        return views;
    }

    private static JsonNode geometry(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            JsonNode node = MAPPER.readTree(json);
            return node != null && node.isObject() ? node : null;
        } catch (IOException ex) {
            return null;
        }
    }

    private static int rank(String level) {
        AdminLevel parsed = AdminLevel.byCode(level);
        if (parsed == null) {
            return 9;
        }
        return parsed.ordinal();
    }
}

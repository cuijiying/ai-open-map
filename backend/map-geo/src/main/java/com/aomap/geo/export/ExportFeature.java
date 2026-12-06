package com.aomap.geo.export;

import java.util.Map;

public record ExportFeature(
        long osmId,
        String osmType,
        String layer,
        String subtype,
        String name,
        String regionCode,
        Map<String, String> props,
        Geometry geometry
) {
    public ExportFeature {
        osmType = osmType == null ? "" : osmType;
        layer = layer == null ? "" : layer;
        subtype = subtype == null ? "" : subtype;
        name = name == null ? "" : name;
        regionCode = regionCode == null ? "" : regionCode;
        props = props == null || props.isEmpty() ? Map.of() : Map.copyOf(props);
    }

    public String prop(String key) {
        String value = props.get(key);
        return value == null ? "" : value;
    }
}

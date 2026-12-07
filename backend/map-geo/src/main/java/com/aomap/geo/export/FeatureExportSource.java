package com.aomap.geo.export;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 从已发布的 osm_feature 读取导出要素。实现必须按图层分组返回，并且不超过 maxFeatures。
 */
public interface FeatureExportSource {

    ExportCensus census(ExportQuery query);

    void forEach(ExportQuery query, int maxFeatures, ExportConsumer consumer) throws IOException;

    /**
     * 地图预览。默认实现复用 {@link #forEach}，数据库实现可以改成简化几何。
     */
    default List<ExportFeature> sample(ExportQuery query, int limit) throws IOException {
        List<ExportFeature> features = new ArrayList<>();
        forEach(query, limit, features::add);
        return features;
    }
}

package com.aomap.geo.export;

import java.io.IOException;

/**
 * 从已发布的 osm_feature 读取导出要素。实现必须按图层分组返回，并且不超过 maxFeatures。
 */
public interface FeatureExportSource {

    ExportCensus census(ExportQuery query);

    void forEach(ExportQuery query, int maxFeatures, ExportConsumer consumer) throws IOException;
}

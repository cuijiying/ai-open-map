package com.aomap.geo.share;

import java.util.List;

public interface ShareTileSource {

    byte[] mvt(ShareSpec spec, int z, int x, int y);

    /** 已发布几何的 WGS84 范围。没有要素时返回 null。 */
    double[] extent(List<String> regions);
}

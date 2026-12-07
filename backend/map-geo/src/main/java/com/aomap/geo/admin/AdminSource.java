package com.aomap.geo.admin;

import java.util.List;

/**
 * 从已发布的 boundary 面读取行政区。没有对应级别的面时返回空列表，不补静态名录。
 */
public interface AdminSource {

    List<AdminUnit> list(List<String> regions);

    List<AdminUnit> find(List<String> regions, List<AdminId> ids);

    static AdminSource empty() {
        return new AdminSource() {
            @Override
            public List<AdminUnit> list(List<String> regions) {
                return List.of();
            }

            @Override
            public List<AdminUnit> find(List<String> regions, List<AdminId> ids) {
                return List.of();
            }
        };
    }
}

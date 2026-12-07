package com.aomap.ai.dialogue;

import java.util.Set;

/**
 * 前端会真正执行的动作。模型返回名单以外的 type 会被丢掉。
 */
public final class ActionTypes {

    public static final Set<String> ALL = Set.of(
            "show_layers",
            "hide_layers",
            "only_layers",
            "fly_to",
            "markers",
            "clear_markers",
            "set_style",
            "paint_layer",
            "zoom",
            "fit_regions",
            "set_map_regions",
            "open_dock",
            "close_dock",
            "close_assistant",
            "export_data",
            "tile_share",
            "ingest_job",
            "set_basemap",
            "set_labels",
            "set_width",
            "set_opacity",
            "open_models",
            "project",
            "sign_in",
            "sign_out"
    );

    private ActionTypes() {
    }

    public static boolean allowed(String type) {
        return type != null && ALL.contains(type);
    }
}

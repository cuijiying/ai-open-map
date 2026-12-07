package com.aomap.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * 发给 OpenAI 兼容接口的工具定义。页面动作由前端执行，查询由对话服务执行。
 */
public final class AssistantTools {

    private AssistantTools() {
    }

    public static ArrayNode chatTools(ObjectMapper mapper) {
        ArrayNode tools = mapper.createArrayNode();
        for (Spec spec : specs(mapper)) {
            ObjectNode tool = tools.addObject();
            tool.put("type", "function");
            ObjectNode function = tool.putObject("function");
            function.put("name", spec.name());
            function.put("description", spec.description());
            function.set("parameters", spec.parameters());
        }
        return tools;
    }

    public static ArrayNode responsesTools(ObjectMapper mapper) {
        ArrayNode tools = mapper.createArrayNode();
        for (Spec spec : specs(mapper)) {
            ObjectNode tool = tools.addObject();
            tool.put("type", "function");
            tool.put("name", spec.name());
            tool.put("description", spec.description());
            tool.set("parameters", spec.parameters());
        }
        return tools;
    }

    private static Spec[] specs(ObjectMapper mapper) {
        return new Spec[]{
                new Spec("operate_page", "执行页面上的地图、导出、切片、入库或项目操作。可以一次给出多个动作。不要编造数量。", operateParameters(mapper)),
                new Spec("query_data", "查询已入库的地图数据。只有用户明确要统计、查找或分析时才调用。", queryParameters(mapper)),
                new Spec("ask_user", "信息不足时提出一个简短中文问题。choices 必须是用户可以原样再说一遍就能执行的短句。", askParameters(mapper))
        };
    }

    private static ObjectNode operateParameters(ObjectMapper mapper) {
        ObjectNode root = mapper.createObjectNode();
        root.put("type", "object");
        ObjectNode properties = root.putObject("properties");
        properties.putObject("reply").put("type", "string").put("description", "给用户看的中文说明，说明将要发生什么");
        ObjectNode actions = properties.putObject("actions");
        actions.put("type", "array");
        ObjectNode item = actions.putObject("items");
        item.put("type", "object");
        ObjectNode actionProps = item.putObject("properties");
        actionProps.putObject("type").put("type", "string").put("description",
                "show_layers hide_layers only_layers fly_to clear_markers set_style paint_layer zoom fit_regions set_map_regions open_dock close_dock export_data tile_share ingest_job set_basemap set_labels set_width set_opacity open_models project sign_in sign_out");
        actionProps.putObject("layers").put("type", "array").putObject("items").put("type", "string");
        actionProps.putObject("center").put("type", "array").putObject("items").put("type", "number");
        actionProps.putObject("zoom").put("type", "number");
        actionProps.putObject("label").put("type", "string");
        actionProps.putObject("regionCode").put("type", "string");
        ObjectNode args = actionProps.putObject("args");
        args.put("type", "object");
        args.put("description", "字符串参数。导出用 format、scope、run、adminNames、adminLevel、regions、layers；切片用 days、scope、copy、run；入库用 op、region、source");
        args.putObject("additionalProperties").put("type", "string");
        item.putArray("required").add("type");
        root.putArray("required").add("reply").add("actions");
        return root;
    }

    private static ObjectNode queryParameters(ObjectMapper mapper) {
        ObjectNode root = mapper.createObjectNode();
        root.put("type", "object");
        ObjectNode properties = root.putObject("properties");
        properties.putObject("reply").put("type", "string");
        ObjectNode kind = properties.putObject("kind");
        kind.put("type", "string");
        kind.set("enum", mapper.createArrayNode().add("layers").add("stats").add("search").add("analyze"));
        properties.putObject("layer").put("type", "string");
        properties.putObject("keyword").put("type", "string");
        ObjectNode metric = properties.putObject("metric");
        metric.put("type", "string");
        metric.set("enum", mapper.createArrayNode().add("count").add("length").add("area"));
        root.putArray("required").add("reply").add("kind");
        return root;
    }

    private static ObjectNode askParameters(ObjectMapper mapper) {
        ObjectNode root = mapper.createObjectNode();
        root.put("type", "object");
        ObjectNode properties = root.putObject("properties");
        properties.putObject("question").put("type", "string");
        properties.putObject("choices").put("type", "array").putObject("items").put("type", "string");
        root.putArray("required").add("question").add("choices");
        return root;
    }

    private record Spec(String name, String description, ObjectNode parameters) {
    }
}

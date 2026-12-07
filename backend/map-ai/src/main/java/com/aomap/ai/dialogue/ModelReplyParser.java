package com.aomap.ai.dialogue;

import com.aomap.ai.service.LlmClient;
import com.aomap.common.geo.Layers;
import com.aomap.common.geo.Regions;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 把模型的工具调用或 JSON 文本收成页面可以执行的计划。未知动作会被丢掉。
 */
public final class ModelReplyParser {

    private ModelReplyParser() {
    }

    public static DialoguePlan parse(ObjectMapper objectMapper, String content, List<LlmClient.ToolCall> toolCalls) {
        List<MapAction> actions = new ArrayList<>();
        List<FollowUp> followUps = new ArrayList<>();
        List<String> choices = new ArrayList<>();
        String reply = "";
        if (toolCalls != null) {
            for (LlmClient.ToolCall call : toolCalls) {
                JsonNode node = readJson(objectMapper, call.arguments());
                if (node == null) {
                    continue;
                }
                switch (call.name()) {
                    case "operate_page" -> {
                        reply = prefer(reply, node.path("reply").asText(""));
                        node.path("actions").forEach(item -> addAction(actions, item));
                    }
                    case "query_data" -> {
                        reply = prefer(reply, node.path("reply").asText(""));
                        String kind = node.path("kind").asText("");
                        if (!kind.isBlank()) {
                            followUps.add(new FollowUp(kind, text(node, "layer"), text(node, "keyword"), text(node, "metric")));
                        }
                    }
                    case "ask_user" -> {
                        reply = prefer(reply, node.path("question").asText(""));
                        node.path("choices").forEach(item -> addChoice(choices, item.asText("")));
                    }
                    default -> {
                    }
                }
            }
        }
        if (actions.isEmpty() && followUps.isEmpty() && choices.isEmpty()) {
            return parseContent(objectMapper, content, reply);
        }
        if (reply.isBlank()) {
            reply = content == null ? "" : content.trim();
        }
        return new DialoguePlan(reply.isBlank() ? "好的。" : reply, actions, followUps, choices);
    }

    private static DialoguePlan parseContent(ObjectMapper objectMapper, String content, String reply) {
        String raw = content == null ? "" : content.trim();
        if (raw.startsWith("```")) {
            raw = raw.replaceFirst("^```(?:json)?", "").replaceFirst("```$", "").trim();
        }
        JsonNode root = readJson(objectMapper, raw);
        if (root == null || !root.isObject()) {
            String text = reply.isBlank() ? raw : reply;
            return new DialoguePlan(text.isBlank() ? "我没有听清，请再说一次。" : text, List.of(), List.of());
        }
        String parsedReply = prefer(reply, root.path("reply").asText(root.path("question").asText(raw)));
        List<MapAction> actions = new ArrayList<>();
        root.path("actions").forEach(item -> addAction(actions, item));
        List<FollowUp> followUps = new ArrayList<>();
        for (JsonNode node : root.path("followUps")) {
            String kind = node.path("kind").asText("");
            if (!kind.isBlank()) {
                followUps.add(new FollowUp(kind, text(node, "layer"), text(node, "keyword"), text(node, "metric")));
            }
        }
        List<String> choices = new ArrayList<>();
        root.path("choices").forEach(item -> addChoice(choices, item.asText("")));
        return new DialoguePlan(parsedReply, actions, followUps, choices);
    }

    static void addAction(List<MapAction> actions, JsonNode node) {
        if (node == null || !node.isObject()) {
            return;
        }
        String type = node.path("type").asText("");
        if (!ActionTypes.allowed(type)) {
            return;
        }
        List<String> layers = new ArrayList<>();
        node.path("layers").forEach(item -> {
            if (Layers.known(item.asText())) {
                layers.add(item.asText());
            }
        });
        Map<String, List<String>> filters = readFilters(node.path("filters"));
        List<Double> center = null;
        if (node.path("center").size() == 2) {
            double lon = node.path("center").get(0).asDouble();
            double lat = node.path("center").get(1).asDouble();
            if (lon >= -180 && lon <= 180 && lat >= -90 && lat <= 90) {
                center = List.of(lon, lat);
            }
        }
        Double zoom = null;
        if (node.hasNonNull("zoom")) {
            double value = node.path("zoom").asDouble();
            if (value >= 1 && value <= 18) {
                zoom = value;
            }
        }
        String regionCode = text(node, "regionCode");
        if (regionCode != null && Regions.find(regionCode).isEmpty()) {
            regionCode = null;
        }
        if ("fly_to".equals(type) && center == null) {
            return;
        }
        actions.add(new MapAction(
                type,
                layers.isEmpty() ? null : layers,
                filters,
                center,
                zoom,
                text(node, "label"),
                null,
                regionCode,
                readArgs(node.path("args"))
        ));
    }

    private static Map<String, List<String>> readFilters(JsonNode node) {
        if (node == null || !node.isObject()) {
            return null;
        }
        Map<String, List<String>> filters = new LinkedHashMap<>();
        node.fields().forEachRemaining(entry -> {
            if (!Layers.known(entry.getKey()) || !entry.getValue().isArray()) {
                return;
            }
            List<String> values = new ArrayList<>();
            entry.getValue().forEach(item -> {
                String value = item.asText("").trim();
                if (!value.isBlank() && value.length() <= 40 && value.matches("[A-Za-z0-9_]+")) {
                    values.add(value);
                }
            });
            if (!values.isEmpty()) {
                filters.put(entry.getKey(), List.copyOf(values));
            }
        });
        return filters.isEmpty() ? null : filters;
    }

    private static Map<String, String> readArgs(JsonNode node) {
        if (node == null || !node.isObject()) {
            return null;
        }
        Map<String, String> args = new LinkedHashMap<>();
        node.fields().forEachRemaining(entry -> {
            if (args.size() >= 24) {
                return;
            }
            String key = entry.getKey();
            if (key == null || key.length() > 40 || !key.matches("[A-Za-z0-9_]+")) {
                return;
            }
            if (!entry.getValue().isValueNode()) {
                return;
            }
            String value = entry.getValue().asText("").trim();
            if (value.isBlank()) {
                return;
            }
            if (value.length() > 200) {
                value = value.substring(0, 200);
            }
            args.put(key, value);
        });
        return args.isEmpty() ? null : Map.copyOf(args);
    }

    private static void addChoice(List<String> choices, String value) {
        String text = value == null ? "" : value.trim();
        if (text.isBlank() || text.length() > 80 || choices.size() >= 6 || choices.contains(text)) {
            return;
        }
        choices.add(text);
    }

    private static JsonNode readJson(ObjectMapper objectMapper, String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(raw);
        } catch (Exception ex) {
            return null;
        }
    }

    private static String prefer(String current, String next) {
        if (current != null && !current.isBlank()) {
            return current;
        }
        return next == null ? "" : next.trim();
    }

    private static String text(JsonNode node, String field) {
        if (!node.has(field) || node.path(field).isNull()) {
            return null;
        }
        String value = node.path(field).asText("").trim();
        return value.isBlank() ? null : value;
    }
}

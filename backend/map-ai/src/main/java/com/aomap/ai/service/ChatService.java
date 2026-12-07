package com.aomap.ai.service;

import com.aomap.ai.dialogue.DialoguePlan;
import com.aomap.ai.dialogue.FollowUp;
import com.aomap.ai.dialogue.MapAction;
import com.aomap.ai.dialogue.ModelReplyParser;
import com.aomap.ai.dialogue.RuleDialogueEngine;
import com.aomap.ai.domain.ModelRecord;
import com.aomap.common.dto.GeoDtos.AnalysisResult;
import com.aomap.common.dto.GeoDtos.LayerCount;
import com.aomap.common.dto.GeoDtos.SearchHit;
import com.aomap.common.dto.GeoDtos.StatItem;
import com.aomap.common.geo.Layers;
import com.aomap.common.geo.Regions;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
public class ChatService {

    private static final String SYSTEM = """
            你是中文 WebGIS 地图助手。优先调用工具完成用户要求，不要编造要素数量、坐标或分享地址。
            可用图层：highway 道路，railway 铁路，waterway 水系线，water 水体，building 建筑，landuse 土地利用，boundary 行政区划，poi 兴趣点，place 地名。
            operate_page 用来操作页面：显示或隐藏图层、定位、缩放、勾选省份、切换风格、导出、生成矢量切片、入库、打开面板、保存或打开项目。
            导出 format 只能是 geojson、shp、kml；scope 只能是 bbox（当前视野）、regions（已选省份）、admins（市或县）。市县要把 adminNames 设成地名，run=true 才会开始下载。
            矢量切片用 tile_share，days 只能是 7、30 或 90。复制地址时 copy=tilejson 或 xyz。
            入库 ingest_job 的 op 为 start、cancel、retry、test、prebuild、source。
            query_data 只在用户明确要统计、查找或分析时调用。kind 为 layers、stats、search、analyze。
            信息不够时调用 ask_user，只问一个短问题，choices 写成用户可以原样再说的中文短句。
            如果接口不支持工具，就只输出一个 JSON：{"reply":"","actions":[],"followUps":[],"choices":[]}。
            用户只是在提问、没有要求操作时，不要主动改地图。
            """;

    private static final String NO_MODEL = RuleDialogueEngine.HELP
            + "\n\n当前没有启用模型，也没有配置 LLM_BASE_URL 和 LLM_MODEL。上面的指令仍然可以直接说，语音可以使用浏览器麦克风。";

    private final RuleDialogueEngine rules = new RuleDialogueEngine();
    private final ModelConfigService models;
    private final LlmSettings llmSettings;
    private final LlmClient llmClient;
    private final GeoApi geoApi;
    private final ObjectMapper objectMapper;

    public ChatService(ModelConfigService models, LlmSettings llmSettings, LlmClient llmClient, GeoApi geoApi, ObjectMapper objectMapper) {
        this.models = models;
        this.llmSettings = llmSettings;
        this.llmClient = llmClient;
        this.geoApi = geoApi;
        this.objectMapper = objectMapper;
    }

    public ChatResponse chat(ChatRequest request) {
        String text = lastUserText(request);
        if (text.isBlank()) {
            throw new IllegalArgumentException("请输入内容");
        }
        var ruled = rules.plan(text, regionCode(request));
        if (ruled.isPresent()) {
            return finish(ruled.get(), "rule", request);
        }
        ModelRecord model = resolveModel();
        if (model == null) {
            return new ChatResponse(NO_MODEL, "rule", List.of(), List.of(), List.of());
        }
        LlmClient.Completion completion = llmClient.completeWithTools(
                model.getBaseUrl(),
                model.getApiKey(),
                model.getModel(),
                model.getTemperature() == null ? 0.2 : model.getTemperature(),
                model.getProtocol(),
                prompt(request, text)
        );
        return finish(ModelReplyParser.parse(objectMapper, completion.content(), completion.toolCalls()), "model", request);
    }

    private ModelRecord resolveModel() {
        ModelRecord enabled = models.enabled();
        if (enabled != null) {
            return enabled;
        }
        return llmSettings.envModel().orElse(null);
    }

    private ChatResponse finish(DialoguePlan plan, String source, ChatRequest request) {
        List<MapAction> actions = new ArrayList<>(plan.actions() == null ? List.of() : plan.actions());
        List<DataTable> tables = new ArrayList<>();
        StringBuilder reply = new StringBuilder(plan.reply() == null ? "" : plan.reply());
        for (FollowUp followUp : plan.followUps() == null ? List.<FollowUp>of() : plan.followUps()) {
            apply(followUp, request, actions, tables, reply);
        }
        List<String> choices = plan.choices() == null ? List.of() : plan.choices();
        String text = reply.toString().trim();
        if (text.isBlank()) {
            text = choices.isEmpty() ? "好的。" : "需要再确认一下。";
        }
        return new ChatResponse(text, source, actions, tables, choices);
    }

    private void apply(FollowUp followUp, ChatRequest request, List<MapAction> actions, List<DataTable> tables, StringBuilder reply) {
        switch (followUp.kind()) {
            case "layers" -> {
                List<LayerCount> layers = geoApi.layers(regionCodes(request));
                List<List<Object>> rows = new ArrayList<>();
                long total = 0;
                for (LayerCount layer : layers) {
                    rows.add(List.of(layer.label(), layer.count()));
                    total += layer.count();
                }
                tables.add(new DataTable("图层数量", List.of("图层", "数量"), rows));
                reply.append("\n").append(regionLabel(request)).append("共 ").append(total).append(" 条要素。");
            }
            case "stats" -> {
                List<StatItem> items = geoApi.stats(regionCodes(request), followUp.layer());
                List<List<Object>> rows = new ArrayList<>();
                for (StatItem item : items) {
                    rows.add(List.of(item.subtype(), item.count()));
                }
                tables.add(new DataTable(Layers.label(followUp.layer()) + "分类", List.of("类型", "数量"), rows));
                reply.append("\n").append(regionLabel(request)).append("的").append(Layers.label(followUp.layer())).append("共 ")
                        .append(items.stream().mapToLong(StatItem::count).sum()).append(" 条。");
            }
            case "search" -> {
                List<SearchHit> hits = geoApi.search(regionCodes(request), followUp.keyword(), followUp.layer());
                if (hits.isEmpty()) {
                    reply.append("\n没有找到“").append(followUp.keyword()).append("”。");
                    return;
                }
                List<MapAction.Marker> markers = new ArrayList<>();
                List<List<Object>> rows = new ArrayList<>();
                for (SearchHit hit : hits) {
                    markers.add(new MapAction.Marker(hit.name(), hit.layer(), hit.subtype(), hit.lon(), hit.lat()));
                    rows.add(List.of(hit.name(), hit.region() == null ? "" : hit.region(), Layers.label(hit.layer()), hit.subtype() == null ? "" : hit.subtype()));
                }
                actions.add(new MapAction("markers", null, null, null, null, null, markers, null));
                SearchHit first = hits.get(0);
                actions.add(new MapAction("fly_to", null, null, List.of(first.lon(), first.lat()), 13.0, first.name(), null, blankToNull(first.regionCode())));
                tables.add(new DataTable("查找结果", List.of("名称", "省份", "图层", "类型"), rows));
                reply.append("\n找到 ").append(hits.size()).append(" 条，已定位到").append(first.name()).append("。");
            }
            case "analyze" -> {
                double[] bbox = bbox(request);
                AnalysisResult result = geoApi.analyze(regionCodes(request), followUp.layer(), bbox[0], bbox[1], bbox[2], bbox[3]);
                tables.add(new DataTable("视野统计", List.of("指标", "数值"), List.of(
                        List.of("数量", result.count()),
                        List.of("长度", formatLength(result.lengthMeters())),
                        List.of("面积", formatArea(result.areaSquareMeters()))
                )));
                reply.append("\n当前视野内").append(Layers.label(result.layer()))
                        .append(" ").append(result.count()).append(" 条");
                if ("length".equals(followUp.metric())) {
                    reply.append("，长度约 ").append(formatLength(result.lengthMeters()));
                } else if ("area".equals(followUp.metric())) {
                    reply.append("，面积约 ").append(formatArea(result.areaSquareMeters()));
                }
                reply.append("。统计的是与视野相交的完整要素。");
            }
            default -> {
            }
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private List<LlmClient.Message> prompt(ChatRequest request, String text) {
        List<LlmClient.Message> messages = new ArrayList<>();
        messages.add(new LlmClient.Message("system", SYSTEM + "\n" + contextText(request)));
        List<ChatRequest.Message> history = request.messages() == null ? List.of() : request.messages();
        int from = Math.max(0, history.size() - 8);
        for (int i = from; i < history.size(); i++) {
            ChatRequest.Message message = history.get(i);
            if (message != null && message.content() != null && !message.content().isBlank()) {
                String role = "assistant".equals(message.role()) ? "assistant" : "user";
                messages.add(new LlmClient.Message(role, message.content()));
            }
        }
        if (messages.size() == 1) {
            messages.add(new LlmClient.Message("user", text));
        }
        return messages;
    }

    private static String regionCode(ChatRequest request) {
        if (request != null && request.map() != null && request.map().regionCodes() != null) {
            for (String code : request.map().regionCodes()) {
                if (code != null && !code.isBlank()) {
                    return code;
                }
            }
        }
        if (request == null || request.map() == null || request.map().regionCode() == null || request.map().regionCode().isBlank()) {
            return null;
        }
        return request.map().regionCode();
    }

    private static String regionQuery(ChatRequest request) {
        if (request != null && request.map() != null && request.map().regionCodes() != null) {
            List<String> codes = request.map().regionCodes().stream()
                    .filter(code -> code != null && !code.isBlank())
                    .toList();
            if (codes.isEmpty()) {
                throw new IllegalArgumentException("请先在地图上选择省份");
            }
            return String.join(",", codes);
        }
        return regionCode(request);
    }

    private static List<String> regionCodes(ChatRequest request) {
        return Regions.requireCodes(regionQuery(request));
    }

    private static String regionLabel(ChatRequest request) {
        return Regions.describe(regionCodes(request));
    }

    private static String lastUserText(ChatRequest request) {
        if (request == null || request.messages() == null) {
            return "";
        }
        for (int i = request.messages().size() - 1; i >= 0; i--) {
            ChatRequest.Message message = request.messages().get(i);
            if (message != null && (message.role() == null || "user".equals(message.role())) && message.content() != null) {
                return message.content().trim();
            }
        }
        return "";
    }

    private static double[] bbox(ChatRequest request) {
        if (request != null && request.map() != null && request.map().bbox() != null && request.map().bbox().size() == 4) {
            List<Double> box = request.map().bbox();
            return new double[]{box.get(0), box.get(1), box.get(2), box.get(3)};
        }
        throw new IllegalArgumentException("请先在地图上确定视野");
    }

    private static String bboxText(ChatRequest request) {
        double[] box = bbox(request);
        return String.format(Locale.ROOT, "[%.4f, %.4f, %.4f, %.4f]", box[0], box[1], box[2], box[3]);
    }

    private static String contextText(ChatRequest request) {
        StringBuilder text = new StringBuilder();
        text.append("当前视野：").append(bboxText(request));
        if (request != null && request.map() != null) {
            if (request.map().regionCodes() != null && !request.map().regionCodes().isEmpty()) {
                text.append("\n已选省份：").append(String.join(",", request.map().regionCodes()));
            }
            if (request.map().visibleLayers() != null && !request.map().visibleLayers().isEmpty()) {
                text.append("\n可见图层：").append(String.join(",", request.map().visibleLayers()));
            }
            if (request.map().zoom() != null) {
                text.append("\n缩放：").append(request.map().zoom());
            }
            if (request.map().themeId() != null && !request.map().themeId().isBlank()) {
                text.append("\n风格：").append(request.map().themeId());
            }
            if (request.map().dock() != null && !request.map().dock().isBlank()) {
                text.append("\n侧栏：").append(request.map().dock());
            }
        }
        return text.toString();
    }

    static String formatLength(double meters) {
        if (meters >= 1000) {
            return String.format(Locale.ROOT, "%.1f 公里", meters / 1000);
        }
        return String.format(Locale.ROOT, "%.0f 米", meters);
    }

    static String formatArea(double squareMeters) {
        if (squareMeters >= 1_000_000) {
            return String.format(Locale.ROOT, "%.2f 平方公里", squareMeters / 1_000_000);
        }
        return String.format(Locale.ROOT, "%.0f 平方米", squareMeters);
    }

    public record ChatRequest(List<Message> messages, MapContext map) {
        public record Message(String role, String content) {
        }

        public record MapContext(
                List<Double> center,
                Double zoom,
                List<Double> bbox,
                List<String> visibleLayers,
                String regionCode,
                List<String> regionCodes,
                String themeId,
                String dock
        ) {
        }
    }

    public record ChatResponse(String reply, String source, List<MapAction> actions, List<DataTable> tables, List<String> choices) {
        public ChatResponse(String reply, String source, List<MapAction> actions, List<DataTable> tables) {
            this(reply, source, actions, tables, List.of());
        }
    }

    public record DataTable(String title, List<String> columns, List<List<Object>> rows) {
    }
}

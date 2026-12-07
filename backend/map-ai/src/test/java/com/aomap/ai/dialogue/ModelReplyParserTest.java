package com.aomap.ai.dialogue;

import com.aomap.ai.service.LlmClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModelReplyParserTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void readsToolCallsAndDropsUnknownActions() {
        DialoguePlan plan = ModelReplyParser.parse(mapper, "", List.of(
                new LlmClient.ToolCall("operate_page", """
                        {"reply":"正在导出","actions":[
                          {"type":"export_data","layers":["highway","not-a-layer"],"args":{"format":"geojson","scope":"bbox","run":"true"}},
                          {"type":"run_shell","args":{"command":"rm -rf"}}
                        ]}
                        """),
                new LlmClient.ToolCall("ask_user", "{\"question\":\"确认格式？\",\"choices\":[\"导出为 GeoJSON\",\"导出为 GeoJSON\"]}")
        ));
        assertEquals("正在导出", plan.reply());
        assertEquals(1, plan.actions().size());
        assertEquals("export_data", plan.actions().get(0).type());
        assertEquals(List.of("highway"), plan.actions().get(0).layers());
        assertEquals("geojson", plan.actions().get(0).args().get("format"));
        assertEquals(List.of("导出为 GeoJSON"), plan.choices());
    }

    @Test
    void fallsBackToJsonAndKeepsFilters() {
        DialoguePlan plan = ModelReplyParser.parse(mapper, """
                ```json
                {"reply":"只看高速","actions":[{"type":"only_layers","layers":["highway"],"filters":{"highway":["motorway","../x"]}}],"followUps":[{"kind":"stats","layer":"highway"}]}
                ```
                """, List.of());
        assertEquals("只看高速", plan.reply());
        assertEquals("only_layers", plan.actions().get(0).type());
        assertEquals(List.of("motorway"), plan.actions().get(0).filters().get("highway"));
        assertEquals("stats", plan.followUps().get(0).kind());
    }

    @Test
    void rejectsFlyWithoutCenterAndPlainText() {
        DialoguePlan fly = ModelReplyParser.parse(mapper, "{\"reply\":\"飞\",\"actions\":[{\"type\":\"fly_to\"}]}", List.of());
        assertTrue(fly.actions().isEmpty());
        assertEquals("飞", fly.reply());
        DialoguePlan text = ModelReplyParser.parse(mapper, "合肥在安徽中部。", List.of());
        assertEquals("合肥在安徽中部。", text.reply());
        assertNull(text.actions().isEmpty() ? null : text.actions().get(0));
    }
}

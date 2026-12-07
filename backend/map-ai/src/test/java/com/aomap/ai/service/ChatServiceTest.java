package com.aomap.ai.service;

import com.aomap.ai.domain.ModelRecord;
import com.aomap.ai.service.ChatService.ChatRequest;
import com.aomap.ai.service.ChatService.ChatResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatServiceTest {

    @Mock
    private ModelConfigService models;
    @Mock
    private LlmSettings settings;
    @Mock
    private LlmClient llm;
    @Mock
    private GeoApi geo;

    @Test
    void rulesRunWithoutCallingTheModel() {
        ChatService service = service();
        ChatResponse response = service.chat(request("定位到合肥"));
        assertEquals("rule", response.source());
        assertEquals("fly_to", response.actions().get(0).type());
        verify(llm, never()).completeWithTools(any(), any(), any(), anyDouble(), any(), any());
    }

    @Test
    void explainsTheMissingModelWithoutFailing() {
        when(models.enabled()).thenReturn(null);
        when(settings.envModel()).thenReturn(Optional.empty());
        ChatResponse response = service().chat(request("今天合肥天气怎么样"));
        assertEquals("rule", response.source());
        assertTrue(response.reply().contains("没有启用模型"));
        assertTrue(response.reply().contains("显示道路"));
        verify(llm, never()).completeWithTools(any(), any(), any(), anyDouble(), any(), any());
    }

    @Test
    void usesToolCallsWhenAModelIsConfigured() {
        ModelRecord record = new ModelRecord();
        record.setBaseUrl("http://127.0.0.1:9/v1");
        record.setApiKey("test-key");
        record.setModel("demo");
        record.setProtocol("chat");
        record.setTemperature(0.2);
        when(models.enabled()).thenReturn(record);
        when(llm.completeWithTools(anyString(), anyString(), anyString(), anyDouble(), anyString(), any())).thenReturn(
                new LlmClient.Completion("", List.of(new LlmClient.ToolCall(
                        "ask_user",
                        "{\"question\":\"要用哪种格式？\",\"choices\":[\"导出为 GeoJSON\"]}"
                )))
        );
        ChatResponse response = service().chat(request("帮我把眼前这些数据弄出去"));
        assertEquals("model", response.source());
        assertEquals("要用哪种格式？", response.reply());
        assertEquals(List.of("导出为 GeoJSON"), response.choices());
        assertTrue(response.actions().isEmpty());
    }

    private ChatService service() {
        return new ChatService(models, settings, llm, geo, new ObjectMapper());
    }

    private static ChatRequest request(String text) {
        return new ChatRequest(
                List.of(new ChatRequest.Message("user", text)),
                new ChatRequest.MapContext(
                        List.of(117.2, 31.8),
                        8.0,
                        List.of(116.0, 30.0, 118.0, 33.0),
                        List.of("highway"),
                        "anhui",
                        List.of("anhui"),
                        "light",
                        "layers"
                )
        );
    }
}

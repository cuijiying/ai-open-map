package com.aomap.ai.service;

import com.aomap.ai.domain.ModelRecord;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpeechGatewayTest {

    @Test
    void joinsOpenAiCompatibleEndpoints() {
        assertEquals("https://example.test/v1/audio/transcriptions", SpeechGateway.endpoint("https://example.test/v1", "/audio/transcriptions"));
        assertEquals("https://example.test/v1/audio/speech", SpeechGateway.endpoint("https://example.test/v1/audio/speech/", "/audio/speech"));
        assertEquals("https://voice.example.test/custom", SpeechGateway.endpoint("https://voice.example.test/custom", "/audio/speech"));
    }

    @Test
    void statusDoesNotExposeSecretsAndRefusesWithoutConfig() {
        SpeechSettings settings = new SpeechSettings("", "sk-super-secret-key-value", "whisper-1", "", "another-secret", "", "alloy");
        SpeechSettings.SpeechStatus status = settings.status();
        assertFalse(status.serverStt());
        assertFalse(status.serverTts());
        assertFalse(status.message().contains("sk-super"));
        assertFalse(status.message().contains("another-secret"));
        assertTrue(status.message().contains("浏览器"));
        SpeechGateway gateway = new SpeechGateway(settings, new com.fasterxml.jackson.databind.ObjectMapper());
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> gateway.transcribe(new byte[]{1}, "a.webm", "audio/webm"));
        assertTrue(error.getMessage().contains("没有配置"));
        assertFalse(error.getMessage().contains("sk-super"));
    }

    @Test
    void envModelRequiresAddressAndName() {
        assertTrue(new LlmSettings("", "secret-value-not-for-logs", "", "chat", 0.2).envModel().isEmpty());
        ModelRecord record = new LlmSettings("http://127.0.0.1:11434/v1", "", "qwen", "chat", 0.1).envModel().orElseThrow();
        assertEquals("qwen", record.getModel());
        assertEquals("chat", record.getProtocol());
        assertEquals("", record.getApiKey());
    }
}

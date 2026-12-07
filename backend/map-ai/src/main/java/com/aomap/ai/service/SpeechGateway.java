package com.aomap.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

/**
 * 可选的 OpenAI 兼容语音接口。未配置时直接说明，不发起请求，也不记录密钥。
 */
@Component
public class SpeechGateway {

    private static final int MAX_AUDIO_BYTES = 4_000_000;
    private static final int MAX_TEXT = 500;

    private final SpeechSettings settings;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    public SpeechGateway(SpeechSettings settings, ObjectMapper objectMapper) {
        this.settings = settings;
        this.objectMapper = objectMapper;
    }

    public String transcribe(byte[] audio, String filename, String contentType) {
        if (!settings.sttReady()) {
            throw new IllegalArgumentException("没有配置云端语音识别。请使用 Chrome 或 Edge 的麦克风，或设置 SPEECH_STT_URL。");
        }
        if (audio == null || audio.length == 0) {
            throw new IllegalArgumentException("没有收到录音");
        }
        if (audio.length > MAX_AUDIO_BYTES) {
            throw new IllegalArgumentException("录音太长，请控制在一分钟以内");
        }
        try {
            String boundary = "aomap-" + UUID.randomUUID();
            String safeName = filename == null || filename.isBlank() ? "speech.webm" : filename.replaceAll("[^A-Za-z0-9._-]", "");
            if (safeName.isBlank()) {
                safeName = "speech.webm";
            }
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(endpoint(settings.sttUrl(), "/audio/transcriptions")))
                    .timeout(Duration.ofSeconds(60))
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(multipart(boundary, settings.sttModel(), safeName, contentType, audio));
            applyKey(builder, settings.sttKey());
            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException(LlmClient.explainHttpError(response.statusCode(), response.body()));
            }
            JsonNode root = objectMapper.readTree(response.body());
            String text = root.path("text").asText("").trim();
            if (text.isBlank()) {
                throw new IllegalStateException("语音识别没有返回文字");
            }
            return text;
        } catch (IllegalArgumentException | IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("语音识别失败，请改用键盘输入");
        }
    }

    public byte[] synthesize(String text) {
        if (!settings.ttsReady()) {
            throw new IllegalArgumentException("没有配置云端朗读。页面会使用浏览器自带的中文朗读；如需云端，请设置 SPEECH_TTS_URL 和 SPEECH_TTS_MODEL。");
        }
        String spoken = text == null ? "" : text.trim();
        if (spoken.isBlank()) {
            throw new IllegalArgumentException("没有可朗读的内容");
        }
        if (spoken.length() > MAX_TEXT) {
            spoken = spoken.substring(0, MAX_TEXT);
        }
        try {
            ObjectNode body = objectMapper.createObjectNode();
            body.put("model", settings.ttsModel().trim());
            body.put("input", spoken);
            body.put("voice", settings.ttsVoice());
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(endpoint(settings.ttsUrl(), "/audio/speech")))
                    .timeout(Duration.ofSeconds(60))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)));
            applyKey(builder, settings.ttsKey());
            HttpResponse<byte[]> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                String detail = new String(response.body(), StandardCharsets.UTF_8);
                throw new IllegalStateException(LlmClient.explainHttpError(response.statusCode(), detail));
            }
            if (response.body() == null || response.body().length == 0) {
                throw new IllegalStateException("朗读没有返回音频");
            }
            return response.body();
        } catch (IllegalArgumentException | IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("朗读失败，请使用浏览器自带语音");
        }
    }

    static String endpoint(String configured, String suffix) {
        if (configured == null || configured.isBlank()) {
            throw new IllegalArgumentException("语音接口地址未配置");
        }
        String url = configured.trim();
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        if (url.endsWith(suffix)) {
            return url;
        }
        if (url.endsWith("/v1")) {
            return url + suffix;
        }
        return url;
    }

    private static HttpRequest.BodyPublisher multipart(String boundary, String model, String filename, String contentType, byte[] audio) {
        String type = contentType == null || contentType.isBlank() ? "application/octet-stream" : contentType;
        String head = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"model\"\r\n\r\n"
                + model + "\r\n"
                + "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"\r\n"
                + "Content-Type: " + type + "\r\n\r\n";
        byte[] prefix = head.getBytes(StandardCharsets.UTF_8);
        byte[] suffix = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] body = new byte[prefix.length + audio.length + suffix.length];
        System.arraycopy(prefix, 0, body, 0, prefix.length);
        System.arraycopy(audio, 0, body, prefix.length, audio.length);
        System.arraycopy(suffix, 0, body, prefix.length + audio.length, suffix.length);
        return HttpRequest.BodyPublishers.ofByteArray(body);
    }

    private static void applyKey(HttpRequest.Builder builder, String key) {
        if (key != null && !key.isBlank()) {
            builder.header("Authorization", "Bearer " + key.trim());
        }
    }
}

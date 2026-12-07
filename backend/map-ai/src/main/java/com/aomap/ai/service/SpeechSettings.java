package com.aomap.ai.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 可选的云端语音。没填地址时，页面使用浏览器自带的语音识别和朗读。
 */
@Component
public class SpeechSettings {

    static final String STATUS_MESSAGE = "优先使用浏览器自带的中文语音识别和朗读，Chrome 或 Edge 可以直接说话并听到回复。没有麦克风权限时页面会提示允许。只有配置了 SPEECH_STT_URL 或 SPEECH_TTS_URL 才会调用云端，密钥留在服务端。";

    private final String sttUrl;
    private final String sttKey;
    private final String sttModel;
    private final String ttsUrl;
    private final String ttsKey;
    private final String ttsModel;
    private final String ttsVoice;

    public SpeechSettings(
            @Value("${app.speech.stt-url:}") String sttUrl,
            @Value("${app.speech.stt-key:}") String sttKey,
            @Value("${app.speech.stt-model:whisper-1}") String sttModel,
            @Value("${app.speech.tts-url:}") String ttsUrl,
            @Value("${app.speech.tts-key:}") String ttsKey,
            @Value("${app.speech.tts-model:}") String ttsModel,
            @Value("${app.speech.tts-voice:alloy}") String ttsVoice
    ) {
        this.sttUrl = sttUrl;
        this.sttKey = sttKey;
        this.sttModel = sttModel;
        this.ttsUrl = ttsUrl;
        this.ttsKey = ttsKey;
        this.ttsModel = ttsModel;
        this.ttsVoice = ttsVoice;
    }

    public SpeechStatus status() {
        return new SpeechStatus(sttReady(), ttsReady(), STATUS_MESSAGE);
    }

    public boolean sttReady() {
        return sttUrl != null && !sttUrl.isBlank();
    }

    public boolean ttsReady() {
        return ttsUrl != null && !ttsUrl.isBlank() && ttsModel != null && !ttsModel.isBlank();
    }

    public String sttUrl() {
        return sttUrl;
    }

    public String sttKey() {
        return sttKey;
    }

    public String sttModel() {
        return sttModel == null || sttModel.isBlank() ? "whisper-1" : sttModel.trim();
    }

    public String ttsUrl() {
        return ttsUrl;
    }

    public String ttsKey() {
        return ttsKey;
    }

    public String ttsModel() {
        return ttsModel;
    }

    public String ttsVoice() {
        return ttsVoice == null || ttsVoice.isBlank() ? "alloy" : ttsVoice.trim();
    }

    public record SpeechStatus(boolean serverStt, boolean serverTts, String message) {
    }
}

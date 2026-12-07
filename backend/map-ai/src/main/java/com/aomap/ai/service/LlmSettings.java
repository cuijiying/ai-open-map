package com.aomap.ai.service;

import com.aomap.ai.domain.ModelRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * 服务端环境变量里的模型。数据库里没有启用模型时才使用。密钥只留在内存，不写日志。
 */
@Component
public class LlmSettings {

    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final String protocol;
    private final double temperature;

    public LlmSettings(
            @Value("${app.llm.base-url:}") String baseUrl,
            @Value("${app.llm.api-key:}") String apiKey,
            @Value("${app.llm.model:}") String model,
            @Value("${app.llm.protocol:chat}") String protocol,
            @Value("${app.llm.temperature:0.2}") double temperature
    ) {
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.model = model;
        this.protocol = protocol;
        this.temperature = temperature;
    }

    public Optional<ModelRecord> envModel() {
        if (baseUrl == null || baseUrl.isBlank() || model == null || model.isBlank()) {
            return Optional.empty();
        }
        ModelRecord record = new ModelRecord();
        record.setName("环境变量");
        record.setBaseUrl(baseUrl.trim());
        record.setApiKey(apiKey == null ? "" : apiKey.trim());
        record.setModel(model.trim());
        record.setProtocol(ModelConfigService.protocol(protocol));
        record.setTemperature(temperature);
        record.setEnabled(true);
        return Optional.of(record);
    }
}

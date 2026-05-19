package com.glory.data.ai.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "chat.model")
public class ChatModelConfig {

    private String apiHost;
    private String apiKey;
    private String modelName;
}

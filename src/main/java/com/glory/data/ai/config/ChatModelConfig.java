package com.glory.data.ai.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "chatbi.ai")
public class ChatModelConfig {

    private String apiHost;
    private String apiKey;
    private String modelName;
    /** 温度参数，SQL生成建议 0.1，自然语言描述建议 0.3 */
    private Double temperature = 0.1;
    /** 最大输出token数 */
    private Integer maxTokens = 2048;
}

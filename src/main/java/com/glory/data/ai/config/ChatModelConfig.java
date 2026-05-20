package com.glory.data.ai.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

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
    /** 请求超时时间（秒） */
    private Integer timeoutSeconds = 120;
    /** 最大重试次数 */
    private Integer maxRetries = 2;
    /** 是否记录请求日志 */
    private Boolean logRequests = false;
    /** 是否记录响应日志 */
    private Boolean logResponses = false;
    /** 是否开启思考模式（Qwen3 等模型支持） */
    private Boolean enableThinking = false;

    public Duration getTimeout() {
        return Duration.ofSeconds(timeoutSeconds);
    }
}

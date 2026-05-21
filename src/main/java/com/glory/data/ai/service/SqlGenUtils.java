package com.glory.data.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.glory.data.ai.config.ChatModelConfig;
import com.glory.data.ai.dto.SqlTemplateResult;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.openai.OpenAiChatModel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class SqlGenUtils {

    private final ChatModelConfig chatModelConfig;
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    public ObjectMapper getObjectMapper() {
        return OBJECT_MAPPER;
    }

    public OpenAiChatModel buildChatModel() {
        var builder = OpenAiChatModel.builder()
                .baseUrl(chatModelConfig.getApiHost())
                .apiKey(chatModelConfig.getApiKey())
                .modelName(chatModelConfig.getModelName())
                .temperature(chatModelConfig.getTemperature())
                .maxTokens(chatModelConfig.getMaxTokens())
                .timeout(chatModelConfig.getTimeout())
                .maxRetries(chatModelConfig.getMaxRetries())
                .logRequests(chatModelConfig.getLogRequests())
                .logResponses(chatModelConfig.getLogResponses());

        if (Boolean.TRUE.equals(chatModelConfig.getEnableThinking())) {
            builder.customParameters(Map.of("enable_thinking", true));
        } else {
            builder.customParameters(Map.of("enable_thinking", false));
        }

        return builder.build();
    }

    public void logThinking(ChatResponse response) {
        if (Boolean.TRUE.equals(chatModelConfig.getEnableThinking()) &&
            response.aiMessage() != null && response.aiMessage().thinking() != null) {
            String thinking = response.aiMessage().thinking();
            if (!thinking.isEmpty()) {
                log.info("[Thinking] {}", thinking);
            }
        }
    }

    // ==================== JSON 解析 ====================

    public SqlTemplateResult parseTemplateJson(String llmOutput) {
        SqlTemplateResult result = tryParseJson(llmOutput);
        if (result == null) {
            throw new RuntimeException("LLM返回内容无法解析为JSON: " + llmOutput);
        }
        if (result.isSuccess() && (result.getSqlTemplate() == null || result.getSqlTemplate().isBlank())) {
            throw new RuntimeException("LLM返回success=true但sqlTemplate为空");
        }
        return result;
    }

    public SqlTemplateResult tryParseJson(String text) {
        try {
            String json = extractJson(text);
            return OBJECT_MAPPER.readValue(json, SqlTemplateResult.class);
        } catch (Exception e) {
            log.debug("JSON解析失败: {}", e.getMessage());
            return null;
        }
    }

    public String extractJson(String text) {
        String trimmed = text.trim();
        // 已经是合法 JSON 开头（对象或数组）
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            return trimmed;
        }
        // 跳过 ```json、``` 等前缀标记，找到 JSON 起始位置
        int start = -1;
        int markerEnd = -1;
        for (String marker : new String[]{"```json", "```", "json"}) {
            int idx = trimmed.indexOf(marker);
            if (idx >= 0) {
                markerEnd = idx + marker.length();
                break;
            }
        }
        if (markerEnd >= 0) {
            int arrPos = trimmed.indexOf("[", markerEnd);
            int objPos = trimmed.indexOf("{", markerEnd);
            boolean isArray = arrPos >= 0 && (objPos < 0 || arrPos < objPos);
            start = isArray ? arrPos : objPos;
        } else {
            start = trimmed.indexOf("[");
            if (start < 0) start = trimmed.indexOf("{");
        }
        if (start < 0) return trimmed;
        // 根据起始字符找对应的结束符
        char endChar = trimmed.charAt(start) == '[' ? ']' : '}';
        int end = trimmed.lastIndexOf(endChar);
        if (end > start) {
            return trimmed.substring(start, end + 1);
        }
        return trimmed;
    }

    // ==================== SQL 基本校验 ====================

    public List<String> validateSqlBasic(String sqlTemplate) {
        List<String> errors = new ArrayList<>();
        if (sqlTemplate == null || sqlTemplate.isBlank()) {
            errors.add("sqlTemplate为空");
            return errors;
        }
        String upper = sqlTemplate.toUpperCase().trim();
        if (!upper.startsWith("SELECT")) {
            errors.add("SQL应以SELECT开头");
        }
        if (!upper.contains("FROM")) {
            errors.add("SQL缺少FROM关键字");
        }
        long open = sqlTemplate.chars().filter(c -> c == '(').count();
        long close = sqlTemplate.chars().filter(c -> c == ')').count();
        if (open != close) {
            errors.add("SQL括号不匹配: (=" + open + ", )=" + close);
        }
        return errors;
    }
}
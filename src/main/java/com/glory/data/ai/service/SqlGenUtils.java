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

    public static final String PARSE_ERROR_PREFIX = "JSON解析失败: ";

    public SqlTemplateResult parseTemplateJson(String llmOutput) {
        SqlTemplateResult result = tryParseJson(llmOutput);
        if (!result.isSuccess() && result.getMessage() != null && result.getMessage().startsWith(PARSE_ERROR_PREFIX)) {
            throw new RuntimeException("LLM返回内容无法解析为JSON: " + result.getMessage());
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
            SqlTemplateResult errorResult = new SqlTemplateResult();
            errorResult.setMessage(PARSE_ERROR_PREFIX + e.getMessage());
            return errorResult;
        }
    }

    public String extractJson(String text) {
        String trimmed = text.trim();
        // 找到 JSON 起始位置（{ 或 [）
        int start = -1;
        // 已经是合法 JSON 开头（对象或数组）
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            start = 0;
        } else {
            // 跳过 ```json、``` 等前缀标记，找到 JSON 起始位置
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
        }

        if (start < 0) return trimmed;

        // 用括号匹配找到对应的结束位置，而不是 lastIndexOf
        char openChar = trimmed.charAt(start);
        char closeChar = openChar == '[' ? ']' : '}';
        int depth = 0;
        boolean inString = false;
        int end = -1;
        for (int i = start; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            // 处理字符串内的转义
            if (inString) {
                if (c == '\\') {
                    i++; // 跳过转义的下一个字符
                    continue;
                }
                if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
                continue;
            }
            if (c == openChar) {
                depth++;
            } else if (c == closeChar) {
                depth--;
                if (depth == 0) {
                    end = i;
                    break;
                }
            }
        }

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
        if (!upper.startsWith("SELECT") && !upper.startsWith("WITH")) {
            errors.add("SQL应以SELECT或WITH开头");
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
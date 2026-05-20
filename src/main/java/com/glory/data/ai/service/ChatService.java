package com.glory.data.ai.service;

import com.glory.data.ai.agent.SqlAgent;
import com.glory.data.ai.config.ChatModelConfig;
import com.glory.data.ai.dto.ChatRequest;
import com.glory.data.ai.agent.tool.ExecuteSqlQueryTool;
import com.glory.data.ai.agent.tool.QueryAllTablesTool;
import com.glory.data.ai.agent.tool.QueryTableSchemaTool;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;
import dev.langchain4j.service.AiServices;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChatService {

    private final ChatModelConfig chatModelConfig;
    private final QueryAllTablesTool queryAllTablesTool;
    private final QueryTableSchemaTool queryTableSchemaTool;
    private final ExecuteSqlQueryTool executeSqlQueryTool;

    private final ExecutorService executor = Executors.newCachedThreadPool();

    /**
     * 构建自定义参数（包含 thinking 模式配置）
     */
    private Map<String, Object> buildCustomParameters() {
        Map<String, Object> params = new HashMap<>();
        if (Boolean.TRUE.equals(chatModelConfig.getEnableThinking())) {
            params.put("enable_thinking", true);
        }
        return params.isEmpty() ? null : params;
    }

    /**
     * SSE 流式对话
     */
    public SseEmitter chat(ChatRequest request) {
        SseEmitter emitter = new SseEmitter(300_000L);

        executor.submit(() -> {
            try {
                Map<String, Object> customParams = buildCustomParameters();
                var builder = OpenAiChatModel.builder()
                        .baseUrl(chatModelConfig.getApiHost())
                        .apiKey(chatModelConfig.getApiKey())
                        .modelName(chatModelConfig.getModelName());
                if (customParams != null) {
                    builder.customParameters(customParams);
                }
                OpenAiChatModel model = builder.build();

                SqlAgent agent = AiServices.builder(SqlAgent.class)
                        .chatModel(model)
                        .tools(queryAllTablesTool, queryTableSchemaTool, executeSqlQueryTool)
                        .build();

                String result = agent.getData(request.getQuery());

                // 发送结果
                emitter.send(result);
                emitter.complete();
            } catch (Exception e) {
                log.error("Chat error", e);
                try {
                    emitter.send("Error: " + e.getMessage());
                    emitter.complete();
                } catch (IOException ex) {
                    emitter.completeWithError(ex);
                }
            }
        });

        return emitter;
    }

    /**
     * SSE 流式对话（使用 StreamingChatModel）
     */
    public SseEmitter streamChat(ChatRequest request) {
        SseEmitter emitter = new SseEmitter(300_000L);

        executor.submit(() -> {
            try {
                Map<String, Object> customParams = buildCustomParameters();
                var builder = OpenAiStreamingChatModel.builder()
                        .baseUrl(chatModelConfig.getApiHost())
                        .apiKey(chatModelConfig.getApiKey())
                        .modelName(chatModelConfig.getModelName());
                if (customParams != null) {
                    builder.customParameters(customParams);
                }
                OpenAiStreamingChatModel model = builder.build();

                List<ChatMessage> messages = new ArrayList<>();
                messages.add(new dev.langchain4j.data.message.SystemMessage("""
                        You are an intelligent database query assistant for ChatBI.
                        You can query MySQL and Oracle databases.
                        Available tools: queryAllTables, queryTableSchema, executeSql.
                        You MUST use queryAllTables first before any SQL queries.
                        Only SELECT queries are allowed.
                        """));
                messages.add(UserMessage.userMessage(request.getQuery()));

                model.chat(messages, new StreamingChatResponseHandler() {
                    private boolean thinkingSent = false;

                    @Override
                    public void onPartialResponse(String partialResponse) {
                        try {
                            // 如果开启 thinking 模式，先发送 thinking 标记
                            if (Boolean.TRUE.equals(chatModelConfig.getEnableThinking()) && !thinkingSent) {
                                emitter.send("[Thinking] 思考中...\n\n");
                                thinkingSent = true;
                            }
                            emitter.send(partialResponse);
                        } catch (IOException e) {
                            log.error("SSE send error", e);
                        }
                    }

                    @Override
                    public void onCompleteResponse(ChatResponse completeResponse) {
                        // 尝试获取 thinking 内容
                        if (Boolean.TRUE.equals(chatModelConfig.getEnableThinking()) &&
                            completeResponse != null && completeResponse.aiMessage() != null) {
                            String thinking = completeResponse.aiMessage().thinking();
                            if (thinking != null && !thinking.isEmpty()) {
                                try {
                                    emitter.send("\n\n[Thinking Content]\n" + thinking + "\n\n[Answer]\n");
                                } catch (IOException e) {
                                    log.error("SSE send thinking error", e);
                                }
                            }
                        }
                        emitter.complete();
                    }

                    @Override
                    public void onError(Throwable error) {
                        log.error("Stream chat error", error);
                        try {
                            emitter.send("Error: " + error.getMessage());
                            emitter.complete();
                        } catch (IOException e) {
                            emitter.completeWithError(e);
                        }
                    }
                });
            } catch (Exception e) {
                log.error("Stream chat init error", e);
                try {
                    emitter.send("Error: " + e.getMessage());
                    emitter.complete();
                } catch (IOException ex) {
                    emitter.completeWithError(ex);
                }
            }
        });

        return emitter;
    }

    /**
     * 同步对话（非流式）
     */
    public String chatSync(ChatRequest request) {
        Map<String, Object> customParams = buildCustomParameters();
        var builder = OpenAiChatModel.builder()
                .baseUrl(chatModelConfig.getApiHost())
                .apiKey(chatModelConfig.getApiKey())
                .modelName(chatModelConfig.getModelName());
        if (customParams != null) {
            builder.customParameters(customParams);
        }
        OpenAiChatModel model = builder.build();

        SqlAgent agent = AiServices.builder(SqlAgent.class)
                .chatModel(model)
                .tools(queryAllTablesTool, queryTableSchemaTool, executeSqlQueryTool)
                .build();

        return agent.getData(request.getQuery());
    }
}

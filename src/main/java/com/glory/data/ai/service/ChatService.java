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
import java.util.List;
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
     * SSE 流式对话
     */
    public SseEmitter chat(ChatRequest request) {
        SseEmitter emitter = new SseEmitter(300_000L);

        executor.submit(() -> {
            try {
                OpenAiChatModel model = OpenAiChatModel.builder()
                        .baseUrl(chatModelConfig.getApiHost())
                        .apiKey(chatModelConfig.getApiKey())
                        .modelName(chatModelConfig.getModelName())
                        .build();

                SqlAgent agent = AiServices.builder(SqlAgent.class)
                        .chatModel(model)
                        .tools(queryAllTablesTool, queryTableSchemaTool, executeSqlQueryTool)
                        .build();

                String result = agent.getData(request.getQuery());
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
                OpenAiStreamingChatModel model = OpenAiStreamingChatModel.builder()
                        .baseUrl(chatModelConfig.getApiHost())
                        .apiKey(chatModelConfig.getApiKey())
                        .modelName(chatModelConfig.getModelName())
                        .build();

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
                    @Override
                    public void onPartialResponse(String partialResponse) {
                        try {
                            emitter.send(partialResponse);
                        } catch (IOException e) {
                            log.error("SSE send error", e);
                        }
                    }

                    @Override
                    public void onCompleteResponse(ChatResponse completeResponse) {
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
        OpenAiChatModel model = OpenAiChatModel.builder()
                .baseUrl(chatModelConfig.getApiHost())
                .apiKey(chatModelConfig.getApiKey())
                .modelName(chatModelConfig.getModelName())
                .build();

        SqlAgent agent = AiServices.builder(SqlAgent.class)
                .chatModel(model)
                .tools(queryAllTablesTool, queryTableSchemaTool, executeSqlQueryTool)
                .build();

        return agent.getData(request.getQuery());
    }
}

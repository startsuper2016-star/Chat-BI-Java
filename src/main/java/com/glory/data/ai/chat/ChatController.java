package com.glory.data.ai.chat;

import com.glory.data.ai.common.Result;
import com.glory.data.ai.dto.ChatRequest;
import com.glory.data.ai.service.ChatService;
import com.glory.data.ai.workflow.WorkflowEngine;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;
    private final WorkflowEngine workflowEngine;

    /**
     * Agent 流式对话 (SSE) - 使用 LangChain4j Agent
     */
    @PostMapping("/stream")
    public SseEmitter streamChat(@RequestBody ChatRequest request) {
        return chatService.chat(request);
    }

    /**
     * 同步对话
     */
    @PostMapping("/sync")
    public Result<String> syncChat(@RequestBody ChatRequest request) {
        String result = chatService.chatSync(request);
        return Result.ok(result);
    }

    /**
     * 工作流对话 (SSE) - 使用 LangGraph4j
     */
    @PostMapping("/workflow")
    public SseEmitter workflowChat(@RequestBody ChatRequest request) {
        return workflowEngine.run(request.getQuery(), request.getDatasource());
    }
}

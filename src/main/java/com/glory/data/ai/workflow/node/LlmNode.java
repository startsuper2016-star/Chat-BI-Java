package com.glory.data.ai.workflow.node;

import com.glory.data.ai.config.ChatModelConfig;
import com.glory.data.ai.workflow.state.WfNodeState;
import com.glory.data.ai.workflow.state.WfState;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * LLM节点 - 调用大模型进行对话
 */
@Slf4j
public class LlmNode extends AbstractWfNode {

    private final ChatModelConfig chatModelConfig;
    private final String systemPrompt;
    private final String userPrompt;

    public LlmNode(String nodeUuid, WfState wfState, ChatModelConfig chatModelConfig,
                   String systemPrompt, String userPrompt) {
        super(nodeUuid, "LLM", wfState);
        this.chatModelConfig = chatModelConfig;
        this.systemPrompt = systemPrompt;
        this.userPrompt = userPrompt;
    }

    @Override
    public NodeProcessResult process(Consumer<WfNodeState> inputCallback, Consumer<WfNodeState> outputCallback) {
        log.info("处理LLM节点: {}", nodeUuid);

        // 设置输入
        nodeState.addInput("systemPrompt", systemPrompt);
        nodeState.addInput("userPrompt", userPrompt);
        inputCallback.accept(nodeState);

        try {
            // 构建模型
            OpenAiStreamingChatModel model = OpenAiStreamingChatModel.builder()
                    .baseUrl(chatModelConfig.getApiHost())
                    .apiKey(chatModelConfig.getApiKey())
                    .modelName(chatModelConfig.getModelName())
                    .build();

            // 构建消息
            List<ChatMessage> messages = new ArrayList<>();
            if (systemPrompt != null && !systemPrompt.isEmpty()) {
                messages.add(SystemMessage.from(systemPrompt));
            }
            messages.add(UserMessage.from(userPrompt));

            // 调用模型（流式）
            StringBuilder result = new StringBuilder();
            model.chat(messages, new StreamingChatResponseHandler() {
                @Override
                public void onPartialResponse(String partialResponse) {
                    result.append(partialResponse);
                    sendSseMessage("NODE_CHUNK_" + nodeUuid, partialResponse);
                }

                @Override
                public void onCompleteResponse(ChatResponse completeResponse) {
                    log.info("LLM节点完成: {}", nodeUuid);
                }

                @Override
                public void onError(Throwable error) {
                    log.error("LLM节点错误: {}", nodeUuid, error);
                    nodeState.addError(error.getMessage());
                }
            });

            // 设置输出
            nodeState.addOutput("result", result.toString());
            nodeState.setCompleted(true);
            outputCallback.accept(nodeState);

            wfState.addCompletedNode(nodeState);
            sendSseMessage("NODE_COMPLETE", nodeUuid);

            return NodeProcessResult.success();
        } catch (Exception e) {
            log.error("LLM节点执行失败", e);
            nodeState.addError(e.getMessage());
            return NodeProcessResult.fail(e.getMessage());
        }
    }
}

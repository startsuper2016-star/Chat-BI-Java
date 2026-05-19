package com.glory.data.ai.workflow.node;

import com.glory.data.ai.workflow.state.WfNodeState;
import com.glory.data.ai.workflow.state.WfState;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;

import java.util.Map;
import java.util.function.Consumer;

/**
 * 工作流节点抽象基类
 */
@Slf4j
@Data
public abstract class AbstractWfNode {

    protected String nodeUuid;
    protected String nodeType;
    protected WfState wfState;
    protected WfNodeState nodeState;

    public AbstractWfNode(String nodeUuid, String nodeType, WfState wfState) {
        this.nodeUuid = nodeUuid;
        this.nodeType = nodeType;
        this.wfState = wfState;
        this.nodeState = new WfNodeState();
        this.nodeState.setNodeUuid(nodeUuid);
        this.nodeState.setNodeType(nodeType);
    }

    /**
     * 处理节点逻辑
     *
     * @param inputCallback  输入回调
     * @param outputCallback 输出回调
     * @return 处理结果
     */
    public abstract NodeProcessResult process(Consumer<WfNodeState> inputCallback, Consumer<WfNodeState> outputCallback);

    /**
     * 发送SSE消息
     */
    protected void sendSseMessage(String event, String data) {
        try {
            if (wfState.getSseEmitter() != null) {
                wfState.getSseEmitter().send(event + ":" + data);
            }
        } catch (Exception e) {
            log.error("发送SSE消息失败", e);
        }
    }
}

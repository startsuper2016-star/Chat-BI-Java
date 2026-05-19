package com.glory.data.ai.workflow.node;

import com.glory.data.ai.workflow.state.WfNodeState;
import com.glory.data.ai.workflow.state.WfState;
import lombok.extern.slf4j.Slf4j;

import java.util.function.Consumer;

/**
 * 开始节点
 */
@Slf4j
public class StartNode extends AbstractWfNode {

    public StartNode(String nodeUuid, WfState wfState) {
        super(nodeUuid, "START", wfState);
    }

    @Override
    public NodeProcessResult process(Consumer<WfNodeState> inputCallback, Consumer<WfNodeState> outputCallback) {
        log.info("处理开始节点: {}", nodeUuid);

        // 设置输入
        nodeState.addInput("userInputs", wfState.getUserInputs());
        inputCallback.accept(nodeState);

        // 开始节点直接完成
        nodeState.addOutput("status", "started");
        nodeState.setCompleted(true);
        outputCallback.accept(nodeState);

        wfState.addCompletedNode(nodeState);
        sendSseMessage("NODE_COMPLETE", nodeUuid);

        return NodeProcessResult.success();
    }
}

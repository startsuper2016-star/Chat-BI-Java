package com.glory.data.ai.workflow.node;

import com.glory.data.ai.workflow.state.WfNodeState;
import com.glory.data.ai.workflow.state.WfState;
import lombok.extern.slf4j.Slf4j;

import java.util.function.Consumer;

/**
 * 结束节点
 */
@Slf4j
public class EndNode extends AbstractWfNode {

    public EndNode(String nodeUuid, WfState wfState) {
        super(nodeUuid, "END", wfState);
    }

    @Override
    public NodeProcessResult process(Consumer<WfNodeState> inputCallback, Consumer<WfNodeState> outputCallback) {
        log.info("处理结束节点: {}", nodeUuid);

        // 收集所有已完成节点的输出
        nodeState.addInput("completedNodes", wfState.getCompletedNodes().size());
        inputCallback.accept(nodeState);

        // 结束节点完成
        nodeState.addOutput("status", "completed");
        nodeState.setCompleted(true);
        outputCallback.accept(nodeState);

        wfState.addCompletedNode(nodeState);
        wfState.setProcessStatus(2); // 完成
        sendSseMessage("NODE_COMPLETE", nodeUuid);

        return NodeProcessResult.success();
    }
}

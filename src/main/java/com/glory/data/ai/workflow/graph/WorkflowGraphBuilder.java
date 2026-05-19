package com.glory.data.ai.workflow.graph;

import com.glory.data.ai.workflow.node.AbstractWfNode;
import com.glory.data.ai.workflow.state.WfState;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;

import java.util.*;

/**
 * 工作流图构建器
 */
@Slf4j
@Data
public class WorkflowGraphBuilder {

    private final WfState wfState;
    private final Map<String, AbstractWfNode> nodes = new LinkedHashMap<>();
    private final Map<String, List<String>> edges = new LinkedHashMap<>();
    private String startNodeId;
    private final List<String> endNodeIds = new ArrayList<>();

    public WorkflowGraphBuilder(WfState wfState) {
        this.wfState = wfState;
    }

    /**
     * 添加节点
     */
    public WorkflowGraphBuilder addNode(AbstractWfNode node) {
        nodes.put(node.getNodeUuid(), node);
        return this;
    }

    /**
     * 添加边
     */
    public WorkflowGraphBuilder addEdge(String sourceNodeId, String targetNodeId) {
        edges.computeIfAbsent(sourceNodeId, k -> new ArrayList<>()).add(targetNodeId);
        return this;
    }

    /**
     * 设置开始节点
     */
    public WorkflowGraphBuilder setStartNode(String nodeId) {
        this.startNodeId = nodeId;
        return this;
    }

    /**
     * 添加结束节点
     */
    public WorkflowGraphBuilder addEndNode(String nodeId) {
        endNodeIds.add(nodeId);
        return this;
    }

    /**
     * 构建并执行工作流
     */
    public void buildAndExecute() {
        if (startNodeId == null) {
            throw new RuntimeException("开始节点未设置");
        }

        if (endNodeIds.isEmpty()) {
            throw new RuntimeException("结束节点未设置");
        }

        // 执行工作流
        executeNode(startNodeId);
    }

    /**
     * 执行节点
     */
    private void executeNode(String nodeId) {
        AbstractWfNode node = nodes.get(nodeId);
        if (node == null) {
            throw new RuntimeException("节点不存在: " + nodeId);
        }

        log.info("执行节点: {}", nodeId);

        // 执行节点
        var result = node.process(
                state -> log.info("节点输入: {}", state.getInputs()),
                state -> log.info("节点输出: {}", state.getOutputs())
        );

        if (!result.isSuccess()) {
            throw new RuntimeException("节点执行失败: " + result.getErrorMessage());
        }

        // 如果有下一个节点，继续执行
        if (result.getNextNodeUuid() != null) {
            executeNode(result.getNextNodeUuid());
        } else {
            // 获取下一个节点
            List<String> nextNodes = edges.get(nodeId);
            if (nextNodes != null && !nextNodes.isEmpty()) {
                for (String nextNodeId : nextNodes) {
                    executeNode(nextNodeId);
                }
            }
        }
    }
}

package com.glory.data.ai.workflow.node;

import lombok.Data;

/**
 * 节点处理结果
 */
@Data
public class NodeProcessResult {
    private boolean success;
    private String nextNodeUuid;
    private String errorMessage;

    public static NodeProcessResult success() {
        NodeProcessResult result = new NodeProcessResult();
        result.setSuccess(true);
        return result;
    }

    public static NodeProcessResult success(String nextNodeUuid) {
        NodeProcessResult result = new NodeProcessResult();
        result.setSuccess(true);
        result.setNextNodeUuid(nextNodeUuid);
        return result;
    }

    public static NodeProcessResult fail(String errorMessage) {
        NodeProcessResult result = new NodeProcessResult();
        result.setSuccess(false);
        result.setErrorMessage(errorMessage);
        return result;
    }
}

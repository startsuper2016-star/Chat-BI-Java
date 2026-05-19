package com.glory.data.ai.workflow.state;

import lombok.Data;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 工作流节点状态
 */
@Data
public class WfNodeState {
    private String nodeUuid;
    private String nodeType;
    private Map<String, Object> inputs = new HashMap<>();
    private Map<String, Object> outputs = new HashMap<>();
    private List<String> errors = new ArrayList<>();
    private boolean completed = false;

    public void addInput(String key, Object value) {
        inputs.put(key, value);
    }

    public void addOutput(String key, Object value) {
        outputs.put(key, value);
    }

    public void addError(String error) {
        errors.add(error);
    }
}

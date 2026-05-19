package com.glory.data.ai.workflow.state;

import lombok.Data;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 工作流全局状态
 */
@Data
public class WfState {
    private String runtimeUuid;
    private String userId;
    private List<Map<String, Object>> userInputs = new ArrayList<>();
    private Map<String, Object> globalVariables = new HashMap<>();
    private List<WfNodeState> completedNodes = new ArrayList<>();
    private SseEmitter sseEmitter;
    private int processStatus = 0; // 0-运行中 1-等待输入 2-完成 3-失败

    public WfState(String runtimeUuid, String userId, List<Map<String, Object>> userInputs, SseEmitter sseEmitter) {
        this.runtimeUuid = runtimeUuid;
        this.userId = userId;
        this.userInputs = userInputs;
        this.sseEmitter = sseEmitter;
    }

    public void addCompletedNode(WfNodeState nodeState) {
        completedNodes.add(nodeState);
    }

    public void setGlobalVariable(String key, Object value) {
        globalVariables.put(key, value);
    }

    public Object getGlobalVariable(String key) {
        return globalVariables.get(key);
    }
}

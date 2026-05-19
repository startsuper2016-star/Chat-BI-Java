package com.glory.data.ai.workflow.node;

import com.glory.data.ai.service.SqlGenerateService;
import com.glory.data.ai.workflow.state.WfNodeState;
import com.glory.data.ai.workflow.state.WfState;
import lombok.extern.slf4j.Slf4j;

import java.util.Map;
import java.util.function.Consumer;

/**
 * SQL生成节点 - 根据表达式生成SQL
 */
@Slf4j
public class SqlGenerateNode extends AbstractWfNode {

    private final SqlGenerateService sqlGenerateService;
    private final String expression;
    private final String factoryId;
    private final String productCode;
    private final String stepCode;
    private final String metricsId;
    private final String metricsRuleId;

    public SqlGenerateNode(String nodeUuid, WfState wfState, SqlGenerateService sqlGenerateService,
                           String expression, String factoryId, String productCode,
                           String stepCode, String metricsId, String metricsRuleId) {
        super(nodeUuid, "SQL_GENERATE", wfState);
        this.sqlGenerateService = sqlGenerateService;
        this.expression = expression;
        this.factoryId = factoryId;
        this.productCode = productCode;
        this.stepCode = stepCode;
        this.metricsId = metricsId;
        this.metricsRuleId = metricsRuleId;
    }

    @Override
    public NodeProcessResult process(Consumer<WfNodeState> inputCallback, Consumer<WfNodeState> outputCallback) {
        log.info("处理SQL生成节点: {}", nodeUuid);

        // 设置输入
        nodeState.addInput("expression", expression);
        nodeState.addInput("factoryId", factoryId);
        inputCallback.accept(nodeState);

        try {
            // 生成SQL
            String sql = sqlGenerateService.generateSql(expression, factoryId, productCode,
                    stepCode, metricsId, metricsRuleId);

            // 设置输出
            nodeState.addOutput("sql", sql);
            nodeState.setCompleted(true);
            outputCallback.accept(nodeState);

            wfState.addCompletedNode(nodeState);
            sendSseMessage("NODE_COMPLETE", nodeUuid);

            return NodeProcessResult.success();
        } catch (Exception e) {
            log.error("SQL生成节点执行失败", e);
            nodeState.addError(e.getMessage());
            return NodeProcessResult.fail(e.getMessage());
        }
    }
}

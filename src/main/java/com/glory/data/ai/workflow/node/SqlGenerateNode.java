package com.glory.data.ai.workflow.node;

import com.glory.data.ai.dto.ExpressionRequest;
import com.glory.data.ai.dto.ExpressionResponse;
import com.glory.data.ai.service.SqlGenerateService;
import com.glory.data.ai.workflow.state.WfNodeState;
import com.glory.data.ai.workflow.state.WfState;
import lombok.extern.slf4j.Slf4j;

import java.util.function.Consumer;

/**
 * SQL生成节点 - 根据表达式生成SQL
 */
@Slf4j
public class SqlGenerateNode extends AbstractWfNode {

    private final SqlGenerateService sqlGenerateService;
    private final String expressionCode;
    private final String factoryId;
    private final String productCode;
    private final String stepCode;

    public SqlGenerateNode(String nodeUuid, WfState wfState, SqlGenerateService sqlGenerateService,
                           String expressionCode, String factoryId, String productCode,
                           String stepCode, String metricsId, String metricsRuleId) {
        super(nodeUuid, "SQL_GENERATE", wfState);
        this.sqlGenerateService = sqlGenerateService;
        this.expressionCode = expressionCode;
        this.factoryId = factoryId;
        this.productCode = productCode;
        this.stepCode = stepCode;
    }

    @Override
    public NodeProcessResult process(Consumer<WfNodeState> inputCallback, Consumer<WfNodeState> outputCallback) {
        log.info("处理SQL生成节点: {}", nodeUuid);

        // 设置输入
        nodeState.addInput("expressionCode", expressionCode);
        nodeState.addInput("factoryId", factoryId);
        inputCallback.accept(nodeState);

        try {
            // 构建请求并生成SQL
            ExpressionRequest req = new ExpressionRequest();
            req.setExpressionCode(expressionCode);
            req.setFactoryId(factoryId);
            req.setProductCode(productCode);
            req.setStepCode(stepCode);
            ExpressionResponse response = sqlGenerateService.generate(req);

            // 设置输出
            nodeState.addOutput("sql", response.getSqlTemplate());
            nodeState.addOutput("fields", response.getFields());
            nodeState.addOutput("tables", response.getTables());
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

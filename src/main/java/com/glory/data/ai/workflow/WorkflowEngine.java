package com.glory.data.ai.workflow;

import com.glory.data.ai.config.ChatModelConfig;
import com.glory.data.ai.service.SqlGenerateService;
import com.glory.data.ai.workflow.graph.WorkflowGraphBuilder;
import com.glory.data.ai.workflow.node.*;
import com.glory.data.ai.workflow.state.WfState;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 工作流引擎 - 参考 ruoyi-ai 实现
 *
 * 支持的工作流节点类型：
 * - START: 开始节点
 * - END: 结束节点
 * - LLM: 大模型节点
 * - SQL_GENERATE: SQL生成节点
 *
 * 工作流执行流程：
 * 1. 解析工作流定义
 * 2. 构建工作流图
 * 3. 按顺序执行节点
 * 4. 通过SSE流式返回结果
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WorkflowEngine {

    private final ChatModelConfig chatModelConfig;
    private final SqlGenerateService sqlGenerateService;

    private final ExecutorService executor = Executors.newCachedThreadPool();

    /**
     * 运行工作流（简单模式 - 单节点LLM对话）
     */
    public SseEmitter run(String query, String datasource) {
        SseEmitter emitter = new SseEmitter(300_000L);

        executor.submit(() -> {
            try {
                // 创建工作流状态
                String runtimeUuid = UUID.randomUUID().toString();
                List<Map<String, Object>> userInputs = new ArrayList<>();
                Map<String, Object> input = new HashMap<>();
                input.put("query", query);
                input.put("datasource", datasource);
                userInputs.add(input);

                WfState wfState = new WfState(runtimeUuid, "anonymous", userInputs, emitter);

                // 构建工作流图
                WorkflowGraphBuilder graphBuilder = new WorkflowGraphBuilder(wfState);

                // 创建开始节点
                StartNode startNode = new StartNode("start", wfState);
                graphBuilder.addNode(startNode);
                graphBuilder.setStartNode("start");

                // 创建LLM节点
                String systemPrompt = """
                        You are an intelligent database query assistant for ChatBI.
                        You can query MySQL and Oracle databases.
                        Available tools: queryAllTables, queryTableSchema, executeSql.
                        You MUST use queryAllTables first before any SQL queries.
                        Only SELECT queries are allowed.
                        """;
                LlmNode llmNode = new LlmNode("llm", wfState, chatModelConfig, systemPrompt, query);
                graphBuilder.addNode(llmNode);
                graphBuilder.addEdge("start", "llm");

                // 创建结束节点
                EndNode endNode = new EndNode("end", wfState);
                graphBuilder.addNode(endNode);
                graphBuilder.addEdge("llm", "end");
                graphBuilder.addEndNode("end");

                // 执行工作流
                graphBuilder.buildAndExecute();

                // 发送完成消息
                emitter.send("WORKFLOW_COMPLETE");
                emitter.complete();
            } catch (Exception e) {
                log.error("工作流执行失败", e);
                try {
                    emitter.send("ERROR:" + e.getMessage());
                    emitter.complete();
                } catch (Exception ex) {
                    emitter.completeWithError(ex);
                }
            }
        });

        return emitter;
    }

    /**
     * 运行SQL生成工作流
     */
    public SseEmitter runSqlGenerate(String expression, String factoryId, String productCode,
                                     String stepCode, String metricsId, String metricsRuleId) {
        SseEmitter emitter = new SseEmitter(300_000L);

        executor.submit(() -> {
            try {
                // 创建工作流状态
                String runtimeUuid = UUID.randomUUID().toString();
                List<Map<String, Object>> userInputs = new ArrayList<>();
                Map<String, Object> input = new HashMap<>();
                input.put("expression", expression);
                input.put("factoryId", factoryId);
                userInputs.add(input);

                WfState wfState = new WfState(runtimeUuid, "anonymous", userInputs, emitter);

                // 构建工作流图
                WorkflowGraphBuilder graphBuilder = new WorkflowGraphBuilder(wfState);

                // 创建开始节点
                StartNode startNode = new StartNode("start", wfState);
                graphBuilder.addNode(startNode);
                graphBuilder.setStartNode("start");

                // 创建SQL生成节点
                SqlGenerateNode sqlNode = new SqlGenerateNode("sql_gen", wfState, sqlGenerateService,
                        expression, factoryId, productCode, stepCode, metricsId, metricsRuleId);
                graphBuilder.addNode(sqlNode);
                graphBuilder.addEdge("start", "sql_gen");

                // 创建结束节点
                EndNode endNode = new EndNode("end", wfState);
                graphBuilder.addNode(endNode);
                graphBuilder.addEdge("sql_gen", "end");
                graphBuilder.addEndNode("end");

                // 执行工作流
                graphBuilder.buildAndExecute();

                // 发送完成消息
                emitter.send("WORKFLOW_COMPLETE");
                emitter.complete();
            } catch (Exception e) {
                log.error("SQL生成工作流执行失败", e);
                try {
                    emitter.send("ERROR:" + e.getMessage());
                    emitter.complete();
                } catch (Exception ex) {
                    emitter.completeWithError(ex);
                }
            }
        });

        return emitter;
    }
}

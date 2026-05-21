package com.glory.data.ai.service;

import com.glory.data.ai.dto.ColumnInfo;
import com.glory.data.ai.dto.ExpressionRequest;
import com.glory.data.ai.dto.ExpressionResponse;
import com.glory.data.ai.dto.SqlTemplateResult;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.openai.OpenAiChatModel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class NaturalSqlProcessor {

    private final PromptTemplateService promptTemplateService;
    private final MysqlSchemaQueryService schemaQueryService;
    private final SqlGenUtils sqlGenUtils;

    // ==================== 公开入口 ====================

    /**
     * NL路径：从自然语言解析数据表信息，生成SQL
     */
    public ExpressionResponse process(String naturalQuery, ExpressionRequest req) {
        // 1. 获取所有可用表名及注释
        List<Map<String, Object>> allTables = schemaQueryService.queryAllTables();
        if (allTables.isEmpty()) {
            ExpressionResponse resp = new ExpressionResponse();
            resp.setSuccess(false);
            resp.setMessage("无法获取数据库表列表");
            return resp;
        }

        // 2. 用LLM提取相关表名
        Set<String> relevantTables = extractTableNamesFromNL(naturalQuery, allTables);
        if (relevantTables.isEmpty()) {
            ExpressionResponse resp = new ExpressionResponse();
            resp.setSuccess(false);
            resp.setMessage("无法从自然语言中识别相关数据表");
            return resp;
        }
        log.info("NL查询识别到的数据表: {}", relevantTables);

        // 3. 构建M-Schema + 样本数据
        String mSchema = buildMSchema(relevantTables);
        String sampleData = buildSampleData(relevantTables);

        // 4. 调用LLM生成SQL（带重试校验）
        String llmJson = callLlmForNaturalQuery(naturalQuery, mSchema, sampleData);

        // 5. 解析JSON
        SqlTemplateResult templateResult = sqlGenUtils.parseTemplateJson(llmJson);

        // 6. 组装响应
        ExpressionResponse response = new ExpressionResponse();
        if (req != null) {
            response.setExpressionCode(req.getExpressionCode());
        }
        response.setSuccess(templateResult.isSuccess());
        response.setMessage(templateResult.getMessage());
        response.setSqlTemplate(templateResult.getSqlTemplate());
        response.setWarnings(templateResult.getWarnings());
        return response;
    }

    // ==================== LLM调用：表名提取 ====================

    private Set<String> extractTableNamesFromNL(String naturalQuery, List<Map<String, Object>> allTables) {
        try {
            String tableListStr = allTables.stream()
                    .map(m -> {
                        String name = String.valueOf(m.get("TABLE_NAME"));
                        Object comment = m.get("TABLE_COMMENT");
                        return comment != null && !comment.toString().isBlank()
                                ? name + ": " + comment.toString()
                                : name;
                    })
                    .collect(Collectors.joining("\n"));
            String prompt = promptTemplateService.loadAndRender("sql-extract-tables",
                    Map.of("availableTables", tableListStr,
                            "naturalQuery", naturalQuery != null ? naturalQuery : ""));

            OpenAiChatModel model = sqlGenUtils.buildChatModel();
            dev.langchain4j.model.chat.response.ChatResponse response = model.chat(List.of(UserMessage.from(prompt)));
            String text = response.aiMessage().text();

            String json = sqlGenUtils.extractJson(text);
            var mapper = sqlGenUtils.getObjectMapper();
            var listType = mapper.getTypeFactory()
                    .constructCollectionType(List.class, Map.class);
            List<Map<String, Object>> tableList = mapper.readValue(json, listType);

            Set<String> tableNames = new LinkedHashSet<>();
            for (Map<String, Object> entry : tableList) {
                String name = (String) entry.get("tableName");
                if (name != null && !name.isBlank()) {
                    tableNames.add(name);
                }
            }
            return tableNames;
        } catch (Exception e) {
            log.error("LLM提取表名失败", e);
            return Collections.emptySet();
        }
    }

    // ==================== LLM调用：SQL生成（带重试校验） ====================

    private String callLlmForNaturalQuery(String naturalQuery, String mSchema, String sampleData) {
        int maxRetries = 2;
        String lastResult = "";
        String feedback = "";

        //for (int attempt = 0; attempt <= maxRetries; attempt++) {
            String result = callLlmInternal(naturalQuery, mSchema, sampleData, feedback, lastResult);

          /*  SqlTemplateResult parsed = sqlGenUtils.tryParseJson(result);
            if (!parsed.isSuccess() && parsed.getMessage() != null && parsed.getMessage().startsWith(SqlGenUtils.PARSE_ERROR_PREFIX)) {
                // JSON 解析异常 → 将具体错误告诉模型，让它修正
                feedback = "上次返回的内容不是合法的JSON格式，" + parsed.getMessage() + "，请严格按要求返回JSON对象";
            } else if (!parsed.isSuccess()) {
                log.info("LLM返回success=false: {}", parsed.getMessage());
                return result;
            } else {
               *//* List<String> errors = sqlGenUtils.validateSqlBasic(parsed.getSqlTemplate());
                if (!errors.isEmpty()) {
                    feedback = "上次生成的JSON中sqlTemplate存在以下问题，请修正：\n" + String.join("\n", errors);
                } else {
                    String execError = schemaQueryService.validateSqlExecution(parsed.getSqlTemplate());
                    if (execError == null) {
                        return result;
                    }
                    feedback = "上次生成的SQL执行失败，错误信息：" + execError + "，请修正后重新生成";
                }*//*
            }*/

           // lastResult = result;
          //  log.warn("NL路径LLM输出校验失败(第{}次)，重试。feedback: {}", attempt + 1, feedback);
       // }

     //   log.error("NL路径LLM输出校验重试{}次后仍失败，返回最后一次结果", maxRetries);
        return result;
    }

    private String callLlmInternal(String naturalQuery, String mSchema, String sampleData, String feedback, String previousResult) {
        try {
            OpenAiChatModel model = sqlGenUtils.buildChatModel();
            List<ChatMessage> messages = new ArrayList<>();

            messages.add(SystemMessage.from(promptTemplateService.loadTemplate("sql-nl-generate-system")));
            messages.add(UserMessage.from(promptTemplateService.loadTemplate("sql-nl-generate-rules")));
            messages.add(AiMessage.from("我已掌握所有SQL生成规则，包括Doris数据库兼容性要求。"));

            String schemaPrompt = String.format("""
                    以下是数据库与表结构信息，你生成的SQL使用到的表名与字段必须在提供的范围内。

                    <m-schema>
                    %s
                    </m-schema>
                    """, mSchema);
            messages.add(UserMessage.from(schemaPrompt));
            messages.add(AiMessage.from("我已确认数据库信息，包括表结构和字段类型。"));

            if (sampleData != null && !sampleData.isBlank()) {
                String samplePrompt = String.format("""
                        以下是各表的样本数据，供你参考实际数据格式和取值范围。

                        <sample-data>
                        %s
                        </sample-data>
                        """, sampleData);
                messages.add(UserMessage.from(samplePrompt));
                messages.add(AiMessage.from("我已确认样本数据，了解实际数据格式。"));
            }

            String userPrompt = promptTemplateService.loadAndRender("sql-nl-generate-user",
                    Map.of("naturalQuery", naturalQuery != null ? naturalQuery : ""));
            messages.add(UserMessage.from(userPrompt));

            if (feedback != null && !feedback.isEmpty()) {
                // 将上次AI生成的内容加入对话，让LLM知道自己的输出
                if (previousResult != null && !previousResult.isEmpty()) {
                    messages.add(AiMessage.from(previousResult));
                }
                messages.add(UserMessage.from(feedback));
            }

            dev.langchain4j.model.chat.response.ChatResponse response = model.chat(messages);
            sqlGenUtils.logThinking(response);
            return response.aiMessage().text();
        } catch (Exception e) {
            log.error("LLM调用失败", e);
            return "{\"success\":false,\"message\":\"LLM调用失败: " + e.getMessage() + "\"}";
        }
    }

    // ==================== M-Schema 构建（从表名列表） ====================

    private String buildMSchema(Set<String> tableNames) {
        StringBuilder schema = new StringBuilder();
        schema.append("【Schema】\n");

        Map<String, String> tableComments = schemaQueryService.queryTableCommentMap(tableNames);

        for (String tableName : tableNames) {
            List<ColumnInfo> columns = schemaQueryService.queryTableColumns(tableName);
            if (columns.isEmpty()) {
                log.warn("NL路径：未查询到表结构: {}", tableName);
                continue;
            }

            String comment = tableComments.getOrDefault(tableName.toUpperCase(), "");
            schema.append("# Table: ").append(tableName);
            if (!comment.isEmpty()) {
                schema.append(" (").append(comment).append(")");
            }
            schema.append("\n[\n");

            List<String> fieldStrs = new ArrayList<>();
            for (ColumnInfo col : columns) {
                StringBuilder fieldStr = new StringBuilder();
                fieldStr.append("(").append(col.getColumnName()).append(":").append(col.getDataType());
                if (col.getColumnComment() != null && !col.getColumnComment().isEmpty()) {
                    fieldStr.append(", ").append(col.getColumnComment());
                }
                fieldStr.append(")");
                fieldStrs.add(fieldStr.toString());
            }
            schema.append(String.join(",\n", fieldStrs));
            schema.append("\n]\n");
        }

        return schema.toString();
    }

    private String buildSampleData(Set<String> tableNames) {
        StringBuilder data = new StringBuilder();
        boolean hasData = false;

        for (String tableName : tableNames) {
            List<Map<String, Object>> sampleData = schemaQueryService.querySampleData(tableName);
            if (sampleData.isEmpty()) {
                continue;
            }
            if (!hasData) {
                data.append("【Sample Data】\n");
                hasData = true;
            }
            data.append("# Table: ").append(tableName).append("\n");
            data.append("| ");
            data.append(String.join(" | ", sampleData.get(0).keySet()));
            data.append(" |\n");
            data.append("|");
            for (String key : sampleData.get(0).keySet()) {
                data.append("-".repeat(Math.max(key.length(), 3))).append("|");
            }
            data.append("\n");
            for (Map<String, Object> row : sampleData) {
                data.append("| ");
                data.append(row.values().stream()
                        .map(v -> v != null ? v.toString() : "NULL")
                        .collect(Collectors.joining(" | ")));
                data.append(" |\n");
            }
            data.append("\n");
        }

        return data.toString();
    }
}
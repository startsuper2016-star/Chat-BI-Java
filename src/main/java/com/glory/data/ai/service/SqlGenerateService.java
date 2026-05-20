package com.glory.data.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.glory.data.ai.config.ChatModelConfig;
import com.glory.data.ai.dto.*;
import com.glory.data.ai.entity.YmsMetrParaConf;
import com.glory.data.ai.entity.YmsMetrParaValConf;
import com.glory.data.ai.entity.YmsMetrRuleConf;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.openai.OpenAiChatModel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class SqlGenerateService {

    private final YmsMetrParaValConfService paraValConfService;
    private final YmsMetrRuleConfService ruleConfService;
    private final YmsMetrParaConfService paraConfService;
    private final ChatModelConfig chatModelConfig;
    private final PromptTemplateService promptTemplateService;
    private final MysqlSchemaQueryService schemaQueryService;

    private static final ObjectMapper objectMapper = new ObjectMapper();

    // ==================== 公开接口 ====================

    public ExpressionResponse generate(ExpressionRequest req) {
        // 1. 根据规则编码查询规则记录
        YmsMetrRuleConf ruleConf = ruleConfService.getByCode(req.getExpressionCode());
        if (ruleConf == null) {
            throw new RuntimeException("未找到计算公式规则配置: " + req.getExpressionCode());
        }

        // 2. 根据规则ID + 业务上下文查询字段配置（productCode区分不同业务的参数值）
        List<YmsMetrParaValConf> usedFields = paraValConfService.listByRuleIdAndContext(
                ruleConf.getId());

        // 2.1 关联 YmsMetrParaConf 获取列名中文描述
        enrichColNames(usedFields);

        String expression = ruleConf.getMetricsCalculateRule();

        // 3. 组装上下文
        String mSchema = buildMSchema(usedFields);
        String fieldDesc = buildExpressionFieldDesc(usedFields);

        // 4. 调用 LLM 生成 SQL 模板 JSON（带重试校验）
        String expressionDesc = ruleConf.getMetricsDesc();
        String naturalQuery = req.getNaturalQuery();
        String llmJson = callLlmWithRetry(expression, expressionDesc, naturalQuery, mSchema, fieldDesc, usedFields);

        // 5. 解析 JSON → SqlTemplateResult
        SqlTemplateResult templateResult = parseTemplateJson(llmJson);

        // 6. 组装响应
        ExpressionResponse response = new ExpressionResponse();
        response.setExpressionCode(req.getExpressionCode());
        response.setExpression(expression);
        response.setExpressionDesc(ruleConf.getMetricsDesc());
        response.setSqlTemplate(templateResult.getSqlTemplate());
        response.setFields(buildFieldInfos(usedFields));
        response.setTables(buildTableInfos(usedFields));
        return response;
    }


    // ==================== LLM 调用 + 重试 ====================

    private String callLlmWithRetry(String expression, String expressionDesc, String naturalQuery,
                                     String mSchema, String fieldDesc,
                                     List<YmsMetrParaValConf> usedFields) {
        int maxRetries = 2;
        String lastResult = "";
        String feedback = "";

        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            String result = callLlm(expression, expressionDesc, naturalQuery, mSchema, fieldDesc, feedback);

            // 尝试解析 JSON
            SqlTemplateResult parsed = tryParseJson(result);
            if (parsed != null) {
                // 校验模板中的占位符是否合法
                List<String> errors = validateTemplate(parsed.getSqlTemplate(), usedFields);
                if (errors.isEmpty()) {
                    return result;
                }
                feedback = "上次生成的JSON中sqlTemplate存在以下问题，请修正：\n" + String.join("\n", errors);
            } else {
                feedback = "上次返回的内容不是合法的JSON格式，请严格按要求返回JSON对象";
            }

            lastResult = result;
            log.warn("LLM输出校验失败(第{}次)，重试。feedback: {}", attempt + 1, feedback);
        }

        log.error("LLM输出校验重试{}次后仍失败，返回最后一次结果", maxRetries);
        return lastResult;
    }

    private String callLlm(String expression, String expressionDesc, String naturalQuery,
                            String mSchema, String fieldDesc, String feedback) {
        try {
            OpenAiChatModel model = OpenAiChatModel.builder()
                    .baseUrl(chatModelConfig.getApiHost())
                    .apiKey(chatModelConfig.getApiKey())
                    .modelName(chatModelConfig.getModelName())
                    .temperature(chatModelConfig.getTemperature())
                    .maxTokens(chatModelConfig.getMaxTokens())
                    .timeout(chatModelConfig.getTimeout())
                    .maxRetries(chatModelConfig.getMaxRetries())
                    .logRequests(chatModelConfig.getLogRequests())
                    .logResponses(chatModelConfig.getLogResponses())
                    .build();

            List<ChatMessage> messages = new ArrayList<>();

            // 1. 系统提示词
            messages.add(SystemMessage.from(promptTemplateService.loadTemplate("sql-generate-system")));

            // 2. 规则提示词
            messages.add(UserMessage.from(promptTemplateService.loadTemplate("sql-generate-rules")));
            messages.add(AiMessage.from("我已掌握所有SQL生成规则，包括模板化格式要求和Doris数据库兼容性要求。"));

            // 3. 表结构信息
            String schemaPrompt = String.format("""
                    以下是数据库与表结构信息，你生成的SQL使用到的表名与字段必须在提供的范围内。

                    <m-schema>
                    %s
                    </m-schema>
                    """, mSchema);
            messages.add(UserMessage.from(schemaPrompt));
            messages.add(AiMessage.from("我已确认数据库信息，包括表结构和字段类型。"));

            // 4. 用户问题（表达式 + 字段描述 + 输出格式要求）
            String naturalQueryLine = (naturalQuery != null && !naturalQuery.isBlank())
                    ? "SQL要求: " + naturalQuery : "";
            String userQuestion = promptTemplateService.loadAndRender("sql-generate-user",
                    Map.of("expression", expression,
                            "expressionDesc", expressionDesc != null ? expressionDesc : "",
                            "naturalQuery", naturalQueryLine,
                            "fieldDesc", fieldDesc));
            messages.add(UserMessage.from(userQuestion));

            // 5. 重试反馈（如果有）
            if (feedback != null && !feedback.isEmpty()) {
                messages.add(UserMessage.from(feedback));
            }

            ChatResponse response = model.chat(messages);
            return response.aiMessage().text();
        } catch (Exception e) {
            log.error("LLM调用失败", e);
            return "{\"sqlTemplate\":\"/* LLM调用失败: " + e.getMessage() + " */\",\"variables\":{}}";
        }
    }

    // ==================== JSON 解析 ====================

    private SqlTemplateResult parseTemplateJson(String llmOutput) {
        SqlTemplateResult result = tryParseJson(llmOutput);
        if (result == null) {
            throw new RuntimeException("LLM返回内容无法解析为JSON: " + llmOutput);
        }
        if (result.getSqlTemplate() == null || result.getSqlTemplate().isBlank()) {
            throw new RuntimeException("LLM返回的JSON中sqlTemplate为空");
        }
        return result;
    }

    private SqlTemplateResult tryParseJson(String text) {
        try {
            // 提取 JSON（LLM 可能会在 JSON 前后加文字说明）
            String json = extractJson(text);
            return objectMapper.readValue(json, SqlTemplateResult.class);
        } catch (Exception e) {
            log.debug("JSON解析失败: {}", e.getMessage());
            return null;
        }
    }

    private String extractJson(String text) {
        String trimmed = text.trim();
        // 如果已经是 JSON 直接返回
        if (trimmed.startsWith("{")) {
            return trimmed;
        }
        // 尝试提取 ```json ... ``` 代码块
        int start = trimmed.indexOf("```json");
        if (start >= 0) {
            start = trimmed.indexOf("{", start);
            int end = trimmed.lastIndexOf("}");
            if (start >= 0 && end > start) {
                return trimmed.substring(start, end + 1);
            }
        }
        // 尝试找第一个 { 和最后一个 }
        start = trimmed.indexOf("{");
        int end = trimmed.lastIndexOf("}");
        if (start >= 0 && end > start) {
            return trimmed.substring(start, end + 1);
        }
        return trimmed;
    }

    // ==================== 模板校验 ====================

    private List<String> validateTemplate(String sqlTemplate, List<YmsMetrParaValConf> usedFields) {
        List<String> errors = new ArrayList<>();

        if (sqlTemplate == null || sqlTemplate.isBlank()) {
            errors.add("sqlTemplate为空");
            return errors;
        }

        // 收集合法的常量占位符 ${s_变量名}
        Set<String> validConstPlaceholders = new HashSet<>();
        for (YmsMetrParaValConf field : usedFields) {
            if ("S".equalsIgnoreCase(field.getParamType())) {
                validConstPlaceholders.add("s_" + field.getParamName());
            }
        }

        // 收集配置范围内的表名及其列信息（LLM可使用表的任意列，不限于配置的动态字段）
        Set<String> validTableNames = new LinkedHashSet<>();
        Map<String, Set<String>> tableColumnsMap = new HashMap<>();
        for (YmsMetrParaValConf field : usedFields) {
            if ("D".equalsIgnoreCase(field.getParamType()) && field.getParamTableName() != null) {
                validTableNames.add(field.getParamTableName());
            }
        }
        for (String tableName : validTableNames) {
            Set<String> columns = schemaQueryService.queryTableColumns(tableName).stream()
                    .map(ColumnInfo::getColumnName)
                    .collect(Collectors.toSet());
            tableColumnsMap.put(tableName, columns);
        }

        // 提取 SQL 中所有 ${...} 占位符，校验合法性
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("\\$\\{([^}]+)\\}").matcher(sqlTemplate);
        while (matcher.find()) {
            String varName = matcher.group(1);
            if (varName.contains(".")) {
                // 动态字段占位符：${表名.列名}
                String[] parts = varName.split("\\.", 2);
                String tableName = parts[0];
                String colName = parts[1];
                if (!validTableNames.contains(tableName)) {
                    errors.add("占位符引用了未配置的表: ${" + varName + "}");
                } else if (!tableColumnsMap.getOrDefault(tableName, Set.of()).contains(colName)) {
                    errors.add("占位符引用了表中不存在的列: ${" + varName + "}");
                }
            } else if (varName.startsWith("s_")) {
                // 常量占位符：${s_变量名}
                if (!validConstPlaceholders.contains(varName)) {
                    errors.add("未知常量占位符: ${" + varName + "}");
                }
            } else if (validTableNames.contains(varName)) {
                // 纯表名占位符：${表名}（用于 FROM 子句）
                // 合法，跳过
            } else {
                errors.add("未知占位符: ${" + varName + "}");
            }
        }

        // 检查括号匹配
        long open = sqlTemplate.chars().filter(c -> c == '{').count();
        long close = sqlTemplate.chars().filter(c -> c == '}').count();
        if (open != close) {
            errors.add("占位符括号不匹配: {=" + open + ", }=" + close);
        }

        // 基本 SQL 结构
        if (!sqlTemplate.toUpperCase().trim().startsWith("SELECT")) {
            errors.add("SQL应以SELECT开头");
        }

        return errors;
    }

    private String buildExpressionFieldDesc(List<YmsMetrParaValConf> usedFields) {
        StringBuilder desc = new StringBuilder();
        desc.append("字段说明：\n");

        List<YmsMetrParaValConf> dynamicFields = usedFields.stream()
                .filter(f -> "D".equalsIgnoreCase(f.getParamType()))
                .toList();
        List<YmsMetrParaValConf> staticFields = usedFields.stream()
                .filter(f -> "S".equalsIgnoreCase(f.getParamType()))
                .toList();

        if (!dynamicFields.isEmpty()) {
            desc.append("【动态字段】（来自数据库表，使用 ${表名.列名} 占位符）\n");
            for (YmsMetrParaValConf field : dynamicFields) {
                desc.append("  - ").append(field.getParamName());
                if (field.getColName() != null) {
                    desc.append("（").append(field.getColName()).append("）");
                }
                if (field.getParamTableName() != null && field.getParamCol() != null) {
                    desc.append(" → ").append(field.getParamTableName()).append(".").append(field.getParamCol());
                    desc.append(" → 占位符 ${").append(field.getParamTableName()).append(".").append(field.getParamCol()).append("}");
                }
                desc.append("\n");
            }
        }

        if (!staticFields.isEmpty()) {
            desc.append("【常量字段】（配置的固定值，使用 ${s_变量名} 占位符）\n");
            for (YmsMetrParaValConf field : staticFields) {
                desc.append("  - ").append(field.getParamName());
                if (field.getColName() != null) {
                    desc.append("（").append(field.getColName()).append("）");
                }
                if (field.getParamValue() != null) {
                    desc.append(" = ").append(field.getParamValue());
                }
                desc.append(" → 占位符 ${s_").append(field.getParamName()).append("}\n");
            }
        }

        return desc.toString();
    }

    // ==================== M-Schema 构建 ====================

    private String buildMSchema(List<YmsMetrParaValConf> usedFields) {
        StringBuilder schema = new StringBuilder();

        Set<String> tableNames = usedFields.stream()
                .filter(f -> "D".equalsIgnoreCase(f.getParamType()))
                .filter(f -> f.getParamTableName() != null && !f.getParamTableName().isEmpty())
                .map(YmsMetrParaValConf::getParamTableName)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        if (tableNames.isEmpty()) {
            log.warn("usedFields中无动态字段对应的表名");
            throw new RuntimeException("指标参数值未配置动态字段表");
        }

        schema.append("【Schema】\n");

        for (String tableName : tableNames) {
            List<ColumnInfo> columns = schemaQueryService.queryTableColumns(tableName);
            if (columns.isEmpty()) {
                YmsMetrParaValConf sample = usedFields.stream()
                        .filter(f -> tableName.equals(f.getParamTableName()))
                        .findFirst().orElse(null);
                String detail = sample != null
                        ? String.format("料号=%s, 动态字段=%s, 表名=%s", sample.getProductCode(), sample.getParamName(), tableName)
                        : "表名=" + tableName;
                log.warn("未查询到表结构: {}", detail);
                throw new RuntimeException("未查询到表结构，配置异常: " + detail);
            }

            schema.append("# Table: ").append(tableName).append("\n");
            schema.append("[\n");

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

            // 样本数据
            List<Map<String, Object>> sampleData = schemaQueryService.querySampleData(tableName);
            if (!sampleData.isEmpty()) {
                schema.append("<sample-data>\n");
                schema.append("# Table: ").append(tableName).append("\n");
                schema.append("| ");
                schema.append(String.join(" | ", sampleData.get(0).keySet()));
                schema.append(" |\n");
                schema.append("|");
                for (String key : sampleData.get(0).keySet()) {
                    schema.append("-".repeat(Math.max(key.length(), 3))).append("|");
                }
                schema.append("\n");
                for (Map<String, Object> row : sampleData) {
                    schema.append("| ");
                    schema.append(row.values().stream()
                            .map(v -> v != null ? v.toString() : "NULL")
                            .collect(Collectors.joining(" | ")));
                    schema.append(" |\n");
                }
                schema.append("</sample-data>\n\n");
            }
        }

        return schema.toString();
    }

    // ==================== 字段/表信息构建 ====================

    private void enrichColNames(List<YmsMetrParaValConf> usedFields) {
        List<String> codes = usedFields.stream()
                .map(YmsMetrParaValConf::getParamCol)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (codes.isEmpty()) {
            throw new RuntimeException("请先配置计算公式指标参数值");
        }
        Map<String, String> codeToNameMap = paraConfService.listByCodes(codes).stream()
                .collect(Collectors.toMap(YmsMetrParaConf::getParaColCode, YmsMetrParaConf::getParaColName, (a, b) -> a));
        for (YmsMetrParaValConf field : usedFields) {
            if (field.getParamName() != null) {
                field.setColName(codeToNameMap.get(field.getParamName()));
            }
        }
    }

    private List<ExpressionResponse.FieldInfo> buildFieldInfos(List<YmsMetrParaValConf> usedFields) {
        List<ExpressionResponse.FieldInfo> fieldInfos = new ArrayList<>();
        for (YmsMetrParaValConf field : usedFields) {
            ExpressionResponse.FieldInfo fi = new ExpressionResponse.FieldInfo();
            fi.setFieldName(field.getParamName());
            fi.setFieldType(field.getParamType());
            fi.setTableName(field.getParamTableName());
            fi.setParamCol(field.getParamCol());
            fi.setDynamic("D".equalsIgnoreCase(field.getParamType()));
            fi.setFieldDesc(field.getColName() != null ? field.getColName() : field.getParamCol());
            fieldInfos.add(fi);
        }
        return fieldInfos;
    }

    private List<ExpressionResponse.TableInfo> buildTableInfos(List<YmsMetrParaValConf> usedFields) {
        Map<String, List<YmsMetrParaValConf>> tableFieldMap = usedFields.stream()
                .filter(f -> f.getParamTableName() != null && !f.getParamTableName().isEmpty())
                .collect(Collectors.groupingBy(YmsMetrParaValConf::getParamTableName));

        List<ExpressionResponse.TableInfo> tableInfos = new ArrayList<>();
        for (Map.Entry<String, List<YmsMetrParaValConf>> entry : tableFieldMap.entrySet()) {
            ExpressionResponse.TableInfo ti = new ExpressionResponse.TableInfo();
            ti.setTableName(entry.getKey());
            ti.setTableDesc("表: " + entry.getKey());
            ti.setColumns(entry.getValue().stream()
                    .map(YmsMetrParaValConf::getParamCol)
                    .filter(Objects::nonNull).distinct().collect(Collectors.toList()));
            tableInfos.add(ti);
        }
        return tableInfos;
    }
}

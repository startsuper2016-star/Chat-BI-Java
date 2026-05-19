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
        YmsMetrRuleConf ruleConf = ruleConfService.getByCode(req.getExpressionCode());
        if (ruleConf == null) {
            throw new RuntimeException("未找到表达式规则配置: " + req.getExpressionCode());
        }

        String expression = ruleConf.getMetricsCalculateRule();
        List<YmsMetrParaValConf> allConfigs = paraValConfService.listFieldConfigs(null);
        List<YmsMetrParaValConf> usedFields = analyzeExpressionFields(expression, allConfigs);

        // 组装上下文
        String mSchema = buildMSchema(usedFields);
        String fieldDesc = buildExpressionFieldDesc(usedFields);

        // 调用 LLM 生成 SQL 模板 JSON（带重试校验）
        String llmJson = callLlmWithRetry(expression, mSchema, fieldDesc, usedFields);

        // 解析 JSON → SqlTemplateResult
        SqlTemplateResult templateResult = parseTemplateJson(llmJson);

        // 组装响应
        ExpressionResponse response = new ExpressionResponse();
        response.setExpressionCode(req.getExpressionCode());
        response.setExpression(expression);
        response.setExpressionDesc(ruleConf.getMetricsDesc());
        response.setSqlTemplate(templateResult.getSqlTemplate());
        response.setFields(buildFieldInfos(usedFields, getFieldDescriptions(usedFields)));
        response.setTables(buildTableInfos(usedFields));
        return response;
    }

    public SqlTemplateResult generateSqlTemplate(String expressionCode) {
        YmsMetrRuleConf ruleConf = ruleConfService.getByCode(expressionCode);
        if (ruleConf == null) {
            throw new RuntimeException("未找到表达式规则配置: " + expressionCode);
        }

        String expression = ruleConf.getMetricsCalculateRule();
        List<YmsMetrParaValConf> allConfigs = paraValConfService.listFieldConfigs(null);
        List<YmsMetrParaValConf> usedFields = analyzeExpressionFields(expression, allConfigs);

        String mSchema = buildMSchema(usedFields);
        String fieldDesc = buildExpressionFieldDesc(usedFields);

        String llmJson = callLlmWithRetry(expression, mSchema, fieldDesc, usedFields);
        return parseTemplateJson(llmJson);
    }

    // ==================== LLM 调用 + 重试 ====================

    private String callLlmWithRetry(String expression, String mSchema, String fieldDesc,
                                     List<YmsMetrParaValConf> usedFields) {
        int maxRetries = 2;
        String lastResult = "";
        String feedback = "";

        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            String result = callLlm(expression, mSchema, fieldDesc, feedback);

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

    private String callLlm(String expression, String mSchema, String fieldDesc, String feedback) {
        try {
            OpenAiChatModel model = OpenAiChatModel.builder()
                    .baseUrl(chatModelConfig.getApiHost())
                    .apiKey(chatModelConfig.getApiKey())
                    .modelName(chatModelConfig.getModelName())
                    .temperature(chatModelConfig.getTemperature())
                    .maxTokens(chatModelConfig.getMaxTokens())
                    .build();

            List<ChatMessage> messages = new ArrayList<>();

            // 1. 系统提示词
            messages.add(SystemMessage.from(promptTemplateService.loadTemplate("sql-generate-system")));

            // 2. 规则提示词
            messages.add(UserMessage.from(promptTemplateService.loadTemplate("sql-generate-rules")));
            messages.add(AiMessage.from("我已掌握所有SQL生成规则，包括模板化格式要求和Doris数据库兼容性要求。"));

            // 3. 表结构 + 表达式字段说明
            String schemaPrompt = String.format("""
                    以下是数据库与表结构信息，你生成的SQL使用到的表名与字段必须在提供的范围内。

                    <Info>
                    <m-schema>
                    %s
                    </m-schema>

                    <expression-fields>
                    %s
                    </expression-fields>
                    </Info>
                    """, mSchema, fieldDesc);
            messages.add(UserMessage.from(schemaPrompt));
            messages.add(AiMessage.from("我已确认数据库信息，包括表结构、字段类型（常量/动态）和字段映射关系。"));

            // 4. 用户问题（表达式 + 输出格式要求）
            String userQuestion = promptTemplateService.loadAndRender("sql-generate-user",
                    Map.of("expression", expression));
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

        // 收集合法的占位符名称（tb_d_ 和 s_ 前缀）
        Set<String> validVarNames = new HashSet<>();
        for (YmsMetrParaValConf field : usedFields) {
            if ("S".equalsIgnoreCase(field.getParamType())) {
                validVarNames.add("s_" + field.getParamName());
            } else if ("D".equalsIgnoreCase(field.getParamType())) {
                validVarNames.add("tb_d_" + field.getParamName());
            }
        }

        // 提取 SQL 中所有 ${...} 占位符，校验命名格式和合法性
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("\\$\\{([^}]+)\\}").matcher(sqlTemplate);
        while (matcher.find()) {
            String varName = matcher.group(1);
            // 检查前缀格式
            if (!varName.startsWith("tb_d_") && !varName.startsWith("s_")) {
                errors.add("占位符命名不符合规范(需tb_d_或s_前缀): ${" + varName + "}");
            }
            // 检查是否在合法范围内
            if (!validVarNames.contains(varName)) {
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

    // ==================== 表达式字段分析 ====================

    private List<YmsMetrParaValConf> analyzeExpressionFields(String expression,
                                                              List<YmsMetrParaValConf> fieldConfigs) {
        Map<String, YmsMetrParaValConf> configMap = fieldConfigs.stream()
                .filter(c -> c.getParamName() != null)
                .collect(Collectors.toMap(
                        c -> c.getParamName().trim().toUpperCase(),
                        c -> c, (a, b) -> a, LinkedHashMap::new));

        List<YmsMetrParaValConf> usedFields = new ArrayList<>();
        Set<String> processed = new HashSet<>();

        for (String token : expression.split("[\\s\\+\\-\\*\\/\\(\\)\\,\\>\\<\\=\\!]+")) {
            if (token.isEmpty()) continue;
            String key = token.trim().toUpperCase();
            if (processed.contains(key)) continue;
            YmsMetrParaValConf config = configMap.get(key);
            if (config != null) {
                usedFields.add(config);
                processed.add(key);
            }
        }
        return usedFields;
    }

    private String buildExpressionFieldDesc(List<YmsMetrParaValConf> usedFields) {
        StringBuilder desc = new StringBuilder();
        desc.append("占位符命名规则：\n");
        desc.append("  - 表名变量使用 ${tb_d_变量名} 格式，如 ${tb_d_OK_QTY}\n");
        desc.append("  - 常量变量使用 ${s_变量名} 格式，如 ${s_THRESHOLD}\n\n");
        desc.append("表达式字段列表：\n");
        for (YmsMetrParaValConf field : usedFields) {
            if ("S".equalsIgnoreCase(field.getParamType())) {
                desc.append("  - ").append(field.getParamName())
                        .append(": 常量 → 占位符 ${s_").append(field.getParamName()).append("}");
                if (field.getParamValue() != null) {
                    desc.append("，默认值 = ").append(field.getParamValue());
                }
            } else if ("D".equalsIgnoreCase(field.getParamType())) {
                desc.append("  - ").append(field.getParamName())
                        .append(": 表字段 → 占位符 ${tb_d_").append(field.getParamName()).append("}");
                if (field.getParamTableName() != null && field.getParamCol() != null) {
                    desc.append("，实际表.").append(field.getParamTableName())
                            .append(".").append(field.getParamCol());
                }
            }
            desc.append("\n");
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

        schema.append("【DB_ID】 metrics_db\n");
        schema.append("【Schema】\n");

        for (String tableName : tableNames) {
            List<ColumnInfo> columns = schemaQueryService.queryTableColumns(tableName);
            if (columns.isEmpty()) {
                log.warn("未查询到表结构: {}", tableName);
                continue;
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

    private Map<String, YmsMetrParaConf> getFieldDescriptions(List<YmsMetrParaValConf> usedFields) {
        Map<String, YmsMetrParaConf> paraConfMap = new HashMap<>();
        for (YmsMetrParaValConf field : usedFields) {
            if (field.getParamName() != null) {
                YmsMetrParaConf paraConf = paraConfService.getByCode(field.getParamName());
                if (paraConf != null) {
                    paraConfMap.put(field.getParamName(), paraConf);
                }
            }
        }
        return paraConfMap;
    }

    private List<ExpressionResponse.FieldInfo> buildFieldInfos(List<YmsMetrParaValConf> usedFields,
                                                                Map<String, YmsMetrParaConf> paraConfMap) {
        List<ExpressionResponse.FieldInfo> fieldInfos = new ArrayList<>();
        for (YmsMetrParaValConf field : usedFields) {
            ExpressionResponse.FieldInfo fi = new ExpressionResponse.FieldInfo();
            fi.setFieldName(field.getParamName());
            fi.setFieldType(field.getParamType());
            fi.setTableName(field.getParamTableName());
            fi.setParamCol(field.getParamCol());
            fi.setDynamic("D".equalsIgnoreCase(field.getParamType()));

            YmsMetrParaConf paraConf = paraConfMap.get(field.getParamName());
            fi.setFieldDesc(paraConf != null && paraConf.getParaColName() != null
                    ? paraConf.getParaColName() : field.getParamCol());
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

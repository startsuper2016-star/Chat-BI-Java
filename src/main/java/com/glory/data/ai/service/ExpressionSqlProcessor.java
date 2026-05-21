package com.glory.data.ai.service;

import com.glory.data.ai.dto.ColumnInfo;
import com.glory.data.ai.dto.ExpressionResponse;
import com.glory.data.ai.dto.SqlTemplateResult;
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
public class ExpressionSqlProcessor {

    private final YmsMetrParaValConfService paraValConfService;
    private final YmsMetrParaConfService paraConfService;
    private final PromptTemplateService promptTemplateService;
    private final MysqlSchemaQueryService schemaQueryService;
    private final SqlGenUtils sqlGenUtils;

    // ==================== 公开入口 ====================

    /**
     * 表达式路径：根据规则配置 + 参数配置获取数据表信息，生成SQL
     */
    public ExpressionResponse process(YmsMetrRuleConf ruleConf, String naturalQuery) {
        String expression = ruleConf.getMetricsCalculateRule();
        String expressionDesc = ruleConf.getMetricsDesc();

        // 查询字段配置
        List<YmsMetrParaValConf> usedFields = paraValConfService.listByRuleIdAndContext(ruleConf.getId());
        enrichColNames(usedFields);

        String mSchema = buildMSchema(usedFields);
        String sampleData = buildSampleData(usedFields);
        String fieldDesc = buildExpressionFieldDesc(usedFields);

        String llmJson = callLlmWithRetry(expression, expressionDesc, naturalQuery, mSchema, sampleData, fieldDesc);

        SqlTemplateResult templateResult = sqlGenUtils.parseTemplateJson(llmJson);
        if (templateResult.isSuccess() && templateResult.getSqlTemplate() != null) {
            log.info("LLM原始SQL: {}", templateResult.getSqlTemplate());
            templateResult.setSqlTemplate(postProcessSql(templateResult.getSqlTemplate(), usedFields));
            log.info("后处理SQL: {}", templateResult.getSqlTemplate());
        }

        ExpressionResponse response = new ExpressionResponse();
        response.setExpressionCode(ruleConf.getMetricsRuleCode());
        response.setExpression(expression);
        response.setExpressionDesc(expressionDesc);
        response.setSuccess(templateResult.isSuccess());
        response.setMessage(templateResult.getMessage());
        response.setSqlTemplate(templateResult.getSqlTemplate());
        response.setWarnings(templateResult.getWarnings());
        return response;
    }

    // ==================== LLM 调用 + 重试 ====================

    private String callLlmWithRetry(String expression, String expressionDesc, String naturalQuery,
                                     String mSchema, String sampleData, String fieldDesc) {
        int maxRetries = 2;
        String lastResult = "";
        String feedback = "";

        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            String result = callLlm(expression, expressionDesc, naturalQuery, mSchema, sampleData, fieldDesc, feedback, lastResult);

            SqlTemplateResult parsed = sqlGenUtils.tryParseJson(result);
            if (!parsed.isSuccess() && parsed.getMessage() != null && parsed.getMessage().startsWith("JSON解析失败: ")) {
                // JSON 解析异常 → 将具体错误告诉模型，让它修正
                feedback = "上次返回的内容不是合法的JSON格式，" + parsed.getMessage() + "，请严格按要求返回JSON对象";
            } else if (!parsed.isSuccess()) {
                log.info("LLM返回success=false: {}", parsed.getMessage());
                return result;
            } else {
                List<String> errors = sqlGenUtils.validateSqlBasic(parsed.getSqlTemplate());
                if (!errors.isEmpty()) {
                    feedback = "上次生成的JSON中sqlTemplate存在以下问题，请修正：\n" + String.join("\n", errors);
                } else {
                    String execError = schemaQueryService.validateSqlExecution(parsed.getSqlTemplate());
                    if (execError == null) {
                        return result;
                    }
                    feedback = "上次生成的SQL执行失败，错误信息：" + execError + "，请修正后重新生成";
                }
            }

            lastResult = result;
            log.warn("表达式路径LLM输出校验失败(第{}次)，重试。feedback: {}", attempt + 1, feedback);
        }

        log.error("表达式路径LLM输出校验重试{}次后仍失败，返回最后一次结果", maxRetries);
        return lastResult;
    }

    private String callLlm(String expression, String expressionDesc, String naturalQuery,
                            String mSchema, String sampleData, String fieldDesc, String feedback, String previousResult) {
        try {
            OpenAiChatModel model = sqlGenUtils.buildChatModel();
            List<ChatMessage> messages = new ArrayList<>();

            messages.add(SystemMessage.from(promptTemplateService.loadTemplate("sql-generate-system")));
            messages.add(UserMessage.from(promptTemplateService.loadTemplate("sql-generate-rules")));
            messages.add(AiMessage.from("我已掌握所有SQL生成规则，包括模板化格式要求和Doris数据库兼容性要求。"));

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

            String naturalQueryLine = (naturalQuery != null && !naturalQuery.isBlank())
                    ? "SQL要求: " + naturalQuery : "";
            String userQuestion = promptTemplateService.loadAndRender("sql-generate-user",
                    Map.of("expression", expression,
                            "expressionDesc", expressionDesc != null ? expressionDesc : "",
                            "naturalQuery", naturalQueryLine,
                            "fieldDesc", fieldDesc));
            messages.add(UserMessage.from(userQuestion));

            if (feedback != null && !feedback.isEmpty()) {
                // 将上次AI生成的内容加入对话，让LLM知道自己的输出
                if (previousResult != null && !previousResult.isEmpty()) {
                    messages.add(AiMessage.from(previousResult));
                }
                messages.add(UserMessage.from(feedback));
            }

            ChatResponse response = model.chat(messages);
            sqlGenUtils.logThinking(response);
            return response.aiMessage().text();
        } catch (Exception e) {
            log.error("LLM调用失败", e);
            return "{\"success\":false,\"message\":\"LLM调用失败: " + e.getMessage() + "\"}";
        }
    }

    // ==================== 字段描述构建 ====================

    private String buildExpressionFieldDesc(List<YmsMetrParaValConf> usedFields) {
        StringBuilder xml = new StringBuilder();
        Set<String> duplicateNames = findDuplicateNames(usedFields);

        Map<String, List<YmsMetrParaValConf>> grouped = usedFields.stream()
                .filter(f -> f.getProductCode() != null)
                .collect(Collectors.groupingBy(
                        YmsMetrParaValConf::getProductCode,
                        LinkedHashMap::new,
                        Collectors.toList()));

        List<YmsMetrParaValConf> noProduct = usedFields.stream()
                .filter(f -> f.getProductCode() == null)
                .toList();

        xml.append("<variables>\n");

        for (Map.Entry<String, List<YmsMetrParaValConf>> entry : grouped.entrySet()) {
            List<YmsMetrParaValConf> fields = entry.getValue();
            YmsMetrParaValConf sample = fields.get(0);

            appendAttr(xml, "productName", sample.getProductName());
            appendAttr(xml, "productType", sample.getProductType());
            appendAttr(xml, "productGrade", sample.getProductGrade());
            appendAttr(xml, "customer", sample.getCustomer());
            appendAttr(xml, "stepCode", sample.getStepCode());
            appendAttr(xml, "factoryId", sample.getFactoryId());
            xml.append(">\n");

            for (YmsMetrParaValConf field : fields) {
                appendVariableNode(xml, field, duplicateNames, "    ");
            }
        }

        for (YmsMetrParaValConf field : noProduct) {
            appendVariableNode(xml, field, duplicateNames, "  ");
        }

        xml.append("</variables>\n");
        return xml.toString();
    }

    private void appendVariableNode(StringBuilder xml, YmsMetrParaValConf field,
                                     Set<String> duplicateNames, String indent) {
        String varName = getUniqueVarName(field, duplicateNames);
        String desc = field.getColName() != null ? field.getColName() : field.getParamName();

        if ("D".equalsIgnoreCase(field.getParamType())) {
            xml.append(indent).append("<dynamic name=\"").append(varName).append("\"")
               .append(" table=\"").append(field.getParamValue()).append("\"")
               .append(" column=\"").append(field.getParamCol()).append("\"")
               .append(" desc=\"").append(desc).append("\"/>\n");
        } else if ("S".equalsIgnoreCase(field.getParamType())) {
            xml.append(indent).append("<constant name=\"").append(varName).append("\"")
               .append(" value=\"").append(field.getParamValue() != null ? field.getParamValue() : "").append("\"")
               .append(" desc=\"").append(desc).append("\"/>\n");
        }
    }

    private void appendAttr(StringBuilder xml, String attr, String value) {
        if (value != null && !value.isEmpty()) {
            xml.append(" ").append(attr).append("=\"").append(value).append("\"");
        }
    }

    private Set<String> findDuplicateNames(List<YmsMetrParaValConf> usedFields) {
        return usedFields.stream()
                .map(YmsMetrParaValConf::getParamName)
                .filter(Objects::nonNull)
                .collect(Collectors.groupingBy(n -> n, Collectors.counting()))
                .entrySet().stream()
                .filter(e -> e.getValue() > 1)
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
    }

    private String getUniqueVarName(YmsMetrParaValConf field, Set<String> duplicateNames) {
        if (duplicateNames.contains(field.getParamName()) && field.getProductCode() != null) {
            return field.getParamName() + "_" + field.getProductCode();
        }
        return field.getParamName();
    }

    // ==================== M-Schema 构建（从参数配置） ====================

    private String buildMSchema(List<YmsMetrParaValConf> usedFields) {
        StringBuilder schema = new StringBuilder();
        Set<String> tableNames = getTableNames(usedFields);

        schema.append("【Schema】\n");

        Map<String, String> tableComments = schemaQueryService.queryTableCommentMap(tableNames);

        for (String tableName : tableNames) {
            List<ColumnInfo> columns = queryColumnsOrThrow(tableName, usedFields);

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

    private String buildSampleData(List<YmsMetrParaValConf> usedFields) {
        StringBuilder data = new StringBuilder();
        Set<String> tableNames = getTableNames(usedFields);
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

    private Set<String> getTableNames(List<YmsMetrParaValConf> usedFields) {
        Set<String> tableNames = usedFields.stream()
                .filter(f -> "D".equalsIgnoreCase(f.getParamType()))
                .filter(f -> f.getParamValue() != null && !f.getParamValue().isEmpty())
                .map(YmsMetrParaValConf::getParamValue)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        if (tableNames.isEmpty()) {
            log.warn("usedFields中无动态字段对应的表名");
            throw new RuntimeException("指标参数值未配置动态字段表");
        }
        return tableNames;
    }

    private List<ColumnInfo> queryColumnsOrThrow(String tableName, List<YmsMetrParaValConf> usedFields) {
        List<ColumnInfo> columns = schemaQueryService.queryTableColumns(tableName);
        if (columns.isEmpty()) {
            YmsMetrParaValConf sample = usedFields.stream()
                    .filter(f -> tableName.equals(f.getParamValue()))
                    .findFirst().orElse(null);
            String detail = sample != null
                    ? String.format("料号=%s, 动态字段=%s, 表名=%s", sample.getProductCode(), sample.getParamName(), tableName)
                    : "表名=" + tableName;
            log.warn("未查询到表结构: {}", detail);
            throw new RuntimeException("未查询到表结构，配置异常: " + detail);
        }
        return columns;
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

    // ==================== SQL 后处理（反向替换） ====================

    String postProcessSql(String sql, List<YmsMetrParaValConf> usedFields) {
        if (sql == null || sql.isBlank() || usedFields == null || usedFields.isEmpty()) {
            return sql;
        }

        sql = sql.replaceAll("[\\r\\n\\t]+", " ").replaceAll(" {2,}", " ").trim();
        Set<String> duplicateNames = findDuplicateNames(usedFields);

        Map<String, String> tableToVar = new LinkedHashMap<>();
        for (YmsMetrParaValConf field : usedFields) {
            if ("D".equalsIgnoreCase(field.getParamType())
                    && field.getParamValue() != null && !field.getParamValue().isEmpty()
                    && field.getParamCol() != null) {
                String varName = getUniqueVarName(field, duplicateNames);
                tableToVar.putIfAbsent(field.getParamValue(), varName);
            }
        }

        Map<String, String> constToVar = new LinkedHashMap<>();
        for (YmsMetrParaValConf field : usedFields) {
            if ("S".equalsIgnoreCase(field.getParamType())
                    && field.getParamValue() != null && !field.getParamValue().isEmpty()) {
                String varName = getUniqueVarName(field, duplicateNames);
                constToVar.putIfAbsent(field.getParamValue(), varName);
            }
        }

        if (tableToVar.isEmpty() && constToVar.isEmpty()) {
            return sql;
        }

        String result = sql;

        if (!tableToVar.isEmpty()) {
            result = replaceTableNamesInFromJoin(result, tableToVar);
        }

        for (Map.Entry<String, String> entry : tableToVar.entrySet()) {
            String tableName = entry.getKey();
            if (result.contains(tableName)) {
                log.warn("表名 '{}' 未被替换，SQL中仍包含原始表名。可能原因：FROM/JOIN与表名之间无空格", tableName);
            }
        }

        if (!constToVar.isEmpty()) {
            result = replaceConstantValues(result, constToVar);
        }

        return result;
    }

    private static final java.util.regex.Pattern FROM_JOIN_PATTERN = java.util.regex.Pattern.compile(
            "(?<=(?<![\\w])(?:FROM|JOIN)(?![\\w]))\\s*(\\w+)(\\s+(\\w+))?",
            java.util.regex.Pattern.CASE_INSENSITIVE);

    private static final java.util.regex.Pattern SQL_KEYWORD_PATTERN = java.util.regex.Pattern.compile(
            "^(?:" +
            "WHERE|ON|AND|OR|GROUP|ORDER|BY|HAVING|LIMIT|UNION|INTERSECT|EXCEPT|" +
            "CROSS|LEFT|RIGHT|INNER|OUTER|FULL|NATURAL|SET|VALUES|INTO|SELECT|AS" +
            ")$",
            java.util.regex.Pattern.CASE_INSENSITIVE);

    private String replaceTableNamesInFromJoin(String sql, Map<String, String> tableToVar) {
        java.util.regex.Matcher matcher = FROM_JOIN_PATTERN.matcher(sql);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String tableName = matcher.group(1);
            String group3 = matcher.group(3);
            boolean hasAlias = group3 != null && !SQL_KEYWORD_PATTERN.matcher(group3).matches();
            if (tableToVar.containsKey(tableName)) {
                String replacement = " ${" + tableToVar.get(tableName) + "}";
                if (hasAlias) {
                    replacement += " " + group3;
                }
                if (group3 != null && !hasAlias) {
                    replacement += " " + group3;
                }
                matcher.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(replacement));
            } else {
                String orig = matcher.group(0);
                String fix = orig.startsWith(" ") ? orig : " " + orig;
                matcher.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(fix));
            }
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private String replaceConstantValues(String sql, Map<String, String> constToVar) {
        StringBuilder result = new StringBuilder();
        boolean inString = false;
        int i = 0;

        while (i < sql.length()) {
            char c = sql.charAt(i);

            if (c == '\'' && !inString) {
                inString = true;
                result.append(c);
                i++;
                continue;
            }
            if (c == '\'' && inString) {
                if (i + 1 < sql.length() && sql.charAt(i + 1) == '\'') {
                    result.append("''");
                    i += 2;
                    continue;
                }
                inString = false;
                result.append(c);
                i++;
                continue;
            }

            if (inString) {
                result.append(c);
                i++;
                continue;
            }

            if (Character.isDigit(c) || (c == '.' && i + 1 < sql.length() && Character.isDigit(sql.charAt(i + 1)))) {
                int numStart = i;
                while (i < sql.length() && (Character.isDigit(sql.charAt(i)) || sql.charAt(i) == '.')) {
                    i++;
                }
                String numStr = sql.substring(numStart, i);

                boolean prefixOk = numStart == 0
                        || (!Character.isLetterOrDigit(sql.charAt(numStart - 1)) && sql.charAt(numStart - 1) != '_');
                boolean suffixOk = i >= sql.length()
                        || (!Character.isLetter(sql.charAt(i)) && sql.charAt(i) != '_');

                if (prefixOk && suffixOk) {
                    String varName = constToVar.get(numStr);
                    if (varName != null) {
                        result.append("${").append(varName).append("}");
                        continue;
                    }
                }

                result.append(numStr);
                continue;
            }

            result.append(c);
            i++;
        }
        return result.toString();
    }
}
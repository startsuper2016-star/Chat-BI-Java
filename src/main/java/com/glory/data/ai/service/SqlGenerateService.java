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
        String sampleData = buildSampleData(usedFields);
        String fieldDesc = buildExpressionFieldDesc(usedFields);

        // 4. 调用 LLM 生成可执行 SQL（带重试校验）
        String expressionDesc = ruleConf.getMetricsDesc();
        String naturalQuery = req.getNaturalQuery();
        String llmJson = callLlmWithRetry(expression, expressionDesc, naturalQuery, mSchema, sampleData, fieldDesc, usedFields);

        // 5. 解析 JSON → SqlTemplateResult
        SqlTemplateResult templateResult = parseTemplateJson(llmJson);
        if (templateResult.isSuccess() && templateResult.getSqlTemplate() != null) {
            log.info("LLM原始SQL: {}", templateResult.getSqlTemplate());
            templateResult.setSqlTemplate(postProcessSql(templateResult.getSqlTemplate(), usedFields));
            log.info("后处理SQL: {}", templateResult.getSqlTemplate());
        }

        // 6. 组装响应
        ExpressionResponse response = new ExpressionResponse();
        response.setExpressionCode(req.getExpressionCode());
        response.setExpression(expression);
        response.setExpressionDesc(ruleConf.getMetricsDesc());
        response.setSuccess(templateResult.isSuccess());
        response.setMessage(templateResult.getMessage());
        response.setSqlTemplate(templateResult.getSqlTemplate());
        response.setWarnings(templateResult.getWarnings());
        return response;
    }


    // ==================== LLM 调用 + 重试 ====================

    private String callLlmWithRetry(String expression, String expressionDesc, String naturalQuery,
                                     String mSchema, String sampleData, String fieldDesc,
                                     List<YmsMetrParaValConf> usedFields) {
        int maxRetries = 2;
        String lastResult = "";
        String feedback = "";

        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            String result = callLlm(expression, expressionDesc, naturalQuery, mSchema, sampleData, fieldDesc, feedback);

            // 尝试解析 JSON
            SqlTemplateResult parsed = tryParseJson(result);
            if (parsed != null) {
                // LLM 明确表示无法生成，直接返回
                if (!parsed.isSuccess()) {
                    log.info("LLM返回success=false: {}", parsed.getMessage());
                    return result;
                }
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
                            String mSchema, String sampleData, String fieldDesc, String feedback) {
        try {
            var builder = OpenAiChatModel.builder()
                    .baseUrl(chatModelConfig.getApiHost())
                    .apiKey(chatModelConfig.getApiKey())
                    .modelName(chatModelConfig.getModelName())
                    .temperature(chatModelConfig.getTemperature())
                    .maxTokens(chatModelConfig.getMaxTokens())
                    .timeout(chatModelConfig.getTimeout())
                    .maxRetries(chatModelConfig.getMaxRetries())
                    .logRequests(chatModelConfig.getLogRequests())
                    .logResponses(chatModelConfig.getLogResponses());

            // 添加 thinking 模式配置
            if (Boolean.TRUE.equals(chatModelConfig.getEnableThinking())) {
                builder.customParameters(Map.of("enable_thinking", true));
            }else{
                builder.customParameters(Map.of("enable_thinking", false));
            }

            OpenAiChatModel model = builder.build();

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

            // 3.1 样本数据（独立于表结构）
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

            // 输出 thinking 内容（如果存在）
            if (Boolean.TRUE.equals(chatModelConfig.getEnableThinking()) &&
                response.aiMessage() != null && response.aiMessage().thinking() != null) {
                String thinking = response.aiMessage().thinking();
                if (!thinking.isEmpty()) {
                    log.info("[Thinking] {}", thinking);
                }
            }

            return response.aiMessage().text();
        } catch (Exception e) {
            log.error("LLM调用失败", e);
            return "{\"success\":false,\"message\":\"LLM调用失败: " + e.getMessage() + "\"}";
        }
    }

    // ==================== JSON 解析 ====================

    private SqlTemplateResult parseTemplateJson(String llmOutput) {
        SqlTemplateResult result = tryParseJson(llmOutput);
        if (result == null) {
            throw new RuntimeException("LLM返回内容无法解析为JSON: " + llmOutput);
        }
        // success=false 时 sqlTemplate 可以为空
        if (result.isSuccess() && (result.getSqlTemplate() == null || result.getSqlTemplate().isBlank())) {
            throw new RuntimeException("LLM返回success=true但sqlTemplate为空");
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

        // 收集合法的占位符名称（常量变量名 + 动态字段变量名，都可作为 ${变量名} 引用）
        Set<String> duplicateNames = findDuplicateNames(usedFields);
        Set<String> validPlaceholders = new HashSet<>();
        for (YmsMetrParaValConf field : usedFields) {
            validPlaceholders.add(getUniqueVarName(field, duplicateNames));
        }

        // 提取 SQL 中所有 ${...} 占位符，校验合法性
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("\\$\\{([^}]+)\\}").matcher(sqlTemplate);
        while (matcher.find()) {
            String varName = matcher.group(1);
            if (!validPlaceholders.contains(varName)) {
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
        StringBuilder xml = new StringBuilder();
        Set<String> duplicateNames = findDuplicateNames(usedFields);

        // 按 productCode 分组，保持插入顺序
        Map<String, List<YmsMetrParaValConf>> grouped = usedFields.stream()
                .filter(f -> f.getProductCode() != null)
                .collect(Collectors.groupingBy(
                        YmsMetrParaValConf::getProductCode,
                        LinkedHashMap::new,
                        Collectors.toList()));

        // 无 productCode 的字段兜底
        List<YmsMetrParaValConf> noProduct = usedFields.stream()
                .filter(f -> f.getProductCode() == null)
                .toList();

        xml.append("<variables>\n");

        for (Map.Entry<String, List<YmsMetrParaValConf>> entry : grouped.entrySet()) {
            String productCode = entry.getKey();
            List<YmsMetrParaValConf> fields = entry.getValue();
            YmsMetrParaValConf sample = fields.get(0);

          //  xml.append("  <业务场景 productCode=\"").append(productCode).append("\"");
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

          //  xml.append("  </业务场景>\n");
        }

        // 无 productCode 的字段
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


    /** 找出出现多次的 paramName */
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

    /** 生成唯一变量名：同名不同物料时追加 _productCode */
    private String getUniqueVarName(YmsMetrParaValConf field, Set<String> duplicateNames) {
        if (duplicateNames.contains(field.getParamName()) && field.getProductCode() != null) {
            return field.getParamName() + "_" + field.getProductCode();
        }
        return field.getParamName();
    }

    // ==================== M-Schema 构建 ====================

    private String buildMSchema(List<YmsMetrParaValConf> usedFields) {
        StringBuilder schema = new StringBuilder();

        Set<String> tableNames = getTableNames(usedFields);

        schema.append("【Schema】\n");

        for (String tableName : tableNames) {
            List<ColumnInfo> columns = queryColumnsOrThrow(tableName, usedFields);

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

    /**
     * 后处理：将 LLM 生成的可执行 SQL 中的真实表名、常量值替换为占位符。
     * <p>
     * 替换规则：
     * - 表名（FROM/JOIN 子句）→ ${变量名}（同表多变量取第一个）
     * - 常量数值 → ${变量名}
     * - 列引用保留 alias.column 格式（别名通过 FROM 子句间接关联占位符）
     * - 字符串字面量内的内容不替换
     */
    String postProcessSql(String sql, List<YmsMetrParaValConf> usedFields) {
        if (sql == null || sql.isBlank() || usedFields == null || usedFields.isEmpty()) {
            return sql;
        }

        // 规范化空白：将换行符、制表符、多余空格压缩为单个空格
        sql = sql.replaceAll("[\\r\\n\\t]+", " ").replaceAll(" {2,}", " ").trim();

        Set<String> duplicateNames = findDuplicateNames(usedFields);

        // 1. 构建查找表
        // tableName → 第一个变量名（同表多变量取任意一个）
        Map<String, String> tableToVar = new LinkedHashMap<>();
        // "tableName.colName" → 变量名
        Map<String, String> colToVar = new HashMap<>();
        for (YmsMetrParaValConf field : usedFields) {
            if ("D".equalsIgnoreCase(field.getParamType())
                    && field.getParamValue() != null && !field.getParamValue().isEmpty()
                    && field.getParamCol() != null) {
                String varName = getUniqueVarName(field, duplicateNames);
                tableToVar.putIfAbsent(field.getParamValue(), varName);
                colToVar.put(field.getParamValue() + "." + field.getParamCol(), varName);
            }
        }

        // 常量值 → 变量名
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

        // 2. 替换 FROM/JOIN 子句中的表名 → ${变量名}
        if (!tableToVar.isEmpty()) {
            result = replaceTableNamesInFromJoin(result, tableToVar);
        }

        // 2.1 检查是否有未替换的原始表名（正则未匹配到的场景）
        for (Map.Entry<String, String> entry : tableToVar.entrySet()) {
            String tableName = entry.getKey();
            if (result.contains(tableName)) {
                log.warn("表名 '{}' 未被替换，SQL中仍包含原始表名。可能原因：FROM/JOIN与表名之间无空格", tableName);
            }
        }

        // 3. 提取表别名映射（用于理解 alias.column 的实际表，目前仅日志参考）
        Map<String, String> aliasToTable = extractTableAliases(result);

        // 4. 替换常量值（数值字面量，跳过字符串字面量）
        if (!constToVar.isEmpty()) {
            result = replaceConstantValues(result, constToVar);
        }

        log.debug("postProcessSql 完成，别名映射: {}", aliasToTable);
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

    /**
     * 替换 FROM/JOIN 子句中的表名为 ${变量名} 占位符（正则方案）。
     * 保留表别名不变，确保关键字前有空格。
     */
    private String replaceTableNamesInFromJoin(String sql, Map<String, String> tableToVar) {
        java.util.regex.Matcher matcher = FROM_JOIN_PATTERN.matcher(sql);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String tableName = matcher.group(1);
            String group3 = matcher.group(3);
            boolean hasAlias = group3 != null && !SQL_KEYWORD_PATTERN.matcher(group3).matches();
            if (tableToVar.containsKey(tableName)) {
                // 始终加前导空格，防止 FROM 和占位符之间无空格（如 FROMBUS → FROM ${x}）
                String replacement = " ${" + tableToVar.get(tableName) + "}";
                if (hasAlias) {
                    replacement += " " + group3;
                }
                // 确保后面紧跟的关键字前有空格（如 "FROM${x}GROUP" → "FROM ${x} GROUP"）
                if (group3 != null && !hasAlias) {
                    replacement += " " + group3;
                }
                matcher.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(replacement));
            } else {
                // 未匹配到表名映射，原样保留（已有空格则保持，无空格则补一个）
                String orig = matcher.group(0);
                String fix = orig.startsWith(" ") ? orig : " " + orig;
                matcher.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(fix));
            }
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    /** 从替换后的 SQL 中提取表别名映射 */
    private Map<String, String> extractTableAliases(String sql) {
        Map<String, String> aliasToTable = new HashMap<>();
        java.util.regex.Matcher matcher = FROM_JOIN_PATTERN.matcher(sql);
        while (matcher.find()) {
            String tableName = matcher.group(1);
            if (tableName.startsWith("${")) continue;
            String group3 = matcher.group(3);
            if (group3 != null && !SQL_KEYWORD_PATTERN.matcher(group3).matches()) {
                aliasToTable.put(group3, tableName);
            }
        }
        return aliasToTable;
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

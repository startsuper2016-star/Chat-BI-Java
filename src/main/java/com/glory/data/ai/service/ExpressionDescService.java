package com.glory.data.ai.service;

import com.glory.data.ai.config.ChatModelConfig;
import com.glory.data.ai.dto.ExpressionDescResponse;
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
public class ExpressionDescService {

    private final YmsMetrParaValConfService paraValConfService;
    private final YmsMetrRuleConfService ruleConfService;
    private final YmsMetrParaConfService paraConfService;
    private final ChatModelConfig chatModelConfig;
    private final PromptTemplateService promptTemplateService;

    /**
     * 根据表达式代码生成自然语言描述和SQL
     */
    public ExpressionDescResponse generateDescription(String expressionCode, String factoryId,
                                                      String productCode, String stepCode,
                                                      String metricsId, String metricsRuleId) {
        // 1. 查询表达式规则配置
        YmsMetrRuleConf ruleConf = ruleConfService.getByCode(expressionCode);
        if (ruleConf == null) {
            throw new RuntimeException("未找到表达式规则配置: " + expressionCode);
        }

        // 2. 查询字段配置
        List<YmsMetrParaValConf> fieldConfigs = paraValConfService.listFieldConfigs(factoryId);

        // 3. 分析表达式中的字段
        String expression = ruleConf.getMetricsCalculateRule();
        List<YmsMetrParaValConf> usedFields = analyzeExpressionFields(expression, fieldConfigs);

        // 4. 获取字段中文说明（从YmsMetrParaConf）
        Map<String, YmsMetrParaConf> paraConfMap = getFieldDescriptions(usedFields);

        // 5. 构建M-Schema格式的表结构（包含字段中文说明）
        String mSchema = buildMSchema(usedFields, paraConfMap);

        // 6. 构建字段信息（包含中文说明）
        List<ExpressionDescResponse.FieldInfo> fieldInfos = buildFieldInfos(usedFields, paraConfMap);

        // 7. 分析涉及的表
        List<ExpressionDescResponse.TableInfo> tableInfos = analyzeTables(usedFields);

        // 8. 生成自然语言描述（使用模板文件）
        String naturalLanguageDesc = generateNaturalLanguageDesc(ruleConf, mSchema, fieldInfos);

        // 9. 生成模板化SQL
        String generatedSql = generateTemplateSql(expression, usedFields);

        // 10. 组装响应
        ExpressionDescResponse response = new ExpressionDescResponse();
        response.setExpressionCode(expressionCode);
        response.setNaturalLanguageDesc(naturalLanguageDesc);
        response.setFields(fieldInfos);
        response.setTables(tableInfos);
        response.setGeneratedSql(generatedSql);

        return response;
    }

    /**
     * 分析表达式中使用的字段
     */
    private List<YmsMetrParaValConf> analyzeExpressionFields(String expression,
                                                              List<YmsMetrParaValConf> fieldConfigs) {
        Map<String, YmsMetrParaValConf> configMap = fieldConfigs.stream()
                .filter(c -> c.getParamName() != null)
                .collect(Collectors.toMap(
                        c -> c.getParamName().trim().toUpperCase(),
                        c -> c,
                        (a, b) -> a,
                        LinkedHashMap::new
                ));

        List<YmsMetrParaValConf> usedFields = new ArrayList<>();
        Set<String> processedFields = new HashSet<>();

        // 提取表达式中的字段名
        String[] tokens = expression.split("[\\s\\+\\-\\*\\/\\(\\)\\,\\>\\<\\=\\!]+");
        for (String token : tokens) {
            if (token.isEmpty()) continue;

            String upperToken = token.trim().toUpperCase();
            if (processedFields.contains(upperToken)) continue;

            YmsMetrParaValConf config = configMap.get(upperToken);
            if (config != null) {
                usedFields.add(config);
                processedFields.add(upperToken);
            }
        }

        return usedFields;
    }

    /**
     * 获取字段中文说明（从YmsMetrParaConf表）
     */
    private Map<String, YmsMetrParaConf> getFieldDescriptions(List<YmsMetrParaValConf> usedFields) {
        Map<String, YmsMetrParaConf> paraConfMap = new HashMap<>();

        // 获取所有字段代码
        Set<String> fieldCodes = usedFields.stream()
                .map(YmsMetrParaValConf::getParamName)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        // 查询字段配置表获取中文说明
        for (String fieldCode : fieldCodes) {
            YmsMetrParaConf paraConf = paraConfService.getByCode(fieldCode);
            if (paraConf != null) {
                paraConfMap.put(fieldCode, paraConf);
            }
        }

        return paraConfMap;
    }

    /**
     * 构建M-Schema格式的表结构（包含字段中文说明）
     */
    private String buildMSchema(List<YmsMetrParaValConf> usedFields,
                                Map<String, YmsMetrParaConf> paraConfMap) {
        StringBuilder schema = new StringBuilder();

        // 按表分组
        Map<String, List<YmsMetrParaValConf>> tableFieldsMap = usedFields.stream()
                .filter(f -> f.getParamTableName() != null && !f.getParamTableName().isEmpty())
                .collect(Collectors.groupingBy(YmsMetrParaValConf::getParamTableName));

        // 构建M-Schema格式
        schema.append("【DB_ID】 metrics_db\n");
        schema.append("【Schema】\n");

        for (Map.Entry<String, List<YmsMetrParaValConf>> entry : tableFieldsMap.entrySet()) {
            String tableName = entry.getKey();
            List<YmsMetrParaValConf> fields = entry.getValue();

            // 表头：# Table: 表名, 表注释
            schema.append("# Table: ").append(tableName).append(", 指标数据表\n");
            schema.append("[\n");

            // 字段列表（包含中文说明）
            List<String> fieldStrs = new ArrayList<>();
            for (YmsMetrParaValConf field : fields) {
                StringBuilder fieldStr = new StringBuilder();
                fieldStr.append("(").append(field.getParamCol()).append(":varchar");

                // 添加字段中文说明（从YmsMetrParaConf获取）
                YmsMetrParaConf paraConf = paraConfMap.get(field.getParamName());
                if (paraConf != null && paraConf.getParaColName() != null) {
                    fieldStr.append(", ").append(paraConf.getParaColName());
                } else if (field.getParamName() != null) {
                    fieldStr.append(", ").append(field.getParamName());
                }

                // 标记字段类型
                if ("S".equalsIgnoreCase(field.getParamType())) {
                    fieldStr.append(", 常量字段");
                } else if ("D".equalsIgnoreCase(field.getParamType())) {
                    fieldStr.append(", 动态字段");
                }

                fieldStr.append(")");
                fieldStrs.add(fieldStr.toString());
            }

            schema.append(String.join(",\n", fieldStrs));
            schema.append("\n]\n\n");
        }

        // 添加常量字段信息
        List<YmsMetrParaValConf> staticFields = usedFields.stream()
                .filter(f -> "S".equalsIgnoreCase(f.getParamType()) && f.getParamValue() != null)
                .collect(Collectors.toList());

        if (!staticFields.isEmpty()) {
            schema.append("【Constants】\n");
            for (YmsMetrParaValConf field : staticFields) {
                schema.append(field.getParamName()).append(" = ").append(field.getParamValue()).append("\n");
            }
        }

        return schema.toString();
    }

    /**
     * 构建字段信息（包含中文说明）
     */
    private List<ExpressionDescResponse.FieldInfo> buildFieldInfos(List<YmsMetrParaValConf> usedFields,
                                                                    Map<String, YmsMetrParaConf> paraConfMap) {
        List<ExpressionDescResponse.FieldInfo> fieldInfos = new ArrayList<>();

        for (YmsMetrParaValConf field : usedFields) {
            ExpressionDescResponse.FieldInfo fieldInfo = new ExpressionDescResponse.FieldInfo();
            fieldInfo.setFieldName(field.getParamName());
            fieldInfo.setFieldType(field.getParamType());
            fieldInfo.setTableName(field.getParamTableName());
            fieldInfo.setDynamic("D".equalsIgnoreCase(field.getParamType()));

            // 设置字段描述（优先使用中文说明）
            YmsMetrParaConf paraConf = paraConfMap.get(field.getParamName());
            if (paraConf != null && paraConf.getParaColName() != null) {
                fieldInfo.setFieldDesc(paraConf.getParaColName());
            } else {
                fieldInfo.setFieldDesc(field.getParamCol());
            }

            fieldInfos.add(fieldInfo);
        }

        return fieldInfos;
    }

    /**
     * 分析涉及的表信息
     */
    private List<ExpressionDescResponse.TableInfo> analyzeTables(List<YmsMetrParaValConf> usedFields) {
        Map<String, List<YmsMetrParaValConf>> tableFieldMap = usedFields.stream()
                .filter(f -> f.getParamTableName() != null && !f.getParamTableName().isEmpty())
                .collect(Collectors.groupingBy(YmsMetrParaValConf::getParamTableName));

        List<ExpressionDescResponse.TableInfo> tableInfos = new ArrayList<>();
        for (Map.Entry<String, List<YmsMetrParaValConf>> entry : tableFieldMap.entrySet()) {
            ExpressionDescResponse.TableInfo tableInfo = new ExpressionDescResponse.TableInfo();
            tableInfo.setTableName(entry.getKey());
            tableInfo.setTableDesc("表: " + entry.getKey());
            tableInfo.setColumns(entry.getValue().stream()
                    .map(YmsMetrParaValConf::getParamCol)
                    .filter(Objects::nonNull)
                    .distinct()
                    .collect(Collectors.toList()));
            tableInfos.add(tableInfo);
        }

        return tableInfos;
    }

    /**
     * 生成自然语言描述（使用模板文件）
     */
    private String generateNaturalLanguageDesc(YmsMetrRuleConf ruleConf,
                                               String mSchema,
                                               List<ExpressionDescResponse.FieldInfo> fieldInfos) {
        try {
            OpenAiChatModel model = OpenAiChatModel.builder()
                    .baseUrl(chatModelConfig.getApiHost())
                    .apiKey(chatModelConfig.getApiKey())
                    .modelName(chatModelConfig.getModelName())
                    .build();

            List<ChatMessage> messages = new ArrayList<>();

            // ========== 1. 系统提示词（从模板加载） ==========
            String systemPrompt = promptTemplateService.loadTemplate("expression-desc-system");
            messages.add(SystemMessage.from(systemPrompt));

            // ========== 2. 规则提示词（从模板加载） ==========
            String rulesPrompt = promptTemplateService.loadTemplate("expression-desc-rules");
            messages.add(UserMessage.from(rulesPrompt));

            // ========== 3. AI确认规则 ==========
            messages.add(AiMessage.from("我已掌握所有描述生成规则。"));

            // ========== 4. 表结构 M-Schema ==========
            String schemaPrompt = String.format("""
                    以下是数据库与表结构信息：

                    <Info>
                    <m-schema>
                    %s
                    </m-schema>
                    </Info>
                    """,
                    mSchema
            );
            messages.add(UserMessage.from(schemaPrompt));

            // ========== 5. AI确认表结构 ==========
            messages.add(AiMessage.from("我已确认数据库信息，包括表结构和字段信息。"));

            // ========== 6. 用户当前问题（从模板渲染） ==========
            String fieldDesc = fieldInfos.stream()
                    .map(f -> "  - " + f.getFieldName() + ": " + f.getFieldDesc() +
                            (f.isDynamic() ? " (动态字段，来自表: " + f.getTableName() + ")" : " (静态字段)"))
                    .collect(Collectors.joining("\n"));

            Map<String, String> userVariables = Map.of(
                    "ruleName", ruleConf.getMetricsRuleName(),
                    "ruleCode", ruleConf.getMetricsRuleCode(),
                    "expression", ruleConf.getMetricsCalculateRule(),
                    "ruleDesc", ruleConf.getMetricsDesc() != null ? ruleConf.getMetricsDesc() : "无",
                    "fieldDesc", fieldDesc
            );
            String userQuestion = promptTemplateService.loadAndRender("expression-desc-user", userVariables);
            messages.add(UserMessage.from(userQuestion));

            // ========== 调用LLM ==========
            ChatResponse response = model.chat(messages);
            AiMessage aiMessage = response.aiMessage();
            return aiMessage.text();

        } catch (Exception e) {
            log.error("生成自然语言描述失败", e);
            return "指标: " + ruleConf.getMetricsRuleName() + ", 计算表达式: " + ruleConf.getMetricsCalculateRule();
        }
    }

    /**
     * 生成模板化SQL（使用${}格式，兼容Doris）
     */
    private String generateTemplateSql(String expression, List<YmsMetrParaValConf> usedFields) {
        // 构建字段映射
        Map<String, YmsMetrParaValConf> fieldMap = usedFields.stream()
                .collect(Collectors.toMap(
                        YmsMetrParaValConf::getParamName,
                        f -> f,
                        (a, b) -> a,
                        LinkedHashMap::new
                ));

        // 解析表达式，将字段名替换为${}格式
        StringBuilder sqlBuilder = new StringBuilder("SELECT ");
        List<String> selectParts = new ArrayList<>();

        // 使用正则表达式分割表达式，保留操作符
        String[] tokens = expression.split("(?=[\\+\\-\\*\\/\\(\\)\\,\\>\\<\\=\\!])|(?<=[\\+\\-\\*\\/\\(\\)\\,\\>\\<\\=\\!])");
        for (String token : tokens) {
            String trimmedToken = token.trim();
            if (trimmedToken.isEmpty()) continue;

            YmsMetrParaValConf fieldInfo = fieldMap.get(trimmedToken.toUpperCase());
            if (fieldInfo != null) {
                if ("D".equalsIgnoreCase(fieldInfo.getParamType())) {
                    // 动态字段：使用${表名.字段名}格式
                    if (fieldInfo.getParamTableName() != null && fieldInfo.getParamCol() != null) {
                        selectParts.add("${" + fieldInfo.getParamTableName() + "." + fieldInfo.getParamCol() + "}");
                    } else {
                        selectParts.add("${" + fieldInfo.getParamName() + "}");
                    }
                } else {
                    // 静态字段：使用${字段名}格式
                    selectParts.add("${" + fieldInfo.getParamName() + "}");
                }
            } else {
                selectParts.add(trimmedToken);
            }
        }

        sqlBuilder.append(String.join(" ", selectParts));

        // 添加FROM子句（使用${表名}格式）
        List<String> tables = usedFields.stream()
                .filter(f -> "D".equalsIgnoreCase(f.getParamType()))
                .filter(f -> f.getParamTableName() != null && !f.getParamTableName().isEmpty())
                .map(f -> "${" + f.getParamTableName() + "}")
                .distinct()
                .collect(Collectors.toList());

        if (!tables.isEmpty()) {
            sqlBuilder.append(" FROM ").append(String.join(", ", tables));
        }

        return sqlBuilder.toString();
    }
}

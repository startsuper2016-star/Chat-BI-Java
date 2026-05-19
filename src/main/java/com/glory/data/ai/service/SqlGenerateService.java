package com.glory.data.ai.service;

import com.glory.data.ai.config.ChatModelConfig;
import com.glory.data.ai.entity.YmsMetrParaConf;
import com.glory.data.ai.entity.YmsMetrParaValConf;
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
    private final YmsMetrParaConfService paraConfService;
    private final ChatModelConfig chatModelConfig;
    private final PromptTemplateService promptTemplateService;

    /**
     * 根据表达式和字段配置生成SQL，调用大模型增强
     */
    public String generateSql(String expression, String factoryId, String productCode,
                              String stepCode, String metricsId, String metricsRuleId) {
        // 1. 查询字段配置
        List<YmsMetrParaValConf> configs = paraValConfService.listFieldConfigs(factoryId);

        // 2. 分析表达式中使用的字段
        List<YmsMetrParaValConf> usedFields = analyzeExpressionFields(expression, configs);

        // 3. 获取字段中文说明（从YmsMetrParaConf）
        Map<String, YmsMetrParaConf> paraConfMap = getFieldDescriptions(usedFields);

        // 4. 构建M-Schema格式的表结构（包含字段中文说明）
        String mSchema = buildMSchema(usedFields, paraConfMap);

        // 5. 构建字段映射关系
        Map<String, String> fieldMappings = buildFieldMappings(usedFields);

        // 6. 组装消息列表并调用LLM（使用模板文件）
        return callLlmWithTemplates(expression, mSchema, fieldMappings,
                productCode, stepCode, metricsId, metricsRuleId);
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
     * 构建字段映射关系（使用${}模板格式）
     */
    private Map<String, String> buildFieldMappings(List<YmsMetrParaValConf> usedFields) {
        Map<String, String> mappings = new LinkedHashMap<>();

        for (YmsMetrParaValConf field : usedFields) {
            String fieldName = field.getParamName();
            String paramType = field.getParamType();
            String paramCol = field.getParamCol();
            String tableName = field.getParamTableName();

            if ("S".equalsIgnoreCase(paramType)) {
                // 静态字段：使用${字段名}格式
                mappings.put(fieldName, "${" + fieldName + "}");
            } else if ("D".equalsIgnoreCase(paramType)) {
                // 动态字段：使用${表名.字段名}格式
                if (tableName != null && paramCol != null) {
                    mappings.put(fieldName, "${" + tableName + "." + paramCol + "}");
                } else if (paramCol != null) {
                    mappings.put(fieldName, "${" + paramCol + "}");
                }
            }
        }

        return mappings;
    }

    /**
     * 使用模板文件组装消息列表并调用LLM
     */
    private String callLlmWithTemplates(String expression, String mSchema,
                                        Map<String, String> fieldMappings,
                                        String productCode, String stepCode,
                                        String metricsId, String metricsRuleId) {
        try {
            OpenAiChatModel model = OpenAiChatModel.builder()
                    .baseUrl(chatModelConfig.getApiHost())
                    .apiKey(chatModelConfig.getApiKey())
                    .modelName(chatModelConfig.getModelName())
                    .build();

            List<ChatMessage> messages = new ArrayList<>();

            // ========== 1. 系统提示词（从模板加载） ==========
            String systemPrompt = promptTemplateService.loadTemplate("sql-generate-system");
            messages.add(SystemMessage.from(systemPrompt));

            // ========== 2. 规则提示词（从模板加载） ==========
            String rulesPrompt = promptTemplateService.loadTemplate("sql-generate-rules");
            messages.add(UserMessage.from(rulesPrompt));

            // ========== 3. AI确认规则 ==========
            messages.add(AiMessage.from("我已掌握所有SQL生成规则，包括模板化格式要求和Doris数据库兼容性要求。"));

            // ========== 4. 表结构 M-Schema ==========
            String schemaPrompt = String.format("""
                    以下是数据库与表结构信息，你生成的SQL使用到的表名与字段必须在提供的范围内。

                    <Info>
                    <m-schema>
                    %s
                    </m-schema>

                    <field-mappings>
                    %s
                    </field-mappings>

                    <context>
                    - 产品料号: %s
                    - 站点: %s
                    - 指标ID: %s
                    - 规则ID: %s
                    </context>
                    </Info>
                    """,
                    mSchema,
                    formatFieldMappings(fieldMappings),
                    productCode != null ? productCode : "未指定",
                    stepCode != null ? stepCode : "未指定",
                    metricsId != null ? metricsId : "未指定",
                    metricsRuleId != null ? metricsRuleId : "未指定"
            );
            messages.add(UserMessage.from(schemaPrompt));

            // ========== 5. AI确认表结构 ==========
            messages.add(AiMessage.from("我已确认数据库信息，包括表结构、字段映射关系和业务上下文。"));

            // ========== 6. 用户当前问题（从模板渲染） ==========
            Map<String, String> userVariables = Map.of("expression", expression);
            String userQuestion = promptTemplateService.loadAndRender("sql-generate-user", userVariables);
            messages.add(UserMessage.from(userQuestion));

            // ========== 调用LLM ==========
            ChatResponse response = model.chat(messages);
            AiMessage aiMessage = response.aiMessage();
            return aiMessage.text();

        } catch (Exception e) {
            log.error("LLM调用失败", e);
            return "/* SQL生成失败: " + e.getMessage() + " */";
        }
    }

    /**
     * 格式化字段映射为可读格式
     */
    private String formatFieldMappings(Map<String, String> fieldMappings) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : fieldMappings.entrySet()) {
            sb.append("  ").append(entry.getKey()).append(" -> ").append(entry.getValue()).append("\n");
        }
        return sb.toString();
    }
}

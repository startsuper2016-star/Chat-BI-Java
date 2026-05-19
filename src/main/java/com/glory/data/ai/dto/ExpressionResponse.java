package com.glory.data.ai.dto;

import lombok.Data;

import java.util.List;

@Data
public class ExpressionResponse {
    /** 表达式编码 */
    private String expressionCode;
    /** 表达式计算公式 */
    private String expression;
    /** 表达式描述 */
    private String expressionDesc;
    /** 表达式使用的字段信息列表 */
    private List<FieldInfo> fields;
    /** 涉及的表信息列表 */
    private List<TableInfo> tables;
    /** SQL模板（含${tb_d_变量名}和${s_变量名}占位符） */
    private String sqlTemplate;
    /** 关联的业务指标列表 */
    private List<BusinessMetric> businessMetrics;

    @Data
    public static class FieldInfo {
        /** 字段名称（参数编码） */
        private String fieldName;
        /** 字段类型：S-常量参数，D-动态参数 */
        private String fieldType;
        /** 字段中文描述 */
        private String fieldDesc;
        /** 字段所在表名（动态参数） */
        private String tableName;
        /** 字段列名 */
        private String paramCol;
        /** 是否动态字段 */
        private boolean dynamic;
    }

    @Data
    public static class TableInfo {
        /** 表名 */
        private String tableName;
        /** 表描述 */
        private String tableDesc;
        /** 表包含的列名列表 */
        private List<String> columns;
    }

    @Data
    public static class BusinessMetric {
        /** 指标ID */
        private String metricsId;
        /** 指标名称 */
        private String metricsName;
        /** 指标规则ID */
        private String metricsRuleId;
    }
}

package com.glory.data.ai.dto;

import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class ExpressionDescResponse {
    private String expressionCode;
    private String naturalLanguageDesc;
    private List<FieldInfo> fields;
    private List<TableInfo> tables;
    private String generatedSql;

    @Data
    public static class FieldInfo {
        private String fieldName;
        private String fieldType;
        private String fieldDesc;
        private String tableName;
        private boolean isDynamic;
    }

    @Data
    public static class TableInfo {
        private String tableName;
        private String tableDesc;
        private List<String> columns;
    }
}

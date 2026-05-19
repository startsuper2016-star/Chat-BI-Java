package com.glory.data.ai.dto;

import lombok.Data;

@Data
public class ForeignKeyInfo {
    private String tableName;
    private String columnName;
    private String referencedTableName;
    private String referencedColumnName;
}

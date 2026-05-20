package com.glory.data.ai.dto;

import lombok.Data;

import java.util.List;

/**
 * LLM 生成的 SQL 模板结果
 */
@Data
public class SqlTemplateResult {
    /** 是否生成成功 */
    private boolean success;
    /** 失败原因（success=false 时） */
    private String message;
    /** SQL 模板，包含 ${TB_变量名}.列名 和 ${变量名} 占位符 */
    private String sqlTemplate;
    /** 使用的表名列表 */
    private List<String> tables;
    /** 警告信息（如常量存在多个不同值） */
    private List<String> warnings;
}

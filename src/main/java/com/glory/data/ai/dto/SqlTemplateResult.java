package com.glory.data.ai.dto;

import lombok.Data;

/**
 * LLM 生成的 SQL 模板结果
 * 占位符规则：tb_d_前缀=表字段，s_前缀=常量
 */
@Data
public class SqlTemplateResult {
    /** SQL 模板，包含 ${tb_d_变量名} 和 ${s_变量名} 占位符 */
    private String sqlTemplate;
}

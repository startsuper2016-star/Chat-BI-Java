package com.glory.data.ai.dto;

import lombok.Data;

import java.util.List;

@Data
public class ExpressionResponse {
    /** 是否生成成功 */
    private boolean success;
    /** 失败原因（success=false 时） */
    private String message;
    /** 表达式编码 */
    private String expressionCode;
    /** 表达式计算公式 */
    private String expression;
    /** 表达式描述 */
    private String expressionDesc;

    private String sqlTemplate;
    /** 警告信息（如常量存在多个不同值） */
    private List<String> warnings;







}

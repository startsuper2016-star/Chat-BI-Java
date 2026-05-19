package com.glory.data.ai.dto;

import lombok.Data;

@Data
public class ExpressionRequest {
    /** 表达式编码（必填） */
    private String expressionCode;
    /** 用户自然语言输入（可选，用于增强LLM理解） */
    private String naturalQuery;

}

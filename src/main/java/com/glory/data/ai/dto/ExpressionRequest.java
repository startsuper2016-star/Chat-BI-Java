package com.glory.data.ai.dto;

import lombok.Data;

@Data
public class ExpressionRequest {
    /** 表达式编码（必填） */
    private String expressionCode;
    /** 用户自然语言输入（可选，用于增强LLM理解） */
    private String naturalQuery;
    /** 产品料号（用于区分不同业务的参数配置） */
    private String productCode;
    /** 工厂ID */
    private String factoryId;
    /** 站点编码 */
    private String stepCode;
}

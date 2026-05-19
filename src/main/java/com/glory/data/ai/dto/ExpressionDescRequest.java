package com.glory.data.ai.dto;

import lombok.Data;

@Data
public class ExpressionDescRequest {
    private String expressionCode;
    private String factoryId;
    private String productCode;
    private String stepCode;
    private String metricsId;
    private String metricsRuleId;
}

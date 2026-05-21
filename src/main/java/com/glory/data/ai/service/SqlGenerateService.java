package com.glory.data.ai.service;

import com.glory.data.ai.dto.ExpressionRequest;
import com.glory.data.ai.dto.ExpressionResponse;
import com.glory.data.ai.entity.YmsMetrRuleConf;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class SqlGenerateService {

    private final YmsMetrRuleConfService ruleConfService;
    private final ExpressionSqlProcessor expressionProcessor;
    private final NaturalSqlProcessor naturalProcessor;

    /**
     * 生成SQL：根据表达式是否存在路由到不同处理路径
     */
    public ExpressionResponse generate(ExpressionRequest req) {
        YmsMetrRuleConf ruleConf = ruleConfService.getByCode(req.getExpressionCode());
        if (ruleConf == null) {
            throw new RuntimeException("未找到计算公式规则配置: " + req.getExpressionCode());
        }

        String expression = ruleConf.getMetricsCalculateRule();
        String naturalQuery = req.getNaturalQuery();

        if (expression == null || expression.isBlank()) {
            // 路径A：无表达式 → 从自然语言解析
            return naturalProcessor.process(naturalQuery, req);
        }

        // 路径B：有表达式 → 从参数配置获取数据表信息
        return expressionProcessor.process(ruleConf, naturalQuery);
    }
}
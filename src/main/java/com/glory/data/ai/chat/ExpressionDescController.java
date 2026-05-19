package com.glory.data.ai.chat;

import com.glory.data.ai.common.Result;
import com.glory.data.ai.dto.ExpressionDescRequest;
import com.glory.data.ai.dto.ExpressionDescResponse;
import com.glory.data.ai.service.ExpressionDescService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@RequestMapping("/api/expression")
@RequiredArgsConstructor
public class ExpressionDescController {

    private final ExpressionDescService expressionDescService;

    /**
     * 根据表达式代码生成自然语言描述和SQL
     *
     * @param request 包含expressionCode(表达式代码)等参数
     * @return 包含自然语言描述、字段信息、表信息和生成的SQL
     */
    @PostMapping("/describe")
    public Result<ExpressionDescResponse> describeExpression(@RequestBody ExpressionDescRequest request) {
        try {
            if (request.getExpressionCode() == null || request.getExpressionCode().trim().isEmpty()) {
                return Result.fail("表达式代码不能为空");
            }

            ExpressionDescResponse response = expressionDescService.generateDescription(
                    request.getExpressionCode(),
                    request.getFactoryId(),
                    request.getProductCode(),
                    request.getStepCode(),
                    request.getMetricsId(),
                    request.getMetricsRuleId()
            );

            return Result.ok(response);
        } catch (Exception e) {
            log.error("表达式描述生成失败", e);
            return Result.fail("表达式描述生成失败: " + e.getMessage());
        }
    }
}

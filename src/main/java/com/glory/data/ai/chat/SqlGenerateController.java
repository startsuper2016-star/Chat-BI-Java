package com.glory.data.ai.chat;

import com.glory.data.ai.common.Result;
import com.glory.data.ai.dto.SqlGenerateRequest;
import com.glory.data.ai.service.SqlGenerateService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@RequestMapping("/api/sql-generate")
@RequiredArgsConstructor
public class SqlGenerateController {

    private final SqlGenerateService sqlGenerateService;

    /**
     * 根据指标表达式生成SQL - 非流式
     *
     * @param request 包含expression(指标表达式)、factoryId等过滤条件
     * @return 生成的SQL语句
     */
    @PostMapping("/expression")
    public Result<String> generateFromExpression(@RequestBody SqlGenerateRequest request) {
        try {
            if (request.getExpression() == null || request.getExpression().trim().isEmpty()) {
                return Result.fail("表达式不能为空");
            }

            String sql = sqlGenerateService.generateSql(
                    request.getExpression(),
                    request.getFactoryId(),
                    request.getProductCode(),
                    request.getStepCode(),
                    request.getMetricsId(),
                    request.getMetricsRuleId()
            );

            return Result.ok(sql);
        } catch (Exception e) {
            log.error("SQL生成失败", e);
            return Result.fail("SQL生成失败: " + e.getMessage());
        }
    }
}

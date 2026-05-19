package com.glory.data.ai.chat;

import com.glory.data.ai.common.Result;
import com.glory.data.ai.dto.ExpressionRequest;
import com.glory.data.ai.dto.ExpressionResponse;
import com.glory.data.ai.service.SqlGenerateService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@RequestMapping("/api/expression")
@RequiredArgsConstructor
public class SqlGenerateController {

    private final SqlGenerateService sqlGenerateService;

    @PostMapping("/generate")
    public Result<ExpressionResponse> generate(@RequestBody ExpressionRequest request) {
        try {
            if (request.getExpressionCode() == null || request.getExpressionCode().trim().isEmpty()) {
                return Result.fail("表达式代码不能为空");
            }
            ExpressionResponse response = sqlGenerateService.generate(request);
            return Result.ok(response);
        } catch (Exception e) {
            log.error("表达式SQL生成失败", e);
            return Result.fail("生成失败: " + e.getMessage());
        }
    }

    @PostMapping("/describe")
    public Result<ExpressionResponse> describe(@RequestBody ExpressionRequest request) {
        return generate(request);
    }

    @PostMapping("/sql")
    public Result<ExpressionResponse> generateSqlTemplate(@RequestBody ExpressionRequest request) {
        try {
            if (request.getExpressionCode() == null || request.getExpressionCode().trim().isEmpty()) {
                return Result.fail("表达式代码不能为空");
            }
            ExpressionResponse response = sqlGenerateService.generate(request);
            return Result.ok(response);
        } catch (Exception e) {
            log.error("SQL模板生成失败", e);
            return Result.fail("生成失败: " + e.getMessage());
        }
    }
}

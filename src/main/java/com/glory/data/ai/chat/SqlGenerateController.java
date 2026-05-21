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

    @PostMapping("/generateSql")
    public Result<ExpressionResponse> generate(@RequestBody ExpressionRequest request) {
        try {
            if (request.getExpressionCode() == null || request.getExpressionCode().trim().isEmpty()) {
                return Result.fail("计算公式Code不能为空");
            }
            ExpressionResponse response = sqlGenerateService.generate(request);
            if (response.isSuccess()) {
                return Result.ok(response);
            } else {
                return Result.fail(response.getMessage() != null ? response.getMessage() : "SQL生成失败");
            }
        } catch (Exception e) {
            log.error("计算公式SQL生成失败", e);
            return Result.fail("计算公式SQL生成失败: " + e.getMessage());
        }
    }


}

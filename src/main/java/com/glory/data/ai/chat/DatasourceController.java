package com.glory.data.ai.chat;

import com.glory.data.ai.common.Result;
import com.glory.data.ai.entity.DatasourceExample;
import com.glory.data.ai.service.DatasourceExampleService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/datasource")
@RequiredArgsConstructor
public class DatasourceController {

    private final DatasourceExampleService datasourceExampleService;

    @GetMapping("/list")
    public Result<List<DatasourceExample>> list() {
        return Result.ok(datasourceExampleService.list());
    }

    @GetMapping("/{id}")
    public Result<DatasourceExample> getById(@PathVariable Long id) {
        return Result.ok(datasourceExampleService.getById(id));
    }
}

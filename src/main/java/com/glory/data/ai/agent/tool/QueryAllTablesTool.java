package com.glory.data.ai.agent.tool;

import com.baomidou.dynamic.datasource.annotation.DS;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class QueryAllTablesTool {

    private final JdbcTemplate jdbcTemplate;

    @DS("mysql")
    public String queryAllTables() {
        try {
            List<String> tables = jdbcTemplate.queryForList(
                    "SELECT table_name FROM information_schema.tables WHERE table_schema = DATABASE()",
                    String.class
            );
            return "Available tables: " + String.join(", ", tables);
        } catch (Exception e) {
            log.error("查询表列表失败", e);
            return "Error: " + e.getMessage();
        }
    }
}

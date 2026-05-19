package com.glory.data.ai.agent.tool;

import com.baomidou.dynamic.datasource.annotation.DS;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class ExecuteSqlQueryTool {

    private final JdbcTemplate jdbcTemplate;

    @DS("mysql")
    public String executeSql(String sql) {
        try {
            // 只允许SELECT查询
            if (!sql.trim().toUpperCase().startsWith("SELECT")) {
                return "Error: Only SELECT queries are allowed";
            }

            List<Map<String, Object>> results = jdbcTemplate.queryForList(sql);
            return formatResults(results);
        } catch (Exception e) {
            log.error("SQL执行失败", e);
            return "Error: " + e.getMessage();
        }
    }

    private String formatResults(List<Map<String, Object>> results) {
        if (results.isEmpty()) {
            return "No results found";
        }

        StringBuilder sb = new StringBuilder();
        // 添加表头
        Map<String, Object> firstRow = results.get(0);
        sb.append(String.join(" | ", firstRow.keySet())).append("\n");
        sb.append("-".repeat(sb.length() - 1)).append("\n");

        // 添加数据行
        for (Map<String, Object> row : results) {
            sb.append(row.values().stream()
                    .map(v -> v != null ? v.toString() : "NULL")
                    .reduce((a, b) -> a + " | " + b)
                    .orElse(""))
                    .append("\n");
        }

        return sb.toString();
    }
}

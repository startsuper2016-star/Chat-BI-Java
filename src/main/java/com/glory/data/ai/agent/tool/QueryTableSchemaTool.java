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
public class QueryTableSchemaTool {

    private final JdbcTemplate jdbcTemplate;

    @DS("mysql")
    public String queryTableSchema(String tableName) {
        try {
            List<Map<String, Object>> columns = jdbcTemplate.queryForList(
                    "SELECT column_name, data_type, column_comment FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = ?",
                    tableName
            );

            if (columns.isEmpty()) {
                return "Table not found: " + tableName;
            }

            StringBuilder sb = new StringBuilder();
            sb.append("Table: ").append(tableName).append("\n");
            sb.append("Columns:\n");

            for (Map<String, Object> column : columns) {
                sb.append("  - ").append(column.get("column_name"))
                        .append(" (").append(column.get("data_type")).append(")");
                if (column.get("column_comment") != null) {
                    sb.append(" - ").append(column.get("column_comment"));
                }
                sb.append("\n");
            }

            return sb.toString();
        } catch (Exception e) {
            log.error("查询表结构失败", e);
            return "Error: " + e.getMessage();
        }
    }
}

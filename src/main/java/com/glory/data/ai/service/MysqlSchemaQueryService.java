package com.glory.data.ai.service;

import com.baomidou.dynamic.datasource.annotation.DS;
import com.glory.data.ai.dto.ColumnInfo;
import com.glory.data.ai.mapper.mysql.MysqlMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@DS("mysql")
@RequiredArgsConstructor
public class MysqlSchemaQueryService {

    private final MysqlMapper mysqlMapper;

    /**
     * 查询表的完整字段结构
     */
    public List<ColumnInfo> queryTableColumns(String tableName) {
        try {
            return mysqlMapper.queryTableColumns(tableName);
        } catch (Exception e) {
            log.error("查询表结构失败: {}", tableName, e);
            return Collections.emptyList();
        }
    }

    /**
     * 查询所有表名及注释
     */
    public List<Map<String, Object>> queryAllTables() {
        try {
            return mysqlMapper.queryAllTables();
        } catch (Exception e) {
            log.error("查询所有表名失败", e);
            return Collections.emptyList();
        }
    }

    /**
     * 查询表的样本数据（前3行）
     */
    public List<Map<String, Object>> querySampleData(String tableName) {
        try {
            return mysqlMapper.querySampleData(tableName);
        } catch (Exception e) {
            log.error("查询样本数据失败: {}", tableName, e);
            return Collections.emptyList();
        }
    }

    /**
     * 按表名集合查询表注释 Map
     */
    public Map<String, String> queryTableCommentMap(Collection<String> tableNames) {
        if (tableNames == null || tableNames.isEmpty()) {
            return Collections.emptyMap();
        }
        try {
            return mysqlMapper.queryTableCommentsByNames(new ArrayList<>(tableNames)).stream()
                    .filter(m -> m.get("TABLE_NAME") != null)
                    .collect(Collectors.toMap(
                            m -> ((String) m.get("TABLE_NAME")).toUpperCase(),
                            m -> m.get("TABLE_COMMENT") != null ? m.get("TABLE_COMMENT").toString() : "",
                            (a, b) -> a
                    ));
        } catch (Exception e) {
            log.error("查询表注释映射失败", e);
            return Collections.emptyMap();
        }
    }

    /**
     * 执行SQL校验（包装LIMIT 2，捕获错误）
     * @return null表示成功，非null为错误信息
     */
    public String validateSqlExecution(String sql) {
        if (sql == null || sql.isBlank()) {
            return "SQL为空";
        }
        String trimmed = sql.trim();
        String upper = trimmed.toUpperCase();
        if (!upper.startsWith("SELECT") && !upper.startsWith("WITH")) {
            return "仅允许SELECT/WITH查询";
        }
        try {
            String wrapped;
            if (upper.startsWith("WITH")) {
                // WITH 查询不能作为子查询包装，直接追加 LIMIT 2 校验
                wrapped = trimmed + " LIMIT 2";
            } else {
                wrapped = "SELECT * FROM (" + trimmed + ") __v LIMIT 2";
            }
            mysqlMapper.executeRawSql(wrapped);
            return null;
        } catch (Exception e) {
            log.warn("SQL执行校验失败: {}", e.getMessage());
            return e.getMessage();
        }
    }
}

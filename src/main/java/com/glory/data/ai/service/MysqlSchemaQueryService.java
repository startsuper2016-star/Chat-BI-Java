package com.glory.data.ai.service;

import com.baomidou.dynamic.datasource.annotation.DS;
import com.glory.data.ai.dto.ColumnInfo;
import com.glory.data.ai.mapper.mysql.MysqlMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Map;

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
}

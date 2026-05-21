package com.glory.data.ai.mapper.mysql;

import com.baomidou.dynamic.datasource.annotation.DS;
import com.glory.data.ai.dto.ColumnInfo;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

@Mapper
@DS("mysql")
public interface MysqlMapper {

    @Select("SELECT column_name, data_type, column_comment " +
            "FROM information_schema.columns " +
            "WHERE table_schema = DATABASE() AND table_name = #{tableName} " +
            "ORDER BY ordinal_position")
    List<ColumnInfo> queryTableColumns(String tableName);

    @Select("SELECT table_name, table_comment FROM information_schema.tables WHERE table_schema = DATABASE()")
    List<Map<String, Object>> queryAllTables();

    /**
     * 查询表的样本数据（前3行）
     * 注意：tableName 来自配置表，非用户输入
     */
    @Select("SELECT * FROM ${tableName} LIMIT 3")
    List<Map<String, Object>> querySampleData(@Param("tableName") String tableName);

    @Select("<script>" +
            "SELECT table_name, table_comment FROM information_schema.tables " +
            "WHERE table_schema = DATABASE() " +
            "AND table_name IN " +
            "<foreach collection='tableNames' item='tn' open='(' separator=',' close=')'>#{tn}</foreach>" +
            "</script>")
    List<Map<String, Object>> queryTableCommentsByNames(@Param("tableNames") List<String> tableNames);

/**
     * 执行SQL用于校验（仅用于validateSqlExecution，已限制SELECT）
     */
    @Select("${sql}")
    @Options(timeout = 10)
    List<Map<String, Object>> executeRawSql(@Param("sql") String sql);
}

package com.glory.data.ai.mapper.mysql;

import com.baomidou.dynamic.datasource.annotation.DS;
import com.glory.data.ai.dto.ColumnInfo;
import org.apache.ibatis.annotations.Mapper;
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

    /**
     * 查询表的样本数据（前3行）
     * 注意：tableName 来自配置表，非用户输入
     */
    @Select("SELECT * FROM ${tableName} LIMIT 3")
    List<Map<String, Object>> querySampleData(@Param("tableName") String tableName);
}

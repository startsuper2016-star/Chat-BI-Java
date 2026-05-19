package com.glory.data.ai.mapper.mysql;

import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.glory.data.ai.entity.DatasourceExample;

@DS("mysql")
public interface MysqlMapper extends BaseMapper<DatasourceExample> {
}

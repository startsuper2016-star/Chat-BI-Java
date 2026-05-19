package com.glory.data.ai.service;

import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.glory.data.ai.entity.DatasourceExample;
import com.glory.data.ai.mapper.mysql.MysqlMapper;
import org.springframework.stereotype.Service;

@Service
@DS("mysql")
public class DatasourceExampleService extends ServiceImpl<MysqlMapper, DatasourceExample> {
}

package com.glory.data.ai.mapper.oracle;

import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.glory.data.ai.entity.YmsMetrParaValConf;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@DS("oracle")
public interface YmsMetrParaValConfMapper extends BaseMapper<YmsMetrParaValConf> {

    @Select("SELECT DISTINCT param_value FROM YMS_METR_PARA_VAL_CONF WHERE metrics_rule_id = #{ruleId} AND factory_id = #{factoryId}")
    List<String> selectParamValuesByRuleId(@Param("ruleId") String ruleId, @Param("factoryId") String factoryId);
}

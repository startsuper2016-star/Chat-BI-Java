package com.glory.data.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.glory.data.ai.entity.YmsMetrParaValConf;
import com.glory.data.ai.mapper.oracle.YmsMetrParaValConfMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class YmsMetrParaValConfService extends ServiceImpl<YmsMetrParaValConfMapper, YmsMetrParaValConf> {

    /**
     * 多条件查询
     */
    public List<YmsMetrParaValConf> listByCondition(String factoryId, String productCode,
                                                     String stepCode, String metricsId,
                                                     String metricsRuleId, int limit) {
        LambdaQueryWrapper<YmsMetrParaValConf> wrapper = new LambdaQueryWrapper<YmsMetrParaValConf>()
                .eq(factoryId != null && !factoryId.isEmpty(), YmsMetrParaValConf::getFactoryId, factoryId)
                .eq(productCode != null && !productCode.isEmpty(), YmsMetrParaValConf::getProductCode, productCode)
                .eq(stepCode != null && !stepCode.isEmpty(), YmsMetrParaValConf::getStepCode, stepCode)
                .eq(metricsId != null && !metricsId.isEmpty(), YmsMetrParaValConf::getMetricsId, metricsId)
                .eq(metricsRuleId != null && !metricsRuleId.isEmpty(), YmsMetrParaValConf::getMetricsRuleId, metricsRuleId)
                .last("ROWNUM <= " + limit);
        return baseMapper.selectList(wrapper);
    }

    /**
     * 查询字段配置（用于SQL生成）
     */
    public List<YmsMetrParaValConf> listFieldConfigs(String factoryId) {
        LambdaQueryWrapper<YmsMetrParaValConf> wrapper = new LambdaQueryWrapper<YmsMetrParaValConf>()
                .select(YmsMetrParaValConf::getId, YmsMetrParaValConf::getParamName,
                        YmsMetrParaValConf::getParamCol, YmsMetrParaValConf::getParamValue,
                        YmsMetrParaValConf::getParamTableName, YmsMetrParaValConf::getParamType,
                        YmsMetrParaValConf::getMetricsRuleId)
                .eq(factoryId != null && !factoryId.isEmpty(), YmsMetrParaValConf::getFactoryId, factoryId);
        return baseMapper.selectList(wrapper);
    }

    /**
     * 根据规则ID查询关联的字段配置
     */
    public List<YmsMetrParaValConf> listByRuleId(String metricsRuleId) {
        LambdaQueryWrapper<YmsMetrParaValConf> wrapper = new LambdaQueryWrapper<YmsMetrParaValConf>()
                .select(YmsMetrParaValConf::getParamName, YmsMetrParaValConf::getParamCol,
                        YmsMetrParaValConf::getParamValue, YmsMetrParaValConf::getParamTableName,
                        YmsMetrParaValConf::getParamType, YmsMetrParaValConf::getMetricsRuleId,
                        YmsMetrParaValConf::getProductCode)
                .eq(YmsMetrParaValConf::getMetricsRuleId, metricsRuleId);
        return baseMapper.selectList(wrapper);
    }

    /**
     * 根据规则ID + 业务上下文查询字段配置
     * productCode 区分不同业务场景的参数值
     */
    public List<YmsMetrParaValConf> listByRuleIdAndContext(String metricsRuleId) {
        LambdaQueryWrapper<YmsMetrParaValConf> wrapper = new LambdaQueryWrapper<YmsMetrParaValConf>()
                .select(YmsMetrParaValConf::getParamName, YmsMetrParaValConf::getParamCol,
                        YmsMetrParaValConf::getParamValue, YmsMetrParaValConf::getParamTableName,
                        YmsMetrParaValConf::getParamType, YmsMetrParaValConf::getMetricsRuleId,
                        YmsMetrParaValConf::getProductCode)
                .eq(YmsMetrParaValConf::getMetricsRuleId, metricsRuleId);
        return baseMapper.selectList(wrapper);
    }

    /**
     * 查询规则下的参数值列表
     */
    public List<String> listParamValuesByRuleId(String ruleId, String factoryId) {
        return baseMapper.selectParamValuesByRuleId(ruleId, factoryId);
    }
}

package com.glory.data.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.glory.data.ai.entity.YmsMetrRuleConf;
import com.glory.data.ai.mapper.oracle.YmsMetrRuleConfMapper;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class YmsMetrRuleConfService extends ServiceImpl<YmsMetrRuleConfMapper, YmsMetrRuleConf> {

    /**
     * 按公式编码查询
     */
    public YmsMetrRuleConf getByCode(String code) {
        return baseMapper.selectOne(
                new LambdaQueryWrapper<YmsMetrRuleConf>()
                        .eq(YmsMetrRuleConf::getMetricsRuleCode, code)
        );
    }

    /**
     * 按名称/编码模糊搜索
     */
    public List<YmsMetrRuleConf> search(String ruleName, String ruleCode, int limit) {
        LambdaQueryWrapper<YmsMetrRuleConf> wrapper = new LambdaQueryWrapper<YmsMetrRuleConf>()
                .like(ruleName != null && !ruleName.isEmpty(), YmsMetrRuleConf::getMetricsRuleName, ruleName)
                .like(ruleCode != null && !ruleCode.isEmpty(), YmsMetrRuleConf::getMetricsRuleCode, ruleCode)
                .last("ROWNUM <= " + limit);
        return baseMapper.selectList(wrapper);
    }
}

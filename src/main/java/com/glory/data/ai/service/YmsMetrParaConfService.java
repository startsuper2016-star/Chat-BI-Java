package com.glory.data.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.glory.data.ai.entity.YmsMetrParaConf;
import com.glory.data.ai.mapper.oracle.YmsMetrParaConfMapper;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class YmsMetrParaConfService extends ServiceImpl<YmsMetrParaConfMapper, YmsMetrParaConf> {

    public YmsMetrParaConf getByCode(String code) {
        return baseMapper.selectOne(
                new LambdaQueryWrapper<YmsMetrParaConf>()
                        .eq(YmsMetrParaConf::getParaColCode, code)
        );
    }

    public List<YmsMetrParaConf> listByCodes(List<String> codes) {
        if (codes == null || codes.isEmpty()) {
            return List.of();
        }
        return baseMapper.selectList(
                new LambdaQueryWrapper<YmsMetrParaConf>()
                        .in(YmsMetrParaConf::getParaColCode, codes)
        );
    }

    public List<YmsMetrParaConf> search(String colName, String industryType, int limit) {
        return baseMapper.selectList(
                new LambdaQueryWrapper<YmsMetrParaConf>()
                        .like(colName != null && !colName.isEmpty(), YmsMetrParaConf::getParaColName, colName)
                        .eq(industryType != null && !industryType.isEmpty(), YmsMetrParaConf::getIndustryType, industryType)
                        .last("ROWNUM <= " + limit)
        );
    }
}

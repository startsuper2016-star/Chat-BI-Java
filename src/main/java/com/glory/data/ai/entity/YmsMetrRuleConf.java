package com.glory.data.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("YMS_METR_RULE_CONF")
public class YmsMetrRuleConf {

    @TableId(type = IdType.INPUT)
    private String id;

    private String metricsRuleCode;
    private String metricsRuleName;
    private String metricsCalculateRule;
    private String metricsDesc;
    private LocalDateTime createTime;
    private String createBy;
    private LocalDateTime updateTime;
    private String updateBy;
}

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

    /** 指标规则编码 */
    private String metricsRuleCode;
    /** 指标规则名称 */
    private String metricsRuleName;
    /** 指标计算公式（表达式） */
    private String metricsCalculateRule;
    /** 指标描述 */
    private String metricsDesc;
    /** 创建时间 */
    private LocalDateTime createTime;
    /** 创建人 */
    private String createBy;
    /** 更新时间 */
    private LocalDateTime updateTime;
    /** 更新人 */
    private String updateBy;
}

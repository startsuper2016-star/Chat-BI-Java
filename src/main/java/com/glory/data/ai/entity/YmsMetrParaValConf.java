package com.glory.data.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("YMS_METR_PARA_VAL_CONF")
public class YmsMetrParaValConf {

    @TableId(type = IdType.INPUT)
    private String id;

    private String factoryId;
    private String productId;
    private String productType;
    private String productCode;
    private String productGrade;
    private String productName;
    private String customer;
    private String stepCode;
    private String metricsId;
    private String metricsRuleId;
    private String paramCol;
    private String paramName;
    private String paramValue;
    private String paramTableName;
    private LocalDateTime createTime;
    private String createBy;
    private LocalDateTime updateTime;
    private String updateBy;
    private String parentId;
    private String metricsRuleName;
    private String paramType;
}

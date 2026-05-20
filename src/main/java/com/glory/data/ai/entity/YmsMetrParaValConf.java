package com.glory.data.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("YMS_METR_PARA_VAL_CONF")
public class YmsMetrParaValConf {

    @TableId(type = IdType.INPUT)
    private String id;

    /** 工厂ID */
    private String factoryId;
    /** 产品ID */
    private String productId;
    /** 产品类型 */
    private String productType;
    /** 产品料号 */
    private String productCode;
    /** 产品等级 */
    private String productGrade;
    /** 产品名称 */
    private String productName;
    /** 客户 */
    private String customer;
    /** 站点编码 */
    private String stepCode;
    /** 指标ID */
    private String metricsId;
    /** 指标规则ID */
    private String metricsRuleId;
    /** 参数列名 */
    private String paramCol;
    /** 参数名称（字段编码） */
    private String paramName;
    /** 参数值（常量字段的实际值） */
    private String paramValue;
    /** 参数所在表名（动态字段对应的表） */
    //private String paramTableName;
    /** 创建时间 */
    private LocalDateTime createTime;
    /** 创建人 */
    private String createBy;
    /** 更新时间 */
    private LocalDateTime updateTime;
    /** 更新人 */
    private String updateBy;
    /** 父级ID */
    private String parentId;
    /** 指标规则名称 */
    private String metricsRuleName;
    /** 参数类型：S-常量参数，D-动态参数 */
    private String paramType;

    /** 列名中文描述（关联 YMS_METR_PARA_CONF） */
    @TableField(exist = false)
    private String colName;
}

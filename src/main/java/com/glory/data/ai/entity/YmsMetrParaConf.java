package com.glory.data.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("YMS_METR_PARA_CONF")
public class YmsMetrParaConf {

    @TableId(type = IdType.INPUT)
    private String id;

    /** 参数列编码 */
    private String paraColCode;
    /** 参数列中文名称 */
    private String paraColName;
    /** 行业类型 */
    private String industryType;
    /** 创建时间 */
    private LocalDateTime createTime;
    /** 创建人 */
    private String createBy;
    /** 更新时间 */
    private LocalDateTime updateTime;
    /** 更新人 */
    private String updateBy;
    /** 参数类型：S-常量参数，D-动态参数 */
    private String paraType;
}

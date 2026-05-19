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

    private String paraColCode;
    private String paraColName;
    private String industryType;
    private LocalDateTime createTime;
    private String createBy;
    private LocalDateTime updateTime;
    private String updateBy;
    private String paraType;
}

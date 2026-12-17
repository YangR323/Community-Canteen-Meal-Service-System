package com.canteen.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("health_tag")
public class HealthTag {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String tagCode;
    private String tagName;
    private BigDecimal minKcal;
    private BigDecimal maxKcal;
    private String forbiddenIngredients;
    private BigDecimal maxCost;
    private Integer needNutritionistConfirm;
    private Integer status;
    private String remark;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}

package com.canteen.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("nutrition")
public class Nutrition {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long dishId;
    private BigDecimal kcal;
    private BigDecimal protein;
    private BigDecimal fat;
    private BigDecimal carb;
    private BigDecimal sodium;
    private BigDecimal fiber;
    private LocalDateTime updateTime;
}

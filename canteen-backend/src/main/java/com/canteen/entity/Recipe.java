package com.canteen.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("recipe")
public class Recipe {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String recipeName;
    private String weekNo;
    private LocalDate mealDate;
    private String mealType;
    private Long targetTagId;
    private String dishIds;
    private BigDecimal totalKcal;
    private BigDecimal totalCost;
    private String status;
    private String confirmBy;
    /** 确认人姓名（仅用于接口展示，不落库）。 */
    @TableField(exist = false)
    private String confirmByName;
    private String confirmOpinion;
    private LocalDateTime confirmTime;
    private String attachmentUrl;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}

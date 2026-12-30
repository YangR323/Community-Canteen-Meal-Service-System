package com.canteen.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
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
    // 菜谱总营养成分限制：对一份食谱内所选菜品营养求和，NULL 表示该方向不限制。
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal minProtein;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal maxProtein;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal minFat;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal maxFat;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal minCarb;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal maxCarb;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal minSodium;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal maxSodium;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal minFiber;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal maxFiber;
    private String forbiddenIngredients;
    private BigDecimal maxCost;
    private Integer needNutritionistConfirm;
    private Integer status;
    private String remark;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}

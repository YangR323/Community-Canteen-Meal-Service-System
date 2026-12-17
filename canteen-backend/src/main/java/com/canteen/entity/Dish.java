package com.canteen.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("dish")
public class Dish {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String dishName;
    private String category;
    private String ingredients;
    private String tabooTags;
    private BigDecimal unitCost;
    private Integer capacityLimit;
    private Integer status;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}

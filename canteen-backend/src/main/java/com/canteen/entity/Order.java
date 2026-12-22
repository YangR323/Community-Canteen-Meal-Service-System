package com.canteen.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("canteen_order")
public class Order {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String orderNo;
    private Long residentId;
    private Long recipeId;
    private LocalDate mealDate;
    private String mealType;
    private Integer quantity;
    private BigDecimal amount;
    private String status;
    private String deliveryAddress;
    private Integer satisfaction;
    private LocalDateTime deliveredAt;
    private LocalDateTime completedAt;
    private LocalDateTime reviewDeadline;
    private String idempotentKey;
    @Version
    private Integer version;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    /** 仅居民订单列表返回：当前账号是否可评价/已评价，不落库。 */
    @TableField(exist = false)
    private Long reviewId;
    @TableField(exist = false)
    private String reviewState;
    @TableField(exist = false)
    private String reviewDisabledReason;
}

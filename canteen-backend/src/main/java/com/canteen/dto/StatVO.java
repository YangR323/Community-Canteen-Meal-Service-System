package com.canteen.dto;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class StatVO {
    private String mealType;
    private Long orderCount;
    private Long totalQuantity;
    private BigDecimal totalAmount;
}

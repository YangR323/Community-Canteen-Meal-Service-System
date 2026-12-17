package com.canteen.dto;

import lombok.Data;

import java.time.LocalDate;

@Data
public class OrderReq {
    private Long residentId;
    private Long recipeId;
    private LocalDate mealDate;
    private String mealType;
    private Integer quantity = 1;
    private String deliveryAddress;
    private String idempotentKey;
}

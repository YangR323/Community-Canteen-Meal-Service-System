package com.canteen.dto;

import lombok.Data;

@Data
public class DietSolveReq {
    private Long residentId;
    private Long healthTagId;
    private Integer maxDishCount = 4;
}

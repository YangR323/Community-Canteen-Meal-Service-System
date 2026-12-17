package com.canteen.dto;

import lombok.Data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
public class SimulationVO {
    private LocalDate mealDate;
    private String mealType;
    private int orderCount;
    private int totalQuantity;
    private int capacity;
    private boolean feasible;
    private List<String> warnings = new ArrayList<>();
}

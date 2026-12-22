package com.canteen.dto;

import lombok.Data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
public class SimulationVO {
    private LocalDate mealDate;
    private LocalDate startDate;
    private LocalDate endDate;
    private int days;
    private String mealType;
    private int orderCount;
    private int totalQuantity;
    private int plannedQuantity;
    private int capacity;
    private int remainingCapacity;
    private double utilization;
    private boolean feasible;
    private List<String> warnings = new ArrayList<>();
    private List<Map<String, Object>> dishes = new ArrayList<>();
}

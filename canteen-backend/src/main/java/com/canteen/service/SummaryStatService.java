package com.canteen.service;

import com.canteen.dto.SimulationVO;
import com.canteen.dto.StatVO;
import com.canteen.entity.Dish;
import com.canteen.entity.Order;
import com.canteen.mapper.DishMapper;
import com.canteen.mapper.OrderMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.OutputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SummaryStatService {

    private final OrderMapper orderMapper;
    private final DishMapper dishMapper;

    public List<StatVO> summary(LocalDate mealDate) {
        List<StatVO> result = new ArrayList<>();
        for (Map<String, Object> row : orderMapper.selectMealSummary(mealDate)) {
            StatVO vo = new StatVO();
            vo.setMealType(String.valueOf(row.get("mealType")));
            vo.setOrderCount(((Number) row.get("orderCount")).longValue());
            vo.setTotalQuantity(((Number) row.get("totalQuantity")).longValue());
            vo.setTotalAmount(new java.math.BigDecimal(String.valueOf(row.get("totalAmount"))));
            result.add(vo);
        }
        return result;
    }

    public Map<String, Long> summaryByOrg(LocalDate mealDate) {
        Map<String, Long> map = new LinkedHashMap<>();
        for (Order order : orderMapper.selectList(null)) {
            if (mealDate != null && !mealDate.equals(order.getMealDate())) {
                continue;
            }
            map.merge(order.getStatus(), 1L, Long::sum);
        }
        return map;
    }

    public SimulationVO simulate(LocalDate mealDate, String mealType) {
        List<Map<String, Object>> summary = orderMapper.selectMealSummary(mealDate);
        SimulationVO vo = new SimulationVO();
        vo.setMealDate(mealDate);
        vo.setMealType(mealType);
        int capacity = dishMapper.selectList(null).stream()
                .mapToInt(d -> d.getCapacityLimit() == null ? 0 : d.getCapacityLimit())
                .sum();
        vo.setCapacity(capacity);
        long orders = 0;
        long qty = 0;
        for (Map<String, Object> row : summary) {
            if (mealType != null && !mealType.equals(row.get("mealType"))) {
                continue;
            }
            orders += ((Number) row.get("orderCount")).longValue();
            qty += ((Number) row.get("totalQuantity")).longValue();
        }
        vo.setOrderCount((int) orders);
        vo.setTotalQuantity((int) qty);
        vo.setFeasible(qty <= capacity);
        if (!vo.isFeasible()) {
            vo.getWarnings().add("订餐总量 " + qty + " 超过备餐能力 " + capacity);
        }
        return vo;
    }

    public void exportCsv(OutputStream out, LocalDate mealDate) throws Exception {
        List<StatVO> rows = summary(mealDate);
        StringBuilder sb = new StringBuilder("餐次,订单数,份数,金额\n");
        for (StatVO r : rows) {
            sb.append(r.getMealType()).append(',')
                    .append(r.getOrderCount()).append(',')
                    .append(r.getTotalQuantity()).append(',')
                    .append(r.getTotalAmount()).append('\n');
        }
        out.write(sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}

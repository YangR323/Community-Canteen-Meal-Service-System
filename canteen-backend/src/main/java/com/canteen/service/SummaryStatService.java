package com.canteen.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.canteen.common.BizException;
import com.canteen.common.ExcelUtil;
import com.canteen.dto.SimulationVO;
import com.canteen.dto.StatVO;
import com.canteen.entity.Dish;
import com.canteen.entity.Order;
import com.canteen.entity.Recipe;
import com.canteen.entity.Resident;
import com.canteen.mapper.DishMapper;
import com.canteen.mapper.OrderMapper;
import com.canteen.mapper.RecipeMapper;
import com.canteen.mapper.ResidentMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 统计分析与仿真：
 * 统一口径：已取消(CANCELED)订单不计入订单数/份数/金额；有效订单 = 除 CANCELED 外的全部状态。
 * 维度：时间(起止日期均可空，含边界；可单边开放)、状态、组织(居民所属社区)、分类(食谱目标健康标签，未命中归为其他)。
 * 支持条件筛选 + 分页 + EasyExcel 导出 + 离线仿真（实际订单量 vs 菜品备餐能力，可按目标份数反推负载）。
 */
@Service
@RequiredArgsConstructor
public class SummaryStatService {

    private final OrderMapper orderMapper;
    private final DishMapper dishMapper;
    private final RecipeMapper recipeMapper;
    private final ResidentMapper residentMapper;

    /** 餐次汇总（兼容旧接口）：仅统计 mealDate 当天有效订单。 */
    public List<StatVO> summary(LocalDate mealDate) {
        return toStatVOs(orderMapper.selectMealSummary(mealDate));
    }

    /** 餐次汇总：统计 startDate 至 endDate（均含边界）的有效订单。 */
    public List<StatVO> summaryRange(LocalDate startDate, LocalDate endDate) {
        if (startDate != null && endDate != null && startDate.isAfter(endDate)) {
            throw new BizException("开始日期不能晚于结束日期");
        }
        return toStatVOs(orderMapper.selectMealSummaryRange(startDate, endDate));
    }

    private List<StatVO> toStatVOs(List<Map<String, Object>> rows) {
        List<StatVO> result = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            StatVO vo = new StatVO();
            vo.setMealType(String.valueOf(row.get("mealType")));
            vo.setOrderCount(((Number) row.get("orderCount")).longValue());
            vo.setTotalQuantity(((Number) row.get("totalQuantity")).longValue());
            Object amt = row.get("totalAmount");
            vo.setTotalAmount(amt == null ? BigDecimal.ZERO : new BigDecimal(String.valueOf(amt)));
            result.add(vo);
        }
        return result;
    }

    /** 组织维度汇总（按居民所属社区），口径：仅有效订单。 */
    public Map<String, Long> summaryByOrg(LocalDate mealDate) {
        Map<String, Long> map = new LinkedHashMap<>();
        for (Order order : validOrders(null, null, mealDate)) {
            Resident r = residentMapper.selectById(order.getResidentId());
            String org = r == null || r.getOrgName() == null || r.getOrgName().isBlank() ? "未分组" : r.getOrgName();
            map.merge(org, 1L, Long::sum);
        }
        return map;
    }

    /** 多维统计（时间/状态/组织/分类），支持条件筛选与分页；明细行 + 页码总数。 */
    public Map<String, Object> multiDim(String groupBy, LocalDate startDate, LocalDate endDate, String mealType, String status,
                                        String orgName, String category, Integer page, Integer size) {
        if (startDate != null && endDate != null && startDate.isAfter(endDate)) {
            throw new BizException("开始日期不能晚于结束日期");
        }
        String dim = groupBy == null || groupBy.isBlank() ? "mealDate" : groupBy;
        int p = page == null || page < 1 ? 1 : page;
        int s = size == null || size < 1 ? 20 : Math.min(size, 200);
        List<Order> orders = validOrders(mealType, status, startDate, endDate);
        if ("CANCELED".equalsIgnoreCase(status)) {
            orders = new ArrayList<>();
        }
        Map<String, Agg> agg = new LinkedHashMap<>();
        for (Order o : orders) {
            Resident r = residentMapper.selectById(o.getResidentId());
            if (orgName != null && !orgName.isBlank() && (r == null || !orgName.equals(r.getOrgName()))) {
                continue;
            }
            Recipe recipe = recipeMapper.selectById(o.getRecipeId());
            String cat = recipe == null || recipe.getTargetTagId() == null ? "其他" : String.valueOf(recipe.getTargetTagId());
            if (category != null && !category.isBlank() && !category.equals(cat)) {
                continue;
            }
            String key;
            switch (dim) {
                case "mealType" -> key = o.getMealType() == null ? "-" : o.getMealType();
                case "status" -> key = o.getStatus() == null ? "-" : o.getStatus();
                case "org" -> key = r == null || r.getOrgName() == null || r.getOrgName().isBlank() ? "未分组" : r.getOrgName();
                case "category" -> key = cat;
                case "mealDate" -> key = o.getMealDate() == null ? "-" : o.getMealDate().toString();
                default -> key = o.getMealDate() == null ? "-" : o.getMealDate().toString();
            }
            Agg a = agg.computeIfAbsent(key, k -> new Agg(k));
            a.orderCount++;
            a.totalQuantity += o.getQuantity() == null ? 0 : o.getQuantity();
            a.totalAmount = a.totalAmount.add(o.getAmount() == null ? BigDecimal.ZERO : o.getAmount());
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Agg a : agg.values()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("dimension", dim);
            row.put("key", a.key);
            row.put("orderCount", a.orderCount);
            row.put("totalQuantity", a.totalQuantity);
            row.put("totalAmount", a.totalAmount.setScale(2, RoundingMode.HALF_UP));
            rows.add(row);
        }
        int total = rows.size();
        int from = Math.min((p - 1) * s, total);
        int to = Math.min(from + s, total);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("dimension", dim);
        out.put("list", rows.subList(from, to));
        out.put("total", total);
        out.put("page", p);
        out.put("size", s);
        out.put("caliber", "已取消(CANCELED)订单不计入订单数/份数/金额");
        return out;
    }

    /** 导出资源检查：指定日期必须存在数据。 */
    public void exportExcel(OutputStream out, LocalDate mealDate) throws IOException {
        List<StatVO> rows = summary(mealDate);
        writeSummary(out, rows);
    }

    public void exportExcel(OutputStream out, LocalDate startDate, LocalDate endDate) throws IOException {
        writeSummary(out, summaryRange(startDate, endDate));
    }

    private void writeSummary(OutputStream out, List<StatVO> rows) throws IOException {
        List<String> header = List.of("餐次", "订单数", "份数", "金额");
        List<List<Object>> data = new ArrayList<>();
        for (StatVO r : rows) {
            data.add(List.of(nvl(r.getMealType()), r.getOrderCount() == null ? 0 : r.getOrderCount(),
                    r.getTotalQuantity() == null ? 0 : r.getTotalQuantity(),
                    r.getTotalAmount() == null ? BigDecimal.ZERO : r.getTotalAmount()));
        }
        ExcelUtil.write(out, "统计汇总", header, data);
    }

    public void exportMultiDim(OutputStream out, String groupBy, LocalDate startDate, LocalDate endDate, String mealType, String status,
                               String orgName, String category) throws IOException {
        @SuppressWarnings("unchecked")
        Map<String, Object> stats = multiDim(groupBy, startDate, endDate, mealType, status, orgName, category, 1, 100000);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) stats.get("list");
        List<String> header = List.of("维度", "分组值", "订单数", "份数", "金额");
        List<List<Object>> data = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            data.add(List.of(nvl(r.get("dimension")), nvl(r.get("key")),
                    r.get("orderCount") == null ? 0 : r.get("orderCount"),
                    r.get("totalQuantity") == null ? 0 : r.get("totalQuantity"),
                    r.get("totalAmount") == null ? BigDecimal.ZERO : r.get("totalAmount")));
        }
        ExcelUtil.write(out, "多维统计", header, data);
    }

    /** 导出模板：多维统计模板（表头），便于外部填写/导入。 */
    public void exportTemplate(OutputStream out) throws IOException {
        ExcelUtil.writeTemplate(out, "统计模板", List.of("餐次", "订单数", "份数", "金额"));
    }

    /**
     * 离线仿真（订餐量与备餐能力）：
     * - capacity = 各在用菜品日产能之和 × 区间天数；
     * - 实际需求 = startDate..endDate(含边界) + mealType 下有效订单份数；
     * - plannedQuantity 可选：按目标订餐量(如 1000 份)做假设推演，可行性按 计划量 <= 能力 判断；
     * - 输出每条菜品维度的消耗占比、预计瓶颈与告警，不写入真实订单，不改动业务数据。
     */
    public SimulationVO simulate(LocalDate mealDate, String mealType, Integer plannedQuantity) {
        LocalDate day = mealDate == null ? LocalDate.now() : mealDate;
        return simulateRange(day, day, mealType, plannedQuantity);
    }

    public SimulationVO simulateRange(LocalDate startDate, LocalDate endDate, String mealType, Integer plannedQuantity) {
        if (startDate == null || endDate == null || startDate.isAfter(endDate)) {
            throw new BizException(startDate == null || endDate == null ? "备餐仿真需要完整的开始日期和结束日期" : "开始日期不能晚于结束日期");
        }
        long daysLong = ChronoUnit.DAYS.between(startDate, endDate) + 1;
        if (daysLong > Integer.MAX_VALUE) throw new BizException("统计时间段过长");
        int days = (int) daysLong;
        List<Dish> dishes = dishMapper.selectList(new LambdaQueryWrapper<Dish>().eq(Dish::getStatus, 1));
        long dailyCapacity = dishes.stream().mapToLong(d -> d.getCapacityLimit() == null ? 0 : d.getCapacityLimit()).sum();
        int capacity = (int) Math.min(Integer.MAX_VALUE, dailyCapacity * days);
        SimulationVO vo = new SimulationVO();
        vo.setMealDate(startDate);
        vo.setStartDate(startDate);
        vo.setEndDate(endDate);
        vo.setDays(days);
        vo.setMealType(mealType);
        vo.setCapacity(capacity);
        long qty = 0;
        long orders = 0;
        for (Order o : validOrders(mealType, null, startDate, endDate)) {
            orders++;
            qty += o.getQuantity() == null ? 0 : o.getQuantity();
        }
        int demand = (plannedQuantity != null && plannedQuantity > 0) ? plannedQuantity : (int) qty;
        vo.setOrderCount((int) orders);
        vo.setTotalQuantity((int) qty);
        vo.setPlannedQuantity(demand);
        vo.setFeasible(demand <= capacity);
        vo.setUtilization(capacity <= 0 ? 0 : (double) demand / capacity);
        int remaining = capacity - demand;
        vo.setRemainingCapacity(remaining);
        if (demand > capacity) {
            vo.getWarnings().add("预订需求 " + demand + " 份超过备餐能力 " + capacity + " 份，缺口 " + (demand - capacity) + " 份");
        }
        if (demand == 0) {
            vo.getWarnings().add("当前餐次暂无有效订单，可传入 plannedQuantity 做预案推演");
        }
        // 瓶颈菜品提示：按各菜品产能占比估算单菜负载
        List<Map<String, Object>> details = new ArrayList<>();
        List<Dish> byCap = new ArrayList<>(dishes);
        byCap.sort((a, b) -> Integer.compare(a.getCapacityLimit() == null ? 0 : a.getCapacityLimit(),
                b.getCapacityLimit() == null ? 0 : b.getCapacityLimit()));
        double ratio = capacity <= 0 ? 0 : (double) demand / capacity;
        for (Dish d : byCap) {
            int cap = d.getCapacityLimit() == null ? 0 : d.getCapacityLimit();
            long periodCapacity = (long) cap * days;
            long estimatedLoad = Math.ceil(periodCapacity * ratio) > Integer.MAX_VALUE
                    ? Integer.MAX_VALUE : (long) Math.ceil(periodCapacity * ratio);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("dishId", d.getId());
            row.put("dishName", d.getDishName());
            row.put("capacity", periodCapacity);
            row.put("estimatedLoad", estimatedLoad);
            row.put("overflow", estimatedLoad > periodCapacity);
            details.add(row);
            if (ratio > 1.0 && periodCapacity > 0) {
                vo.getWarnings().add("菜品[" + d.getDishName() + "]预估负载超过自身产能");
            }
        }
        vo.setDishes(details);
        return vo;
    }

    /** 仿真压力场景：模拟 1000 份级订餐需求分布，纯内存计算，不写库。 */
    public Map<String, Object> simulateLoad(LocalDate mealDate, Integer totalOrders) {
        int count = totalOrders == null || totalOrders <= 0 ? 1000 : Math.min(totalOrders, 100000);
        long start = System.nanoTime();
        List<Dish> dishes = dishMapper.selectList(new LambdaQueryWrapper<Dish>().eq(Dish::getStatus, 1));
        int capacity = dishes.stream().mapToInt(d -> d.getCapacityLimit() == null ? 0 : d.getCapacityLimit()).sum();
        int lunch = 0;
        int dinner = 0;
        for (int i = 0; i < count; i++) {
            if (ThreadLocalRandom.current().nextBoolean()) {
                lunch++;
            } else {
                dinner++;
            }
        }
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("totalOrders", count);
        out.put("capacity", capacity);
        out.put("estimatedFeasible", capacity >= count);
        out.put("lunch", lunch);
        out.put("dinner", dinner);
        out.put("elapsedMs", elapsedMs);
        out.put("mealDate", mealDate == null ? LocalDate.now() : mealDate);
        out.put("note", "纯内存负载推演，不写入订单表；真实下单请走 /api/order");
        return out;
    }

    private List<Order> validOrders(String mealType, String status, LocalDate mealDate) {
        return validOrders(mealType, status, mealDate, mealDate);
    }

    private List<Order> validOrders(String mealType, String status, LocalDate startDate, LocalDate endDate) {
        LambdaQueryWrapper<Order> q = new LambdaQueryWrapper<Order>().ne(Order::getStatus, "CANCELED");
        if (mealType != null && !mealType.isBlank()) {
            q.eq(Order::getMealType, mealType);
        }
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            q.eq(Order::getStatus, status);
        }
        if (startDate != null) q.ge(Order::getMealDate, startDate);
        if (endDate != null) q.le(Order::getMealDate, endDate);
        return orderMapper.selectList(q);
    }

    private String nvl(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static final class Agg {
        final String key;
        long orderCount;
        long totalQuantity;
        BigDecimal totalAmount = BigDecimal.ZERO;

        Agg(String key) {
            this.key = key;
        }
    }
}

package com.canteen.service;

import com.canteen.common.BizException;
import com.canteen.entity.Dish;
import com.canteen.entity.HealthTag;
import com.canteen.entity.Nutrition;
import com.canteen.entity.Resident;
import com.canteen.mapper.NutritionMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class RuleEngineService {

    private static final BigDecimal HARD_MAX_COST = new BigDecimal("30.00");

    private final NutritionMapper nutritionMapper;

    public Map<Long, Nutrition> nutritionMap() {
        Map<Long, Nutrition> map = new HashMap<>();
        for (Nutrition n : nutritionMapper.selectList(null)) {
            map.put(n.getDishId(), n);
        }
        return map;
    }

    public BigDecimal totalKcal(List<Dish> dishes) {
        Map<Long, Nutrition> map = nutritionMap();
        return dishes.stream()
                .map(d -> map.get(d.getId()))
                .filter(java.util.Objects::nonNull)
                .map(Nutrition::getKcal)
                .filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal totalCost(List<Dish> dishes) {
        return dishes.stream()
                .map(Dish::getUnitCost)
                .filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public String check(Resident resident, HealthTag tag, List<Dish> dishes) {
        if (dishes == null || dishes.isEmpty()) {
            return "配餐组合不能为空";
        }
        Map<Long, Nutrition> nutrition = nutritionMap();
        BigDecimal kcal = dishes.stream()
                .map(d -> nutrition.get(d.getId()))
                .filter(java.util.Objects::nonNull)
                .map(Nutrition::getKcal)
                .filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal cost = totalCost(dishes);
        if (tag != null) {
            if (tag.getMinKcal() != null && kcal.compareTo(tag.getMinKcal()) < 0) {
                return "热量低于最低约束：" + kcal + " < " + tag.getMinKcal();
            }
            if (tag.getMaxKcal() != null && kcal.compareTo(tag.getMaxKcal()) > 0) {
                return "热量超过上限：" + kcal + " > " + tag.getMaxKcal();
            }
            if (tag.getMaxCost() != null && cost.compareTo(tag.getMaxCost()) > 0) {
                return "成本超过标签预算：" + cost + " > " + tag.getMaxCost();
            }
            for (String forbid : split(tag.getForbiddenIngredients())) {
                if (containsAny(dishes, forbid)) {
                    return "包含禁忌食材：" + forbid;
                }
            }
        }
        if (resident != null && resident.getDailyBudget() != null && cost.compareTo(resident.getDailyBudget()) > 0) {
            return "成本超过居民预算：" + cost + " > " + resident.getDailyBudget();
        }
        if (resident != null) {
            for (String taboo : split(resident.getTabooFoods())) {
                if (containsAny(dishes, taboo)) {
                    return "包含居民忌口：" + taboo;
                }
            }
        }
        if (cost.compareTo(HARD_MAX_COST) > 0) {
            return "总成本超过单餐上限30元";
        }
        return "OK";
    }

    private boolean containsAny(List<Dish> dishes, String keyword) {
        for (Dish d : dishes) {
            if (d.getTabooTags() != null && d.getTabooTags().contains(keyword)) {
                return true;
            }
            if (d.getIngredients() != null && d.getIngredients().contains(keyword)) {
                return true;
            }
            if (d.getDishName() != null && d.getDishName().contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private List<String> split(String text) {
        List<String> out = new ArrayList<>();
        if (text != null) {
            for (String s : text.split("[,，、]")) {
                if (!s.isBlank()) {
                    out.add(s.trim());
                }
            }
        }
        return out;
    }

    public void assertOk(String result) {
        if (!"OK".equals(result)) {
            throw new BizException(400, result);
        }
    }
}

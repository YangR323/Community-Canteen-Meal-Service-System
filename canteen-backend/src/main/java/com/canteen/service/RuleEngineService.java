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
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 营养配餐规则引擎：
 * 1. 单份热量须落入适用标签区间；未指定标签时按默认区间 350-800 kcal；
 * 2. 菜谱总蛋白质、脂肪、碳水、钠、膳食纤维须满足健康标签配置的上下限（留空不限）；
 * 3. 忌口/禁忌成分按逗号、顿号拆分后与菜品名称、原料、冲突标签做包含匹配；
 * 4. 成本同时受标签预算、居民单餐预算与 30 元硬上限约束；
 * 5. 需营养师确认的标签（特殊人群）必须由营养师确认，且发布时仍保持确认状态。
 */
@Service
@RequiredArgsConstructor
public class RuleEngineService {

    public static final BigDecimal DEFAULT_MIN_KCAL = new BigDecimal("350");
    public static final BigDecimal DEFAULT_MAX_KCAL = new BigDecimal("800");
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
        if (dishes == null) {
            return BigDecimal.ZERO;
        }
        Map<Long, Nutrition> map = nutritionMap();
        return dishes.stream()
                .map(d -> map.get(d.getId()))
                .filter(Objects::nonNull)
                .map(Nutrition::getKcal)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal totalCost(List<Dish> dishes) {
        if (dishes == null) {
            return BigDecimal.ZERO;
        }
        return dishes.stream()
                .map(Dish::getUnitCost)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** 单份营养校验：热量、总营养限制 + 禁忌食材 + 成本（不匹配患者个人忌口，因食谱面向整个标签人群）。 */
    public String check(HealthTag tag, List<Dish> dishes) {
        return check(null, tag, dishes, false, null);
    }

    /** 单份营养校验：热量、总营养限制 + 禁忌食材 + 成本 + 居民个人忌口。 */
    public String check(Resident resident, HealthTag tag, List<Dish> dishes) {
        return check(resident, tag, dishes, true, null);
    }

    /**
     * @param applyPersonal 是否校验居民个人忌口与预算（食谱求解与生成按标签人群处理，不校验个人；下单时校验个人）
     */
    public String check(Resident resident, HealthTag tag, List<Dish> dishes, boolean applyPersonal, Nutrition[] preloaded) {
        if (dishes == null || dishes.isEmpty()) {
            return "配餐组合不能为空";
        }
        Map<Long, Nutrition> nutrition = preloaded != null ? index(preloaded) : nutritionMap();
        BigDecimal kcal = BigDecimal.ZERO;
        BigDecimal protein = BigDecimal.ZERO;
        BigDecimal fat = BigDecimal.ZERO;
        BigDecimal carb = BigDecimal.ZERO;
        BigDecimal sodium = BigDecimal.ZERO;
        BigDecimal fiber = BigDecimal.ZERO;
        boolean hasProtein = true;
        boolean hasFat = true;
        boolean hasCarb = true;
        boolean hasSodium = true;
        boolean hasFiber = true;
        for (Dish d : dishes) {
            Nutrition n = nutrition.get(d.getId());
            if (n == null || n.getKcal() == null) {
                return "菜品缺少营养成分：" + (d.getDishName() == null ? d.getId() : d.getDishName());
            }
            kcal = kcal.add(n.getKcal());
            if (n.getProtein() == null) hasProtein = false; else protein = protein.add(n.getProtein());
            if (n.getFat() == null) hasFat = false; else fat = fat.add(n.getFat());
            if (n.getCarb() == null) hasCarb = false; else carb = carb.add(n.getCarb());
            if (n.getSodium() == null) hasSodium = false; else sodium = sodium.add(n.getSodium());
            if (n.getFiber() == null) hasFiber = false; else fiber = fiber.add(n.getFiber());
        }
        BigDecimal cost = totalCost(dishes);
        BigDecimal minKcal = tag != null && tag.getMinKcal() != null ? tag.getMinKcal() : DEFAULT_MIN_KCAL;
        BigDecimal maxKcal = tag != null && tag.getMaxKcal() != null ? tag.getMaxKcal() : DEFAULT_MAX_KCAL;
        if (kcal.compareTo(minKcal) < 0) {
            return "热量低于最低约束：" + kcal + " < " + minKcal;
        }
        if (kcal.compareTo(maxKcal) > 0) {
            return "热量超过上限：" + kcal + " > " + maxKcal;
        }
        if (tag != null) {
            String nutrientError = checkNutrientLimit("总蛋白质", "g", protein, tag.getMinProtein(), tag.getMaxProtein(), hasProtein);
            if (nutrientError == null) nutrientError = checkNutrientLimit("总脂肪", "g", fat, tag.getMinFat(), tag.getMaxFat(), hasFat);
            if (nutrientError == null) nutrientError = checkNutrientLimit("总碳水化合物", "g", carb, tag.getMinCarb(), tag.getMaxCarb(), hasCarb);
            if (nutrientError == null) nutrientError = checkNutrientLimit("总钠", "mg", sodium, tag.getMinSodium(), tag.getMaxSodium(), hasSodium);
            if (nutrientError == null) nutrientError = checkNutrientLimit("总膳食纤维", "g", fiber, tag.getMinFiber(), tag.getMaxFiber(), hasFiber);
            if (nutrientError != null) return nutrientError;
            if (tag.getMaxCost() != null && cost.compareTo(tag.getMaxCost()) > 0) {
                return "成本超过标签预算：" + cost + " > " + tag.getMaxCost();
            }
            for (String forbid : split(tag.getForbiddenIngredients())) {
                if (containsAny(dishes, forbid)) {
                    return "包含禁忌食材：" + forbid;
                }
            }
        }
        if (applyPersonal && resident != null) {
            if (resident.getDailyBudget() != null && cost.compareTo(resident.getDailyBudget()) > 0) {
                return "成本超过居民预算：" + cost + " > " + resident.getDailyBudget();
            }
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

    /** 只校验健康标签中已配置的总营养方向；上下限都为 NULL 时不限制，也不要求该营养字段存在。 */
    private String checkNutrientLimit(String label, String unit, BigDecimal total,
                                      BigDecimal min, BigDecimal max, boolean complete) {
        if (min == null && max == null) {
            return null;
        }
        if (!complete) {
            return "所选菜品缺少" + label + "数据，无法校验" + label + "限制";
        }
        if (min != null && total.compareTo(min) < 0) {
            return label + "低于最低约束：" + total.toPlainString() + unit + " < " + min.toPlainString() + unit;
        }
        if (max != null && total.compareTo(max) > 0) {
            return label + "超过上限：" + total.toPlainString() + unit + " > " + max.toPlainString() + unit;
        }
        return null;
    }

    /** 下单校验：同时应用标签约束与居民个人忌口/预算。 */
    public String checkForResident(Resident resident, HealthTag tag, List<Dish> dishes) {
        return check(resident, tag, dishes, true, null);
    }

    /**
     * 状态流转前的确认规则：
     * - 带 needNutritionistConfirm 的标签（特殊人群/高血压/糖尿病/高龄老人）必须先由营养师确认（WAIT_CONFIRM→CONFIRMED）才能发布；
     * - 发布时状态必须为 CONFIRMED，且确认人不能为空、确认意见不能为空；
     * - 撤回、再次发布前确认信息必须保留完整；
     * - 所有标签的食谱都必须由营养师或管理员确认，营养师确认意见不能为空。
     */
    public void assertPublishable(HealthTag tag, String status, String confirmBy, String confirmOpinion) {
        if (!"CONFIRMED".equals(status)) {
            throw new BizException(400, "食谱需营养师确认后才能发布");
        }
        if (confirmBy == null || confirmBy.isBlank()) {
            throw new BizException(400, "缺少营养师确认人，不允许发布");
        }
        boolean needConfirm = tag != null && Integer.valueOf(1).equals(tag.getNeedNutritionistConfirm());
        if (needConfirm && (confirmOpinion == null || confirmOpinion.isBlank())) {
            throw new BizException(400, "特殊人群食谱须营养师填写确认意见后才能发布");
        }
    }

    /** 食谱生成/修改时按标签确定初始状态：需营养师确认的进入 WAIT_CONFIRM，普通标签也进入待确认流程。 */
    public String initialStatus(HealthTag tag) {
        return "WAIT_CONFIRM";
    }

    public void assertOk(String result) {
        if (!"OK".equals(result)) {
            throw new BizException(400, result);
        }
    }

    private Map<Long, Nutrition> index(Nutrition[] arr) {
        Map<Long, Nutrition> map = new HashMap<>();
        for (Nutrition n : arr) {
            map.put(n.getDishId(), n);
        }
        return map;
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

    public List<String> split(String text) {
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
}

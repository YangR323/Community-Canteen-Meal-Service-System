package com.canteen.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.canteen.common.BizException;
import com.canteen.dto.DietSolveReq;
import com.canteen.entity.Dish;
import com.canteen.entity.HealthTag;
import com.canteen.entity.Recipe;
import com.canteen.entity.Resident;
import com.canteen.mapper.DishMapper;
import com.canteen.mapper.HealthTagMapper;
import com.canteen.mapper.RecipeMapper;
import com.canteen.mapper.ResidentMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

@Service
public class DietPlanService {

    private final DishMapper dishMapper;
    private final RecipeMapper recipeMapper;
    private final ResidentMapper residentMapper;
    private final HealthTagMapper healthTagMapper;
    private final RuleEngineService ruleEngine;
    private final ThreadPoolTaskExecutor dietExecutor;

    public DietPlanService(DishMapper dishMapper, RecipeMapper recipeMapper, ResidentMapper residentMapper,
                           HealthTagMapper healthTagMapper, RuleEngineService ruleEngine,
                           @Qualifier("dietExecutor") ThreadPoolTaskExecutor dietExecutor) {
        this.dishMapper = dishMapper;
        this.recipeMapper = recipeMapper;
        this.residentMapper = residentMapper;
        this.healthTagMapper = healthTagMapper;
        this.ruleEngine = ruleEngine;
        this.dietExecutor = dietExecutor;
    }

    public List<Recipe> list(String status, LocalDate date) {
        LambdaQueryWrapper<Recipe> q = new LambdaQueryWrapper<>();
        if (status != null && !status.isBlank()) {
            q.eq(Recipe::getStatus, status);
        }
        if (date != null) {
            q.eq(Recipe::getMealDate, date);
        }
        return recipeMapper.selectList(q.orderByDesc(Recipe::getId));
    }

    public List<Integer> solve(DietSolveReq req) {
        Resident resident = req.getResidentId() == null ? null : residentMapper.selectById(req.getResidentId());
        HealthTag tag = req.getHealthTagId() == null ? null : healthTagMapper.selectById(req.getHealthTagId());
        List<Dish> dishes = dishMapper.selectList(new LambdaQueryWrapper<Dish>().eq(Dish::getStatus, 1));
        int limit = req.getMaxDishCount() == null ? 4 : Math.min(req.getMaxDishCount(), 6);
        try {
            return CompletableFuture.supplyAsync(() -> search(resident, tag, dishes, limit), dietExecutor).get();
        } catch (Exception e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            if (cause instanceof BizException biz) {
                throw biz;
            }
            throw new BizException(500, "并行配餐求解失败：" + cause.getMessage());
        }
    }

    private List<Integer> search(Resident resident, HealthTag tag, List<Dish> dishes, int limit) {
        Map<Long, BigDecimal> kcalMap = new HashMap<>();
        ruleEngine.nutritionMap().forEach((id, n) ->
                kcalMap.put(id, n.getKcal() == null ? BigDecimal.ZERO : n.getKcal()));

        List<Dish> safe = dishes.stream()
                .filter(d -> tag == null || !forbidden(d, tag.getForbiddenIngredients()))
                .filter(d -> resident == null || !forbidden(d, resident.getTabooFoods()))
                .filter(d -> kcalMap.containsKey(d.getId()))
                .sorted(Comparator.comparing(Dish::getUnitCost))
                .collect(Collectors.toList());

        BigDecimal minKcal = tag == null || tag.getMinKcal() == null ? new BigDecimal("350") : tag.getMinKcal();
        BigDecimal maxKcal = tag == null || tag.getMaxKcal() == null ? new BigDecimal("800") : tag.getMaxKcal();
        BigDecimal maxCost = new BigDecimal("30");
        if (tag != null && tag.getMaxCost() != null) {
            maxCost = maxCost.min(tag.getMaxCost());
        }
        if (resident != null && resident.getDailyBudget() != null) {
            maxCost = maxCost.min(resident.getDailyBudget());
        }

        List<Integer> best = null;
        BigDecimal bestKcal = null;
        BigDecimal bestCost = null;
        int n = safe.size();
        for (int mask = 1; mask < (1 << n); mask++) {
            List<Dish> group = new ArrayList<>();
            BigDecimal kcal = BigDecimal.ZERO;
            BigDecimal cost = BigDecimal.ZERO;
            for (int i = 0; i < n; i++) {
                if ((mask & (1 << i)) != 0) {
                    Dish d = safe.get(i);
                    group.add(d);
                    kcal = kcal.add(kcalMap.getOrDefault(d.getId(), BigDecimal.ZERO));
                    cost = cost.add(d.getUnitCost() == null ? BigDecimal.ZERO : d.getUnitCost());
                }
            }
            if (group.size() > limit || kcal.compareTo(minKcal) < 0 || kcal.compareTo(maxKcal) > 0
                    || cost.compareTo(maxCost) > 0) {
                continue;
            }
            if (best == null || cost.compareTo(bestCost) < 0
                    || (cost.compareTo(bestCost) == 0 && kcal.compareTo(bestKcal) > 0)) {
                best = group.stream().map(d -> d.getId().intValue()).collect(Collectors.toList());
                bestKcal = kcal;
                bestCost = cost;
            }
        }
        if (best == null) {
            throw new BizException(400, "没有满足热量、忌口与预算约束的配餐组合");
        }
        return best;
    }

    private boolean forbidden(Dish dish, String forbidden) {
        if (forbidden == null || forbidden.isBlank()) {
            return false;
        }
        for (String word : forbidden.split("[,，、]")) {
            String w = word.trim();
            if (w.isEmpty()) {
                continue;
            }
            if (dish.getTabooTags() != null && dish.getTabooTags().contains(w)) {
                return true;
            }
            if (dish.getIngredients() != null && dish.getIngredients().contains(w)) {
                return true;
            }
            if (dish.getDishName() != null && dish.getDishName().contains(w)) {
                return true;
            }
        }
        return false;
    }

    public Recipe generate(Long tagId, LocalDate date, String mealType, List<Integer> dishIds) {
        if (dishIds == null || dishIds.isEmpty()) {
            throw new BizException(400, "菜品组合不能为空");
        }
        List<Dish> dishes = dishMapper.selectBatchIds(dishIds.stream().map(Integer::longValue).toList());
        HealthTag tag = tagId == null ? null : healthTagMapper.selectById(tagId);
        ruleEngine.assertOk(ruleEngine.check(null, tag, dishes));
        LocalDate mealDate = date == null ? LocalDate.now().plusDays(1) : date;
        Recipe recipe = new Recipe();
        recipe.setRecipeName((tag == null ? "通用" : tag.getTagName()) + "营养食谱");
        recipe.setWeekNo(mealDate.getYear() + "-W" + mealDate.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
        recipe.setMealDate(mealDate);
        recipe.setMealType(mealType == null ? "LUNCH" : mealType);
        recipe.setTargetTagId(tagId);
        recipe.setDishIds(dishIds.stream().map(String::valueOf).collect(Collectors.joining(",")));
        recipe.setTotalKcal(ruleEngine.totalKcal(dishes));
        recipe.setTotalCost(ruleEngine.totalCost(dishes));
        recipe.setStatus("WAIT_CONFIRM");
        recipeMapper.insert(recipe);
        return recipe;
    }

    public Recipe confirm(Long id, String by, String opinion) {
        Recipe recipe = mustGet(id);
        recipe.setStatus("CONFIRMED");
        recipe.setConfirmBy(by == null ? "营养师" : by);
        recipe.setConfirmOpinion(opinion == null ? "" : opinion);
        recipe.setConfirmTime(java.time.LocalDateTime.now());
        recipeMapper.updateById(recipe);
        return recipe;
    }

    public Recipe withdraw(Long id, String opinion) {
        Recipe recipe = mustGet(id);
        recipe.setStatus("REVOKED");
        recipe.setConfirmOpinion(opinion == null ? "" : opinion);
        recipeMapper.updateById(recipe);
        return recipe;
    }

    public Recipe publish(Long id) {
        Recipe recipe = mustGet(id);
        if (!"CONFIRMED".equals(recipe.getStatus())) {
            throw new BizException(400, "食谱需营养师确认后才能发布");
        }
        recipe.setStatus("PUBLISHED");
        recipeMapper.updateById(recipe);
        return recipe;
    }

    private Recipe mustGet(Long id) {
        Recipe recipe = recipeMapper.selectById(id);
        if (recipe == null) {
            throw new BizException(404, "食谱不存在");
        }
        return recipe;
    }
}

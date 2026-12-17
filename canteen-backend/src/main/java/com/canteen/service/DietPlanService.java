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
import java.util.List;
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
            throw new BizException(500, "并行配餐求解失败：" + e.getMessage());
        }
    }

    private List<Integer> search(Resident resident, HealthTag tag, List<Dish> dishes, int limit) {
        List<Dish> candidates = dishes.stream()
                .sorted(Comparator.comparing(Dish::getUnitCost))
                .limit(14)
                .collect(Collectors.toList());
        List<Integer> best = null;
        BigDecimal bestCost = new BigDecimal("999999");
        int n = candidates.size();
        for (int mask = 1; mask < (1 << n); mask++) {
            List<Dish> group = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                if ((mask & (1 << i)) != 0) {
                    group.add(candidates.get(i));
                }
            }
            if (group.size() > limit) {
                continue;
            }
            if (!"OK".equals(ruleEngine.check(resident, tag, group))) {
                continue;
            }
            BigDecimal cost = ruleEngine.totalCost(group);
            if (cost.compareTo(bestCost) < 0) {
                bestCost = cost;
                best = group.stream().map(d -> d.getId().intValue()).collect(Collectors.toList());
            }
        }
        if (best == null) {
            throw new BizException(400, "没有满足热量、忌口与预算约束的配餐组合");
        }
        return best;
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

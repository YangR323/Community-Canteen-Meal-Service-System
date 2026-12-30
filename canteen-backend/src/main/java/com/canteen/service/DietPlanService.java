package com.canteen.service;

import com.canteen.common.BizException;
import com.canteen.common.PendingAuditContext;
import com.canteen.entity.CanteenUser;
import com.canteen.entity.Dish;
import com.canteen.entity.HealthTag;
import com.canteen.entity.Nutrition;
import com.canteen.entity.Recipe;
import com.canteen.mapper.CanteenUserMapper;
import com.canteen.mapper.DishMapper;
import com.canteen.mapper.HealthTagMapper;
import com.canteen.mapper.RecipeMapper;
import com.canteen.mapper.ResidentMapper;
import com.canteen.mapper.NutritionMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ForkJoinPool;
import java.util.stream.Collectors;

/**
 * 食谱配餐与主流程：
 * - 配方求解：线程池 + 并行候选枚举，在满足热量/成本/禁忌约束的可行解中按 (成本, 热量偏差) 双目标评分取最优；
 * - 主流程：生成(WAIT_CONFIRM) → 营养师确认(填写确认意见 → CONFIRMED) → 发布(PUBLISHED)；
 *          非 PUBLISHED 状态允许修改（重新求解回 WAIT_CONFIRM，清空旧确认）；
 *          发布后可撤回(REVOKED)，撤回及修改后须重新确认才能再次发布；
 *          发布前由规则引擎校验确认人与确认意见，特殊人群食谱不得绕过营养师确认直接发布。
 */
@Service
public class DietPlanService {

    private static final Logger log = LoggerFactory.getLogger(DietPlanService.class);

    private final RecipeMapper recipeMapper;
    private final DishMapper dishMapper;
    private final HealthTagMapper healthTagMapper;
    private final ResidentMapper residentMapper;
    private final NutritionMapper nutritionMapper;
    private final RuleEngineService ruleEngine;
    private final com.canteen.mapper.OrderMapper orderMapper;
    private final CanteenUserMapper userMapper;
    private final ForkJoinPool forkJoinPool = new ForkJoinPool();

    public DietPlanService(RecipeMapper recipeMapper, DishMapper dishMapper, HealthTagMapper healthTagMapper,
                           ResidentMapper residentMapper, NutritionMapper nutritionMapper,
                           RuleEngineService ruleEngine, com.canteen.mapper.OrderMapper orderMapper,
                           CanteenUserMapper userMapper) {
        this.recipeMapper = recipeMapper;
        this.dishMapper = dishMapper;
        this.healthTagMapper = healthTagMapper;
        this.residentMapper = residentMapper;
        this.nutritionMapper = nutritionMapper;
        this.ruleEngine = ruleEngine;
        this.orderMapper = orderMapper;
        this.userMapper = userMapper;
    }

    /** 定时任务：按周一生成当周食谱（周一~周五三餐，周六周日仅午餐），已存在则跳过。 */
    public void generateWeeklyRecipes(LocalDate monday) {
        List<HealthTag> tags = healthTagMapper.selectList(null);
        for (int i = 0; i < 7; i++) {
            LocalDate date = monday.plusDays(i);
            for (String mealType : Arrays.asList("BREAKFAST", "LUNCH", "DINNER")) {
                if ((date.getDayOfWeek().getValue() >= 6) && !"LUNCH".equals(mealType)) {
                    continue;
                }
                for (HealthTag tag : tags) {
                    boolean exists = recipeMapper.selectList(null).stream().anyMatch(
                            r -> date.equals(r.getMealDate()) && mealType.equals(r.getMealType())
                                    && r.getTargetTagId() != null && r.getTargetTagId().equals(tag.getId()));
                    if (!exists) {
                        Recipe recipe = new Recipe();
                        recipe.setRecipeName(tag.getTagName() + "周食谱-" + date + "-" + mealType);
                        recipe.setWeekNo(date.getYear() + "-W" + String.format("%02d", date.get(WeekFields.ISO.weekOfWeekBasedYear())));
                        recipe.setMealDate(date);
                        recipe.setMealType(mealType);
                        recipe.setTargetTagId(tag.getId());
                        recipe.setStatus(ruleEngine.initialStatus(tag));
                        recipeMapper.insert(recipe);
                    }
                }
            }
        }
    }

    /** 并行求解并生成新食谱（保存为待确认）。 */
    public Recipe generate(Long tagId, LocalDate mealDate) {
        return generate(tagId, mealDate, null, null);
    }

    /** 并行求解并生成新食谱（保存为待确认）；dishIds 非空时直接采用指定菜品，mealType 为空默认午餐。 */
    public Recipe generate(Long tagId, LocalDate mealDate, String mealType, List<Long> dishIds) {
        HealthTag tag = healthTagMapper.selectById(tagId);
        if (tag == null) {
            throw new BizException(404, "健康标签不存在");
        }
        if (!Integer.valueOf(1).equals(tag.getStatus())) {
            throw new BizException(400, "健康标签已停用，无法生成配餐");
        }
        LocalDate date = mealDate != null ? mealDate : LocalDate.now();
        List<Dish> chosen;
        if (dishIds != null && !dishIds.isEmpty()) {
            chosen = resolveChosenDishes(dishIds);
        } else {
            SolveResult[] holder = new SolveResult[1];
            forkJoinPool.submit(() -> holder[0] = solve(tag)).join();
            SolveResult result = holder[0];
            if (result == null || result.best == null) {
                throw new BizException(400, "无法生成满足规则约束的食谱：" + (result == null ? "求解失败" : result.reason));
            }
            chosen = result.best;
        }
        // 自选菜品与自动求解都必须先通过同一套配餐规则。
        ruleEngine.assertOk(ruleEngine.check(tag, chosen));
        BigDecimal totalKcal = ruleEngine.totalKcal(chosen);
        BigDecimal totalCost = ruleEngine.totalCost(chosen);
        String mt = normalizeMealType(mealType);

        Recipe recipe = new Recipe();
        recipe.setRecipeName(tag.getTagName() + "周食谱-" + date);
        recipe.setWeekNo(date.getYear() + "-W" + String.format("%02d", date.get(WeekFields.ISO.weekOfWeekBasedYear())));
        recipe.setMealDate(date);
        recipe.setMealType(mt);
        recipe.setTargetTagId(tagId);
        recipe.setDishIds(chosen.stream().map(d -> String.valueOf(d.getId())).collect(Collectors.joining(",")));
        recipe.setTotalKcal(totalKcal);
        recipe.setTotalCost(totalCost);
        recipe.setStatus(ruleEngine.initialStatus(tag));
        recipeMapper.insert(recipe);
        log.info("食谱生成成功 recipeId={} tagId={} status={} kcal={} cost={}", recipe.getId(), tagId, recipe.getStatus(), totalKcal, totalCost);
        return recipe;
    }

    private String normalizeMealType(String mealType) {
        if (mealType == null || mealType.isBlank()) {
            return "LUNCH";
        }
        String mt = mealType.trim().toUpperCase();
        if (!List.of("BREAKFAST", "LUNCH", "DINNER").contains(mt)) {
            throw new BizException(400, "餐次不合法：" + mealType);
        }
        return mt;
    }

    private List<Dish> resolveChosenDishes(List<Long> dishIds) {
        List<Dish> chosen = new ArrayList<>();
        Set<Long> seen = new java.util.LinkedHashSet<>();
        for (Long id : dishIds) {
            if (id == null || !seen.add(id)) {
                continue;
            }
            Dish dish = dishMapper.selectById(id);
            if (dish == null) {
                throw new BizException(404, "菜品不存在：" + id);
            }
            if (dish.getStatus() == null || dish.getStatus() != 1) {
                throw new BizException(400, "菜品已停用：" + dish.getDishName());
            }
            chosen.add(dish);
        }
        if (chosen.isEmpty()) {
            throw new BizException(400, "请至少选择一个菜品");
        }
        return chosen;
    }

    public List<Recipe> allRecipes() {
        return recipeMapper.selectList(null);
    }

    public List<Recipe> list(String status, LocalDate date) {
        return list(status, date, null, null);
    }

    /** 食谱列表：status 可叠加日期或闭区间 [startDate, endDate] 筛选。 */
    public List<Recipe> list(String status, LocalDate date, LocalDate startDate, LocalDate endDate) {
        if (startDate != null && endDate != null && startDate.isAfter(endDate)) {
            throw new BizException(400, "开始日期不能晚于结束日期");
        }
        LambdaQueryWrapper<Recipe> q = new LambdaQueryWrapper<>();
        if (status != null && !status.isBlank()) {
            q.eq(Recipe::getStatus, status);
        }
        if (date != null) {
            q.eq(Recipe::getMealDate, date);
        }
        if (startDate != null) {
            q.ge(Recipe::getMealDate, startDate);
        }
        if (endDate != null) {
            q.le(Recipe::getMealDate, endDate);
        }
        q.orderByDesc(Recipe::getId);
        List<Recipe> recipes = recipeMapper.selectList(q);
        fillConfirmNames(recipes);
        return recipes;
    }

    public Recipe getRecipe(Long id) {
        Recipe recipe = recipeMapper.selectById(id);
        if (recipe == null) {
            throw new BizException(404, "食谱不存在");
        }
        return recipe;
    }

    /** 智能求解（仅展示候选菜品，不落库）：按健康标签枚举并校验约束。 */
    public List<Long> solve(Long healthTagId) {
        if (healthTagId == null) {
            throw new BizException(400, "健康标签不能为空");
        }
        HealthTag tag = healthTagMapper.selectById(healthTagId);
        if (tag == null) {
            throw new BizException(404, "健康标签不存在");
        }
        SolveResult r = solve(tag);
        if (r == null || r.best == null) {
            return List.of();
        }
        return r.best.stream().map(Dish::getId).collect(Collectors.toList());
    }

    public List<Dish> resolveDishes(Recipe recipe) {
        List<Long> ids = new ArrayList<>();
        if (recipe.getDishIds() != null) {
            for (String s : recipe.getDishIds().split(",")) {
                if (!s.isBlank()) {
                    ids.add(Long.parseLong(s.trim()));
                }
            }
        }
        if (ids.isEmpty()) {
            return List.of();
        }
        List<Dish> out = new ArrayList<>();
        for (Long id : ids) {
            Dish d = dishMapper.selectById(id);
            if (d != null) {
                out.add(d);
            }
        }
        return out;
    }

    /** 营养师确认：必须填写意见；重复确认由数据库乐观锁保护。 */
    @Transactional
    public Recipe confirm(Long id, String opinion, String operatorName) {
        Recipe recipe = getRecipe(id);
        String before = recipe.getStatus();
        String who = operatorName != null && !operatorName.isBlank() ? operatorName : "营养师A";
        if ("PUBLISHED".equals(before)) {
            throw new BizException(400, "食谱已发布，不能再次确认");
        }
        if ("CONFIRMED".equals(before)) {
            throw new BizException(400, "食谱已确认，不能重复确认");
        }
        if (opinion == null || opinion.isBlank()) {
            throw new BizException(400, "请填写营养师确认意见");
        }
        recipe.setStatus("CONFIRMED");
        recipe.setConfirmBy(who);
        recipe.setConfirmOpinion(opinion);
        recipe.setConfirmTime(LocalDateTime.now());
        recipeMapper.updateById(recipe);
        fillConfirmNames(List.of(recipe));
        PendingAuditContext.record(recipe.getId(), "Confirm", before, "CONFIRMED", opinion, who,
                "食谱确认：" + recipe.getRecipeName() + "；意见：" + opinion);
        return recipe;
    }

    /** 确认人账号作为内部标识，接口补充对应姓名；历史数据或账号不存在时回退为原值。 */
    private void fillConfirmNames(List<Recipe> recipes) {
        if (recipes == null || recipes.isEmpty()) {
            return;
        }
        Set<String> usernames = recipes.stream().map(Recipe::getConfirmBy)
                .filter(s -> s != null && !s.isBlank()).collect(Collectors.toSet());
        if (usernames.isEmpty()) {
            return;
        }
        Map<String, String> names = new HashMap<>();
        for (CanteenUser user : userMapper.selectList(new LambdaQueryWrapper<CanteenUser>()
                .in(CanteenUser::getUsername, usernames))) {
            if (user.getUsername() != null && user.getRealName() != null && !user.getRealName().isBlank()) {
                names.put(user.getUsername(), user.getRealName());
            }
        }
        for (Recipe recipe : recipes) {
            String account = recipe.getConfirmBy();
            if (account != null && !account.isBlank()) {
                recipe.setConfirmByName(names.getOrDefault(account, account));
            }
        }
    }

    /** 发布：必须 CONFIRMED 且确认信息完整（特殊人群必须由营养师确认并填写意见）。 */
    @Transactional
    public Recipe publish(Long id, String opinion, String operatorName) {
        Recipe recipe = getRecipe(id);
        String before = recipe.getStatus();
        if ("PUBLISHED".equals(before)) {
            throw new BizException(400, "食谱已发布，请勿重复操作");
        }
        HealthTag tag = recipe.getTargetTagId() == null ? null : healthTagMapper.selectById(recipe.getTargetTagId());
        ruleEngine.assertPublishable(tag, before, recipe.getConfirmBy(), recipe.getConfirmOpinion());
        recipe.setStatus("PUBLISHED");
        recipeMapper.updateById(recipe);
        PendingAuditContext.record(recipe.getId(), "Publish", before, "PUBLISHED",
                opinion != null && !opinion.isBlank() ? opinion : recipe.getConfirmOpinion(), operatorName,
                "食谱发布：" + recipe.getRecipeName() + "；确认人：" + recipe.getConfirmBy() + "；确认意见：" + recipe.getConfirmOpinion());
        return recipe;
    }

    /** 撤回：仅 PUBLISHED 可撤回；撤回后需重新确认才能再次发布。 */
    @Transactional
    public Recipe revoke(Long id, String opinion, String operatorName) {
        Recipe recipe = getRecipe(id);
        String before = recipe.getStatus();
        if (!"PUBLISHED".equals(before)) {
            throw new BizException(400, "仅已发布食谱支持撤回，当前状态：" + before);
        }
        recipe.setStatus("REVOKED");
        recipeMapper.updateById(recipe);
        PendingAuditContext.record(recipe.getId(), "Withdraw", before, "REVOKED",
                opinion != null && !opinion.isBlank() ? opinion : "撤回食谱", operatorName, "食谱撤回：" + recipe.getRecipeName());
        return recipe;
    }

    /** 修改食谱：已发布/已完成不允许修改；修改后重新求解并回到 WAIT_CONFIRM，清空旧确认。 */
    @Transactional
    public Recipe update(Long id, LocalDate mealDate, String opinion, String operatorName) {
        return update(id, mealDate, opinion, operatorName, null, null, null);
    }

    /** 修改食谱（可指定名称、餐次与菜品组合）；未传菜品时按原逻辑重新求解。 */
    @Transactional
    public Recipe update(Long id, LocalDate mealDate, String opinion, String operatorName,
                         String recipeName, String mealType, List<Long> dishIds) {
        Recipe recipe = getRecipe(id);
        String before = recipe.getStatus();
        if ("PUBLISHED".equals(before)) {
            throw new BizException(400, "已发布食谱不允许直接修改，请先撤回");
        }
        if ("COMPLETED".equals(before)) {
            throw new BizException(400, "已完成食谱不允许修改");
        }
        LocalDate date = mealDate != null ? mealDate : recipe.getMealDate();
        HealthTag tag = healthTagMapper.selectById(recipe.getTargetTagId());
        if (tag == null) {
            throw new BizException(404, "健康标签不存在");
        }
        List<Dish> chosen;
        if (dishIds != null && !dishIds.isEmpty()) {
            chosen = resolveChosenDishes(dishIds);
        } else {
            SolveResult[] holder = new SolveResult[1];
            forkJoinPool.submit(() -> holder[0] = solve(tag)).join();
            SolveResult result = holder[0];
            if (result == null || result.best == null) {
                throw new BizException(400, "无法生成满足规则约束的食谱：" + (result == null ? "求解失败" : result.reason));
            }
            chosen = result.best;
        }
        // 修改菜品组合同样必须通过热量、成本及禁忌配餐规则。
        ruleEngine.assertOk(ruleEngine.check(tag, chosen));
        String oldDishes = recipe.getDishIds();
        BigDecimal oldKcal = recipe.getTotalKcal();
        BigDecimal oldCost = recipe.getTotalCost();
        recipe.setMealDate(date);
        recipe.setRecipeName(recipeName != null && !recipeName.isBlank() ? recipeName.trim() : tag.getTagName() + "周食谱-" + date);
        recipe.setWeekNo(date.getYear() + "-W" + String.format("%02d", date.get(WeekFields.ISO.weekOfWeekBasedYear())));
        if (mealType != null && !mealType.isBlank()) {
            recipe.setMealType(normalizeMealType(mealType));
        }
        recipe.setDishIds(chosen.stream().map(d -> String.valueOf(d.getId())).collect(Collectors.joining(",")));
        recipe.setTotalKcal(ruleEngine.totalKcal(chosen));
        recipe.setTotalCost(ruleEngine.totalCost(chosen));
        recipe.setStatus("WAIT_CONFIRM");
        recipe.setConfirmBy("");
        recipe.setConfirmOpinion("");
        recipe.setConfirmTime(null);
        recipeMapper.updateById(recipe);
        PendingAuditContext.record(recipe.getId(), "Update", before, "WAIT_CONFIRM",
                opinion != null && !opinion.isBlank() ? opinion : "修改配餐组合", operatorName,
                "食谱修改：原菜品[" + oldDishes + "] kcal=" + oldKcal + " cost=" + oldCost
                        + " → 新菜品[" + recipe.getDishIds() + "] kcal=" + recipe.getTotalKcal() + " cost=" + recipe.getTotalCost());
        return recipe;
    }

    /** 删除食谱：已存在订单引用的食谱不允许删除；删除前记录审计。 */
    @Transactional
    public void delete(Long id, String operatorName) {
        Recipe recipe = getRecipe(id);
        Long refCount = orderMapper.selectCount(new LambdaQueryWrapper<com.canteen.entity.Order>()
                .eq(com.canteen.entity.Order::getRecipeId, id));
        if (refCount != null && refCount > 0) {
            throw new BizException(400, "该食谱已被 " + refCount + " 个订单引用，不能删除");
        }
        recipeMapper.deleteById(id);
        String who = operatorName != null && !operatorName.isBlank() ? operatorName : "system";
        String detail = "删除食谱：" + recipe.getRecipeName() + "（菜品：" + recipe.getDishIds() + "）";
        PendingAuditContext.record(id, "Delete", recipe.getStatus(), "DELETED", detail, who, detail);
    }

    /** 可用食谱：已发布且目标标签与居民匹配；未指定居民时返回全部已发布。 */
    public List<Recipe> availableRecipes(Long residentId, LocalDate mealDate, String mealType) {
        List<Recipe> published = recipeMapper.selectList(null).stream()
                .filter(r -> "PUBLISHED".equals(r.getStatus())).toList();
        if (residentId == null) {
            return published;
        }
        com.canteen.entity.Resident resident = residentMapper.selectById(residentId);
        if (resident == null) {
            return List.of();
        }
        List<Long> tagIds = ruleEngine.split(resident.getHealthTagIds()).stream().map(Long::parseLong).toList();
        return published.stream().filter(r -> tagIds.contains(r.getTargetTagId())).toList();
    }

    // ==================== 并行双目标求解 ====================

    private static final BigDecimal TIE_WEIGHT = new BigDecimal("0.001");
    private static final BigDecimal BEST_ZERO = new BigDecimal("-1");

    /** 并行双目标求解：外层按首选菜品并行为 ForkJoin 任务，内层枚举剩余组合；先满足禁忌、热量、总营养与成本硬约束，再取 (成本, 热量偏差) 最优。 */
    private SolveResult solve(HealthTag tag) {
        List<Dish> all = new ArrayList<>(dishMapper.selectList(null));
        all.removeIf(d -> d.getStatus() == null || d.getStatus() != 1);
        int n = all.size();
        int k = Math.min(4, n);
        if (k == 0) {
            return SolveResult.fail("没有可用菜品");
        }
        Map<Long, Nutrition> nutrition = new HashMap<>();
        for (Nutrition nu : nutritionMapper.selectList(null)) {
            nutrition.put(nu.getDishId(), nu);
        }
        double minK = tag.getMinKcal() != null ? tag.getMinKcal().doubleValue() : 350;
        double maxK = tag.getMaxKcal() != null ? tag.getMaxKcal().doubleValue() : 800;
        double maxCost = Math.min(tag.getMaxCost() != null ? tag.getMaxCost().doubleValue() : 30.0, 30.0);
        double target = (minK + maxK) / 2.0;

        double[] kcal = new double[n];
        double[] cost = new double[n];
        // [蛋白质, 脂肪, 碳水, 钠, 膳食纤维]；缺失值用 NaN 表示，配置了限制时不能通过。
        double[][] nutrients = new double[5][n];
        boolean[] banned = new boolean[n];
        List<String> forbids = ruleEngine.split(tag.getForbiddenIngredients());
        for (int i = 0; i < n; i++) {
            Dish d = all.get(i);
            Nutrition nu = nutrition.get(d.getId());
            kcal[i] = nutrientValue(nu == null ? null : nu.getKcal());
            nutrients[0][i] = nutrientValue(nu == null ? null : nu.getProtein());
            nutrients[1][i] = nutrientValue(nu == null ? null : nu.getFat());
            nutrients[2][i] = nutrientValue(nu == null ? null : nu.getCarb());
            nutrients[3][i] = nutrientValue(nu == null ? null : nu.getSodium());
            nutrients[4][i] = nutrientValue(nu == null ? null : nu.getFiber());
            cost[i] = d.getUnitCost() == null ? 0 : d.getUnitCost().doubleValue();
            for (String f : forbids) {
                if ((d.getTabooTags() != null && d.getTabooTags().contains(f))
                        || (d.getDishName() != null && d.getDishName().contains(f))
                        || (d.getIngredients() != null && d.getIngredients().contains(f))) {
                    banned[i] = true;
                    break;
                }
            }
        }
        double[] minNutrients = limitOrNone(tag.getMinProtein(), tag.getMinFat(), tag.getMinCarb(), tag.getMinSodium(), tag.getMinFiber());
        double[] maxNutrients = limitOrNone(tag.getMaxProtein(), tag.getMaxFat(), tag.getMaxCarb(), tag.getMaxSodium(), tag.getMaxFiber());
        // 外层按首选菜品并行（ForkJoinPool），内层顺序枚举，最后合并最优解
        List<BranchTask> tasks = new ArrayList<>();
        for (int start = 0; start <= n - k; start++) {
            if (!banned[start]) {
                tasks.add(new BranchTask(start, kcal, cost, nutrients, banned, n, k, minK, maxK, maxCost, target, minNutrients, maxNutrients));
            }
        }
        if (tasks.isEmpty()) {
            return SolveResult.fail("没有满足禁忌约束的候选菜品");
        }
        ForkJoinPool pool = new ForkJoinPool();
        try {
            java.util.concurrent.ForkJoinTask<?>[] submitted = new java.util.concurrent.ForkJoinTask<?>[tasks.size()];
            for (int i = 0; i < tasks.size(); i++) {
                submitted[i] = pool.submit(tasks.get(i));
            }
            for (java.util.concurrent.ForkJoinTask<?> t : submitted) {
                t.join();
            }
        } finally {
            pool.shutdown();
        }
        BigDecimal bestScore = BEST_ZERO;
        int[] bestIdx = null;
        String lastReason = null;
        for (BranchTask t : tasks) {
            if (t.bestIdx != null) {
                if (bestScore.compareTo(BigDecimal.ZERO) < 0 || t.bestScore.compareTo(bestScore) < 0) {
                    bestScore = t.bestScore;
                    bestIdx = t.bestIdx;
                }
            } else if (t.lastReason != null) {
                lastReason = t.lastReason;
            }
        }
        if (bestIdx == null) {
            return SolveResult.fail(lastReason == null ? "无可行组合（禁忌/热量/总营养/成本约束过严）" : lastReason);
        }
        List<Dish> chosen = new ArrayList<>();
        for (int i : bestIdx) {
            chosen.add(all.get(i));
        }
        return new SolveResult(chosen, null);
    }

    private static double nutrientValue(BigDecimal value) {
        return value == null ? Double.NaN : value.doubleValue();
    }

    /** -1 表示该方向不设限。 */
    private static double[] limitOrNone(BigDecimal... values) {
        double[] out = new double[values.length];
        for (int i = 0; i < values.length; i++) {
            out[i] = values[i] == null ? -1 : values[i].doubleValue();
        }
        return out;
    }

    /** 单个首选菜品分支的求解任务：固定首位 start 后枚举剩余 k-1 个菜品。 */
    private final class BranchTask extends java.util.concurrent.RecursiveTask<Object> {
        private final int start;
        private final double[] kcal;
        private final double[] cost;
        private final double[][] nutrients;
        private final boolean[] banned;
        private final int n;
        private final int k;
        private final double minK;
        private final double maxK;
        private final double maxCost;
        private final double target;
        private final double[] minNutrients;
        private final double[] maxNutrients;
        private static final String[] NUTRIENT_NAMES = {"总蛋白质", "总脂肪", "总碳水化合物", "总钠", "总膳食纤维"};
        private static final String[] NUTRIENT_UNITS = {"g", "g", "g", "mg", "g"};
        private BigDecimal bestScore = BEST_ZERO;
        private int[] bestIdx;
        private String lastReason;

        BranchTask(int start, double[] kcal, double[] cost, double[][] nutrients, boolean[] banned, int n, int k,
                   double minK, double maxK, double maxCost, double target, double[] minNutrients, double[] maxNutrients) {
            this.start = start;
            this.kcal = kcal;
            this.cost = cost;
            this.nutrients = nutrients;
            this.banned = banned;
            this.n = n;
            this.k = k;
            this.minK = minK;
            this.maxK = maxK;
            this.maxCost = maxCost;
            this.target = target;
            this.minNutrients = minNutrients;
            this.maxNutrients = maxNutrients;
        }

        @Override
        protected Object compute() {
            int[] idx = new int[k];
            idx[0] = start;
            double[] sum = new double[7];
            sum[0] = kcal[start];
            sum[1] = cost[start];
            for (int j = 0; j < 5; j++) sum[2 + j] = nutrients[j][start];
            enumerate(idx, 1, start + 1, sum);
            return null;
        }

        private void enumerate(int[] idx, int d, int from, double[] sum) {
            if (d == k) {
                if (Double.isNaN(sum[0])) {
                    lastReason = "所选菜品缺少热量数据";
                    return;
                }
                if (sum[0] < minK - 1e-6) {
                    lastReason = "热量低于最低约束：" + sum[0] + " < " + minK;
                    return;
                }
                if (sum[0] > maxK + 1e-6) {
                    lastReason = "热量超过上限：" + sum[0] + " > " + maxK;
                    return;
                }
                if (sum[1] > maxCost + 1e-6) {
                    lastReason = "成本超过约束：" + sum[1] + " > " + maxCost;
                    return;
                }
                for (int j = 0; j < 5; j++) {
                    boolean limited = minNutrients[j] >= 0 || maxNutrients[j] >= 0;
                    if (!limited) continue;
                    if (Double.isNaN(sum[2 + j])) {
                        lastReason = "所选菜品缺少" + NUTRIENT_NAMES[j] + "数据，无法校验限制";
                        return;
                    }
                    if (minNutrients[j] >= 0 && sum[2 + j] < minNutrients[j] - 1e-6) {
                        lastReason = NUTRIENT_NAMES[j] + "低于最低约束：" + sum[2 + j] + NUTRIENT_UNITS[j] + " < " + minNutrients[j] + NUTRIENT_UNITS[j];
                        return;
                    }
                    if (maxNutrients[j] >= 0 && sum[2 + j] > maxNutrients[j] + 1e-6) {
                        lastReason = NUTRIENT_NAMES[j] + "超过上限：" + sum[2 + j] + NUTRIENT_UNITS[j] + " > " + maxNutrients[j] + NUTRIENT_UNITS[j];
                        return;
                    }
                }
                BigDecimal score = BigDecimal.valueOf(sum[1]).setScale(4, RoundingMode.HALF_UP)
                        .add(BigDecimal.valueOf(Math.abs(sum[0] - target)).multiply(TIE_WEIGHT).setScale(4, RoundingMode.HALF_UP));
                if (bestScore.compareTo(BigDecimal.ZERO) < 0 || score.compareTo(bestScore) < 0) {
                    bestScore = score;
                    bestIdx = idx.clone();
                }
                return;
            }
            for (int i = from; i <= n - (k - d); i++) {
                if (banned[i]) {
                    continue;
                }
                idx[d] = i;
                sum[0] += kcal[i];
                sum[1] += cost[i];
                for (int j = 0; j < 5; j++) sum[2 + j] += nutrients[j][i];
                enumerate(idx, d + 1, i + 1, sum);
                sum[0] -= kcal[i];
                sum[1] -= cost[i];
                for (int j = 0; j < 5; j++) sum[2 + j] -= nutrients[j][i];
            }
        }
    }

    private static final class SolveResult {
        final List<Dish> best;
        final String reason;

        SolveResult(List<Dish> best, String reason) {
            this.best = best;
            this.reason = reason;
        }

        static SolveResult fail(String reason) {
            return new SolveResult(null, reason);
        }
    }
}

package com.canteen.service;

import com.canteen.common.BizException;
import com.canteen.common.ExcelUtil;
import com.canteen.entity.Dish;
import com.canteen.entity.HealthTag;
import com.canteen.entity.Nutrition;
import com.canteen.entity.Order;
import com.canteen.entity.Recipe;
import com.canteen.entity.Resident;
import com.canteen.mapper.DishMapper;
import com.canteen.mapper.HealthTagMapper;
import com.canteen.mapper.NutritionMapper;
import com.canteen.mapper.OrderMapper;
import com.canteen.mapper.RecipeMapper;
import com.canteen.mapper.ResidentMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 统计看板：按订单、社区、食谱人群、菜品和当前基础数据统一汇总。
 * 金额口径：订单 amount 为售价；成本按当前食谱 totalCost × 份数估算。
 */
@Service
@RequiredArgsConstructor
public class DashboardStatService {

    private static final List<String> MEAL_CODES = List.of("BREAKFAST", "LUNCH", "DINNER");
    private static final List<String> ORDER_CODES = List.of("CREATED", "PREPARING", "DELIVERING", "DELIVERED", "COMPLETED", "CANCELED");
    private static final List<String> RECIPE_CODES = List.of("DRAFT", "WAIT_CONFIRM", "CONFIRMED", "PUBLISHED", "REVOKED");
    private static final String UNGROUPED = "未分组";
    private static final String UNTAGGED = "未指定";
    private static final String UNCATEGORIZED = "未分类";

    private final OrderMapper orderMapper;
    private final RecipeMapper recipeMapper;
    private final ResidentMapper residentMapper;
    private final DishMapper dishMapper;
    private final HealthTagMapper healthTagMapper;
    private final NutritionMapper nutritionMapper;
    private final ReviewService reviewService;

    public Map<String, Object> dashboard(LocalDate startDate, LocalDate endDate,
                                         String mealType, String orgName, Long healthTagId) {
        if (startDate == null || endDate == null) {
            throw new BizException("统计看板需要完整的开始日期和结束日期");
        }
        if (startDate.isAfter(endDate)) {
            throw new BizException("开始日期不能晚于结束日期");
        }
        if (ChronoUnit.DAYS.between(startDate, endDate) > 3660) {
            throw new BizException("统计看板时间范围不能超过 10 年");
        }

        List<Resident> residents = residentMapper.selectList(null);
        List<Recipe> recipes = recipeMapper.selectList(null);
        List<Dish> dishes = dishMapper.selectList(null);
        List<HealthTag> tags = healthTagMapper.selectList(null);
        List<Nutrition> nutritions = nutritionMapper.selectList(null);
        Map<Long, Resident> residentMap = byId(residents, Resident::getId);
        Map<Long, Recipe> recipeMap = byId(recipes, Recipe::getId);
        Map<Long, Dish> dishMap = byId(dishes, Dish::getId);
        Map<Long, HealthTag> tagMap = byId(tags, HealthTag::getId);
        Map<Long, Nutrition> nutritionMap = new LinkedHashMap<>();
        for (Nutrition n : nutritions) nutritionMap.putIfAbsent(n.getDishId(), n);

        String selectedMeal = upper(mealType);
        String selectedOrg = clean(orgName);
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<Order>()
                .ge(Order::getMealDate, startDate).le(Order::getMealDate, endDate)
                .eq(selectedMeal != null, Order::getMealType, selectedMeal);
        List<Order> matched = orderMapper.selectList(wrapper).stream().filter(o -> {
            if (selectedOrg != null && !selectedOrg.equals(orgGroup(o, residentMap))) return false;
            if (healthTagId != null) {
                Recipe r = recipeMap.get(o.getRecipeId());
                if (r == null || !healthTagId.equals(r.getTargetTagId())) return false;
            }
            return true;
        }).toList();
        List<Order> valid = matched.stream().filter(o -> !"CANCELED".equals(o.getStatus())).toList();

        long totalQuantity = 0;
        long specialQuantity = 0;
        BigDecimal revenue = BigDecimal.ZERO;
        BigDecimal estimatedCost = BigDecimal.ZERO;
        Set<Long> serviceResidents = new HashSet<>();
        Map<LocalDate, Bucket> daily = new LinkedHashMap<>();
        Map<String, Bucket> meals = new LinkedHashMap<>();
        MEAL_CODES.forEach(m -> meals.put(m, new Bucket()));
        for (Order o : valid) {
            long q = qty(o);
            BigDecimal cost = orderCost(o, recipeMap);
            BigDecimal amount = nz(o.getAmount());
            totalQuantity += q;
            revenue = revenue.add(amount);
            estimatedCost = estimatedCost.add(cost);
            if (o.getResidentId() != null) serviceResidents.add(o.getResidentId());
            if (isSpecial(o, residentMap)) specialQuantity += q;
            daily.computeIfAbsent(o.getMealDate(), d -> new Bucket()).add(o, cost);
            meals.computeIfAbsent(mealCode(o), m -> new Bucket()).add(o, cost);
        }
        BigDecimal grossProfit = revenue.subtract(estimatedCost);
        Map<String, Object> overview = new LinkedHashMap<>();
        overview.put("validOrderCount", (long) valid.size());
        overview.put("totalQuantity", totalQuantity);
        overview.put("serviceResidentCount", (long) serviceResidents.size());
        overview.put("revenue", money(revenue));
        overview.put("estimatedCost", money(estimatedCost));
        overview.put("grossProfit", money(grossProfit));
        overview.put("grossMargin", ratio(grossProfit, revenue));
        overview.put("avgOrderAmount", valid.isEmpty() ? money(BigDecimal.ZERO)
                : revenue.divide(BigDecimal.valueOf(valid.size()), 2, RoundingMode.HALF_UP));
        overview.put("specialQuantity", specialQuantity);
        overview.put("specialQuantityRate", rate(specialQuantity, totalQuantity));
        long canceled = matched.stream().filter(o -> "CANCELED".equals(o.getStatus())).count();
        long completed = valid.stream().filter(o -> "COMPLETED".equals(o.getStatus())).count();
        overview.put("canceledOrderCount", canceled);
        overview.put("cancelRate", rate(canceled, matched.size()));
        overview.put("completionRate", rate(completed, valid.size()));

        List<Map<String, Object>> dailyTrend = new ArrayList<>();
        LocalDate d = startDate;
        while (!d.isAfter(endDate)) {
            Bucket b = daily.get(d);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", d.toString());
            row.put("orderCount", b == null ? 0L : b.orderCount);
            row.put("totalQuantity", b == null ? 0L : b.quantity);
            row.put("revenue", money(b == null ? BigDecimal.ZERO : b.revenue));
            dailyTrend.add(row);
            d = d.plusDays(1);
        }

        List<Map<String, Object>> mealDistribution = new ArrayList<>();
        long validQuantityTotal = totalQuantity;
        meals.forEach((code, b) -> mealDistribution.add(bucketRow("mealType", code, "label", mealLabel(code), b, validQuantityTotal, true)));

        Map<String, Bucket> statusBuckets = new LinkedHashMap<>();
        ORDER_CODES.forEach(s -> statusBuckets.put(s, new Bucket()));
        for (Order o : matched) statusBuckets.computeIfAbsent(statusCode(o), s -> new Bucket()).add(o, BigDecimal.ZERO);
        List<Map<String, Object>> statusDistribution = new ArrayList<>();
        statusBuckets.forEach((code, b) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("status", code);
            row.put("label", orderLabel(code));
            row.put("count", b.orderCount);
            row.put("share", rate(b.orderCount, matched.size()));
            statusDistribution.add(row);
        });

        List<Map<String, Object>> communityStats = communityStats(residents, residentMap, valid, selectedOrg);
        List<Map<String, Object>> healthTagStats = healthTagStats(tags, tagMap, valid, recipeMap, totalQuantity);
        Map<String, Object> dishStats = dishStats(valid, recipeMap, dishMap, nutritionMap, totalQuantity);
        Map<String, Object> baseData = baseData(startDate, endDate, residents, recipes, dishes, tags, nutritionMap, selectedMeal, selectedOrg, healthTagId);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("generatedAt", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        result.put("startDate", startDate.toString());
        result.put("endDate", endDate.toString());
        result.put("options", options(residents, tags, residentMap));
        result.put("overview", overview);
        result.put("dailyTrend", dailyTrend);
        result.put("mealDistribution", mealDistribution);
        result.put("statusDistribution", statusDistribution);
        result.put("communityStats", communityStats);
        result.put("healthTagStats", healthTagStats);
        result.put("dishStats", dishStats);
        result.put("baseData", baseData);
        result.put("satisfaction", reviewService.satisfactionStats(valid, residentMap, startDate, endDate));
        return result;
    }

    private List<Map<String, Object>> communityStats(List<Resident> residents, Map<Long, Resident> residentMap,
                                                      List<Order> valid, String selectedOrg) {
        Map<String, CommunityBucket> buckets = new LinkedHashMap<>();
        if (selectedOrg != null) buckets.put(selectedOrg, new CommunityBucket());
        for (Resident r : residents) {
            if (r.getStatus() == null || r.getStatus() != 1) continue;
            String org = orgGroup(r);
            if (selectedOrg != null && !selectedOrg.equals(org)) continue;
            buckets.computeIfAbsent(org, k -> new CommunityBucket()).residentCount++;
        }
        for (Order o : valid) {
            Resident r = residentMap.get(o.getResidentId());
            String org = orgGroup(o, residentMap);
            if (selectedOrg != null && !selectedOrg.equals(org)) continue;
            CommunityBucket b = buckets.computeIfAbsent(org, k -> new CommunityBucket());
            b.add(o, BigDecimal.ZERO);
            if (o.getResidentId() != null) b.orderedResidents.add(o.getResidentId());
            if (isSpecial(o, residentMap)) b.specialQuantity += qty(o);
        }
        List<Map.Entry<String, CommunityBucket>> entries = new ArrayList<>(buckets.entrySet());
        entries.sort(Comparator.<Map.Entry<String, CommunityBucket>>comparingLong(e -> -e.getValue().quantity)
                .thenComparing(e -> e.getKey()));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<String, CommunityBucket> e : entries) {
            CommunityBucket b = e.getValue();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("orgName", e.getKey());
            row.put("residentCount", b.residentCount);
            row.put("orderedResidentCount", (long) b.orderedResidents.size());
            row.put("orderCount", b.orderCount);
            row.put("totalQuantity", b.quantity);
            row.put("revenue", money(b.revenue));
            row.put("specialQuantity", b.specialQuantity);
            rows.add(row);
        }
        return rows;
    }

    private List<Map<String, Object>> healthTagStats(List<HealthTag> tags, Map<Long, HealthTag> tagMap,
                                                      List<Order> valid, Map<Long, Recipe> recipeMap, long totalQuantity) {
        Map<Long, Bucket> buckets = new LinkedHashMap<>();
        for (HealthTag t : tags) buckets.put(t.getId(), new Bucket());
        Bucket untagged = new Bucket();
        for (Order o : valid) {
            Recipe r = recipeMap.get(o.getRecipeId());
            Long tagId = r == null ? null : r.getTargetTagId();
            if (tagId == null) untagged.add(o, BigDecimal.ZERO);
            else buckets.computeIfAbsent(tagId, k -> new Bucket()).add(o, BigDecimal.ZERO);
        }
        List<Map.Entry<Long, Bucket>> entries = new ArrayList<>();
        for (Map.Entry<Long, Bucket> e : buckets.entrySet()) {
            if (e.getValue().orderCount > 0) entries.add(e);
        }
        entries.sort(Comparator.<Map.Entry<Long, Bucket>>comparingLong(e -> -e.getValue().quantity)
                .thenComparing(Map.Entry::getKey));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<Long, Bucket> e : entries) {
            Bucket b = e.getValue();
            HealthTag tag = tagMap.get(e.getKey());
            Map<String, Object> row = bucketRow("tagId", e.getKey(),
                    "tagName", tag == null ? "已删除标签#" + e.getKey() : tag.getTagName(), b, totalQuantity, true);
            rows.add(row);
        }
        if (untagged.orderCount > 0) {
            rows.add(bucketRow("tagId", null, "tagName", UNTAGGED, untagged, totalQuantity, true));
        }
        return rows;
    }

    private Map<String, Object> dishStats(List<Order> valid, Map<Long, Recipe> recipeMap,
                                           Map<Long, Dish> dishMap, Map<Long, Nutrition> nutritionMap,
                                           long totalQuantity) {
        Map<Long, DishBucket> dishBuckets = new LinkedHashMap<>();
        Map<String, Bucket> categoryBuckets = new LinkedHashMap<>();
        BigDecimal[] totals = new BigDecimal[6];
        Arrays.fill(totals, BigDecimal.ZERO);
        long coveredServings = 0;
        for (Order o : valid) {
            long q = qty(o);
            Recipe r = recipeMap.get(o.getRecipeId());
            if (r == null) continue;
            List<Long> ids = parseDishIds(r.getDishIds());
            boolean completeNutrition = !ids.isEmpty();
            BigDecimal[] recipeNutrients = new BigDecimal[6];
            Arrays.fill(recipeNutrients, BigDecimal.ZERO);
            for (Long dishId : ids) {
                Dish d = dishMap.get(dishId);
                String name = d == null ? "已删除菜品#" + dishId : d.getDishName();
                String category = d == null || d.getCategory() == null || d.getCategory().isBlank()
                        ? UNCATEGORIZED : d.getCategory().trim();
                DishBucket db = dishBuckets.computeIfAbsent(dishId, k -> new DishBucket(name, category));
                db.orderCount++;
                db.quantity += q;
                categoryBuckets.computeIfAbsent(category, k -> new Bucket()).quantity += q;
                Nutrition n = nutritionMap.get(dishId);
                if (n == null) {
                    completeNutrition = false;
                } else {
                    recipeNutrients[0] = recipeNutrients[0].add(nz(n.getKcal()));
                    recipeNutrients[1] = recipeNutrients[1].add(nz(n.getProtein()));
                    recipeNutrients[2] = recipeNutrients[2].add(nz(n.getFat()));
                    recipeNutrients[3] = recipeNutrients[3].add(nz(n.getCarb()));
                    recipeNutrients[4] = recipeNutrients[4].add(nz(n.getSodium()));
                    recipeNutrients[5] = recipeNutrients[5].add(nz(n.getFiber()));
                }
            }
            if (completeNutrition) {
                coveredServings += q;
                for (int i = 0; i < totals.length; i++) {
                    totals[i] = totals[i].add(recipeNutrients[i].multiply(BigDecimal.valueOf(q)));
                }
            }
        }
        List<Map.Entry<Long, DishBucket>> dishEntries = new ArrayList<>(dishBuckets.entrySet());
        dishEntries.sort(Comparator.<Map.Entry<Long, DishBucket>>comparingLong(e -> -e.getValue().quantity)
                .thenComparing(e -> e.getKey()));
        List<Map<String, Object>> topDishes = new ArrayList<>();
        for (Map.Entry<Long, DishBucket> e : dishEntries.stream().limit(10).toList()) {
            DishBucket b = e.getValue();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("dishId", e.getKey());
            row.put("dishName", b.name);
            row.put("category", b.category);
            row.put("orderCount", b.orderCount);
            row.put("servings", b.quantity);
            topDishes.add(row);
        }
        List<Map.Entry<String, Bucket>> categoryEntries = new ArrayList<>(categoryBuckets.entrySet());
        categoryEntries.sort(Comparator.<Map.Entry<String, Bucket>>comparingLong(e -> -e.getValue().quantity)
                .thenComparing(Map.Entry::getKey));
        List<Map<String, Object>> categories = new ArrayList<>();
        long dishServingTotal = categoryBuckets.values().stream().mapToLong(b -> b.quantity).sum();
        for (Map.Entry<String, Bucket> e : categoryEntries) {
            Bucket b = e.getValue();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("category", e.getKey());
            row.put("servings", b.quantity);
            row.put("share", rate(b.quantity, dishServingTotal));
            categories.add(row);
        }
        Map<String, Object> nutrition = new LinkedHashMap<>();
        String[] fields = {"kcal", "protein", "fat", "carb", "sodium", "fiber"};
        for (int i = 0; i < fields.length; i++) {
            nutrition.put(fields[i], coveredServings == 0 ? null
                    : totals[i].divide(BigDecimal.valueOf(coveredServings), 2, RoundingMode.HALF_UP));
        }
        nutrition.put("coveredServings", coveredServings);
        nutrition.put("totalServings", totalQuantity);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("topDishes", topDishes);
        result.put("categories", categories);
        result.put("nutrition", nutrition);
        return result;
    }

    private Map<String, Object> baseData(LocalDate startDate, LocalDate endDate, List<Resident> residents,
                                          List<Recipe> recipes, List<Dish> dishes, List<HealthTag> tags,
                                          Map<Long, Nutrition> nutritionMap, String selectedMeal,
                                          String selectedOrg, Long healthTagId) {
        long residentActive = residents.stream().filter(r -> Objects.equals(r.getStatus(), 1)).count();
        long specialResidents = residents.stream().filter(r -> Objects.equals(r.getStatus(), 1)
                && Objects.equals(r.getSpecialPopulation(), 1)).count();
        Set<String> communities = new HashSet<>();
        for (Resident r : residents) {
            if (Objects.equals(r.getStatus(), 1) && r.getOrgName() != null && !r.getOrgName().isBlank()) {
                communities.add(r.getOrgName().trim());
            }
        }
        List<Dish> activeDishes = dishes.stream().filter(d -> Objects.equals(d.getStatus(), 1)).toList();
        Set<String> categories = new HashSet<>();
        long nutritionDishCount = 0;
        for (Dish d : activeDishes) {
            if (d.getCategory() != null && !d.getCategory().isBlank()) categories.add(d.getCategory().trim());
            if (nutritionMap.containsKey(d.getId())) nutritionDishCount++;
        }
        long tagActive = tags.stream().filter(t -> Objects.equals(t.getStatus(), 1)).count();
        Map<String, Object> base = new LinkedHashMap<>();
        base.put("residentTotal", (long) residents.size());
        base.put("residentActive", residentActive);
        base.put("specialResidentCount", specialResidents);
        base.put("communityCount", (long) communities.size());
        base.put("tagTotal", (long) tags.size());
        base.put("tagActive", tagActive);
        base.put("dishTotal", (long) dishes.size());
        base.put("dishActive", (long) activeDishes.size());
        base.put("categoryCount", (long) categories.size());
        base.put("nutritionDishCount", nutritionDishCount);
        base.put("nutritionCoverageRate", rate(nutritionDishCount, activeDishes.size()));
        base.put("recipeTotal", (long) recipes.size());
        Map<String, Long> recipeCounts = new LinkedHashMap<>();
        RECIPE_CODES.forEach(code -> recipeCounts.put(code, 0L));
        for (Recipe r : recipes) {
            recipeCounts.merge(r.getStatus() == null ? "DRAFT" : r.getStatus(), 1L, Long::sum);
        }
        base.put("publishedRecipeCount", recipeCounts.get("PUBLISHED"));
        long recipeTotal = recipes.size();
        List<Map<String, Object>> recipeStatuses = new ArrayList<>();
        recipeCounts.forEach((code, count) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("status", code);
            row.put("label", recipeLabel(code));
            row.put("count", count);
            row.put("share", rate(count, recipeTotal));
            recipeStatuses.add(row);
        });
        base.put("recipeStatuses", recipeStatuses);
        base.put("scope", "当前基础数据快照（不受订单筛选条件影响）");
        Map<String, Object> appliedFilters = new LinkedHashMap<>();
        appliedFilters.put("startDate", startDate.toString());
        appliedFilters.put("endDate", endDate.toString());
        appliedFilters.put("mealType", selectedMeal);
        appliedFilters.put("orgName", selectedOrg);
        appliedFilters.put("healthTagId", healthTagId);
        base.put("filters", appliedFilters);
        return base;
    }

    private Map<String, Object> options(List<Resident> residents, List<HealthTag> tags, Map<Long, Resident> residentMap) {
        Set<String> communities = new LinkedHashSet<>();
        for (Resident r : residents) {
            if (r.getOrgName() != null && !r.getOrgName().isBlank()) communities.add(r.getOrgName().trim());
        }
        if (residents.stream().anyMatch(r -> r.getOrgName() == null || r.getOrgName().isBlank())) {
            communities.add(UNGROUPED);
        }
        List<String> communityList = new ArrayList<>(communities);
        communityList.sort(Comparator.naturalOrder());
        List<Map<String, Object>> tagOptions = new ArrayList<>();
        for (HealthTag t : tags) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", t.getId());
            row.put("tagName", t.getTagName());
            row.put("status", t.getStatus());
            tagOptions.add(row);
        }
        Map<String, Object> options = new LinkedHashMap<>();
        options.put("communities", communityList);
        options.put("tags", tagOptions);
        return options;
    }

    public void exportDashboard(OutputStream out, Map<String, Object> data) {
        Map<String, Object> overview = map(data.get("overview"));
        List<ExcelUtil.Sheet> sheets = new ArrayList<>();
        List<List<Object>> rows = new ArrayList<>();
        rows.add(Arrays.asList("有效订单数（排除已取消）", overview.get("validOrderCount")));
        rows.add(Arrays.asList("有效餐份数", overview.get("totalQuantity")));
        rows.add(Arrays.asList("订餐居民数", overview.get("serviceResidentCount")));
        rows.add(Arrays.asList("销售额（元）", overview.get("revenue")));
        rows.add(Arrays.asList("估算食材成本（元）", overview.get("estimatedCost")));
        rows.add(Arrays.asList("估算毛利（元）", overview.get("grossProfit")));
        rows.add(Arrays.asList("估算毛利率", pct(overview.get("grossMargin"))));
        rows.add(Arrays.asList("平均客单价（元）", overview.get("avgOrderAmount")));
        rows.add(Arrays.asList("特殊人群餐份数", overview.get("specialQuantity")));
        rows.add(Arrays.asList("特殊人群餐占比", pct(overview.get("specialQuantityRate"))));
        rows.add(Arrays.asList("已取消订单数", overview.get("canceledOrderCount")));
        rows.add(Arrays.asList("订单取消率", pct(overview.get("cancelRate"))));
        rows.add(Arrays.asList("订单完成率", pct(overview.get("completionRate"))));
        sheets.add(sheet("核心指标", List.of("指标", "数值"), rows));

        rows = new ArrayList<>();
        for (Map<String, Object> r : list(data.get("dailyTrend"))) {
            rows.add(Arrays.asList(r.get("date"), r.get("orderCount"), r.get("totalQuantity"), r.get("revenue")));
        }
        sheets.add(sheet("每日趋势", List.of("日期", "有效订单数", "有效餐份数", "销售额（元）"), rows));

        rows = new ArrayList<>();
        for (Map<String, Object> r : list(data.get("mealDistribution"))) {
            rows.add(Arrays.asList(r.get("label"), r.get("orderCount"), r.get("totalQuantity"), r.get("revenue"), pct(r.get("share"))));
        }
        sheets.add(sheet("餐次分布", List.of("餐次", "有效订单数", "有效餐份数", "销售额（元）", "份数占比"), rows));

        rows = new ArrayList<>();
        for (Map<String, Object> r : list(data.get("statusDistribution"))) {
            rows.add(Arrays.asList(r.get("label"), r.get("count"), pct(r.get("share"))));
        }
        sheets.add(sheet("订单状态分布", List.of("状态", "订单数（含已取消）", "订单数占比"), rows));

        rows = new ArrayList<>();
        for (Map<String, Object> r : list(data.get("communityStats"))) {
            rows.add(Arrays.asList(r.get("orgName"), r.get("residentCount"), r.get("orderedResidentCount"),
                    r.get("orderCount"), r.get("totalQuantity"), r.get("revenue"), r.get("specialQuantity")));
        }
        sheets.add(sheet("社区统计", List.of("社区", "档案居民数（启用）", "订餐居民数", "有效订单数", "有效餐份数", "销售额（元）", "特殊人群餐份数"), rows));

        rows = new ArrayList<>();
        for (Map<String, Object> r : list(data.get("healthTagStats"))) {
            rows.add(Arrays.asList(r.get("tagName"), r.get("orderCount"), r.get("totalQuantity"), r.get("revenue"), pct(r.get("share"))));
        }
        sheets.add(sheet("人群统计", List.of("食谱适用健康标签", "有效订单数", "有效餐份数", "销售额（元）", "份数占比"), rows));

        Map<String, Object> dishStats = map(data.get("dishStats"));
        rows = new ArrayList<>();
        int rank = 1;
        for (Map<String, Object> r : list(dishStats.get("topDishes"))) {
            rows.add(Arrays.asList(rank++, r.get("dishName"), r.get("category"), r.get("orderCount"), r.get("servings")));
        }
        sheets.add(sheet("热销菜品TOP10", List.of("排名", "菜品", "分类", "出现订单数", "菜品份次"), rows));

        rows = new ArrayList<>();
        for (Map<String, Object> r : list(dishStats.get("categories"))) {
            rows.add(Arrays.asList(r.get("category"), r.get("servings"), pct(r.get("share"))));
        }
        sheets.add(sheet("菜品分类", List.of("菜品分类", "菜品份次", "份次占比"), rows));

        Map<String, Object> nutrition = map(dishStats.get("nutrition"));
        rows = new ArrayList<>();
        rows.add(Arrays.asList("覆盖餐份数（整份食谱营养齐全）", nutrition.get("coveredServings")));
        rows.add(Arrays.asList("全部有效餐份数", nutrition.get("totalServings")));
        rows.add(Arrays.asList("平均热量（kcal/份）", nutrition.get("kcal")));
        rows.add(Arrays.asList("平均蛋白质（g/份）", nutrition.get("protein")));
        rows.add(Arrays.asList("平均脂肪（g/份）", nutrition.get("fat")));
        rows.add(Arrays.asList("平均碳水（g/份）", nutrition.get("carb")));
        rows.add(Arrays.asList("平均钠（mg/份）", nutrition.get("sodium")));
        rows.add(Arrays.asList("平均膳食纤维（g/份）", nutrition.get("fiber")));
        sheets.add(sheet("营养概览", List.of("指标", "数值"), rows));

        sheets.addAll(reviewService.satisfactionSheets(map(data.get("satisfaction"))));

        Map<String, Object> base = map(data.get("baseData"));
        rows = new ArrayList<>();
        rows.add(Arrays.asList("居民档案总数", base.get("residentTotal")));
        rows.add(Arrays.asList("启用居民数", base.get("residentActive")));
        rows.add(Arrays.asList("特殊人群居民数", base.get("specialResidentCount")));
        rows.add(Arrays.asList("覆盖社区数", base.get("communityCount")));
        rows.add(Arrays.asList("健康标签总数", base.get("tagTotal")));
        rows.add(Arrays.asList("启用健康标签数", base.get("tagActive")));
        rows.add(Arrays.asList("菜品总数", base.get("dishTotal")));
        rows.add(Arrays.asList("启用菜品数", base.get("dishActive")));
        rows.add(Arrays.asList("菜品分类数", base.get("categoryCount")));
        rows.add(Arrays.asList("已录营养成分的启用菜品数", base.get("nutritionDishCount")));
        rows.add(Arrays.asList("营养完整率", pct(base.get("nutritionCoverageRate"))));
        rows.add(Arrays.asList("食谱总数", base.get("recipeTotal")));
        rows.add(Arrays.asList("已发布食谱数", base.get("publishedRecipeCount")));
        for (Map<String, Object> r : list(base.get("recipeStatuses"))) {
            rows.add(Arrays.asList("食谱状态-" + r.get("label"), r.get("count")));
        }
        sheets.add(sheet("基础数据概览", List.of("指标", "数值"), rows));
        ExcelUtil.writeSheets(out, sheets);
    }

    private static ExcelUtil.Sheet sheet(String name, List<String> header, List<List<Object>> rows) {
        return new ExcelUtil.Sheet(name, header, rows);
    }

    private static String pct(Object value) {
        if (!(value instanceof Number n)) return "0.00%";
        return String.format(Locale.ROOT, "%.2f%%", n.doubleValue() * 100);
    }

    private static Map<String, Object> bucketRow(String idKey, Object id, String nameKey, String name,
                                                  Bucket b, long totalQuantity, boolean includeCost) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put(idKey, id);
        row.put(nameKey, name);
        row.put("orderCount", b.orderCount);
        row.put("totalQuantity", b.quantity);
        row.put("revenue", money(b.revenue));
        row.put("share", rate(b.quantity, totalQuantity));
        return row;
    }

    private static List<Long> parseDishIds(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        for (String token : raw.split("[,，、;；\\s]+")) {
            if (token.isBlank()) continue;
            try {
                ids.add(Long.parseLong(token.trim()));
            } catch (NumberFormatException ignored) {
                // 历史异常数据中的非数字片段不影响看板其他统计
            }
        }
        return new ArrayList<>(ids);
    }

    private static <T> Map<Long, T> byId(List<T> items, java.util.function.Function<T, Long> idGetter) {
        Map<Long, T> map = new LinkedHashMap<>();
        for (T item : items) {
            Long id = idGetter.apply(item);
            if (id != null) map.put(id, item);
        }
        return map;
    }

    private static String orgGroup(Order o, Map<Long, Resident> residentMap) {
        Resident r = residentMap.get(o.getResidentId());
        return r == null ? UNGROUPED : orgGroup(r);
    }

    private static String orgGroup(Resident r) {
        return r.getOrgName() == null || r.getOrgName().isBlank() ? UNGROUPED : r.getOrgName().trim();
    }

    private static boolean isSpecial(Order o, Map<Long, Resident> residentMap) {
        Resident r = residentMap.get(o.getResidentId());
        return r != null && Objects.equals(r.getSpecialPopulation(), 1);
    }

    private static BigDecimal orderCost(Order o, Map<Long, Recipe> recipeMap) {
        Recipe r = recipeMap.get(o.getRecipeId());
        if (r == null || r.getTotalCost() == null) return BigDecimal.ZERO;
        return r.getTotalCost().multiply(BigDecimal.valueOf(qty(o)));
    }

    private static long qty(Order o) {
        return o.getQuantity() == null ? 0L : o.getQuantity();
    }

    private static String clean(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String upper(String s) {
        String v = clean(s);
        return v == null ? null : v.toUpperCase(Locale.ROOT);
    }

    private static String mealCode(Order o) {
        return o.getMealType() == null ? "UNKNOWN" : o.getMealType();
    }

    private static String statusCode(Order o) {
        return o.getStatus() == null ? "UNKNOWN" : o.getStatus();
    }

    private static String mealLabel(String code) {
        return switch (code) {
            case "BREAKFAST" -> "早餐";
            case "LUNCH" -> "午餐";
            case "DINNER" -> "晚餐";
            default -> code;
        };
    }

    private static String orderLabel(String code) {
        return switch (code) {
            case "CREATED" -> "已创建";
            case "PREPARING" -> "备餐中";
            case "DELIVERING" -> "配送中";
            case "DELIVERED" -> "已送达";
            case "COMPLETED" -> "已完成";
            case "CANCELED" -> "已取消";
            default -> code;
        };
    }

    private static String recipeLabel(String code) {
        return switch (code) {
            case "DRAFT" -> "草稿";
            case "WAIT_CONFIRM" -> "待确认";
            case "CONFIRMED" -> "已确认";
            case "PUBLISHED" -> "已发布";
            case "REVOKED" -> "已撤回";
            default -> code;
        };
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static BigDecimal money(BigDecimal v) {
        return (v == null ? BigDecimal.ZERO : v).setScale(2, RoundingMode.HALF_UP);
    }

    private static double rate(long part, long total) {
        return total == 0 ? 0d : round4((double) part / total);
    }

    private static double ratio(BigDecimal part, BigDecimal total) {
        if (total == null || total.signum() == 0) return 0d;
        return round4(part.doubleValue() / total.doubleValue());
    }

    private static double round4(double value) {
        return Math.round(value * 10000d) / 10000d;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Object value) {
        return (List<Map<String, Object>>) value;
    }

    private static class Bucket {
        long orderCount;
        long quantity;
        BigDecimal revenue = BigDecimal.ZERO;

        void add(Order o, BigDecimal cost) {
            orderCount++;
            quantity += qty(o);
            revenue = revenue.add(nz(o.getAmount()));
        }
    }

    private static class CommunityBucket extends Bucket {
        long residentCount;
        final Set<Long> orderedResidents = new HashSet<>();
        long specialQuantity;
    }

    private static class DishBucket extends Bucket {
        final String name;
        final String category;

        DishBucket(String name, String category) {
            this.name = name;
            this.category = category;
        }
    }
}

package com.canteen.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.canteen.common.BizException;
import com.canteen.entity.HealthTag;
import com.canteen.entity.Recipe;
import com.canteen.mapper.HealthTagMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

// [AI-FEATURE-BEGIN]
/**
 * AI 辅助配餐：先按每个启用健康标签分别给出首选候选，不写数据库；
 * 人工勾选后，只为选中的候选生成 WAIT_CONFIRM 食谱，任一份失败时整批回滚。
 */
@Service
@RequiredArgsConstructor
public class AiRecipeService {

    private final AiService aiService;
    private final HealthTagMapper healthTagMapper;
    private final DietPlanService dietPlanService;

    /** 只读候选：每个启用健康标签返回 AI 排名第一的合规组合，并标记同日期餐次是否已有食谱。 */
    public Map<String, Object> candidates(Map<String, Object> payload) {
        Map<String, Object> body = payload == null ? Map.of() : payload;
        LocalDate date = parseDate(body.get("date"));
        String mealType = normalizeMealType(body.get("mealType"));
        int maxDishes = parseMaxDishes(body.get("maxDishes"));
        List<HealthTag> tags = enabledTags();
        Set<Long> occupiedTagIds = occupiedTagIds(tags, date, mealType);

        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, Object> firstRecommendation = null;
        int availableCount = 0;
        for (HealthTag tag : tags) {
            Map<String, Object> recommendation = recommendationFor(tag, maxDishes);
            Map<String, Object> top = topItem(recommendation, tag);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("tagId", tag.getId());
            row.put("tagCode", tag.getTagCode());
            row.put("tagName", tag.getTagName());
            row.put("recommendation", top);
            row.put("eligibleCount", recommendation.get("eligibleCount"));
            if (top == null) {
                row.put("unavailable", true);
                row.put("unavailableReason", "当前标签配置的总营养、热量、成本或禁忌约束下，没有满足全部硬规则的3或4菜组合，请调整阈值或选择其他标签。");
            } else {
                availableCount++;
                if (firstRecommendation == null) {
                    firstRecommendation = recommendation;
                }
            }
            row.put("existing", occupiedTagIds.contains(tag.getId()));
            rows.add(row);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("count", rows.size());
        result.put("availableCount", availableCount);
        result.put("unavailableCount", rows.size() - availableCount);
        result.put("date", date.toString());
        result.put("mealType", mealType);
        result.put("maxDishes", maxDishes);
        result.put("candidates", rows);
        result.put("occupiedTagIds", occupiedTagIds);
        if (firstRecommendation != null) {
            result.put("metrics", firstRecommendation.get("metrics"));
            result.put("modelNote", firstRecommendation.get("modelNote"));
            result.put("hardRule", firstRecommendation.get("hardRule"));
            result.put("disclaimer", firstRecommendation.get("disclaimer"));
            result.put("explanation", "每个健康标签展示模型排名第一的合规搭配；获取候选不写入数据库，只有人工勾选并确认后才生成待确认食谱，仍需按原流程确认与发布。");
        }
        result.put("message", "已检查 " + rows.size() + " 个启用健康标签，其中 " + availableCount + " 个有合规AI候选"
                + (availableCount < rows.size() ? "，" + (rows.size() - availableCount) + " 个在当前阈值下没有合法的3或4菜组合" : "")
                + "。获取候选尚未写入任何食谱，请逐项勾选后确认生成。");
        return result;
    }

    /** 人工确认后落库：只处理 tagIds 中选中的启用健康标签。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> generateSelected(Map<String, Object> payload) {
        Map<String, Object> body = payload == null ? Map.of() : payload;
        LocalDate date = parseDate(body.get("date"));
        String mealType = normalizeMealType(body.get("mealType"));
        int maxDishes = parseMaxDishes(body.get("maxDishes"));
        List<Long> selectedIds = parseTagIds(body.get("tagIds"));

        List<HealthTag> tags = enabledTags();
        Map<Long, HealthTag> byId = tags.stream().collect(Collectors.toMap(HealthTag::getId, t -> t));
        List<HealthTag> selected = new ArrayList<>();
        for (Long tagId : selectedIds) {
            HealthTag tag = byId.get(tagId);
            if (tag == null) {
                throw new BizException(400, "所选健康标签不存在或已停用：" + tagId);
            }
            selected.add(tag);
        }
        if (selected.isEmpty()) {
            throw new BizException(400, "请至少选择一个要生成食谱的健康标签");
        }

        Set<Long> occupiedTagIds = occupiedTagIds(tags, date, mealType);
        List<String> occupiedNames = selected.stream().filter(t -> occupiedTagIds.contains(t.getId()))
                .map(HealthTag::getTagName).collect(Collectors.toList());
        if (!occupiedNames.isEmpty()) {
            String mealLabel = Map.of("BREAKFAST", "早餐", "LUNCH", "午餐", "DINNER", "晚餐").getOrDefault(mealType, mealType);
            throw new BizException(409, date + " " + mealLabel + "已有以下健康标签的食谱：" + String.join("、", occupiedNames)
                    + "。请取消勾选这些标签，或先在列表中删除原食谱后再生成。");
        }

        List<Map<String, Object>> generated = new ArrayList<>();
        for (HealthTag tag : selected) {
            Map<String, Object> recommendation = recommendationFor(tag, maxDishes);
            Map<String, Object> top = topItem(recommendation, tag);
            if (top == null) {
                throw new BizException(400, "健康标签「" + tag.getTagName() + "」在当前总营养、热量、成本或禁忌约束下没有合法的3或4菜组合，无法生成，请调整阈值或取消勾选该标签");
            }
            List<Long> dishIds = toDishIds(top.get("dishIds"));
            if (dishIds.isEmpty()) {
                throw new BizException(502, "健康标签「" + tag.getTagName() + "」的AI推荐缺少菜品明细");
            }
            Recipe recipe;
            try {
                // 复用现有生成服务：再次执行硬规则校验，只写入 WAIT_CONFIRM 待确认状态，不自动确认或发布。
                recipe = dietPlanService.generate(tag.getId(), date, mealType, dishIds);
            } catch (BizException e) {
                throw new BizException(e.getCode(), "健康标签「" + tag.getTagName() + "」生成失败：" + e.getMessage());
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("tagId", tag.getId());
            item.put("tagCode", tag.getTagCode());
            item.put("tagName", tag.getTagName());
            item.put("recipe", recipe);
            item.put("recommendation", top);
            generated.add(item);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("count", generated.size());
        result.put("date", date.toString());
        result.put("mealType", mealType);
        result.put("maxDishes", maxDishes);
        result.put("recipes", generated);
        result.put("message", "已为所选的 " + generated.size() + " 个健康标签生成食谱，均为待确认状态，未自动确认或发布");
        return result;
    }

    private List<HealthTag> enabledTags() {
        List<HealthTag> tags = healthTagMapper.selectList(new LambdaQueryWrapper<HealthTag>()
                .eq(HealthTag::getStatus, 1)
                .orderByAsc(HealthTag::getId));
        if (tags.isEmpty()) {
            throw new BizException(400, "没有启用的健康标签，无法进行AI配餐");
        }
        return tags;
    }

    private Set<Long> occupiedTagIds(List<HealthTag> tags, LocalDate date, String mealType) {
        Set<Long> tagIds = tags.stream().map(HealthTag::getId).collect(Collectors.toSet());
        return dietPlanService.list(null, date).stream()
                .filter(r -> mealType.equals(r.getMealType()) && r.getTargetTagId() != null && tagIds.contains(r.getTargetTagId()))
                .map(Recipe::getTargetTagId).collect(Collectors.toSet());
    }

    private Map<String, Object> recommendationFor(HealthTag tag, int maxDishes) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("healthTagId", tag.getId());
        request.put("maxDishes", maxDishes);
        request.put("page", 1);
        request.put("pageSize", 1);
        return aiService.recommend(request);
    }

    private Map<String, Object> topItem(Map<String, Object> recommendation, HealthTag tag) {
        List<?> results = recommendation.get("results") instanceof List<?> list ? list : List.of();
        if (results.isEmpty() || !(results.get(0) instanceof Map<?, ?> raw)) {
            return null;
        }
        Map<String, Object> top = new LinkedHashMap<>();
        raw.forEach((key, value) -> top.put(String.valueOf(key), value));
        return top;
    }

    private List<Long> parseTagIds(Object raw) {
        if (!(raw instanceof List<?> list)) {
            throw new BizException(400, "请至少选择一个要生成食谱的健康标签");
        }
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        for (Object value : list) {
            if (value instanceof Number n) {
                ids.add(n.longValue());
            } else if (value != null && !String.valueOf(value).isBlank()) {
                try {
                    ids.add(Long.parseLong(String.valueOf(value).trim()));
                } catch (NumberFormatException e) {
                    throw new BizException(400, "所选健康标签ID格式不正确");
                }
            }
        }
        return new ArrayList<>(ids);
    }

    private LocalDate parseDate(Object raw) {
        if (raw == null || String.valueOf(raw).isBlank()) {
            return LocalDate.now();
        }
        try {
            return LocalDate.parse(String.valueOf(raw).trim());
        } catch (Exception e) {
            throw new BizException(400, "生成日期格式不正确，应为 yyyy-MM-dd");
        }
    }

    private String normalizeMealType(Object raw) {
        if (raw == null || String.valueOf(raw).isBlank()) {
            return "LUNCH";
        }
        String mealType = String.valueOf(raw).trim().toUpperCase(Locale.ROOT);
        if (!List.of("BREAKFAST", "LUNCH", "DINNER").contains(mealType)) {
            throw new BizException(400, "餐次不合法，仅支持 BREAKFAST、LUNCH、DINNER");
        }
        return mealType;
    }

    private int parseMaxDishes(Object raw) {
        if (raw == null || String.valueOf(raw).isBlank()) {
            return 4;
        }
        try {
            int value = raw instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(raw).trim());
            return Math.max(3, Math.min(4, value));
        } catch (Exception e) {
            throw new BizException(400, "最多菜品数应为 3 或 4");
        }
    }

    private List<Long> toDishIds(Object raw) {
        List<Long> ids = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object value : list) {
                if (value instanceof Number n) {
                    ids.add(n.longValue());
                } else if (value != null && !String.valueOf(value).isBlank()) {
                    try {
                        ids.add(Long.parseLong(String.valueOf(value).trim()));
                    } catch (NumberFormatException e) {
                        throw new BizException(502, "AI推荐中的菜品ID格式不正确");
                    }
                }
            }
        }
        return ids;
    }
}
// [AI-FEATURE-END]

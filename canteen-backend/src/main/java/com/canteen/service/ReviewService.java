package com.canteen.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.canteen.common.BizException;
import com.canteen.common.ExcelUtil;
import com.canteen.common.PendingAuditContext;
import com.canteen.dto.ReviewFollowupReq;
import com.canteen.dto.ReviewSubmitReq;
import com.canteen.entity.MealReview;
import com.canteen.entity.MealReviewFollowup;
import com.canteen.entity.Order;
import com.canteen.entity.Resident;
import com.canteen.mapper.MealReviewFollowupMapper;
import com.canteen.mapper.MealReviewMapper;
import com.canteen.mapper.OrderMapper;
import com.canteen.mapper.ResidentMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 订单满意度评价：居民评价截止前提交一次；差评由管理员追加回访记录并推进处理状态，
 * 原始评分、分项、标签、文字和匿名选择永不修改。看板与列表对匿名评价隐藏居民身份。
 */
@Service
@RequiredArgsConstructor
public class ReviewService {

    private static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final List<String> POSITIVE_TAGS = List.of("TASTE_GOOD", "PORTION_GOOD", "TEMP_GOOD",
            "DELIVERY_FAST", "NUTRITIOUS", "PACKAGING_GOOD");
    private static final List<String> NEGATIVE_TAGS = List.of("TOO_SALTY", "TOO_OILY", "TOO_BLAND",
            "TOO_LITTLE", "NOT_HOT", "SLOW_DELIVERY", "TOO_HARD");
    private static final Map<String, String> TAG_LABELS = Map.ofEntries(
            Map.entry("TASTE_GOOD", "味道好"), Map.entry("PORTION_GOOD", "分量足"),
            Map.entry("TEMP_GOOD", "温度刚好"), Map.entry("DELIVERY_FAST", "送餐快"),
            Map.entry("NUTRITIOUS", "营养均衡"), Map.entry("PACKAGING_GOOD", "包装好"),
            Map.entry("TOO_SALTY", "偏咸"), Map.entry("TOO_OILY", "偏油"),
            Map.entry("TOO_BLAND", "偏淡"), Map.entry("TOO_LITTLE", "分量少"),
            Map.entry("NOT_HOT", "温度不够"), Map.entry("SLOW_DELIVERY", "送餐慢"),
            Map.entry("TOO_HARD", "太硬"));
    private static final List<String> FOLLOWUP_TYPES = List.of("PHONE", "AFTER_SALES", "ON_SITE", "OTHER");

    private final MealReviewMapper reviewMapper;
    private final MealReviewFollowupMapper followupMapper;
    private final OrderMapper orderMapper;
    private final ResidentMapper residentMapper;

    public Map<String, Object> options() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("subScores", List.of(
                dim("tasteScore", "口味"), dim("portionScore", "分量"),
                dim("freshnessScore", "温度/新鲜度"), dim("serviceScore", "配送/服务")));
        List<Map<String, Object>> tags = new ArrayList<>();
        for (String code : POSITIVE_TAGS) tags.add(tagOption(code, "POSITIVE", "好评标签"));
        for (String code : NEGATIVE_TAGS) tags.add(tagOption(code, "NEGATIVE", "待改进标签"));
        out.put("tags", tags);
        out.put("scoreLabels", List.of("", "很不满意", "不满意", "一般", "满意", "非常满意"));
        out.put("handlingStatuses", List.of(
                option("PENDING", "待处理"), option("IN_PROGRESS", "跟进中"),
                option("RESOLVED", "已处理"), option("CLOSED", "无需处理")));
        out.put("followUpTypes", List.of(
                option("PHONE", "电话回访"), option("AFTER_SALES", "售后处理"),
                option("ON_SITE", "现场沟通"), option("OTHER", "其他")));
        return out;
    }

    private static Map<String, Object> dim(String key, String label) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("key", key);
        m.put("label", label);
        return m;
    }

    private static Map<String, Object> option(String code, String label) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("label", label);
        return m;
    }

    private static Map<String, Object> tagOption(String code, String sentiment, String typeLabel) {
        Map<String, Object> m = option(code, TAG_LABELS.get(code));
        m.put("sentiment", sentiment);
        m.put("typeLabel", typeLabel);
        return m;
    }

    /** 居民提交评价。服务端再次校验订单归属、状态、截止时间、倒计时与唯一性，不能绕过前端限制。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> submit(ReviewSubmitReq req, Long accountId, Long ownResidentId, String username) {
        if (req == null || req.getOrderId() == null) throw new BizException(400, "订单不能为空");
        if (ownResidentId == null) throw new BizException(403, "当前账号未关联居民档案，不能提交评价");
        Order order = orderMapper.selectById(req.getOrderId());
        if (order == null) throw new BizException(404, "订单不存在");
        if (!Objects.equals(order.getResidentId(), ownResidentId)) {
            throw new BizException(403, "仅可评价本人的订单");
        }
        if (!Set.of("DELIVERED", "COMPLETED").contains(order.getStatus())) {
            throw new BizException(400, "仅已送达或已完成的订单可以评价");
        }
        if (order.getReviewDeadline() == null) {
            throw new BizException(400, "该订单为历史订单，评价入口未开放");
        }
        LocalDateTime now = LocalDateTime.now();
        if (now.isAfter(order.getReviewDeadline())) {
            throw new BizException(400, "评价已超过7天有效期（截止 " + DT.format(order.getReviewDeadline()) + "），入口已关闭");
        }
        MealReview existing = reviewMapper.selectOne(new LambdaQueryWrapper<MealReview>()
                .eq(MealReview::getOrderId, order.getId()));
        if (existing != null) throw new BizException(409, "该订单已评价，一单只能评价一次");
        Integer overall = requiredScore(req.getOverallScore(), "总体满意度");
        Integer taste = optionalScore(req.getTasteScore(), "口味");
        Integer portion = optionalScore(req.getPortionScore(), "分量");
        Integer freshness = optionalScore(req.getFreshnessScore(), "温度/新鲜度");
        Integer service = optionalScore(req.getServiceScore(), "配送/服务");
        String comment = req.getComment() == null ? "" : req.getComment().trim();
        if (comment.length() > 500) throw new BizException(400, "文字反馈不能超过500字");
        Set<String> selected = new LinkedHashSet<>();
        if (req.getTags() != null) {
            for (String raw : req.getTags()) {
                if (raw == null || raw.isBlank()) continue;
                String code = raw.trim();
                if (!TAG_LABELS.containsKey(code)) throw new BizException(400, "包含无效的快捷标签：" + code);
                selected.add(code);
            }
        }
        if (selected.size() > 10) throw new BizException(400, "快捷标签最多选择10个");
        int negative = overall <= 2 ? 1 : 0;
        int anonymous = Boolean.TRUE.equals(req.getAnonymous()) ? 1 : 0;
        MealReview review = new MealReview();
        review.setOrderId(order.getId());
        review.setResidentId(order.getResidentId());
        review.setUserId(accountId);
        review.setOverallScore(overall);
        review.setTasteScore(taste);
        review.setPortionScore(portion);
        review.setFreshnessScore(freshness);
        review.setServiceScore(service);
        review.setTagCodes(String.join(",", selected));
        review.setFeedback(comment);
        review.setAnonymous(anonymous);
        review.setNegative(negative);
        review.setHandlingStatus(negative == 1 ? "PENDING" : "NONE");
        review.setCreatedAt(now);
        review.setUpdatedAt(now);
        try {
            reviewMapper.insert(review);
        } catch (DuplicateKeyException dup) {
            throw new BizException(409, "该订单已评价，一单只能评价一次");
        }
        // 兼容旧满意度字段：同步显示总体星级，详细数据以本表原始评价为准。
        order.setSatisfaction(overall);
        if (orderMapper.updateById(order) == 0) {
            throw new BizException(409, "订单状态已发生变化，请刷新后重试");
        }
        PendingAuditContext.record(review.getId(), "SubmitReview", "", review.getHandlingStatus(),
                "提交评价：总体" + overall + "星", username,
                "订单=" + order.getOrderNo() + "，总体=" + overall + "星，差评=" + (negative == 1 ? "是" : "否")
                        + "，匿名=" + (anonymous == 1 ? "是" : "否"));
        return residentView(review);
    }

    /** 居民查看本人提交过的评价（不含管理端内部跟进备注）。 */
    public List<Map<String, Object>> mine(Long residentId) {
        if (residentId == null) return List.of();
        return reviewMapper.selectList(new LambdaQueryWrapper<MealReview>()
                        .eq(MealReview::getResidentId, residentId).orderByDesc(MealReview::getId))
                .stream().map(this::residentView).toList();
    }

    /** 给居民订单列表补充评价入口状态（ELIGIBLE/REVIEWED/EXPIRED/CLOSED/NOT_ELIGIBLE）。 */
    public List<Order> decorateForResident(List<Order> orders, Long residentId) {
        if (orders == null || orders.isEmpty() || residentId == null) return orders;
        Map<Long, MealReview> byOrder = reviewMapper.selectList(new LambdaQueryWrapper<MealReview>()
                        .eq(MealReview::getResidentId, residentId)
                        .in(MealReview::getOrderId, orders.stream().map(Order::getId).toList()))
                .stream().collect(Collectors.toMap(MealReview::getOrderId, r -> r, (a, b) -> a));
        LocalDateTime now = LocalDateTime.now();
        for (Order order : orders) {
            MealReview r = byOrder.get(order.getId());
            if (r != null) {
                order.setReviewId(r.getId());
                order.setReviewState("REVIEWED");
                order.setReviewDisabledReason("");
            } else if (Set.of("DELIVERED", "COMPLETED").contains(order.getStatus())) {
                if (order.getReviewDeadline() == null) {
                    order.setReviewState("CLOSED");
                    order.setReviewDisabledReason("历史订单评价入口未开放");
                } else if (now.isAfter(order.getReviewDeadline())) {
                    order.setReviewState("EXPIRED");
                    order.setReviewDisabledReason("评价已超过7天有效期，入口已关闭");
                } else {
                    order.setReviewState("ELIGIBLE");
                    order.setReviewDisabledReason("");
                }
            } else {
                order.setReviewState("NOT_ELIGIBLE");
                order.setReviewDisabledReason("");
            }
        }
        return orders;
    }

    private Map<String, Object> residentView(MealReview r) {
        Map<String, Object> m = baseView(r);
        m.put("handlingStatusLabel", statusLabel(r.getHandlingStatus()));
        return m;
    }

    private Map<String, Object> baseView(MealReview r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.getId());
        m.put("orderId", r.getOrderId());
        m.put("overallScore", r.getOverallScore());
        m.put("tasteScore", r.getTasteScore());
        m.put("portionScore", r.getPortionScore());
        m.put("freshnessScore", r.getFreshnessScore());
        m.put("serviceScore", r.getServiceScore());
        m.put("tags", tagsView(r.getTagCodes()));
        m.put("comment", r.getFeedback() == null ? "" : r.getFeedback());
        m.put("anonymous", r.getAnonymous() != null && r.getAnonymous() == 1);
        m.put("negative", r.getNegative() != null && r.getNegative() == 1);
        m.put("handlingStatus", r.getHandlingStatus());
        m.put("createdAt", r.getCreatedAt() == null ? null : DT.format(r.getCreatedAt()));
        return m;
    }

    /** 管理端：评价列表，支持状态/差评/匿名/评分/标签/评价日期/关键词筛选与分页。 */
    public Map<String, Object> list(Integer page, Integer size, LocalDate startDate, LocalDate endDate,
                                    Integer score, String handlingStatus, Boolean negativeOnly, Boolean anonymous,
                                    String tag, String keyword) {
        int p = page == null ? 1 : page;
        int s = size == null ? 10 : size;
        if (p < 1) throw new BizException(400, "页码必须大于0");
        if (s < 1 || s > 100) throw new BizException(400, "每页条数需在1到100之间");
        if (startDate != null && endDate != null && startDate.isAfter(endDate)) {
            throw new BizException(400, "开始日期不能晚于结束日期");
        }
        if (score != null && (score < 1 || score > 5)) throw new BizException(400, "评分只能是1到5");
        List<Order> orders = orderMapper.selectList(null);
        List<Resident> residents = residentMapper.selectList(null);
        Map<Long, Order> orderMap = orders.stream().filter(o -> o.getId() != null)
                .collect(Collectors.toMap(Order::getId, o -> o, (a, b) -> a));
        Map<Long, Resident> residentMap = residents.stream().filter(r -> r.getId() != null)
                .collect(Collectors.toMap(Resident::getId, r -> r, (a, b) -> a));
        List<MealReview> all = reviewMapper.selectList(new LambdaQueryWrapper<MealReview>().orderByDesc(MealReview::getId));
        Map<Long, List<MealReviewFollowup>> followups = all.isEmpty() ? Map.of()
                : followupMapper.selectList(new LambdaQueryWrapper<MealReviewFollowup>()
                        .in(MealReviewFollowup::getReviewId, all.stream().map(MealReview::getId).toList())
                        .orderByAsc(MealReviewFollowup::getId))
                .stream().collect(Collectors.groupingBy(MealReviewFollowup::getReviewId));
        Map<String, Long> statusCounts = new LinkedHashMap<>();
        long pending = 0, inProgress = 0, resolved = 0, closed = 0, negativeTotal = 0;
        for (MealReview r : all) {
            if (r.getNegative() != null && r.getNegative() == 1) negativeTotal++;
            switch (String.valueOf(r.getHandlingStatus())) {
                case "PENDING" -> pending++;
                case "IN_PROGRESS" -> inProgress++;
                case "RESOLVED" -> resolved++;
                case "CLOSED" -> closed++;
                default -> { }
            }
        }
        statusCounts.put("pending", pending);
        statusCounts.put("inProgress", inProgress);
        statusCounts.put("resolved", resolved);
        statusCounts.put("closed", closed);
        statusCounts.put("negative", negativeTotal);

        String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        List<MealReview> filtered = new ArrayList<>();
        for (MealReview r : all) {
            if (startDate != null && (r.getCreatedAt() == null || r.getCreatedAt().toLocalDate().isBefore(startDate))) continue;
            if (endDate != null && (r.getCreatedAt() == null || r.getCreatedAt().toLocalDate().isAfter(endDate))) continue;
            if (score != null && !score.equals(r.getOverallScore())) continue;
            if (handlingStatus != null && !handlingStatus.isBlank() && !"ALL".equals(handlingStatus)
                    && !handlingStatus.equals(r.getHandlingStatus())) continue;
            if (Boolean.TRUE.equals(negativeOnly) && (r.getNegative() == null || r.getNegative() != 1)) continue;
            if (anonymous != null && anonymous != (r.getAnonymous() != null && r.getAnonymous() == 1)) continue;
            if (tag != null && !tag.isBlank() && !parseTags(r.getTagCodes()).contains(tag.trim())) continue;
            Order o = orderMap.get(r.getOrderId());
            Resident resident = r.getResidentId() == null ? null : residentMap.get(r.getResidentId());
            if (!kw.isEmpty()) {
                String hay = (r.getFeedback() == null ? "" : r.getFeedback()) + " "
                        + (o == null || o.getOrderNo() == null ? "" : o.getOrderNo()) + " "
                        + (resident == null || resident.getName() == null ? "" : resident.getName());
                if (!hay.toLowerCase(Locale.ROOT).contains(kw)) continue;
            }
            filtered.add(r);
        }
        int total = filtered.size();
        int from = Math.min((p - 1) * s, total);
        int to = Math.min(from + s, total);
        List<Map<String, Object>> items = new ArrayList<>();
        for (MealReview r : filtered.subList(from, to)) {
            items.add(adminView(r, orderMap.get(r.getOrderId()), residentMap.get(r.getResidentId()),
                    followups.getOrDefault(r.getId(), List.of())));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", items);
        out.put("total", total);
        out.put("page", p);
        out.put("size", s);
        out.put("counts", statusCounts);
        return out;
    }

    private Set<String> parseTags(String raw) {
        Set<String> out = new LinkedHashSet<>();
        if (raw == null) return out;
        for (String x : raw.split(",")) if (!x.isBlank()) out.add(x.trim());
        return out;
    }

    /** 管理员查看一条评价及全部跟进历史。 */
    public Map<String, Object> detail(Long id) {
        MealReview r = requireReview(id);
        Order o = orderMapper.selectById(r.getOrderId());
        Resident resident = r.getResidentId() == null ? null : residentMapper.selectById(r.getResidentId());
        List<MealReviewFollowup> fs = followupMapper.selectList(new LambdaQueryWrapper<MealReviewFollowup>()
                .eq(MealReviewFollowup::getReviewId, id).orderByAsc(MealReviewFollowup::getId));
        return adminView(r, o, resident, fs);
    }

    private Map<String, Object> adminView(MealReview r, Order o, Resident resident, List<MealReviewFollowup> fs) {
        Map<String, Object> m = baseView(r);
        boolean anon = r.getAnonymous() != null && r.getAnonymous() == 1;
        m.put("residentDisplay", anon ? "匿名用户" : (resident == null ? ("居民#" + r.getResidentId()) : resident.getName()));
        m.put("orgName", anon ? null : (resident == null ? null : resident.getOrgName()));
        m.put("orderNo", o == null ? null : o.getOrderNo());
        m.put("residentId", anon ? null : r.getResidentId());
        m.put("handlingStatusLabel", statusLabel(r.getHandlingStatus()));
        m.put("followups", fs.stream().map(this::followupView).toList());
        return m;
    }

    private Map<String, Object> followupView(MealReviewFollowup f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", f.getId());
        m.put("handlingStatus", f.getHandlingStatus());
        m.put("handlingStatusLabel", statusLabel(f.getHandlingStatus()));
        m.put("followUpType", f.getFollowUpType());
        m.put("followUpTypeLabel", followupTypeLabel(f.getFollowUpType()));
        m.put("note", f.getNote());
        m.put("handlerName", f.getHandlerName());
        m.put("createdAt", f.getCreatedAt() == null ? null : DT.format(f.getCreatedAt()));
        return m;
    }

    /** 管理员推进差评处理并追加一条回访/售后记录；只更新处理状态，不改评价内容。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> followup(Long reviewId, ReviewFollowupReq req, Long handlerId, String handlerName) {
        if (req == null) throw new BizException(400, "处理信息不能为空");
        MealReview review = requireReview(reviewId);
        if (review.getNegative() == null || review.getNegative() != 1) {
            throw new BizException(400, "仅差评需要跟进处理");
        }
        String status = req.getHandlingStatus() == null ? "" : req.getHandlingStatus().trim();
        if (!Set.of("IN_PROGRESS", "RESOLVED", "CLOSED").contains(status)) {
            throw new BizException(400, "处理状态只能是跟进中、已处理或无需处理");
        }
        String type = req.getFollowUpType() == null ? "" : req.getFollowUpType().trim();
        if (!type.isEmpty() && !FOLLOWUP_TYPES.contains(type)) {
            throw new BizException(400, "回访方式无效");
        }
        String note = req.getNote() == null ? "" : req.getNote().trim();
        if (note.isEmpty()) throw new BizException(400, "请填写处理说明");
        if (note.length() > 500) throw new BizException(400, "处理说明不能超过500字");
        String before = review.getHandlingStatus();
        LocalDateTime now = LocalDateTime.now();
        review.setHandlingStatus(status);
        review.setUpdatedAt(now);
        if (reviewMapper.updateById(review) == 0) throw new BizException(409, "评价状态已变化，请刷新后重试");
        MealReviewFollowup f = new MealReviewFollowup();
        f.setReviewId(reviewId);
        f.setHandlingStatus(status);
        f.setFollowUpType(type);
        f.setNote(note);
        f.setHandlerId(handlerId);
        f.setHandlerName(handlerName == null ? "" : handlerName);
        f.setCreatedAt(now);
        followupMapper.insert(f);
        Order order = orderMapper.selectById(review.getOrderId());
        PendingAuditContext.record(reviewId, "FollowUpReview", before == null ? "" : before, status,
                note, handlerName, "差评跟进：评价ID=" + reviewId + "，订单=" + (order == null ? "" : order.getOrderNo())
                        + "，方式=" + followupTypeLabel(type) + "，说明=" + note);
        return detail(reviewId);
    }

    private MealReview requireReview(Long id) {
        MealReview r = id == null ? null : reviewMapper.selectById(id);
        if (r == null) throw new BizException(404, "评价不存在");
        return r;
    }

    private static Integer requiredScore(Integer v, String label) {
        if (v == null) throw new BizException(400, label + "必填");
        if (v < 1 || v > 5) throw new BizException(400, label + "只能是1到5星");
        return v;
    }

    private static Integer optionalScore(Integer v, String label) {
        if (v == null) return null;
        if (v < 1 || v > 5) throw new BizException(400, label + "只能是1到5星");
        return v;
    }

    private List<Map<String, Object>> tagsView(String raw) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String code : parseTags(raw)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", code);
            m.put("label", TAG_LABELS.getOrDefault(code, code));
            m.put("sentiment", tagSentiment(code));
            out.add(m);
        }
        return out;
    }

    private static String tagSentiment(String code) {
        if (POSITIVE_TAGS.contains(code)) return "POSITIVE";
        if (NEGATIVE_TAGS.contains(code)) return "NEGATIVE";
        return "NEUTRAL";
    }

    private static String statusLabel(String code) {
        if (code == null) return "";
        return switch (code) {
            case "NONE" -> "无需处理";
            case "PENDING" -> "待处理";
            case "IN_PROGRESS" -> "跟进中";
            case "RESOLVED" -> "已处理";
            case "CLOSED" -> "无需处理";
            default -> code;
        };
    }

    private static String followupTypeLabel(String code) {
        if (code == null) return "";
        return switch (code) {
            case "PHONE" -> "电话回访";
            case "AFTER_SALES" -> "售后处理";
            case "ON_SITE" -> "现场沟通";
            case "OTHER" -> "其他";
            default -> code;
        };
    }

    /**
     * 看板满意度汇总：只统计传入的有效订单（已排除取消），按订单餐次归属日期归集。
     * 平均总体分=所有评价；分项均值只按填写该分项的评价计算；好评>=4、差评<=2。
     */
    public Map<String, Object> satisfactionStats(List<Order> validOrders, Map<Long, Resident> residentMap,
                                                  LocalDate startDate, LocalDate endDate) {
        Map<Long, Order> orderMap = validOrders.stream().filter(o -> o.getId() != null)
                .collect(Collectors.toMap(Order::getId, o -> o, (a, b) -> a));
        List<MealReview> reviews = reviewMapper.selectList(new LambdaQueryWrapper<MealReview>().orderByDesc(MealReview::getId))
                .stream().filter(r -> orderMap.containsKey(r.getOrderId())).sorted(Comparator.comparing(MealReview::getId).reversed()).toList();
        long reviewCount = reviews.size();
        long positive = 0, neutral = 0, negative = 0, pending = 0, open = 0;
        double overallSum = 0;
        int[] dist = new int[6];
        List<Integer> taste = new ArrayList<>(), portion = new ArrayList<>(), freshness = new ArrayList<>(), service = new ArrayList<>();
        Map<String, Long> posTags = new LinkedHashMap<>(), negTags = new LinkedHashMap<>();
        for (String code : POSITIVE_TAGS) posTags.put(code, 0L);
        for (String code : NEGATIVE_TAGS) negTags.put(code, 0L);
        for (MealReview r : reviews) {
            int score = r.getOverallScore() == null ? 0 : r.getOverallScore();
            overallSum += score;
            if (score >= 1 && score <= 5) dist[score]++;
            if (score >= 4) positive++;
            else if (score == 3) neutral++;
            else if (score <= 2) {
                negative++;
                if ("PENDING".equals(r.getHandlingStatus())) pending++;
                if ("PENDING".equals(r.getHandlingStatus()) || "IN_PROGRESS".equals(r.getHandlingStatus())) open++;
            }
            if (r.getTasteScore() != null) taste.add(r.getTasteScore());
            if (r.getPortionScore() != null) portion.add(r.getPortionScore());
            if (r.getFreshnessScore() != null) freshness.add(r.getFreshnessScore());
            if (r.getServiceScore() != null) service.add(r.getServiceScore());
            for (String code : parseTags(r.getTagCodes())) {
                if (posTags.containsKey(code)) posTags.merge(code, 1L, Long::sum);
                else if (negTags.containsKey(code)) negTags.merge(code, 1L, Long::sum);
            }
        }
        long eligible = validOrders.stream().filter(o -> o.getReviewDeadline() != null).count();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("averageScore", reviewCount == 0 ? null : round2(overallSum / reviewCount));
        out.put("reviewCount", reviewCount);
        out.put("eligibleOrderCount", eligible);
        out.put("participationRate", eligible == 0 ? 0.0 : round4((double) reviewCount / eligible));
        out.put("positiveCount", positive);
        out.put("neutralCount", neutral);
        out.put("negativeCount", negative);
        out.put("positiveRate", reviewCount == 0 ? 0.0 : round4((double) positive / reviewCount));
        out.put("negativeRate", reviewCount == 0 ? 0.0 : round4((double) negative / reviewCount));
        out.put("negativePendingCount", pending);
        out.put("negativeOpenCount", open);
        List<Map<String, Object>> distribution = new ArrayList<>();
        for (int score = 5; score >= 1; score--) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("score", score);
            row.put("label", score + "星");
            row.put("count", (long) dist[score]);
            row.put("share", reviewCount == 0 ? 0.0 : round4((double) dist[score] / reviewCount));
            distribution.add(row);
        }
        out.put("distribution", distribution);
        Map<String, Object> sub = new LinkedHashMap<>();
        sub.put("taste", subScore("taste", "口味", taste));
        sub.put("portion", subScore("portion", "分量", portion));
        sub.put("freshness", subScore("freshness", "温度/新鲜度", freshness));
        sub.put("service", subScore("service", "配送/服务", service));
        out.put("subScores", sub);
        out.put("positiveTags", tagStats(posTags, true, reviewCount));
        out.put("negativeTags", tagStats(negTags, false, reviewCount));
        Map<LocalDate, List<MealReview>> byDate = new LinkedHashMap<>();
        for (MealReview r : reviews) {
            Order o = orderMap.get(r.getOrderId());
            if (o != null && o.getMealDate() != null) byDate.computeIfAbsent(o.getMealDate(), k -> new ArrayList<>()).add(r);
        }
        List<Map<String, Object>> trend = new ArrayList<>();
        LocalDate d = startDate;
        while (d != null && endDate != null && !d.isAfter(endDate)) {
            List<MealReview> day = byDate.getOrDefault(d, List.of());
            double sum = day.stream().mapToDouble(x -> x.getOverallScore() == null ? 0 : x.getOverallScore()).sum();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", d.toString());
            row.put("count", (long) day.size());
            row.put("averageScore", day.isEmpty() ? null : round2(sum / day.size()));
            trend.add(row);
            d = d.plusDays(1);
        }
        out.put("dailyTrend", trend);
        List<Map<String, Object>> details = new ArrayList<>();
        for (MealReview r : reviews) {
            Resident resident = residentMap == null ? null : residentMap.get(r.getResidentId());
            details.add(safeDetail(r, resident));
        }
        out.put("recent", new ArrayList<>(details.subList(0, Math.min(5, details.size()))));
        out.put("details", details);
        return out;
    }

    private Map<String, Object> safeDetail(MealReview r, Resident resident) {
        boolean anon = r.getAnonymous() != null && r.getAnonymous() == 1;
        Map<String, Object> m = baseView(r);
        m.put("residentDisplay", anon ? "匿名用户" : (resident == null ? ("居民#" + r.getResidentId()) : resident.getName()));
        m.put("orgName", anon ? null : (resident == null ? null : resident.getOrgName()));
        m.put("handlingStatusLabel", statusLabel(r.getHandlingStatus()));
        return m;
    }

    private Map<String, Object> subScore(String key, String label, List<Integer> values) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("key", key);
        m.put("label", label);
        m.put("averageScore", values.isEmpty() ? null : round2(values.stream().mapToInt(Integer::intValue).average().orElse(0)));
        m.put("count", (long) values.size());
        return m;
    }

    private List<Map<String, Object>> tagStats(Map<String, Long> counts, boolean positive, long reviewCount) {
        List<Map<String, Object>> out = new ArrayList<>();
        counts.entrySet().stream().filter(e -> e.getValue() > 0)
                .sorted((a, b) -> Long.compare(b.getValue(), a.getValue())).forEach(e -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("code", e.getKey());
                    m.put("label", TAG_LABELS.getOrDefault(e.getKey(), e.getKey()));
                    m.put("sentiment", positive ? "POSITIVE" : "NEGATIVE");
                    m.put("count", e.getValue());
                    m.put("share", reviewCount == 0 ? 0.0 : round4((double) e.getValue() / reviewCount));
                    out.add(m);
                });
        return out;
    }

    /** 看板导出的“满意度统计”“满意度明细”两张 sheet，明细沿用匿名脱敏。 */
    public List<ExcelUtil.Sheet> satisfactionSheets(Map<String, Object> sat) {
        if (sat == null) sat = Map.of();
        List<List<Object>> summary = new ArrayList<>();
        summary.add(List.of("总体", "平均总体满意度（1-5星）", sat.get("averageScore") == null ? "暂无评价" : sat.get("averageScore")));
        summary.add(List.of("总体", "已评价订单数", sat.getOrDefault("reviewCount", 0L)));
        summary.add(List.of("总体", "可参评订单数", sat.getOrDefault("eligibleOrderCount", 0L)));
        summary.add(List.of("总体", "参评率", pct(sat.get("participationRate"))));
        summary.add(List.of("总体", "好评数（4-5星）", sat.getOrDefault("positiveCount", 0L)));
        summary.add(List.of("总体", "好评率", pct(sat.get("positiveRate"))));
        summary.add(List.of("总体", "差评数（1-2星）", sat.getOrDefault("negativeCount", 0L)));
        summary.add(List.of("总体", "差评率", pct(sat.get("negativeRate"))));
        summary.add(List.of("跟进", "差评待处理数", sat.getOrDefault("negativePendingCount", 0L)));
        summary.add(List.of("跟进", "未闭环差评数（待处理+跟进中）", sat.getOrDefault("negativeOpenCount", 0L)));
        for (Map<String, Object> r : listOfMaps(sat.get("distribution"))) {
            summary.add(List.of("评分分布", r.get("label"), "数量=" + r.get("count") + "，占比=" + pct(r.get("share"))));
        }
        for (Map<String, Object> r : listOfMaps(sat.get("subScores"))) {
            summary.add(List.of("分项均分", r.get("label"),
                    (r.get("averageScore") == null ? "暂无" : r.get("averageScore")) + "（填写" + r.get("count") + "条）"));
        }
        summary.add(List.of("好评热词", "—", "暂无"));
        for (Map<String, Object> r : listOfMaps(sat.get("positiveTags"))) {
            summary.add(List.of("好评热词", r.get("label"), r.get("count") + "次，占评价" + pct(r.get("share"))));
        }
        for (Map<String, Object> r : listOfMaps(sat.get("negativeTags"))) {
            summary.add(List.of("待改进热词", r.get("label"), r.get("count") + "次，占评价" + pct(r.get("share"))));
        }
        List<List<Object>> details = new ArrayList<>();
        for (Map<String, Object> d : listOfMaps(sat.get("details"))) {
            StringBuilder tags = new StringBuilder();
            for (Map<String, Object> tag : listOfMaps(d.get("tags"))) {
                if (tags.length() > 0) tags.append("、");
                tags.append(tag.get("label"));
            }
            boolean anon = Boolean.TRUE.equals(d.get("anonymous"));
            details.add(List.of(
                    d.get("createdAt") == null ? "" : d.get("createdAt"),
                    anon ? "匿名用户" : String.valueOf(d.get("residentDisplay")),
                    anon ? "—" : (d.get("orgName") == null ? "未分组" : d.get("orgName")),
                    d.get("overallScore"), nv(d.get("tasteScore")), nv(d.get("portionScore")),
                    nv(d.get("freshnessScore")), nv(d.get("serviceScore")), tags.toString(),
                    d.get("comment") == null ? "" : d.get("comment"), anon ? "是" : "否",
                    Boolean.TRUE.equals(d.get("negative")) ? "是" : "否", d.get("handlingStatusLabel")));
        }
        return List.of(
                new ExcelUtil.Sheet("满意度统计", List.of("分类", "指标", "数值"), summary),
                new ExcelUtil.Sheet("满意度明细", List.of("评价时间", "居民展示", "社区", "总体", "口味", "分量",
                        "温度/新鲜度", "配送/服务", "快捷标签", "文字反馈", "匿名", "是否差评", "处理状态"), details));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> listOfMaps(Object value) {
        if (value instanceof List<?> list) {
            return list.stream().filter(x -> x instanceof Map<?, ?>)
                    .map(x -> (Map<String, Object>) x).toList();
        }
        return List.of();
    }

    private static String nv(Object v) {
        return v == null ? "—" : String.valueOf(v);
    }

    private static String pct(Object value) {
        if (!(value instanceof Number n)) return "0.00%";
        return String.format(Locale.ROOT, "%.2f%%", n.doubleValue() * 100);
    }

    private static double round2(double v) {
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private static double round4(double v) {
        return BigDecimal.valueOf(v).setScale(4, RoundingMode.HALF_UP).doubleValue();
    }
}

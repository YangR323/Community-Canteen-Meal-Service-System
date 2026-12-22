package com.canteen.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.canteen.common.BizException;
import com.canteen.common.PendingAuditContext;
import com.canteen.dto.OrderReq;
import com.canteen.entity.Dish;
import com.canteen.entity.HealthTag;
import com.canteen.entity.Order;
import com.canteen.entity.Recipe;
import com.canteen.entity.Resident;
import com.canteen.lock.MealLockService;
import com.canteen.mapper.DishMapper;
import com.canteen.mapper.HealthTagMapper;
import com.canteen.mapper.OrderMapper;
import com.canteen.mapper.RecipeMapper;
import com.canteen.mapper.ResidentMapper;
import com.canteen.mq.KitchenProducer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

@Service
@RequiredArgsConstructor
public class OrderService {

    private static final AtomicInteger SEQ = new AtomicInteger(0);
    private static final BigDecimal BUDGET_CAP = new BigDecimal("30.00");

    private final OrderMapper orderMapper;
    private final RecipeMapper recipeMapper;
    private final DishMapper dishMapper;
    private final ResidentMapper residentMapper;
    private final HealthTagMapper healthTagMapper;
    private final RuleEngineService ruleEngine;
    private final MealLockService mealLockService;
    private final KitchenProducer kitchenProducer;

    public List<Order> list(String status, LocalDate mealDate, Long residentId) {
        return list(status, mealDate, residentId, null);
    }

    public List<Order> list(String status, LocalDate mealDate, Long residentId, String mealType) {
        LambdaQueryWrapper<Order> q = new LambdaQueryWrapper<>();
        if (status != null && !status.isBlank()) {
            q.eq(Order::getStatus, status);
        }
        if (mealDate != null) {
            q.eq(Order::getMealDate, mealDate);
        }
        if (mealType != null && !mealType.isBlank()) {
            q.eq(Order::getMealType, mealType);
        }
        if (residentId != null) {
            q.eq(Order::getResidentId, residentId);
        }
        return orderMapper.selectList(q.orderByDesc(Order::getId));
    }

    public Order get(Long id) {
        Order order = orderMapper.selectById(id);
        if (order == null) {
            throw new BizException(404, "订单不存在");
        }
        return order;
    }

    /** 下单：校验居民/食谱/发布状态/营养与忌口/成本/餐次唯一/幂等；失败自动回滚，MQ 通知在事务提交后发送。 */
    @Transactional
    public Order create(OrderReq req) {
        if (req.getResidentId() == null || req.getRecipeId() == null) {
            throw new BizException(400, "居民和食谱不能为空");
        }
        if (req.getQuantity() == null || req.getQuantity() <= 0) {
            throw new BizException(400, "份数必须大于0");
        }
        if (req.getIdempotentKey() != null && !req.getIdempotentKey().isBlank()) {
            Order oldIdem = orderMapper.selectOne(new LambdaQueryWrapper<Order>()
                    .eq(Order::getIdempotentKey, req.getIdempotentKey()));
            if (oldIdem != null) {
                // 幂等键只对同一居民有效，避免复用他人幂等键读取到别人的订单
                if (java.util.Objects.equals(oldIdem.getResidentId(), req.getResidentId())) {
                    return oldIdem;
                }
                throw new BizException(409, "幂等键已被占用，请重新提交");
            }
        }
        Resident resident = residentMapper.selectById(req.getResidentId());
        if (resident == null) {
            throw new BizException(404, "居民不存在");
        }
        Recipe recipe = recipeMapper.selectById(req.getRecipeId());
        if (recipe == null) {
            throw new BizException(404, "食谱不存在");
        }
        if (!"PUBLISHED".equals(recipe.getStatus())) {
            throw new BizException(400, "当前食谱未发布，暂不可订餐");
        }
        List<HealthTag> tags = healthTagsFor(resident);
        List<Dish> dishes = resolveDishes(recipe);
        if (tags.isEmpty()) {
            String r = ruleEngine.check(resident, null, dishes);
            ruleEngine.assertOk(r);
        } else {
            for (HealthTag tag : tags) {
                String r = ruleEngine.check(resident, tag, dishes);
                if (!"OK".equals(r)) {
                    throw new BizException(400, "不满足健康约束[" + tag.getTagName() + "]：" + r);
                }
            }
        }
        LocalDate mealDate = recipe.getMealDate();
        String mealType = recipe.getMealType();
        String key = (req.getResidentId() + "-" + mealDate + "-" + mealType).toLowerCase();
        return mealLockService.lockMeal(key, () -> doCreate(req, recipe, mealDate, mealType));
    }

    /** 事务内落库（由 create 的锁回调调用，同线程内锁释放后提交）。 */
    private Order doCreate(OrderReq req, Recipe recipe, LocalDate mealDate, String mealType) {
        Order old = orderMapper.selectOne(new LambdaQueryWrapper<Order>()
                .eq(Order::getResidentId, req.getResidentId())
                .eq(Order::getMealDate, mealDate)
                .eq(Order::getMealType, mealType));
        if (old != null) {
            throw new BizException(409, "同一居民同一餐次只能订一份，已存在订单：" + old.getOrderNo());
        }
        Order order = null;
        for (int attemptNO = 0; attemptNO < 5; attemptNO++) {
            order = new Order();
            order.setOrderNo("ORD" + mealDate.format(DateTimeFormatter.BASIC_ISO_DATE)
                    + String.format("%04d", (System.currentTimeMillis() % 100000) * 10 + ThreadLocalRandom.current().nextInt(10)));
            order.setResidentId(req.getResidentId());
            order.setRecipeId(req.getRecipeId());
            order.setMealDate(mealDate);
            order.setMealType(mealType);
            order.setQuantity(req.getQuantity());
            BigDecimal amount = recipe.getTotalCost() == null
                    ? BigDecimal.ZERO
                    : recipe.getTotalCost().multiply(BigDecimal.valueOf(req.getQuantity()));
            order.setAmount(amount);
            order.setStatus("CREATED");
            order.setDeliveryAddress(req.getDeliveryAddress() == null ? "" : req.getDeliveryAddress());
            order.setIdempotentKey(req.getIdempotentKey() == null ? "" : req.getIdempotentKey());
            order.setVersion(0);
            try {
                orderMapper.insert(order);
                break;
            } catch (org.springframework.dao.DuplicateKeyException dup) {
                if (attemptNO >= 4) {
                    throw new BizException(409, "同一居民同一餐次只能订一份或存在重复提交：" + dup.getMessage());
                }
                // 撞号重试前清掉可能已分配的自增主键
                order.setId(null);
            }
        }
        PendingAuditContext.record(order.getId(), "Create", "", "CREATED", "", "system",
                "订单创建：" + order.getOrderNo() + "；居民=" + order.getResidentId() + "；数量=" + order.getQuantity() + "；金额=" + order.getAmount());
        if (kitchenProducer != null) {
            kitchenProducer.publishMeal(order);
        }
        return order;
    }

    /** 修改订餐（新增能力）：仅 CREATED 状态可修改食谱/数量/配送地址；修改后按规则重算营养与成本并校验预算；乐观锁冲突返回409。 */
    @Transactional
    public Order update(Long id, OrderReq req, String operatorName) {
        if (req == null || req.getRecipeId() == null || req.getQuantity() == null || req.getQuantity() <= 0) {
            throw new BizException(400, "食谱和份数必填，份数必须大于0");
        }
        Order order = get(id);
        String beforeStatus = order.getStatus();
        if (!"CREATED".equals(beforeStatus)) {
            throw new BizException(400, "仅待处理(CREATED)订单允许修改，当前状态：" + beforeStatus);
        }
        Recipe recipe = recipeMapper.selectById(req.getRecipeId());
        if (recipe == null) {
            throw new BizException(404, "食谱不存在");
        }
        if (!"PUBLISHED".equals(recipe.getStatus())) {
            throw new BizException(400, "当前食谱未发布，暂不可修改为该食谱");
        }
        Resident resident = residentMapper.selectById(order.getResidentId());
        if (resident == null) {
            throw new BizException(404, "居民不存在");
        }
        List<Dish> dishes = resolveDishes(recipe);
        List<HealthTag> tags = healthTagsFor(resident);
        if (tags.isEmpty()) {
            String r = ruleEngine.check(resident, null, dishes);
            ruleEngine.assertOk(r);
        } else {
            for (HealthTag tag : tags) {
                String r = ruleEngine.check(resident, tag, dishes);
                if (!"OK".equals(r)) {
                    throw new BizException(400, "修改后不满足健康约束[" + tag.getTagName() + "]：" + r);
                }
            }
        }
        if (!order.getMealDate().equals(recipe.getMealDate()) || !order.getMealType().equals(recipe.getMealType())) {
            throw new BizException(400, "所选食谱餐次与订单餐次不一致");
        }
        BigDecimal amount = recipe.getTotalCost() == null ? BigDecimal.ZERO : recipe.getTotalCost().multiply(BigDecimal.valueOf(req.getQuantity()));
        if (amount.compareTo(BUDGET_CAP) > 0) {
            throw new BizException(400, "修改后金额 " + amount + " 超过单次30元预算上限");
        }
        if (resident.getDailyBudget() != null && amount.compareTo(resident.getDailyBudget()) > 0) {
            throw new BizException(400, "修改后金额 " + amount + " 超过居民单餐预算 " + resident.getDailyBudget());
        }
        String oldRecipe = String.valueOf(order.getRecipeId());
        Integer oldQty = order.getQuantity();
        BigDecimal oldAmount = order.getAmount();
        Integer oldVersion = order.getVersion() == null ? 0 : order.getVersion();
        order.setRecipeId(req.getRecipeId());
        order.setQuantity(req.getQuantity());
        order.setAmount(amount);
        if (req.getDeliveryAddress() != null) {
            order.setDeliveryAddress(req.getDeliveryAddress());
        }
        int updated;
        try {
            updated = orderMapper.updateById(order);
        } catch (org.springframework.dao.OptimisticLockingFailureException ole) {
            throw new BizException(409, "订单已被其他操作修改，请刷新后重试");
        }
        if (updated == 0) {
            throw new BizException(409, "并发冲突：订单版本已变化（v" + oldVersion + "），请刷新后重试");
        }
        PendingAuditContext.record(order.getId(), "Update", beforeStatus, beforeStatus, "修改订单", operatorName,
                "订单修改：" + order.getOrderNo() + " 食谱" + oldRecipe + "→" + order.getRecipeId()
                        + " 数量" + oldQty + "→" + order.getQuantity() + " 金额" + oldAmount + "→" + amount);
        return order;
    }

    @Transactional
    public void cancel(Long id, String reason, String operatorName) {
        Order order = get(id);
        String before = order.getStatus();
        if (!List.of("CREATED", "PREPARING").contains(before)) {
            throw new BizException(400, "当前状态不允许取消");
        }
        order.setStatus("CANCELED");
        int updated;
        try {
            updated = orderMapper.updateById(order);
        } catch (org.springframework.dao.OptimisticLockingFailureException ole) {
            throw new BizException(409, "并发冲突：订单已被修改，请刷新后重试");
        }
        if (updated == 0) {
            throw new BizException(409, "并发冲突：订单已被修改，请刷新后重试");
        }
        PendingAuditContext.record(order.getId(), "Cancel", before, "CANCELED", reason == null || reason.isBlank() ? "取消订单" : reason, operatorName,
                "订单取消：" + order.getOrderNo() + "；原因：" + (reason == null ? "用户取消" : reason));
    }

    @Transactional
    public void advance(Long id, String status, String operatorName, String opinion) {
        Order order = get(id);
        String before = order.getStatus();
        Map<String, String> flow = Map.of(
                "CREATED", "PREPARING",
                "PREPARING", "DELIVERING",
                "DELIVERING", "DELIVERED",
                "DELIVERED", "COMPLETED");
        if (status == null || !status.equals(flow.get(before))) {
            throw new BizException(400, "订单状态不能从 " + before + " 变更为 " + status);
        }
        order.setStatus(status);
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        if ("DELIVERED".equals(status)) {
            if (order.getDeliveredAt() == null) order.setDeliveredAt(now);
            if (order.getReviewDeadline() == null) order.setReviewDeadline(now.plusDays(7));
        } else if ("COMPLETED".equals(status)) {
            if (order.getDeliveredAt() == null) order.setDeliveredAt(now);
            if (order.getCompletedAt() == null) order.setCompletedAt(now);
            // 极端数据兜底：直接处于已完成但无截止时间的订单仍从首次完成起给7天；历史订单不会被推进方法触碰。
            if (order.getReviewDeadline() == null) order.setReviewDeadline(now.plusDays(7));
        }
        int updated;
        try {
            updated = orderMapper.updateById(order);
        } catch (org.springframework.dao.OptimisticLockingFailureException ole) {
            throw new BizException(409, "并发冲突：订单已被修改，请刷新后重试");
        }
        if (updated == 0) {
            throw new BizException(409, "并发冲突：订单已被修改，请刷新后重试");
        }
        PendingAuditContext.record(order.getId(), "Advance", before, status, opinion == null ? "" : opinion, operatorName,
                "订单推进：" + order.getOrderNo() + " " + before + "→" + status);
    }

    private List<HealthTag> healthTagsFor(Resident resident) {
        List<HealthTag> out = new ArrayList<>();
        if (resident == null || resident.getHealthTagIds() == null || resident.getHealthTagIds().isBlank()) {
            return out;
        }
        for (String s : ruleEngine.split(resident.getHealthTagIds())) {
            try {
                HealthTag tag = healthTagMapper.selectById(Long.parseLong(s));
                if (tag != null) {
                    out.add(tag);
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    private List<Dish> resolveDishes(Recipe recipe) {
        List<Dish> out = new ArrayList<>();
        if (recipe == null || recipe.getDishIds() == null) {
            return out;
        }
        for (String s : recipe.getDishIds().split(",")) {
            if (s.isBlank()) {
                continue;
            }
            Dish d = dishMapper.selectById(Long.parseLong(s.trim()));
            if (d != null) {
                out.add(d);
            }
        }
        return out;
    }
}

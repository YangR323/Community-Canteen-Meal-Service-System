package com.canteen.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.canteen.common.BizException;
import com.canteen.dto.OrderReq;
import com.canteen.entity.Order;
import com.canteen.entity.Recipe;
import com.canteen.lock.MealLockService;
import com.canteen.mapper.OrderMapper;
import com.canteen.mapper.RecipeMapper;
import com.canteen.mq.KitchenProducer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

@Service
@RequiredArgsConstructor
public class OrderService {

    private static final AtomicInteger SEQ = new AtomicInteger(0);

    private final OrderMapper orderMapper;
    private final RecipeMapper recipeMapper;
    private final MealLockService mealLockService;
    private final KitchenProducer kitchenProducer;

    public List<Order> list(String status, LocalDate mealDate, Long residentId) {
        LambdaQueryWrapper<Order> q = new LambdaQueryWrapper<>();
        if (status != null && !status.isBlank()) {
            q.eq(Order::getStatus, status);
        }
        if (mealDate != null) {
            q.eq(Order::getMealDate, mealDate);
        }
        if (residentId != null) {
            q.eq(Order::getResidentId, residentId);
        }
        return orderMapper.selectList(q.orderByDesc(Order::getId));
    }

    public Order create(OrderReq req) {
        if (req.getResidentId() == null || req.getRecipeId() == null) {
            throw new BizException(400, "居民和食谱不能为空");
        }
        if (req.getQuantity() == null || req.getQuantity() <= 0) {
            throw new BizException(400, "份数必须大于0");
        }
        Recipe recipe = recipeMapper.selectById(req.getRecipeId());
        if (recipe == null) {
            throw new BizException(404, "食谱不存在");
        }
        if (!"PUBLISHED".equals(recipe.getStatus())) {
            throw new BizException(400, "当前食谱未发布，暂不可订餐");
        }
        LocalDate mealDate = req.getMealDate() == null ? recipe.getMealDate() : req.getMealDate();
        String mealType = req.getMealType() == null ? recipe.getMealType() : req.getMealType();
        String key = (req.getResidentId() + "-" + mealDate + "-" + mealType).toLowerCase();
        return mealLockService.lockMeal(key, () -> doCreate(req, recipe, mealDate, mealType));
    }

    @Transactional
    protected Order doCreate(OrderReq req, Recipe recipe, LocalDate mealDate, String mealType) {
        if (req.getIdempotentKey() != null && !req.getIdempotentKey().isBlank()) {
            Order old = orderMapper.selectOne(new LambdaQueryWrapper<Order>()
                    .eq(Order::getIdempotentKey, req.getIdempotentKey()));
            if (old != null) {
                return old;
            }
        }
        Order old = orderMapper.selectOne(new LambdaQueryWrapper<Order>()
                .eq(Order::getResidentId, req.getResidentId())
                .eq(Order::getMealDate, mealDate)
                .eq(Order::getMealType, mealType));
        if (old != null) {
            throw new BizException(409, "同一居民同一餐次只能订一份");
        }
        Order order = new Order();
        order.setOrderNo("ORD" + mealDate.format(DateTimeFormatter.BASIC_ISO_DATE)
                + String.format("%04d", SEQ.incrementAndGet()));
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
        orderMapper.insert(order);
        kitchenProducer.publishMeal(order);
        return order;
    }

    public void cancel(Long id, String reason) {
        Order order = orderMapper.selectById(id);
        if (order == null) {
            throw new BizException(404, "订单不存在");
        }
        if (!List.of("CREATED", "PREPARING").contains(order.getStatus())) {
            throw new BizException(400, "当前状态不允许取消");
        }
        order.setStatus("CANCELED");
        orderMapper.updateById(order);
    }

    public void advance(Long id, String status) {
        Order order = orderMapper.selectById(id);
        if (order == null) {
            throw new BizException(404, "订单不存在");
        }
        Map<String, String> flow = Map.of(
                "CREATED", "PREPARING",
                "PREPARING", "DELIVERING",
                "DELIVERING", "COMPLETED");
        if (!status.equals(flow.get(order.getStatus()))) {
            throw new BizException(400, "订单状态不能从 " + order.getStatus() + " 变更为 " + status);
        }
        order.setStatus(status);
        orderMapper.updateById(order);
    }
}

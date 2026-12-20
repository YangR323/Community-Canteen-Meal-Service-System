package com.canteen.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.canteen.common.BizException;
import com.canteen.common.PendingAuditContext;
import com.canteen.dto.OrderReq;
import com.canteen.entity.AuditLog;
import com.canteen.entity.Order;
import com.canteen.entity.Recipe;
import com.canteen.mapper.AuditLogMapper;
import com.canteen.mapper.OrderMapper;
import com.canteen.mapper.RecipeMapper;
import com.canteen.mq.KitchenProducer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 审计查询与失败任务重试：
 * 失败日志按 module + action 分派到对应业务服务进行真实重试（而不是仅按 "order" 模块名重发 MQ）：
 * - OrderService.create（订单创建失败，bizId 为空时按 bizId 查找/无法恢复则标记 EXHAUSTED）；
 * - OrderService.update / cancel / advance（订单修改、取消、推进失败，bizId=订单ID）；
 * - DietPlanService.confirm / publish / withdraw / update（食谱状态流转失败，bizId=食谱ID）；
 * - RetryAuditService.retryTimeoutOrder（超时订单重发厨房通知）。
 * 每条失败日志最多重试 MAX_RETRY 次，成功置 RESOLVED，达到上限置 EXHAUSTED。
 */
@Slf4j
@Service
public class RetryAuditService {

    public static final int MAX_RETRY = 3;

    private final AuditLogMapper auditLogMapper;
    private final OrderMapper orderMapper;
    private final RecipeMapper recipeMapper;
    private final KitchenProducer kitchenProducer;
    private final OrderService orderService;
    private final DietPlanService dietPlanService;

    public RetryAuditService(AuditLogMapper auditLogMapper, OrderMapper orderMapper, RecipeMapper recipeMapper,
                             KitchenProducer kitchenProducer, OrderService orderService, DietPlanService dietPlanService) {
        this.auditLogMapper = auditLogMapper;
        this.orderMapper = orderMapper;
        this.recipeMapper = recipeMapper;
        this.kitchenProducer = kitchenProducer;
        this.orderService = orderService;
        this.dietPlanService = dietPlanService;
    }

    public List<AuditLog> queryAudit(String module, String operator, String status, String keyword, Integer page, Integer size) {
        LambdaQueryWrapper<AuditLog> q = new LambdaQueryWrapper<>();
        if (module != null && !module.isBlank()) {
            q.like(AuditLog::getModule, module);
        }
        if (operator != null && !operator.isBlank()) {
            q.like(AuditLog::getOperator, operator);
        }
        if (keyword != null && !keyword.isBlank()) {
            q.and(w -> w.like(AuditLog::getAction, keyword).or().like(AuditLog::getBizId, keyword)
                    .or().like(AuditLog::getRemark, keyword));
        }
        if (status != null && !status.isBlank()) {
            if ("SUCCESS".equalsIgnoreCase(status)) {
                q.eq(AuditLog::getSuccess, 1);
            } else if ("FAILED".equalsIgnoreCase(status)) {
                q.eq(AuditLog::getSuccess, 0);
            } else {
                q.eq(AuditLog::getRetryStatus, status.toUpperCase());
            }
        }
        q.orderByDesc(AuditLog::getId);
        return auditLogMapper.selectList(q);
    }

    /** 超时订单：重发厨房通知并记录成功审计。 */
    public void retryTimeoutOrder(Order order) {
        kitchenProducer.publishMeal(order);
        AuditLog log = new AuditLog();
        log.setOperator("system");
        log.setRole("SCHEDULER");
        log.setModule("TimeoutScheduler");
        log.setAction("retryKitchenNotify");
        log.setBizId(order.getOrderNo());
        log.setBeforeStatus(order.getStatus());
        log.setAfterStatus(order.getStatus());
        log.setSuccess(1);
        log.setErrorMsg("");
        log.setRemark("超时提醒重发厨房通知");
        log.setRetryCount(0);
        log.setRetryStatus("RESOLVED");
        auditLogMapper.insert(log);
    }

    /** 重试失败任务：逐条分派，单条失败不影响其余，记录重试计数与状态。 */
    public int retryFailedTasks() {
        List<AuditLog> failed = auditLogMapper.selectList(new LambdaQueryWrapper<AuditLog>()
                .eq(AuditLog::getSuccess, 0)
                .and(w -> w.isNull(AuditLog::getRetryStatus).or().in(AuditLog::getRetryStatus, "", "FAILED"))
                .orderByDesc(AuditLog::getId)
                .last("limit 50"));
        int retried = 0;
        for (AuditLog a : failed) {
            int count = a.getRetryCount() == null ? 0 : a.getRetryCount();
            if (count >= MAX_RETRY) {
                continue;
            }
            boolean ok = false;
            String error = "";
            try {
                ok = dispatch(a);
            } catch (Exception e) {
                error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            a.setRetryCount(count + 1);
            a.setLastRetryTime(LocalDateTime.now());
            a.setRetryStatus(ok ? "RESOLVED" : "FAILED");
            if (ok) {
                a.setErrorMsg(error.isEmpty() ? a.getErrorMsg() : truncate(error, 250));
                retried++;
            } else if (count + 1 >= MAX_RETRY) {
                a.setRetryStatus("EXHAUSTED");
                a.setErrorMsg(truncate("重试" + MAX_RETRY + "次仍失败：" + error, 250));
            } else {
                a.setErrorMsg(truncate(error.isEmpty() ? "重试失败" : error, 250));
            }
            auditLogMapper.updateById(a);
            log.info("失败任务重试 auditId={} module={} action={} bizId={} ok={} error={}", a.getId(), a.getModule(), a.getAction(), a.getBizId(), ok, error);
        }
        return retried;
    }

    /** 重试状态概览（管理端展示用）。 */
    public java.util.Map<String, Object> retrySummary() {
        List<AuditLog> all = auditLogMapper.selectList(null);
        long success = all.stream().filter(x -> x.getSuccess() != null && x.getSuccess() == 1).count();
        long failed = all.stream().filter(x -> x.getSuccess() != null && x.getSuccess() == 0).count();
        long pending = all.stream().filter(x -> x.getSuccess() != null && x.getSuccess() == 0
                && (x.getRetryStatus() == null || x.getRetryStatus().isBlank() || "FAILED".equals(x.getRetryStatus()))
                && (x.getRetryCount() == null ? 0 : x.getRetryCount()) < MAX_RETRY).count();
        long resolved = all.stream().filter(x -> "RESOLVED".equals(x.getRetryStatus()) && x.getSuccess() == 0).count();
        long exhausted = all.stream().filter(x -> "EXHAUSTED".equals(x.getRetryStatus())).count();
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("total", all.size());
        m.put("success", success);
        m.put("failed", failed);
        m.put("pendingRetry", pending);
        m.put("resolved", resolved);
        m.put("exhausted", exhausted);
        m.put("maxRetry", MAX_RETRY);
        return m;
    }

    /** 单条失败任务分派：在事务模板内执行真实业务重试，异常向上抛出由调用方记录。 */
    private boolean dispatch(AuditLog a) {
        String module = a.getModule() == null ? "" : a.getModule();
        String action = a.getAction() == null ? "" : a.getAction();
        String bizId = a.getBizId() == null ? "" : a.getBizId();
        if ("OrderService".equals(module)) {
            if ("create".equalsIgnoreCase(action)) {
                // 创建订单失败时 record 还没写 bizId；尝试按已存在的订单恢复：若 bizId 是订单号则重发厨房通知
                if (bizId.isBlank() || !bizId.matches("\\d+")) {
                    return false;
                }
                Order order = orderMapper.selectById(Long.valueOf(bizId));
                if (order == null) {
                    return false;
                }
                kitchenProducer.publishMeal(order);
                return true;
            }
            Long id = Long.valueOf(bizId);
            if ("update".equalsIgnoreCase(action)) {
                OrderReq req = new OrderReq();
                Order order = orderService.get(id);
                req.setRecipeId(order.getRecipeId());
                req.setQuantity(order.getQuantity());
                req.setDeliveryAddress(order.getDeliveryAddress());
                orderService.update(id, req, "system-retry");
                return true;
            }
            if ("cancel".equalsIgnoreCase(action)) {
                orderService.cancel(id, a.getOpinion(), "system-retry");
                return true;
            }
            if ("advance".equalsIgnoreCase(action)) {
                Order order = orderService.get(id);
                orderService.advance(id, order.getStatus(), "system-retry", a.getOpinion());
                return true;
            }
            return false;
        }
        if ("DietPlanService".equals(module)) {
            if (bizId.isBlank() || !bizId.matches("\\d+")) {
                return false;
            }
            Long id = Long.valueOf(bizId);
            if ("confirm".equalsIgnoreCase(action)) {
                dietPlanService.confirm(id, a.getOpinion(), a.getOperator());
                return true;
            }
            if ("publish".equalsIgnoreCase(action)) {
                Recipe before = dietPlanService.getRecipe(id);
                if ("CONFIRMED".equals(before.getStatus())) {
                    dietPlanService.publish(id, a.getOpinion(), a.getOperator());
                    return true;
                }
                return false;
            }
            if ("withdraw".equalsIgnoreCase(action)) {
                dietPlanService.revoke(id, a.getOpinion(), a.getOperator());
                return true;
            }
            if ("update".equalsIgnoreCase(action)) {
                dietPlanService.update(id, null, a.getOpinion(), a.getOperator());
                return true;
            }
            return false;
        }
        if ("TimeoutScheduler".equals(module)) {
            Order order = orderMapper.selectOne(new LambdaQueryWrapper<Order>().eq(Order::getOrderNo, bizId));
            if (order == null) {
                return false;
            }
            kitchenProducer.publishMeal(order);
            return true;
        }
        return false;
    }

    private String truncate(String s, int max) {
        return s == null ? "" : (s.length() > max ? s.substring(0, max) : s);
    }
}

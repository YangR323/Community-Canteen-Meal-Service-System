package com.canteen.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.canteen.entity.AuditLog;
import com.canteen.entity.Order;
import com.canteen.mapper.AuditLogMapper;
import com.canteen.mapper.OrderMapper;
import com.canteen.mq.KitchenProducer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class RetryAuditService {

    private final AuditLogMapper auditLogMapper;
    private final OrderMapper orderMapper;
    private final KitchenProducer kitchenProducer;

    public List<AuditLog> queryAudit(String module, String operator) {
        LambdaQueryWrapper<AuditLog> q = new LambdaQueryWrapper<>();
        if (module != null && !module.isBlank()) {
            q.like(AuditLog::getModule, module);
        }
        if (operator != null && !operator.isBlank()) {
            q.like(AuditLog::getOperator, operator);
        }
        return auditLogMapper.selectList(q.orderByDesc(AuditLog::getId));
    }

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
        auditLogMapper.insert(log);
    }

    public int retryFailedTasks() {
        List<AuditLog> failed = auditLogMapper.selectList(new LambdaQueryWrapper<AuditLog>()
                .eq(AuditLog::getSuccess, 0)
                .orderByDesc(AuditLog::getId)
                .last("limit 100"));
        int retried = 0;
        for (AuditLog a : failed) {
            if ("order".equalsIgnoreCase(a.getModule())) {
                Order order = orderMapper.selectOne(new LambdaQueryWrapper<Order>()
                        .eq(Order::getOrderNo, a.getBizId()));
                if (order != null) {
                    kitchenProducer.publishMeal(order);
                    retried++;
                }
            }
        }
        return retried;
    }
}

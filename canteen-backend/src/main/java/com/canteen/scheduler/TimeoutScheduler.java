package com.canteen.scheduler;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.canteen.entity.Order;
import com.canteen.mapper.OrderMapper;
import com.canteen.service.RetryAuditService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class TimeoutScheduler {

    private final OrderMapper orderMapper;
    private final RetryAuditService retryAuditService;

    @Scheduled(fixedDelay = 60000)
    public void scanTimeoutOrders() {
        List<Order> orders = orderMapper.selectList(new LambdaQueryWrapper<Order>()
                .eq(Order::getStatus, "CREATED")
                .lt(Order::getCreateTime, LocalDateTime.now().minusMinutes(30)));
        for (Order order : orders) {
            try {
                retryAuditService.retryTimeoutOrder(order);
            } catch (Exception e) {
                log.warn("超时订单处理失败 {}: {}", order.getOrderNo(), e.getMessage());
            }
        }
    }
}

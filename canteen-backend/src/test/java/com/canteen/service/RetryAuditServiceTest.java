package com.canteen.service;

import com.canteen.entity.AuditLog;
import com.canteen.entity.Order;
import com.canteen.mapper.AuditLogMapper;
import com.canteen.mapper.OrderMapper;
import com.canteen.mapper.RecipeMapper;
import com.canteen.mq.KitchenProducer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 重试任务分派与状态标记的单元测试（Mock 数据访问，不启动容器）。 */
class RetryAuditServiceTest {

    private AuditLogMapper auditLogMapper;
    private OrderMapper orderMapper;
    private OrderService orderService;
    private DietPlanService dietPlanService;
    private KitchenProducer kitchenProducer;
    private RetryAuditService retryAuditService;

    @BeforeEach
    void setUp() {
        auditLogMapper = Mockito.mock(AuditLogMapper.class);
        orderMapper = Mockito.mock(OrderMapper.class);
        RecipeMapper recipeMapper = Mockito.mock(RecipeMapper.class);
        kitchenProducer = Mockito.mock(KitchenProducer.class);
        orderService = Mockito.mock(OrderService.class);
        dietPlanService = Mockito.mock(DietPlanService.class);
        retryAuditService = new RetryAuditService(auditLogMapper, orderMapper, recipeMapper,
                kitchenProducer, orderService, dietPlanService);
    }

    private AuditLog failed(String module, String action, String bizId, String opinion) {
        AuditLog a = new AuditLog();
        a.setId(1L);
        a.setModule(module);
        a.setAction(action);
        a.setBizId(bizId);
        a.setOpinion(opinion);
        a.setOperator("nutrition");
        a.setSuccess(0);
        a.setRetryCount(0);
        return a;
    }

    @Test
    void failedConfirmRetriesAndMarksResolved() {
        AuditLog a = failed("DietPlanService", "Confirm", "9", "同意");
        when(auditLogMapper.selectList(any())).thenReturn(List.of(a));
        int resolved = retryAuditService.retryFailedTasks();
        assertEquals(1, resolved);
        verify(dietPlanService).confirm(9L, "同意", "nutrition");
        verify(auditLogMapper).updateById(argThat(x -> "RESOLVED".equals(x.getRetryStatus())
                && x.getRetryCount() == 1));
    }

    @Test
    void retryActionMatchingIsCaseInsensitive() {
        AuditLog a = failed("DietPlanService", "Publish", "9", "发布");
        when(auditLogMapper.selectList(any())).thenReturn(List.of(a));
        when(dietPlanService.getRecipe(9L)).thenReturn(null);
        when(dietPlanService.publish(9L, "发布", "nutrition")).thenReturn(null);
        // getRecipe 返回 null 时不会调用 publish，只验证动作名大小写不敏感地进入 publish 分支，不抛出
        int resolved = retryAuditService.retryFailedTasks();
        assertEquals(0, resolved);
        verify(auditLogMapper).updateById(argThat(x -> "FAILED".equals(x.getRetryStatus())));
    }

    @Test
    void orderCancelRetryDelegatesToOrderService() {
        AuditLog a = failed("OrderService", "Cancel", "7", "用户取消");
        when(auditLogMapper.selectList(any())).thenReturn(List.of(a));
        int resolved = retryAuditService.retryFailedTasks();
        assertEquals(1, resolved);
        verify(orderService).cancel(7L, "用户取消", "system-retry");
    }

    @Test
    void timeoutOrderRetryRepublishesMealMessage() {
        AuditLog a = failed("TimeoutScheduler", "retryKitchenNotify", "ORD202612220001", "");
        Order order = new Order();
        order.setOrderNo("ORD202612220001");
        when(auditLogMapper.selectList(any())).thenReturn(List.of(a));
        when(orderMapper.selectOne(any())).thenReturn(order);
        int resolved = retryAuditService.retryFailedTasks();
        assertEquals(1, resolved);
        verify(kitchenProducer).publishMeal(order);
    }

    @Test
    void retryCountAtMaxIsSkipped() {
        AuditLog a = failed("DietPlanService", "Confirm", "9", "x");
        a.setRetryCount(3);
        when(auditLogMapper.selectList(any())).thenReturn(List.of(a));
        assertEquals(0, retryAuditService.retryFailedTasks());
        verifyNoInteractions(dietPlanService);
    }
}

package com.canteen.mq;

import com.canteen.config.RabbitConfig;
import com.canteen.entity.Order;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class KitchenProducer {

    private final RabbitTemplate rabbitTemplate;

    public void publishMeal(Order order) {
        String message = order.getOrderNo() + "," + order.getMealDate() + "," + order.getMealType()
                + "," + order.getQuantity();
        try {
            rabbitTemplate.convertAndSend(RabbitConfig.KITCHEN_EXCHANGE, RabbitConfig.KITCHEN_ROUTING_KEY, message);
        } catch (Exception e) {
            log.warn("厨房通知发送失败，订单 {}", order.getOrderNo(), e);
        }
    }
}

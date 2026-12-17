package com.canteen.mq;

import com.canteen.config.RabbitConfig;
import com.rabbitmq.client.Channel;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

@Slf4j
@Component
public class KitchenConsumer {

    @RabbitListener(queues = RabbitConfig.KITCHEN_QUEUE)
    public void onMeal(Message message, Channel channel) throws Exception {
        long tag = message.getMessageProperties().getDeliveryTag();
        try {
            String body = new String(message.getBody(), StandardCharsets.UTF_8);
            log.info("厨房收到备餐通知: {}", body);
            channel.basicAck(tag, false);
        } catch (Exception e) {
            log.warn("厨房通知消费失败，进入重试: {}", e.getMessage());
            channel.basicNack(tag, false, true);
        }
    }
}

package com.canteen.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitConfig {

    public static final String KITCHEN_EXCHANGE = "canteen.kitchen.exchange";
    public static final String KITCHEN_QUEUE = "canteen.kitchen.queue";
    public static final String KITCHEN_ROUTING_KEY = "canteen.kitchen.meal";

    @Bean
    public DirectExchange kitchenExchange() {
        return new DirectExchange(KITCHEN_EXCHANGE, true, false);
    }

    @Bean
    public Queue kitchenQueue() {
        return new Queue(KITCHEN_QUEUE, true);
    }

    @Bean
    public Binding kitchenBinding(Queue kitchenQueue, DirectExchange kitchenExchange) {
        return BindingBuilder.bind(kitchenQueue).to(kitchenExchange).with(KITCHEN_ROUTING_KEY);
    }
}

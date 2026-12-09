package com.linkpulse.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitConfig {

    public static final String CLICK_EXCHANGE = "click.exchange";
    public static final String CLICK_QUEUE = "click.queue";
    public static final String CLICK_ROUTING_KEY = "click.recorded";
    public static final String CLICK_DLX = "click.dlx";
    public static final String CLICK_DLQ = "click.dlq";
    public static final String CLICK_DLQ_ROUTING_KEY = "click.recorded.dlq";

    @Bean
    public DirectExchange clickExchange() {
        return new DirectExchange(CLICK_EXCHANGE);
    }

    @Bean
    public DirectExchange clickDeadLetterExchange() {
        return new DirectExchange(CLICK_DLX);
    }

    @Bean
    public Queue clickQueue() {
        return QueueBuilder.durable(CLICK_QUEUE)
                .withArgument("x-dead-letter-exchange", CLICK_DLX)
                .withArgument("x-dead-letter-routing-key", CLICK_DLQ_ROUTING_KEY)
                .build();
    }

    @Bean
    public Queue clickDeadLetterQueue() {
        return QueueBuilder.durable(CLICK_DLQ).build();
    }

    @Bean
    public Binding clickBinding(Queue clickQueue, DirectExchange clickExchange) {
        return BindingBuilder.bind(clickQueue).to(clickExchange).with(CLICK_ROUTING_KEY);
    }

    @Bean
    public Binding clickDeadLetterBinding(Queue clickDeadLetterQueue, DirectExchange clickDeadLetterExchange) {
        return BindingBuilder.bind(clickDeadLetterQueue).to(clickDeadLetterExchange).with(CLICK_DLQ_ROUTING_KEY);
    }

    @Bean
    public MessageConverter jacksonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory, MessageConverter jacksonMessageConverter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(jacksonMessageConverter);
        return template;
    }
}

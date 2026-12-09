package com.linkpulse.messaging;

import com.linkpulse.dto.ClickMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;

@Component
public class ClickPublisher {

    private static final Logger log = LoggerFactory.getLogger(ClickPublisher.class);

    private final RabbitTemplate rabbitTemplate;

    public ClickPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    public void publishClick(ClickMessage message) {
        CompletableFuture.runAsync(() -> {
            try {
                rabbitTemplate.convertAndSend(
                        RabbitConfig.CLICK_EXCHANGE,
                        RabbitConfig.CLICK_ROUTING_KEY,
                        message
                );
                log.info("Published click event shortCode={} messageId={}", message.getShortCode(), message.getMessageId());
            } catch (Exception e) {
                log.error("Failed to publish click event for shortCode={} messageId={}: {}", message.getShortCode(), message.getMessageId(), e.getMessage(), e);
            }
        });
    }
}

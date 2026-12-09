package com.linkpulse.messaging;

import com.linkpulse.dto.ClickMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ClickPublisherTest {

    @Mock
    private RabbitTemplate rabbitTemplate;

    @InjectMocks
    private ClickPublisher clickPublisher;

    @Test
    void publishClick_sendsMessageToExchange() {
        ClickMessage message = new ClickMessage("msg-1", "abc1234", 123L, "agent", "https://ref");

        clickPublisher.publishClick(message);

        verify(rabbitTemplate, timeout(1000)).convertAndSend(RabbitConfig.CLICK_EXCHANGE, RabbitConfig.CLICK_ROUTING_KEY, message);
    }

    @Test
    void publishClick_doesNotThrowWhenRabbitFails() {
        ClickMessage message = new ClickMessage("msg-2", "abc1234", 123L, "agent", "https://ref");
        doThrow(new AmqpException("broker down"))
                .when(rabbitTemplate).convertAndSend(anyString(), anyString(), any(Object.class));

        assertDoesNotThrow(() -> clickPublisher.publishClick(message));
        verify(rabbitTemplate, timeout(1000)).convertAndSend(anyString(), anyString(), any(Object.class));
    }
}

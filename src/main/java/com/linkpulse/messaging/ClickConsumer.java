package com.linkpulse.messaging;

import com.linkpulse.dto.ClickMessage;
import com.linkpulse.entity.ClickEvent;
import com.linkpulse.repository.ClickEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

@Component
public class ClickConsumer {

    private static final Logger log = LoggerFactory.getLogger(ClickConsumer.class);

    private final ClickEventRepository clickEventRepository;

    public ClickConsumer(ClickEventRepository clickEventRepository) {
        this.clickEventRepository = clickEventRepository;
    }

    @RabbitListener(queues = RabbitConfig.CLICK_QUEUE)
    public void handleClick(ClickMessage message) {
        try {
            if (message == null || message.getMessageId() == null || message.getMessageId().isBlank()) {
                log.warn("Dropping click event with missing messageId: {}", message);
                return;
            }

            if (clickEventRepository.existsByMessageId(message.getMessageId())) {
                log.info("Duplicate click event ignored messageId={}", message.getMessageId());
                return;
            }

            log.info("Received click event: {}", message);

            LocalDateTime clickedAt = LocalDateTime.ofInstant(
                    Instant.ofEpochMilli(message.getTimestamp()),
                    ZoneId.systemDefault()
            );

            ClickEvent event = new ClickEvent(
                    message.getMessageId(),
                    message.getShortCode(),
                    clickedAt,
                    trimToMax(message.getUserAgent(), 1024),
                    trimToMax(message.getReferrer(), 2048)
            );

            clickEventRepository.save(event);
            log.info("Saved click event for shortCode={} messageId={}", message.getShortCode(), message.getMessageId());
        } catch (Exception e) {
            log.error("Failed to process click event messageId={}: {}", message != null ? message.getMessageId() : null, e.getMessage(), e);
            throw e;
        }
    }

    private String trimToMax(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}

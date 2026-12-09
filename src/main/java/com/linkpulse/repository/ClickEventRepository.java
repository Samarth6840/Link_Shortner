package com.linkpulse.repository;

import com.linkpulse.entity.ClickEvent;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface ClickEventRepository extends MongoRepository<ClickEvent, String> {

    long countByShortCode(String shortCode);

    List<ClickEvent> findTop10ByShortCodeOrderByClickedAtDesc(String shortCode);

    boolean existsByMessageId(String messageId);
}

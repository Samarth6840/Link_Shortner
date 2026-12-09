package com.linkpulse.entity;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.LocalDateTime;

@Document(collection = "click_events")
public class ClickEvent {

    @Id
    private String id;

    @Indexed(unique = true)
    @Field("message_id")
    private String messageId;

    @Indexed
    @Field("short_code")
    private String shortCode;

    @Field("clicked_at")
    private LocalDateTime clickedAt;

    @Field("user_agent")
    private String userAgent;

    @Field("referrer")
    private String referrer;

    public ClickEvent() {
    }

    public ClickEvent(String messageId, String shortCode, LocalDateTime clickedAt, String userAgent, String referrer) {
        this.messageId = messageId;
        this.shortCode = shortCode;
        this.clickedAt = clickedAt;
        this.userAgent = userAgent;
        this.referrer = referrer;
    }

    public String getId() {
        return id;
    }

    public String getMessageId() {
        return messageId;
    }

    public void setMessageId(String messageId) {
        this.messageId = messageId;
    }

    public String getShortCode() {
        return shortCode;
    }

    public void setShortCode(String shortCode) {
        this.shortCode = shortCode;
    }

    public LocalDateTime getClickedAt() {
        return clickedAt;
    }

    public void setClickedAt(LocalDateTime clickedAt) {
        this.clickedAt = clickedAt;
    }

    public String getUserAgent() {
        return userAgent;
    }

    public void setUserAgent(String userAgent) {
        this.userAgent = userAgent;
    }

    public String getReferrer() {
        return referrer;
    }

    public void setReferrer(String referrer) {
        this.referrer = referrer;
    }
}

package com.linkpulse.dto;

public class ClickMessage {

    private String messageId;
    private String shortCode;
    private long timestamp;
    private String userAgent;
    private String referrer;

    public ClickMessage() {
    }

    public ClickMessage(String messageId, String shortCode, long timestamp, String userAgent, String referrer) {
        this.messageId = messageId;
        this.shortCode = shortCode;
        this.timestamp = timestamp;
        this.userAgent = userAgent;
        this.referrer = referrer;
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

    public long getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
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

    @Override
    public String toString() {
        return "ClickMessage{" +
                "messageId='" + messageId + '\'' +
                ", shortCode='" + shortCode + '\'' +
                ", timestamp=" + timestamp +
                ", userAgent='" + userAgent + '\'' +
                ", referrer='" + referrer + '\'' +
                '}';
    }
}

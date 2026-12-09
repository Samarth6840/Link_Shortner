package com.linkpulse.dto;

import java.time.LocalDateTime;
import java.util.List;

public class AnalyticsResponse {

    private String shortCode;
    private long totalClicks;
    private List<ClickInfo> recentClicks;

    public AnalyticsResponse(String shortCode, long totalClicks, List<ClickInfo> recentClicks) {
        this.shortCode = shortCode;
        this.totalClicks = totalClicks;
        this.recentClicks = recentClicks;
    }

    public String getShortCode() {
        return shortCode;
    }

    public long getTotalClicks() {
        return totalClicks;
    }

    public List<ClickInfo> getRecentClicks() {
        return recentClicks;
    }

    public static class ClickInfo {
        private LocalDateTime clickedAt;
        private String userAgent;
        private String referrer;

        public ClickInfo(LocalDateTime clickedAt, String userAgent, String referrer) {
            this.clickedAt = clickedAt;
            this.userAgent = userAgent;
            this.referrer = referrer;
        }

        public LocalDateTime getClickedAt() {
            return clickedAt;
        }

        public String getUserAgent() {
            return userAgent;
        }

        public String getReferrer() {
            return referrer;
        }
    }
}

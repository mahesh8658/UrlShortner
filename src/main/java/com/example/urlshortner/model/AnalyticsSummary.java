package com.example.urlshortner.model;

import java.time.Instant;
import java.util.Map;

public record AnalyticsSummary(String code, long totalClicks, Instant firstClick, Instant lastClick,
                               Map<String, Long> clicksByReferrer) {
}

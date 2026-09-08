package com.example.urlshortner.service;

import com.example.urlshortner.model.AnalyticsSummary;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

@Service
public class AnalyticsService {
    private final Map<String, EventStats> events = new ConcurrentHashMap<>();

    public void recordClick(String code, String referrer) {
        events.computeIfAbsent(code, ignored -> new EventStats()).record(referrer);
    }

    public AnalyticsSummary summarize(String code) {
        var stats = events.getOrDefault(code, new EventStats());
        return stats.summary(code);
    }

    private static final class EventStats {
        private final LongAdder total = new LongAdder();
        private final Map<String, LongAdder> byReferrer = new ConcurrentHashMap<>();
        private volatile Instant firstClick;
        private volatile Instant lastClick;

        synchronized void record(String referrer) {
            var now = Instant.now();
            if (firstClick == null) {
                firstClick = now;
            }
            lastClick = now;
            total.increment();
            byReferrer.computeIfAbsent(referrer == null || referrer.isBlank() ? "direct" : referrer,
                    ignored -> new LongAdder()).increment();
        }

        AnalyticsSummary summary(String code) {
            var counts = byReferrer.entrySet().stream()
                    .collect(java.util.stream.Collectors.toUnmodifiableMap(entry -> entry.getKey(),
                            entry -> entry.getValue().sum()));
            return new AnalyticsSummary(code, total.sum(), firstClick, lastClick, counts);
        }
    }
}

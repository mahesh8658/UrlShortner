package com.example.urlshortner.orchestration;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record WorkflowView(String id, ScenarioType scenario, WorkflowStatus status, int contextVersion,
                           Map<String, List<String>> dependencyGraph, Map<String, String> artifacts,
                           List<AuditEvent> audit, ReliabilityMetrics metrics) {
    public record AuditEvent(Instant at, int contextVersion, String type, String task, String detail) {}
    public record ReliabilityMetrics(long attempts, long retries, long rollbacks, long safeStops,
                                     long durationMillis, double successRate, double retryFrequency,
                                     double rollbackFrequency, long mttrMillis, long endToEndLatencyMillis) {}
}

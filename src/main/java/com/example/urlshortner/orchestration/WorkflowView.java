package com.example.urlshortner.orchestration;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record WorkflowView(String id, ScenarioType scenario, WorkflowStatus status, int contextVersion,
                           Map<String, String> artifacts, List<AuditEvent> audit, ReliabilityMetrics metrics) {
    public record AuditEvent(Instant at, String type, String task, String detail) {}
    public record ReliabilityMetrics(long attempts, long retries, long rollbacks, long safeStops,
                                     long durationMillis) {}
}

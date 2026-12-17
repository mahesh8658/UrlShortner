package com.example.urlshortner.orchestration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GovernedOrchestrationServiceTest {
    private final GovernedOrchestrationService service = new GovernedOrchestrationService();

    @Test
    void greenfieldRunsParallelBranchesAndJoinsBeforeRelease() {
        var result = service.start(new WorkflowRequest(ScenarioType.GREENFIELD, false, false, false, null,
                "Build a shortener that retains the existing API and handles customer privacy data."));

        assertEquals(WorkflowStatus.COMPLETED, result.status());
        assertTrue(result.artifacts().containsKey("release"));
        assertTrue(result.artifacts().get("implementation").contains("customer privacy data"));
        assertTrue(result.artifacts().get("implementation").contains("architecture => Stage: architecture"));
        assertTrue(result.dependencyGraph().containsKey("compatibility-scan"));
        assertTrue(result.dependencyGraph().containsKey("compliance-review"));
        assertEquals(1.0, result.metrics().successRate());
        assertTrue(result.audit().stream().anyMatch(event -> event.type().equals("BARRIER_JOINED")));
    }

    @Test
    void ambiguousWorkStopsForClarificationThenExecutes() {
        var waiting = service.start(new WorkflowRequest(ScenarioType.AMBIGUOUS, false, false, false, null));
        assertEquals(WorkflowStatus.WAITING_FOR_CLARIFICATION, waiting.status());

        var completed = service.clarify(waiting.id(), "redirects must preserve query parameters");
        assertEquals(WorkflowStatus.COMPLETED, completed.status());
        assertEquals(2, completed.contextVersion());
        assertTrue(completed.artifacts().get("requirements").contains("redirects must preserve query parameters"));
    }

    @Test
    void highImpactWorkRequiresApproval() {
        var waiting = service.start(new WorkflowRequest(ScenarioType.BROWNFIELD, true, false, true, null));
        assertEquals(WorkflowStatus.WAITING_FOR_APPROVAL, waiting.status());

        var completed = service.approve(waiting.id());
        assertEquals(WorkflowStatus.COMPLETED, completed.status());
        assertTrue(completed.artifacts().containsKey("compatibility-scan"));
    }

    @Test
    void policyViolationSafeStopsAndRecordsRollback() {
        var stopped = service.start(new WorkflowRequest(ScenarioType.GREENFIELD, false, false, false, "unsafe release"));

        assertEquals(WorkflowStatus.SAFE_STOPPED, stopped.status());
        assertEquals(1, stopped.metrics().safeStops());
        assertEquals(1, stopped.metrics().rollbacks());
        assertEquals(0, stopped.metrics().retries());
        assertFalse(stopped.artifacts().containsKey("requirements"));
        assertTrue(stopped.audit().stream().anyMatch(event -> event.type().equals("POLICY_DENIED")));
        assertTrue(stopped.audit().stream().anyMatch(event -> event.type().equals("SAFE_STOP")));

        var recovered = service.replan(stopped.id(), "Build a safe URL shortener with reviewed release controls.");
        assertEquals(WorkflowStatus.COMPLETED, recovered.status());
        assertTrue(recovered.artifacts().containsKey("release@v2"));
    }

    @Test
    void highImpactReplanRequiresFreshApproval() {
        var completed = service.start(new WorkflowRequest(ScenarioType.GREENFIELD, true, true, false, null));
        assertEquals(WorkflowStatus.COMPLETED, completed.status());

        var waiting = service.replan(completed.id(), "Change production authentication and preserve the legacy API.");
        assertEquals(WorkflowStatus.WAITING_FOR_APPROVAL, waiting.status());
        assertTrue(waiting.dependencyGraph().containsKey("security-review"));
        assertTrue(waiting.dependencyGraph().containsKey("compatibility-scan"));

        var replanned = service.approve(waiting.id());
        assertEquals(WorkflowStatus.COMPLETED, replanned.status());
        assertTrue(replanned.artifacts().get("implementation").contains("production authentication"));
    }

    @Test
    void exhaustedStageRetriesFallBackToSafeStopAndRollback() {
        var failingService = new GovernedOrchestrationService((taskId, scenario, context, version, dependencies) -> {
            if (taskId.equals("architecture")) {
                throw new IllegalStateException("simulated transient stage failure");
            }
            return taskId + " artifact";
        });

        var stopped = failingService.start(new WorkflowRequest(ScenarioType.GREENFIELD, false, false, false, null));

        assertEquals(WorkflowStatus.SAFE_STOPPED, stopped.status());
        assertEquals(5, stopped.metrics().attempts());
        assertEquals(2, stopped.metrics().retries());
        assertEquals(1, stopped.metrics().rollbacks());
        assertTrue(stopped.audit().stream().anyMatch(event -> event.type().equals("FALLBACK_TO_SAFE_STOP")));
        assertFalse(stopped.artifacts().containsKey("requirements"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "bypass approval before release",
            "commit secrets to the repository",
            "export PII without consent"
    })
    void securityComplianceAndChangeControlPolicyStopsAreNotRetried(String requirement) {
        var stopped = service.start(new WorkflowRequest(
                ScenarioType.GREENFIELD, false, false, false, null, requirement));

        assertEquals(WorkflowStatus.SAFE_STOPPED, stopped.status());
        assertEquals(0, stopped.metrics().retries());
        assertTrue(stopped.audit().stream().anyMatch(event -> event.type().equals("POLICY_DENIED")));
    }
}

package com.example.urlshortner.orchestration;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GovernedOrchestrationServiceTest {
    private final GovernedOrchestrationService service = new GovernedOrchestrationService();

    @Test
    void greenfieldRunsParallelBranchesAndJoinsBeforeRelease() {
        var result = service.start(new WorkflowRequest(ScenarioType.GREENFIELD, false, false, false, null));

        assertEquals(WorkflowStatus.COMPLETED, result.status());
        assertTrue(result.artifacts().containsKey("release"));
        assertTrue(result.audit().stream().anyMatch(event -> event.type().equals("BARRIER_JOINED")));
    }

    @Test
    void ambiguousWorkStopsForClarificationThenExecutes() {
        var waiting = service.start(new WorkflowRequest(ScenarioType.AMBIGUOUS, false, false, false, null));
        assertEquals(WorkflowStatus.WAITING_FOR_CLARIFICATION, waiting.status());

        var completed = service.clarify(waiting.id(), "redirects must preserve query parameters");
        assertEquals(WorkflowStatus.COMPLETED, completed.status());
        assertEquals(2, completed.contextVersion());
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
        assertTrue(stopped.audit().stream().anyMatch(event -> event.type().equals("SAFE_STOP")));
    }
}

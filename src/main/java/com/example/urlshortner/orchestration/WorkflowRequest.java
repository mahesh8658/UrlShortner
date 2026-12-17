package com.example.urlshortner.orchestration;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record WorkflowRequest(@NotNull ScenarioType scenario, boolean highImpact, boolean approved,
                              boolean clarificationProvided, @Size(max = 8192) String changedContext,
                              @Size(max = 8192) String requirementText) {
    public WorkflowRequest(ScenarioType scenario, boolean highImpact, boolean approved,
                          boolean clarificationProvided, String changedContext) {
        this(scenario, highImpact, approved, clarificationProvided, changedContext, null);
    }
}

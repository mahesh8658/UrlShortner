package com.example.urlshortner.orchestration;

import jakarta.validation.constraints.NotNull;

public record WorkflowRequest(@NotNull ScenarioType scenario, boolean highImpact, boolean approved,
                              boolean clarificationProvided, String changedContext) {
}

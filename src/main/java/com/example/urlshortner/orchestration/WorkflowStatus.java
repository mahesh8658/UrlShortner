package com.example.urlshortner.orchestration;

public enum WorkflowStatus {
    WAITING_FOR_APPROVAL,
    WAITING_FOR_CLARIFICATION,
    RUNNING,
    COMPLETED,
    FAILED,
    ROLLED_BACK,
    SAFE_STOPPED
}

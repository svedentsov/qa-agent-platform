package com.svedentsov.qa.orchestration.runtime.transcript;

public enum AgentRuntimeNativeEventType {
    RUN_STARTED,
    DECISION_PENDING,
    OBSERVATION_COMMITTED,
    PLANNER_REPAIR_COMMITTED,
    PROVIDER_FAILURE_COMMITTED,
    RUN_TERMINAL,
    RECOVERY_ACTION_REQUIRED
}

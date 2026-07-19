package com.svedentsov.qa.assistant.contract.generated;

import java.util.Set;

/** Generated from assistant-contract-v1.schema.json. Do not edit manually. */
public final class AssistantContractSchema {
    public static final int SCHEMA_VERSION = 1;
    public static final Set<String> TURN_OUTCOMES = Set.of("SUCCEEDED", "FAILED", "SKIPPED", "BLOCKED", "PARTIAL", "TIMED_OUT", "CANCELLED", "PENDING_APPROVAL", "CONTROLLED_STOP", "PROVIDER_ERROR", "BUDGET_EXHAUSTED");
    public static final Set<String> ERROR_CODES = Set.of("VALIDATION", "AUTHORIZATION", "POLICY_DENIED", "DEPENDENCY_UNAVAILABLE", "TIMEOUT", "CONFLICT", "INTEGRITY_FAILURE", "PAYLOAD_TOO_LARGE", "PROVIDER_FAILURE", "INTERNAL_FAILURE");
    public static final Set<String> EVENT_TYPES = Set.of("run_started", "progress", "content", "sources", "code", "statistics", "trace", "artifact", "completed", "failed");
    public static final String ROUTE_RECOMMENDED = "ROUTE_RECOMMENDED";

    private AssistantContractSchema() { }
}
